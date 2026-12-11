package com.example.gateway

import com.example.gateway.support.MemberServiceStub
import com.example.gateway.support.MemberServiceStub.Companion.json
import com.example.gateway.support.MemberServiceStubConfig
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.reactive.server.WebTestClient

/** gateway 는 인증·인가 없이 라우팅만 한다. X-Member-Id 는 호출자가 보낸 값이 그대로 전달된다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import(MemberServiceStubConfig::class)
class GatewayRoutingTest(
    private val client: WebTestClient,
    private val stub: MemberServiceStub,
) : FunSpec({

    beforeTest { stub.reset() }

    test("가입은 member-service 로 본문 그대로 전달된다") {
        stub.respond("POST", "/api/v1/members/join") { json(201, """{"id":1}""") }

        client.post().uri("/api/v1/members/join")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"email":"a@example.com"}""")
            .exchange()
            .expectStatus().isCreated
            .expectBody().json("""{"id":1}""")

        val forwarded = stub.requestsTo("POST", "/api/v1/members/join").single()
        forwarded.body?.utf8() shouldBe """{"email":"a@example.com"}"""
    }

    test("토큰 없이도 전달되고 호출자의 X-Member-Id 가 그대로 간다") {
        stub.respond("GET", "/api/v1/members/me") { json(200, """{"id":7}""") }

        client.get().uri("/api/v1/members/me")
            .header(MEMBER_ID_HEADER, "7")
            .exchange()
            .expectStatus().isOk

        val forwarded = stub.requestsTo("GET", "/api/v1/members/me").single()
        forwarded.headers.values(MEMBER_ID_HEADER) shouldBe listOf("7")
        forwarded.headers["Authorization"].shouldBeNull()
    }

    test("/member/v3/api-docs 는 /v3/api-docs 로 경로를 바꿔 전달한다") {
        stub.respond("GET", "/v3/api-docs") { json(200, """{"openapi":"3.1.0"}""") }

        client.get().uri("/member/v3/api-docs")
            .exchange()
            .expectStatus().isOk
            .expectBody().jsonPath("$.openapi").isEqualTo("3.1.0")

        stub.requestsTo("GET", "/v3/api-docs") shouldHaveSize 1
    }

    test("관리자 경로도 역할 확인 없이 전달된다") {
        client.get().uri("/api/v1/admin/members?page=0&size=20").exchange().expectStatus().isOk
        client.get().uri("/api/v1/admin/orders").exchange().expectStatus().isOk

        stub.requestsTo("GET", "/api/v1/admin/members").single().url.query shouldBe "page=0&size=20"
        stub.requestsTo("GET", "/api/v1/admin/orders") shouldHaveSize 1
    }

    test("주문 API 는 order-service 로 전달되고 X-Member-Id 가 그대로 간다") {
        stub.respond("POST", "/api/v1/orders") { json(201, """{"orderNo":1}""") }

        client.post().uri("/api/v1/orders")
            .header(MEMBER_ID_HEADER, "7")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"sellerId":2,"payMethod":"CARD","totalAmount":10000}""")
            .exchange()
            .expectStatus().isCreated

        val forwarded = stub.requestsTo("POST", "/api/v1/orders").single()
        forwarded.headers.values(MEMBER_ID_HEADER) shouldBe listOf("7")
    }

    test("원장 API 는 ledger-service 로 전달된다") {
        stub.respond("GET", "/api/v1/ledger/accounts") { json(200, "[]") }

        client.get().uri("/api/v1/ledger/accounts").exchange().expectStatus().isOk

        stub.requestsTo("GET", "/api/v1/ledger/accounts") shouldHaveSize 1
    }
}) {
    companion object {
        const val MEMBER_ID_HEADER = "X-Member-Id"
    }
}
