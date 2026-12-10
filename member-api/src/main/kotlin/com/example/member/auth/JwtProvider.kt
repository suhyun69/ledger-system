package com.example.member.auth

import com.example.member.command.domain.Role
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.context.config.annotation.RefreshScope
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.util.Date
import javax.crypto.SecretKey
import kotlin.text.Charsets.UTF_8

/** JWT 발급. Bus 로 jwt.secret / jwt.expiration 이 바뀌면 다음 사용 시 새 값으로 다시 만들어진다. */
@RefreshScope
@Component
class JwtProvider(
    @Value("\${jwt.secret}") secret: String,
    @Value("\${jwt.expiration:PT1H}") private val expiration: Duration,
) {
    private val key: SecretKey = Keys.hmacShaKeyFor(secret.toByteArray(UTF_8))

    val expiresInSeconds: Long
        get() = expiration.seconds

    fun createToken(memberId: Long, roles: Set<Role>): String {
        val now = Instant.now()
        return Jwts.builder()
            .subject(memberId.toString())
            .claim(ROLES_CLAIM, roles.map { it.name }.sorted())
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plus(expiration)))
            .signWith(key)
            .compact()
    }

    companion object {
        const val ROLES_CLAIM = "roles"
    }
}
