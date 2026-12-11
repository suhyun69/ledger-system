package com.example.ledger.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.servers.Server
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

    @Bean
    fun ledgerOpenApi(): OpenAPI =
        OpenAPI()
            .info(Info().title("Ledger API").version("v1"))
            // Swagger UI 는 gateway 에서 열리므로 "Try it out" 이 gateway 로 가도록 상대 경로를 쓴다.
            .servers(listOf(Server().url("/")))
}
