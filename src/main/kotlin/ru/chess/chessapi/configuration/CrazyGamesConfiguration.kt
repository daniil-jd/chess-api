package ru.chess.chessapi.configuration

import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.web.client.RestTemplateBuilder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.web.client.RestOperations

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CrazyGamesProperties::class)
class CrazyGamesConfiguration(private val properties: CrazyGamesProperties) {
    @Bean
    fun crazyGamesRestOperations(builder: RestTemplateBuilder): RestOperations = builder
        .connectTimeout(properties.connectTimeout)
        .readTimeout(properties.readTimeout)
        .build()

    @Bean
    fun crazyGamesJwtDecoder(
        @Qualifier("crazyGamesRestOperations") restOperations: RestOperations
    ): NimbusJwtDecoder = NimbusJwtDecoder
        .withJwkSetUri(properties.jwkSetUri)
        .restOperations(restOperations)
        .jwsAlgorithm(SignatureAlgorithm.RS256)
        .build()
}
