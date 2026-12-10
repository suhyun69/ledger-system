package com.example.member.query

import com.example.member.command.domain.Member
import com.example.member.command.domain.MemberRepository
import com.example.member.command.domain.Role
import com.example.member.query.mapper.MemberQueryMapper
import com.example.member.support.TestcontainersConfig
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainInOrder
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import java.time.LocalDateTime

@SpringBootTest
@Import(TestcontainersConfig::class)
class MemberQueryMapperTest(
    private val mapper: MemberQueryMapper,
    private val repository: MemberRepository,
    private val jdbcTemplate: JdbcTemplate,
) : FunSpec({

    test("JPA 로 저장한 varchar[] 는 Set<Role>, timestamp 는 LocalDateTime 으로 매핑된다") {
        val id = repository.save(Member("mapper-admin@example.com", "hash", setOf(Role.ADMIN, Role.USER))).id!!

        val view = mapper.findById(id).shouldNotBeNull()

        view.id shouldBe id
        view.email shouldBe "mapper-admin@example.com"
        view.roles shouldBe setOf(Role.ADMIN, Role.USER)
        view.createdAt.isAfter(LocalDateTime.now().minusMinutes(1)) shouldBe true
        view.updatedAt.isAfter(LocalDateTime.now().minusMinutes(1)) shouldBe true
    }

    test("DB 기본값({USER})과 마이크로초 단위 timestamp 도 그대로 매핑된다") {
        val time = LocalDateTime.of(2026, 1, 2, 3, 4, 5, 123_456_000)
        jdbcTemplate.update(
            "INSERT INTO member(email, password, created_at, updated_at) VALUES (?, ?, ?, ?)",
            "mapper-default@example.com", "hash", time, time,
        )
        val id = jdbcTemplate.queryForObject(
            "SELECT id FROM member WHERE email = ?", Long::class.java, "mapper-default@example.com",
        )!!

        val view = mapper.findById(id).shouldNotBeNull()

        view.roles shouldBe setOf(Role.USER)
        view.createdAt shouldBe time
        view.updatedAt shouldBe time
    }

    test("없는 ID 는 null") {
        mapper.findById(Long.MAX_VALUE).shouldBeNull()
    }

    test("findAll 은 id 내림차순 + limit/offset, count 는 전체 수") {
        val ids = (1..3).map { repository.save(Member("mapper-list-$it@example.com", "hash")).id!! }

        mapper.findAll(offset = 0, limit = 100).map { it.id } shouldContainInOrder ids.reversed()
        mapper.findAll(offset = 0, limit = 2).size shouldBe 2
        mapper.findAll(offset = 1, limit = 1).single().id shouldBe ids[1]
        mapper.count() shouldBeGreaterThanOrEqual 3L
    }
})
