package ru.chess.chessapi.service.crazygames

import com.nimbusds.jose.RemoteKeySourceException
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtException
import org.springframework.stereotype.Service
import ru.chess.chessapi.configuration.CrazyGamesProperties

@Service
class CrazyGamesAuthService(
    private val properties: CrazyGamesProperties,
    @Qualifier("crazyGamesJwtDecoder") private val decoder: JwtDecoder
) {
    fun verify(token: String): CrazyGamesIdentity {
        if (properties.gameId.isBlank()) throw CrazyGamesNotConfiguredException()
        val jwt = try {
            decoder.decode(token)
        } catch (_: BadJwtException) {
            throw CrazyGamesTokenInvalidException()
        } catch (e: JwtException) {
            if (e.cause is RemoteKeySourceException) throw CrazyGamesKeysUnavailableException(e)
            throw e
        }

        val userId = jwt.claims["userId"] as? String
        if (jwt.claims["gameId"] != properties.gameId || jwt.expiresAt == null || userId.isNullOrBlank()) {
            throw CrazyGamesTokenInvalidException()
        }
        return CrazyGamesIdentity(userId, (jwt.claims["username"] as? String)?.takeIf { it.isNotBlank() })
    }
}
