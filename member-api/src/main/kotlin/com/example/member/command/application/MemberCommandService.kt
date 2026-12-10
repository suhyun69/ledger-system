package com.example.member.command.application

import com.example.member.auth.JwtProvider
import com.example.member.command.api.LoginResponse
import com.example.member.command.domain.Member
import com.example.member.command.domain.MemberRepository
import com.example.member.command.domain.Role
import com.example.member.common.exception.DuplicateEmailException
import com.example.member.common.exception.InvalidCredentialsException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

@Service
class MemberCommandService(
    private val memberRepository: MemberRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtProvider: JwtProvider,
    private val memberMetrics: MemberMetrics,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun join(email: String, rawPassword: String): Long {
        if (memberRepository.existsByEmail(email)) {
            throw DuplicateEmailException()
        }

        val member = try {
            memberRepository.saveAndFlush(Member(email, passwordEncoder.encode(rawPassword)!!, setOf(Role.USER)))
        } catch (e: DataIntegrityViolationException) {
            // 동시 가입으로 uk_member_email 위반
            throw DuplicateEmailException(e)
        }

        afterCommit { memberMetrics.joined() }
        log.info("member joined: id={}", member.id)
        return member.id!!
    }

    @Transactional(readOnly = true)
    fun login(email: String, rawPassword: String): LoginResponse {
        val member = memberRepository.findByEmail(email)
        if (member == null || !passwordEncoder.matches(rawPassword, member.password)) {
            memberMetrics.login(success = false)
            log.info("login failed")
            throw InvalidCredentialsException()
        }

        val token = jwtProvider.createToken(member.id!!, member.roles)
        memberMetrics.login(success = true)
        log.info("login succeeded: id={}", member.id)
        return LoginResponse(accessToken = token, expiresIn = jwtProvider.expiresInSeconds)
    }

    private fun afterCommit(action: () -> Unit) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() = action()
            })
        } else {
            action()
        }
    }
}
