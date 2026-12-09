package ru.chess.chessapi.service.sessions

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.security.KeyPairGenerator
import java.time.Duration

class CrazyGamesPublicKeyStateServiceTest {
    private val service = CrazyGamesPublicKeyStateService()
    private val publicKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        .generateKeyPair().public as java.security.interfaces.RSAPublicKey

    @Test
    fun `get - returns cached public key before expiration`() {
        service.add("cg-game-id", publicKey, Duration.ofMinutes(1))

        service.get("cg-game-id") shouldBe publicKey
    }

    @Test
    fun `get - removes and misses expired public key`() {
        service.add("cg-game-id", publicKey, Duration.ZERO)

        service.get("cg-game-id") shouldBe null
        service.get("cg-game-id") shouldBe null
    }
}
