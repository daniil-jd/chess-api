package ru.chess.chessapi.service.crazygames

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import io.mockk.verify
import ru.chess.chessapi.service.sessions.CrazyGamesPublicKeyStateService
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.time.Instant
import java.util.Base64

class CrazyGamesAuthServiceTest {
    private val keyPair: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val keyProvider = mockk<CrazyGamesPublicKeyProvider>()
    private val keyStateService = CrazyGamesPublicKeyStateService()
    private val service = CrazyGamesAuthService(keyProvider, keyStateService, "game-123")

    init {
        every { keyProvider.getPublicKey() } returns keyPair.public as java.security.interfaces.RSAPublicKey
    }

    @Test
    fun `verify - returns identity from valid token`() {
        val token = token("game-123", "player-1", Instant.now().epochSecond + 3600)

        service.verify(token) shouldBe CrazyGamesIdentity("player-1", "Player One")
    }

    @Test
    fun `verify - reuses cached public key`() {
        val token = token("game-123", "player-1", Instant.now().epochSecond + 3600)

        service.verify(token)
        service.verify(token)

        verify(exactly = 1) { keyProvider.getPublicKey() }
    }

    @Test
    fun `verify - rejects token for another game`() {
        shouldThrow<CrazyGamesTokenInvalidException> {
            service.verify(token("another-game", "player-1", Instant.now().epochSecond + 3600))
        }.message shouldBe "Invalid CrazyGames token"
    }

    @Test
    fun `verify - rejects expired token`() {
        shouldThrow<CrazyGamesTokenInvalidException> {
            service.verify(token("game-123", "player-1", Instant.now().epochSecond - 120))
        }.message shouldBe "Invalid CrazyGames token"
    }

    @Test
    fun `verify - rejects invalid signature`() {
        val otherKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val token = token("game-123", "player-1", Instant.now().epochSecond + 3600, otherKey)

        shouldThrow<CrazyGamesTokenInvalidException> { service.verify(token) }.message shouldBe "Invalid CrazyGames token"
    }

    private fun token(gameId: String, userId: String, expiration: Long, pair: KeyPair = keyPair): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".toByteArray())
        val payload = encoder.encodeToString(
            "{\"gameId\":\"$gameId\",\"userId\":\"$userId\",\"username\":\"Player One\",\"exp\":$expiration}".toByteArray()
        )
        val signedContent = "$header.$payload"
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(pair.private)
        signer.update(signedContent.toByteArray(Charsets.US_ASCII))
        return "$signedContent.${encoder.encodeToString(signer.sign())}"
    }
}
