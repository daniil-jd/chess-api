package ru.chess.chessapi.configuration

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("auth.crazygames")
data class CrazyGamesProperties(
    val gameId: String = "",
    val jwkSetUri: String,
    val connectTimeout: Duration,
    val readTimeout: Duration
)
