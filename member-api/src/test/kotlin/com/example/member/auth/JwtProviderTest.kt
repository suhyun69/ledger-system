package com.example.member.auth

import com.example.member.command.domain.Role
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.longs.shouldBeBetween
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.time.Instant
import kotlin.text.Charsets.UTF_8

class JwtProviderTest : FunSpec({

    val secret = "test-secret-key-for-member-api-tests-at-least-32-bytes"
    val key = Keys.hmacShaKeyFor(secret.toByteArray(UTF_8))

    test("sub 는 회원 ID, roles 는 정렬된 역할 이름 배열") {
        val provider = JwtProvider(secret, Duration.ofHours(1))

        val claims = Jwts.parser().verifyWith(key).build()
            .parseSignedClaims(provider.createToken(42L, setOf(Role.USER, Role.ADMIN)))
            .payload

        claims.subject shouldBe "42"
        claims["roles"] shouldBe listOf("ADMIN", "USER")
    }

    test("만료 시간은 iat + expiration 이고 expiresInSeconds 와 같다") {
        val provider = JwtProvider(secret, Duration.ofMinutes(30))
        val before = Instant.now().epochSecond

        val claims = Jwts.parser().verifyWith(key).build()
            .parseSignedClaims(provider.createToken(1L, setOf(Role.USER)))
            .payload

        provider.expiresInSeconds shouldBe 1800L
        (claims.expiration.time / 1000 - claims.issuedAt.time / 1000) shouldBe 1800L
        (claims.issuedAt.time / 1000).shouldBeBetween(before - 1, Instant.now().epochSecond)
    }
})
