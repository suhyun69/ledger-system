package com.example.member.auth

import com.example.member.command.domain.Member
import com.example.member.command.domain.MemberRepository
import com.example.member.command.domain.Role
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/** admin.email / admin.password 가 설정되어 있고 해당 계정이 없으면 ADMIN 계정을 만든다. */
@Component
class AdminInitializer(
    private val memberRepository: MemberRepository,
    private val passwordEncoder: PasswordEncoder,
    @Value("\${admin.email:}") private val email: String,
    @Value("\${admin.password:}") private val password: String,
) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    override fun run(args: ApplicationArguments) {
        if (email.isBlank() || password.isBlank()) {
            log.info("admin account not configured; skip")
            return
        }
        if (memberRepository.existsByEmail(email)) {
            log.info("admin account already exists; skip")
            return
        }
        memberRepository.save(Member(email, passwordEncoder.encode(password)!!, setOf(Role.ADMIN, Role.USER)))
        log.info("admin account created: {}", email)
    }
}
