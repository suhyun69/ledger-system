package com.example.member.command

import com.example.member.auth.JwtProvider
import com.example.member.command.application.MemberCommandService
import com.example.member.command.application.MemberMetrics
import com.example.member.command.domain.Member
import com.example.member.command.domain.MemberRepository
import com.example.member.command.domain.Role
import com.example.member.common.exception.DuplicateEmailException
import com.example.member.common.exception.InvalidCredentialsException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import java.time.Duration

class MemberCommandServiceTest : FunSpec({

    val repository = mockk<MemberRepository>()
    val passwordEncoder = BCryptPasswordEncoder()
    val jwtProvider = JwtProvider("test-secret-key-for-member-api-tests-at-least-32-bytes", Duration.ofHours(1))
    val registry = SimpleMeterRegistry()
    val service = MemberCommandService(repository, passwordEncoder, jwtProvider, MemberMetrics(registry))

    beforeTest { clearMocks(repository) }

    fun savedMember(memberId: Long) = mockk<Member> { every { id } returns memberId }

    context("가입") {
        test("성공 시 비밀번호가 BCrypt 로 해시되어 저장된다") {
            val captured = slot<Member>()
            every { repository.existsByEmail("a@example.com") } returns false
            every { repository.saveAndFlush(capture(captured)) } returns savedMember(1L)

            val id = service.join("a@example.com", "password123")

            id shouldBe 1L
            captured.captured.email shouldBe "a@example.com"
            captured.captured.password shouldNotBe "password123"
            passwordEncoder.matches("password123", captured.captured.password) shouldBe true
            captured.captured.roles shouldBe setOf(Role.USER)
            registry.counter("member.joined").count() shouldBe 1.0
        }

        test("이미 가입된 이메일이면 409 예외") {
            every { repository.existsByEmail("dup@example.com") } returns true

            val e = shouldThrow<DuplicateEmailException> { service.join("dup@example.com", "password123") }

            e.status shouldBe HttpStatus.CONFLICT
            verify(exactly = 0) { repository.saveAndFlush(any<Member>()) }
        }

        test("동시 가입으로 unique 제약을 위반하면 409 예외로 변환") {
            every { repository.existsByEmail("race@example.com") } returns false
            every { repository.saveAndFlush(any<Member>()) } throws DataIntegrityViolationException("uk_member_email")

            val e = shouldThrow<DuplicateEmailException> { service.join("race@example.com", "password123") }

            e.status shouldBe HttpStatus.CONFLICT
        }
    }

    context("로그인") {
        test("이메일 없음과 비밀번호 불일치는 같은 예외(401)") {
            val member = Member("b@example.com", passwordEncoder.encode("password123")!!)
            every { repository.findByEmail("none@example.com") } returns null
            every { repository.findByEmail("b@example.com") } returns member

            val notFound = shouldThrow<InvalidCredentialsException> { service.login("none@example.com", "password123") }
            val wrongPassword = shouldThrow<InvalidCredentialsException> { service.login("b@example.com", "wrong-password") }

            notFound::class shouldBe wrongPassword::class
            notFound.message shouldBe wrongPassword.message
            notFound.message shouldBe "이메일 또는 비밀번호가 올바르지 않습니다."
            notFound.status shouldBe HttpStatus.UNAUTHORIZED
            registry.counter("member.login", "result", "failure").count() shouldBe 2.0
        }

        test("성공 시 토큰을 발급한다") {
            val hash = passwordEncoder.encode("password123")!!
            val member = mockk<Member> {
                every { id } returns 7L
                every { password } returns hash
                every { roles } returns setOf(Role.USER)
            }
            every { repository.findByEmail("c@example.com") } returns member

            val response = service.login("c@example.com", "password123")

            response.tokenType shouldBe "Bearer"
            response.expiresIn shouldBe 3600L
            response.accessToken.split('.').size shouldBe 3
            registry.counter("member.login", "result", "success").count() shouldBe 1.0
        }
    }
})
