package com.example.gateway

import com.example.gateway.filter.AuthenticationFilter.Companion.MEMBER_ID_HEADER
import com.example.gateway.support.MemberServiceStub
import com.example.gateway.support.MemberServiceStub.Companion.json
import com.example.gateway.support.MemberServiceStubConfig
import com.example.gateway.support.TestTokens
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import(MemberServiceStubConfig::class)
class GatewayRoutingTest(
    private val client: WebTestClient,
    private val stub: MemberServiceStub,
) : FunSpec({

    beforeTest { stub.reset() }

    test("공개 경로는 member-service 로 그대로 전달되고 위조 X-Member-Id 는 제거된다") {
        stub.respond("POST", "/api/v1/members/join") { json(201, """{"id":1}""") }

        client.post().uri("/api/v1/members/join")
            .contentType(MediaType.APPLICATION_JSON)
            .header(MEMBER_ID_HEADER, "999")
            .bodyValue("""{"email":"a@example.com","password":"password123"}""")
            .exchange()
            .expectStatus().isCreated
            .expectBody().json("""{"id":1}""")

        val forwarded = stub.requestsTo("POST", "/api/v1/members/join").single()
        forwarded.headers[MEMBER_ID_HEADER].shouldBeNull()
        forwarded.body?.utf8() shouldBe """{"email":"a@example.com","password":"password123"}"""
    }

    test("인증된 요청은 토큰 sub 를 X-Member-Id 로 전달한다") {
        stub.respond("GET", "/api/v1/members/me") { json(200, """{"id":7}""") }

        client.get().uri("/api/v1/members/me")
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${TestTokens.user(7)}")
            .header(MEMBER_ID_HEADER, "1")
            .exchange()
            .expectStatus().isOk

        val forwarded = stub.requestsTo("GET", "/api/v1/members/me").single()
        forwarded.headers.values(MEMBER_ID_HEADER) shouldBe listOf("7")
        forwarded.headers[HttpHeaders.AUTHORIZATION].shouldNotBeNull().startsWith("Bearer ") shouldBe true
    }

    test("/member/v3/api-docs 는 /v3/api-docs 로 경로를 바꿔 전달한다") {
        stub.respond("GET", "/v3/api-docs") { json(200, """{"openapi":"3.1.0"}""") }

        client.get().uri("/member/v3/api-docs")
            .exchange()
            .expectStatus().isOk
            .expectBody().jsonPath("$.openapi").isEqualTo("3.1.0")

        stub.requestsTo("GET", "/v3/api-docs") shouldHaveSize 1
    }

    test("인증 실패는 gateway 에서 401 로 끝나고 member-service 로 가지 않는다") {
        client.get().uri("/api/v1/members/me")
            .header(MEMBER_ID_HEADER, "1")
            .exchange()
            .expectStatus().isUnauthorized
            .expectBody().json("""{"status":401,"error":"Unauthorized","path":"/api/v1/members/me"}""")

        stub.received.shouldBeEmpty()
    }

    test("USER 토큰으로 관리자 API 는 403, ADMIN 은 전달") {
        client.get().uri("/api/v1/admin/members")
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${TestTokens.user()}")
            .exchange()
            .expectStatus().isForbidden

        client.get().uri("/api/v1/admin/members?page=0&size=20")
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${TestTokens.admin(99)}")
            .exchange()
            .expectStatus().isOk

        val forwarded = stub.requestsTo("GET", "/api/v1/admin/members").single()
        forwarded.url.query shouldBe "page=0&size=20"
        forwarded.headers[MEMBER_ID_HEADER] shouldBe "99"
    }

    test("주문 API 는 order-service 로 전달되고 토큰 sub 가 X-Member-Id 가 된다") {
        stub.respond("POST", "/api/v1/orders") { json(201, """{"orderNo":1}""") }

        client.post().uri("/api/v1/orders")
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${TestTokens.user(7)}")
            .header(MEMBER_ID_HEADER, "1")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"sellerId":2,"payMethod":"CARD","totalAmount":10000}""")
            .exchange()
            .expectStatus().isCreated

        val forwarded = stub.requestsTo("POST", "/api/v1/orders").single()
        forwarded.headers.values(MEMBER_ID_HEADER) shouldBe listOf("7")
    }

    test("주문 API 도 토큰이 없으면 401, 관리자 주문 목록은 ADMIN 만") {
        client.get().uri("/api/v1/orders/1").exchange().expectStatus().isUnauthorized
        client.get().uri("/api/v1/admin/orders")
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${TestTokens.user()}")
            .exchange()
            .expectStatus().isForbidden
        client.get().uri("/api/v1/admin/orders")
            .header(HttpHeaders.AUTHORIZATION, "Bearer ${TestTokens.admin(99)}")
            .exchange()
            .expectStatus().isOk

        stub.requestsTo("GET", "/api/v1/orders/1").shouldBeEmpty()
        stub.requestsTo("GET", "/api/v1/admin/orders") shouldHaveSize 1
    }
})
