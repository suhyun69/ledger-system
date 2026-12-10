package com.example.gateway.filter

import com.example.gateway.config.SecurityProperties
import com.example.gateway.util.AuthenticatedMember
import com.example.gateway.util.JwtUtil
import io.jsonwebtoken.JwtException
import org.slf4j.LoggerFactory
import org.springframework.cloud.gateway.filter.GatewayFilter
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.util.pattern.PathPattern
import org.springframework.web.util.pattern.PathPatternParser
import reactor.core.publisher.Mono

/**
 * 모든 라우트에 default-filters 로 적용되는 인증·인가 필터.
 *
 * 1. 클라이언트가 보낸 X-Member-Id 는 항상 제거한다.
 * 2. 공개 경로는 그대로 통과.
 * 3. Bearer 토큰 검증 실패 → 401, 역할 부족 → 403.
 * 4. 통과하면 토큰의 sub 를 X-Member-Id 로 넣어 전달한다.
 */
@Component
class AuthenticationFilter(
    private val securityProperties: SecurityProperties,
    private val jwtUtil: JwtUtil,
) : AbstractGatewayFilterFactory<AuthenticationFilter.Config>(Config::class.java) {

    class Config

    private val log = LoggerFactory.getLogger(javaClass)
    private val parser = PathPatternParser.defaultInstance

    // 파싱 결과 캐시. 원본 리스트가 바뀌면(Bus 갱신) 다시 파싱한다.
    @Volatile
    private var publicCache: Pair<List<String>, List<PathPattern>> = emptyList<String>() to emptyList()

    @Volatile
    private var roleCache: Pair<List<Pair<String, String>>, List<Pair<PathPattern, String>>> = emptyList<Pair<String, String>>() to emptyList()

    override fun apply(config: Config): GatewayFilter = GatewayFilter { exchange, chain ->
        val request = exchange.request.mutate()
            .headers { it.remove(MEMBER_ID_HEADER) }
            .build()
        val path = request.path.pathWithinApplication()

        if (publicPatterns().any { it.matches(path) }) {
            return@GatewayFilter chain.filter(exchange.mutate().request(request).build())
        }

        val token = bearerToken(request.headers.getFirst(HttpHeaders.AUTHORIZATION))
            ?: return@GatewayFilter reject(exchange, HttpStatus.UNAUTHORIZED, "missing or malformed Authorization header")

        val member: AuthenticatedMember = try {
            jwtUtil.parse(token)
        } catch (e: JwtException) {
            return@GatewayFilter reject(exchange, HttpStatus.UNAUTHORIZED, "invalid token: ${e.javaClass.simpleName}")
        } catch (e: IllegalArgumentException) {
            return@GatewayFilter reject(exchange, HttpStatus.UNAUTHORIZED, "invalid token: ${e.javaClass.simpleName}")
        }

        val requiredRole = rolePatterns().firstOrNull { (pattern, _) -> pattern.matches(path) }?.second
        if (requiredRole != null && requiredRole !in member.roles) {
            return@GatewayFilter reject(exchange, HttpStatus.FORBIDDEN, "role $requiredRole required (member=${member.memberId})")
        }

        val authenticated = request.mutate().header(MEMBER_ID_HEADER, member.memberId).build()
        chain.filter(exchange.mutate().request(authenticated).build())
    }

    private fun bearerToken(header: String?): String? {
        if (header == null || !header.startsWith(BEARER_PREFIX, ignoreCase = true)) return null
        return header.substring(BEARER_PREFIX.length).trim().takeIf { it.isNotEmpty() && !it.contains(' ') }
    }

    private fun publicPatterns(): List<PathPattern> {
        val source = securityProperties.publicPaths.toList()
        val cached = publicCache
        if (cached.first == source) return cached.second
        return source.map(parser::parse).also { publicCache = source to it }
    }

    private fun rolePatterns(): List<Pair<PathPattern, String>> {
        val source = securityProperties.requiredRoles.map { it.path to it.role }
        val cached = roleCache
        if (cached.first == source) return cached.second
        return source.map { (path, role) -> parser.parse(path) to role }.also { roleCache = source to it }
    }

    private fun reject(exchange: ServerWebExchange, status: HttpStatus, reason: String): Mono<Void> {
        val path = exchange.request.path.value()
        log.warn("{} {} {} - {}", status.value(), exchange.request.method, path, reason)

        val response = exchange.response
        response.statusCode = status
        response.headers.contentType = MediaType.APPLICATION_JSON
        val body = """{"status":${status.value()},"error":"${status.reasonPhrase}","path":"${escape(path)}"}"""
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body.toByteArray())))
    }

    private fun escape(value: String) = value.replace("\\", "\\\\").replace("\"", "\\\"")

    companion object {
        const val MEMBER_ID_HEADER = "X-Member-Id"
        private const val BEARER_PREFIX = "Bearer "
    }
}
