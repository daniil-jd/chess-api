package ru.chess.chessapi.service.crazygames

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.security.oauth2.jwt.JwtException
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.*
import org.springframework.web.client.RestTemplate
import ru.chess.chessapi.configuration.CrazyGamesConfiguration
import ru.chess.chessapi.configuration.CrazyGamesProperties
import java.time.Duration
import java.time.Instant
import java.util.Date

class CrazyGamesAuthServiceTest {
    private companion object {
        const val URI = "https://example.test/keys"
        const val GAME = "game-123"
        const val KID = "ingame-auth"
        val jwks = checkNotNull(CrazyGamesAuthServiceTest::class.java.getResource("/crazygames-jwks.json")).readText()
        val signingKey = RSAKeyGenerator(2048).generate()
    }

    private val http = RestTemplate()
    private val server = MockRestServiceServer.bindTo(http).build()
    private val properties = CrazyGamesProperties(GAME, URI, Duration.ofSeconds(3), Duration.ofSeconds(5))
    private val decoder = CrazyGamesConfiguration(properties).crazyGamesJwtDecoder(http)
    private val service = CrazyGamesAuthService(properties, decoder)

    private fun respond(kid: String = KID) {
        val key = RSAKey.Builder(signingKey.toRSAPublicKey()).keyID(kid).algorithm(JWSAlgorithm.RS256).build()
        server.expect(requestTo(URI)).andRespond(withSuccess(JWKSet(key).toString(), APPLICATION_JSON))
    }

    @ParameterizedTest
    @ValueSource(strings = [KID, "ingame-auth-legacy"])
    fun `loads the real CG key set and rejects unrelated signatures`(kid: String) {
        (JWKSet.parse(jwks).getKeyByKeyId(kid) as RSAKey).toRSAPublicKey().algorithm shouldBe "RSA"
        server.expect(requestTo(URI)).andRespond(withSuccess(jwks, APPLICATION_JSON))
        shouldThrow<CrazyGamesTokenInvalidException> { service.verify(token(kid)) }
        server.verify()
    }

    @Test
    fun `reuses JWKS and refreshes on a new kid`() {
        respond("ingame-auth-legacy")
        respond()
        repeat(2) {
            service.verify(token("ingame-auth-legacy")) shouldBe CrazyGamesIdentity("player-1", "Player One")
        }
        service.verify(token()).userId shouldBe "player-1"
        server.verify()
    }

    @Test
    fun `rejects unknown kid after a successful refresh`() {
        respond()
        respond()
        service.verify(token())
        shouldThrow<CrazyGamesTokenInvalidException> { service.verify(token("unknown")) }
        server.verify()
    }

    @Test
    fun `rejects wrong game missing user missing expiry and invalid timestamps`() {
        respond()
        val now = Instant.now()
        listOf(token(game = "other"), token(user = " "), token(exp = null),
            token(exp = now.minusSeconds(120)), token(nbf = now.plusSeconds(180))).forEach {
            shouldThrow<CrazyGamesTokenInvalidException> { service.verify(it) }
        }
        server.verify()
    }

    @Test
    fun `missing game configuration prevents JWKS requests`() {
        val unconfigured = CrazyGamesAuthService(properties.copy(gameId = ""), decoder)
        shouldThrow<CrazyGamesNotConfiguredException> { unconfigured.verify(token()) }
        server.verify()
    }

    @Test
    fun `unexpected decoder failures are not classified as JWKS failures`() {
        val failure = JwtException("Internal decoder error")
        val broken = CrazyGamesAuthService(properties) { throw failure }
        shouldThrow<JwtException> { broken.verify(token()) } shouldBe failure
    }

    @Test
    fun `rejects tokens missing gameId or userId`() {
        respond()
        shouldThrow<CrazyGamesTokenInvalidException> { service.verify(token(game = null)) }
        shouldThrow<CrazyGamesTokenInvalidException> { service.verify(token(user = null)) }
        server.verify()
    }

    @Test
    fun `username is optional`() {
        respond()
        service.verify(token(username = null)) shouldBe CrazyGamesIdentity("player-1", null)
        server.verify()
    }

    @Test
    fun `rejects signatures using an unsupported algorithm`() {
        shouldThrow<CrazyGamesTokenInvalidException> { service.verify(token(algorithm = JWSAlgorithm.RS512)) }
    }

    @Test
    fun `malformed token does not request JWKS`() {
        shouldThrow<CrazyGamesTokenInvalidException> { service.verify("invalid") }
    }

    @Test
    fun `key server error is distinct from invalid token`() {
        server.expect(requestTo(URI)).andRespond(withServerError())
        shouldThrow<CrazyGamesKeysUnavailableException> { service.verify(token()) }
    }

    @Test
    fun `key server timeout is a provider failure`() {
        server.expect(requestTo(URI)).andRespond(withException(java.net.SocketTimeoutException()))
        shouldThrow<CrazyGamesKeysUnavailableException> { service.verify(token()) }
        server.verify()
    }

    @Test
    fun `malformed JWKS is a provider failure`() {
        server.expect(requestTo(URI)).andRespond(withSuccess("bad json", APPLICATION_JSON))
        shouldThrow<CrazyGamesKeysUnavailableException> { service.verify(token()) }
    }

    private fun token(
        kid: String = KID,
        game: String? = GAME,
        user: String? = "player-1",
        username: String? = "Player One",
        algorithm: JWSAlgorithm = JWSAlgorithm.RS256,
        exp: Instant? = Instant.now().plusSeconds(3600),
        nbf: Instant? = null
    ): String {
        val claims = JWTClaimsSet.Builder()
        game?.let { claims.claim("gameId", it) }
        user?.let { claims.claim("userId", it) }
        username?.let { claims.claim("username", it) }
        exp?.let { claims.expirationTime(Date.from(it)) }
        nbf?.let { claims.notBeforeTime(Date.from(it)) }
        return SignedJWT(JWSHeader.Builder(algorithm).keyID(kid).build(), claims.build())
            .apply { sign(RSASSASigner(signingKey)) }.serialize()
    }
}
