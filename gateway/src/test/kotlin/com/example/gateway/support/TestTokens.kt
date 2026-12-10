package com.example.gateway.support

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import java.time.Duration
import java.time.Instant
import java.util.Date
import kotlin.text.Charsets.UTF_8

object TestTokens {
    const val SECRET = "test-secret-key-for-gateway-tests-at-least-32-bytes!!"
    private val key = Keys.hmacShaKeyFor(SECRET.toByteArray(UTF_8))
    private val otherKey = Keys.hmacShaKeyFor("another-secret-key-that-is-not-the-gateway-one!!".toByteArray(UTF_8))

    fun user(memberId: Long = 1L) = token(memberId, listOf("USER"))
    fun admin(memberId: Long = 99L) = token(memberId, listOf("ADMIN", "USER"))

    fun expired(memberId: Long = 1L) =
        token(memberId, listOf("USER"), issuedAt = Instant.now().minus(Duration.ofHours(2)), ttl = Duration.ofHours(1))

    fun wrongSignature(memberId: Long = 1L) =
        Jwts.builder().subject(memberId.toString()).claim("roles", listOf("ADMIN", "USER"))
            .issuedAt(Date()).expiration(Date.from(Instant.now().plusSeconds(3600)))
            .signWith(otherKey).compact()

    fun token(
        memberId: Long,
        roles: List<String>,
        issuedAt: Instant = Instant.now(),
        ttl: Duration = Duration.ofHours(1),
    ): String = Jwts.builder()
        .subject(memberId.toString())
        .claim("roles", roles)
        .issuedAt(Date.from(issuedAt))
        .expiration(Date.from(issuedAt.plus(ttl)))
        .signWith(key)
        .compact()
}
