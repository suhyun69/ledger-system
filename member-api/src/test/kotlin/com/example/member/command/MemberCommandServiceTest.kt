package com.example.member.command

import com.example.member.command.application.MemberCommandService
import com.example.member.command.application.MemberJoinedEvent
import com.example.member.command.application.MemberMetrics
import com.example.member.command.domain.Member
import com.example.member.command.domain.MemberRepository
import com.example.member.common.exception.DuplicateEmailException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus

class MemberCommandServiceTest : FunSpec({

    val repository = mockk<MemberRepository>()
    val registry = SimpleMeterRegistry()
    val eventPublisher = mockk<ApplicationEventPublisher>(relaxed = true)
    val service = MemberCommandService(repository, MemberMetrics(registry), eventPublisher)

    beforeTest { clearMocks(repository, eventPublisher) }

    fun savedMember(memberId: Long) = mockk<Member> { every { id } returns memberId }

    test("가입 성공 시 이메일만 저장하고 가입 수를 센다") {
        val captured = slot<Member>()
        every { repository.existsByEmail("a@example.com") } returns false
        every { repository.saveAndFlush(capture(captured)) } returns savedMember(1L)

        val id = service.join("a@example.com")

        id shouldBe 1L
        captured.captured.email shouldBe "a@example.com"
        registry.counter("member.joined").count() shouldBe 1.0
        verify(exactly = 1) { eventPublisher.publishEvent(MemberJoinedEvent(1L)) }
    }

    test("이미 가입된 이메일이면 409 예외") {
        every { repository.existsByEmail("dup@example.com") } returns true

        val e = shouldThrow<DuplicateEmailException> { service.join("dup@example.com") }

        e.status shouldBe HttpStatus.CONFLICT
        verify(exactly = 0) { repository.saveAndFlush(any<Member>()) }
        verify(exactly = 0) { eventPublisher.publishEvent(any<Any>()) }
    }

    test("동시 가입으로 unique 제약을 위반하면 409 예외로 변환") {
        every { repository.existsByEmail("race@example.com") } returns false
        every { repository.saveAndFlush(any<Member>()) } throws DataIntegrityViolationException("uk_member_email")

        val e = shouldThrow<DuplicateEmailException> { service.join("race@example.com") }

        e.status shouldBe HttpStatus.CONFLICT
    }
})
