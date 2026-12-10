package com.example.member.auth

import com.example.member.command.domain.Member
import com.example.member.command.domain.MemberRepository
import com.example.member.command.domain.Role
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder

class AdminInitializerTest : FunSpec({

    val repository = mockk<MemberRepository>()
    val encoder = BCryptPasswordEncoder()
    val args = DefaultApplicationArguments()

    beforeTest { clearMocks(repository) }

    test("설정이 있고 계정이 없으면 ADMIN, USER 역할로 생성") {
        val saved = slot<Member>()
        every { repository.existsByEmail("admin@example.com") } returns false
        every { repository.save(capture(saved)) } answers { saved.captured }

        AdminInitializer(repository, encoder, "admin@example.com", "admin1234").run(args)

        saved.captured.email shouldBe "admin@example.com"
        saved.captured.roles shouldBe setOf(Role.ADMIN, Role.USER)
        encoder.matches("admin1234", saved.captured.password) shouldBe true
    }

    test("이미 있으면 생성하지 않는다") {
        every { repository.existsByEmail("admin@example.com") } returns true

        AdminInitializer(repository, encoder, "admin@example.com", "admin1234").run(args)

        verify(exactly = 0) { repository.save(any<Member>()) }
    }

    test("설정이 비어 있으면 생성하지 않는다") {
        AdminInitializer(repository, encoder, "", "admin1234").run(args)
        AdminInitializer(repository, encoder, "admin@example.com", "").run(args)

        verify(exactly = 0) { repository.existsByEmail(any()) }
        verify(exactly = 0) { repository.save(any<Member>()) }
    }
})
