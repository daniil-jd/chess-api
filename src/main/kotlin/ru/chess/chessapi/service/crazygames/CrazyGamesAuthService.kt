package ru.chess.chessapi.service.crazygames

import org.springframework.beans.factory.annotation.Value
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtException
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.stereotype.Service
import ru.chess.chessapi.service.sessions.CrazyGamesPublicKeyStateService
import java.security.interfaces.RSAPublicKey
import java.time.Duration

@Service
class CrazyGamesAuthService(
    private val publicKeyProvider: CrazyGamesPublicKeyProvider,
    private val publicKeyStateService: CrazyGamesPublicKeyStateService,
    @Value("\${auth.crazygames.game-id:}") private val expectedGameId: String
) {
    private companion object {
        val PUBLIC_KEY_CACHE_TTL: Duration = Duration.ofHours(1)
    }

    fun verify(token: String): CrazyGamesIdentity {
        try {
            if (expectedGameId.isBlank()) invalidToken()

            val jwt = decoder(getPublicKey()).decode(token)

            if (jwt.getClaimAsString("gameId") != expectedGameId) invalidToken()
            if (jwt.expiresAt == null) invalidToken()

            val userId = jwt.getClaimAsString("userId")?.takeIf { it.isNotBlank() } ?: invalidToken()
            return CrazyGamesIdentity(userId, jwt.getClaimAsString("username")?.takeIf { it.isNotBlank() })
        } catch (exception: CrazyGamesTokenInvalidException) {
            throw exception
        } catch (_: JwtException) {
            invalidToken()
        } catch (_: Exception) {
            invalidToken()
        }
    }

    private fun getPublicKey(): RSAPublicKey = publicKeyStateService.get(expectedGameId)
        ?: publicKeyProvider.getPublicKey().also {
            publicKeyStateService.add(expectedGameId, it, PUBLIC_KEY_CACHE_TTL)
        }

    private fun decoder(publicKey: RSAPublicKey): JwtDecoder = NimbusJwtDecoder.withPublicKey(publicKey)
        .signatureAlgorithm(SignatureAlgorithm.RS256)
        .build()
        .also { it.setJwtValidator(JwtValidators.createDefault()) }

    private fun invalidToken(): Nothing = throw CrazyGamesTokenInvalidException()
}
