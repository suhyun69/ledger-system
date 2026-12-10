package com.example.gateway.util

import io.jsonwebtoken.JwtException
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.context.config.annotation.RefreshScope
import org.springframework.stereotype.Component
import javax.crypto.SecretKey
import kotlin.text.Charsets.UTF_8

data class AuthenticatedMember(
    val memberId: String,
    val roles: Set<String>,
)

/** member-api 가 발급한 JWT 를 검증한다. jwt.secret 은 member-api 와 같은 값이어야 한다. */
@RefreshScope
@Component
class JwtUtil(
    @Value("\${jwt.secret}") secret: String,
) {
    private val key: SecretKey = Keys.hmacShaKeyFor(secret.toByteArray(UTF_8))

    /** 서명·만료 검증 후 sub 와 roles 를 꺼낸다. 실패하면 [JwtException] 또는 [IllegalArgumentException]. */
    fun parse(token: String): AuthenticatedMember {
        val claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).payload
        val memberId = claims.subject?.takeIf { it.isNotBlank() }
            ?: throw MalformedClaimsException("sub claim is missing")
        val roles = (claims[ROLES_CLAIM] as? Collection<*>)?.mapNotNull { it?.toString() }?.toSet() ?: emptySet()
        return AuthenticatedMember(memberId, roles)
    }

    class MalformedClaimsException(message: String) : JwtException(message)

    companion object {
        const val ROLES_CLAIM = "roles"
    }
}
