package ru.chess.chessapi.service.sessions

import org.springframework.stereotype.Service
import java.security.interfaces.RSAPublicKey
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

@Service
class CrazyGamesPublicKeyStateService {

    private data class CachedPublicKey(
        val publicKey: RSAPublicKey,
        val expiresAt: Instant
    )

    private val idToPublicKey = ConcurrentHashMap<String, CachedPublicKey>()

    fun add(id: String, publicKey: RSAPublicKey, timeToLive: Duration) {
        require(!timeToLive.isNegative) { "timeToLive must not be negative" }
        idToPublicKey[id] = CachedPublicKey(publicKey, Instant.now().plus(timeToLive))
    }

    fun get(id: String): RSAPublicKey? {
        val cached = idToPublicKey[id] ?: return null
        if (cached.expiresAt.isAfter(Instant.now())) return cached.publicKey

        idToPublicKey.remove(id, cached)
        return null
    }
}
