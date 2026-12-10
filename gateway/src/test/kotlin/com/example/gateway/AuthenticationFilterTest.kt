package com.example.gateway

import com.example.gateway.config.SecurityProperties
import com.example.gateway.filter.AuthenticationFilter
import com.example.gateway.filter.AuthenticationFilter.Companion.MEMBER_ID_HEADER
import com.example.gateway.support.TestTokens
import com.example.gateway.util.JwtUtil
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withData
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.springframework.cloud.gateway.filter.GatewayFilterChain
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono

class AuthenticationFilterTest : FunSpec({

    fun properties() = SecurityProperties().apply {
        publicPaths = listOf("/api/v1/members/join", "/api/v1/members/login", "/*/v3/api-docs")
        requiredRoles = listOf(SecurityProperties.RoleRule().apply { path = "/api/v1/admin/**"; role = "ADMIN" })
    }

    class Result(val exchange: MockServerWebExchange, val forwarded: ServerWebExchange?) {
        val status get() = exchange.response.statusCode
        val body: String get() = exchange.response.bodyAsString.block() ?: ""
    }

    fun run(
        props: SecurityProperties,
        request: MockServerHttpRequest,
    ): Result {
        val filter = AuthenticationFilter(props, JwtUtil(TestTokens.SECRET)).apply(AuthenticationFilter.Config())
        val exchange = MockServerWebExchange.from(request)
        var forwarded: ServerWebExchange? = null
        val chain = GatewayFilterChain { ex -> forwarded = ex; Mono.empty() }
        filter.filter(exchange, chain).block()
        return Result(exchange, forwarded)
    }

    fun get(path: String, token: String? = null, rawAuth: String? = null, memberIdHeader: String? = null) =
        MockServerHttpRequest.get(path).apply {
            token?.let { header(HttpHeaders.AUTHORIZATION, "Bearer $it") }
            rawAuth?.let { header(HttpHeaders.AUTHORIZATION, it) }
            memberIdHeader?.let { header(MEMBER_ID_HEADER, it) }
        }.build()

    test("공개 경로는 토큰 없이 통과하고 X-Member-Id 는 제거된다") {
        val result = run(properties(), MockServerHttpRequest.post("/api/v1/members/join").header(MEMBER_ID_HEADER, "1").build())

        val forwarded = result.forwarded.shouldNotBeNull()
        forwarded.request.headers.getFirst(MEMBER_ID_HEADER).shouldBeNull()
        run(properties(), get("/member/v3/api-docs")).forwarded.shouldNotBeNull()
    }

    context("401") {
        withData(
            nameFn = { it.first },
            "토큰 없음" to get("/api/v1/members/me"),
            "Bearer 아님" to get("/api/v1/members/me", rawAuth = "Basic dXNlcjpwYXNz"),
            "빈 Bearer" to get("/api/v1/members/me", rawAuth = "Bearer "),
            "형식 오류" to get("/api/v1/members/me", token = "not-a-jwt"),
            "서명 오류" to get("/api/v1/members/me", token = TestTokens.wrongSignature()),
            "만료" to get("/api/v1/members/me", token = TestTokens.expired()),
            "X-Member-Id 위조만 있음" to get("/api/v1/members/me", memberIdHeader = "1"),
        ) { (_, request) ->
            val result = run(properties(), request)

            result.status shouldBe HttpStatus.UNAUTHORIZED
            result.forwarded.shouldBeNull()
            result.body shouldBe """{"status":401,"error":"Unauthorized","path":"/api/v1/members/me"}"""
        }
    }

    test("USER 토큰으로 /api/v1/admin/** 는 403") {
        val result = run(properties(), get("/api/v1/admin/members", token = TestTokens.user()))

        result.status shouldBe HttpStatus.FORBIDDEN
        result.forwarded.shouldBeNull()
        result.body shouldBe """{"status":403,"error":"Forbidden","path":"/api/v1/admin/members"}"""
    }

    test("ADMIN 토큰으로 /api/v1/admin/** 는 통과") {
        val result = run(properties(), get("/api/v1/admin/members", token = TestTokens.admin(99)))

        result.forwarded.shouldNotBeNull().request.headers.getFirst(MEMBER_ID_HEADER) shouldBe "99"
    }

    test("클라이언트가 보낸 X-Member-Id 는 제거되고 토큰의 sub 로 대체된다") {
        val result = run(properties(), get("/api/v1/members/me", token = TestTokens.user(7), memberIdHeader = "1"))

        result.forwarded.shouldNotBeNull().request.headers[MEMBER_ID_HEADER] shouldBe listOf("7")
    }

    test("SecurityProperties 가 바뀌면(Bus 갱신) 다음 요청부터 반영된다") {
        val props = properties()
        val filter = AuthenticationFilter(props, JwtUtil(TestTokens.SECRET)).apply(AuthenticationFilter.Config())
        fun statusOf(request: MockServerHttpRequest): HttpStatus? {
            val exchange = MockServerWebExchange.from(request)
            filter.filter(exchange) { Mono.empty() }.block()
            return exchange.response.statusCode as HttpStatus?
        }

        statusOf(get("/api/v1/members/me")) shouldBe HttpStatus.UNAUTHORIZED
        statusOf(get("/api/v1/admin/members", token = TestTokens.user())) shouldBe HttpStatus.FORBIDDEN

        props.publicPaths = props.publicPaths + "/api/v1/members/me"
        props.requiredRoles = emptyList()

        statusOf(get("/api/v1/members/me")).shouldBeNull()
        statusOf(get("/api/v1/admin/members", token = TestTokens.user())).shouldBeNull()
    }
})
