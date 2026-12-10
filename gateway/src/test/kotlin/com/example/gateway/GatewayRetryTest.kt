package com.example.gateway

import com.example.gateway.support.MemberServiceStub
import com.example.gateway.support.MemberServiceStub.Companion.json
import com.example.gateway.support.MemberServiceStubConfig
import com.example.gateway.support.TestTokens
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import(MemberServiceStubConfig::class)
class GatewayRetryTest(
    private val client: WebTestClient,
    private val stub: MemberServiceStub,
) : FunSpec({

    beforeTest { stub.reset() }

    test("GET 이 503 이면 3번 재시도한다 (총 4번 호출)") {
        stub.respond("GET", "/api/v1/members/1") { json(503, """{"status":503}""") }

        client.get().uri("/api/v1/members/1")
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${TestTokens.user()}")
            .exchange()
            .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)

        stub.requestsTo("GET", "/api/v1/members/1") shouldHaveSize 4
    }

    test("GET 이 재시도 중 성공하면 200") {
        var calls = 0
        stub.respond("GET", "/api/v1/members/2") {
            if (++calls < 3) json(503, "{}") else json(200, """{"id":2}""")
        }

        client.get().uri("/api/v1/members/2")
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${TestTokens.user()}")
            .exchange()
            .expectStatus().isOk

        stub.requestsTo("GET", "/api/v1/members/2") shouldHaveSize 3
    }

    test("POST 는 503 이어도 재시도하지 않는다") {
        stub.respond("POST", "/api/v1/members/join") { json(503, """{"status":503}""") }

        client.post().uri("/api/v1/members/join")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"email":"a@example.com","password":"password123"}""")
            .exchange()
            .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)

        stub.requestsTo("POST", "/api/v1/members/join") shouldHaveSize 1
    }
})
