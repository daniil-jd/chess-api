package ru.chess.chessapi.service.crazygames

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

@Component
class CrazyGamesPublicKeyProvider(
    builder: RestClient.Builder,
    private val objectMapper: ObjectMapper
) {
    private val restClient = builder.build()

    fun getPublicKey(): RSAPublicKey {
        val body = restClient.get()
            .uri("https://sdk.crazygames.com/publicKey.json")
            .retrieve()
            .body(String::class.java)
            ?: error("CrazyGames public key response is empty")
        val encodedKey = objectMapper.readTree(body).path("publicKey").asText()
        val pemBody = encodedKey
            .removePrefix("-----BEGIN PUBLIC KEY-----")
            .removeSuffix("-----END PUBLIC KEY-----")
            .replace(Regex("\\s"), "")
        val keyBytes = Base64.getDecoder().decode(pemBody)
        return KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(keyBytes)) as RSAPublicKey
    }
}
