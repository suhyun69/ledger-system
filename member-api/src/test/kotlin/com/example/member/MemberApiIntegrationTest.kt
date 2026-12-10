package com.example.member

import com.example.member.common.web.MEMBER_ID_HEADER
import com.example.member.support.TestcontainersConfig
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig::class)
class MemberApiIntegrationTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
) : FunSpec({

    fun join(email: String, password: String = "password123") =
        mockMvc.post("/api/v1/members/join") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$password"}"""
        }

    fun login(email: String, password: String = "password123") =
        mockMvc.post("/api/v1/members/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$password"}"""
        }

    test("가입 → 로그인 → X-Member-Id 로 /me 조회") {
        val joinBody = join("it-user@example.com").andExpect {
            status { isCreated() }
            jsonPath("$.id") { exists() }
        }.andReturn().response.contentAsString
        val memberId = jsonMapper.readTree(joinBody)["id"].asLong()

        login("it-user@example.com").andExpect {
            status { isOk() }
            jsonPath("$.accessToken") { isNotEmpty() }
            jsonPath("$.tokenType") { value("Bearer") }
            jsonPath("$.expiresIn") { value(3600) }
        }

        val meBody = mockMvc.get("/api/v1/members/me") {
            header(MEMBER_ID_HEADER, memberId)
        }.andExpect {
            status { isOk() }
            jsonPath("$.id") { value(memberId) }
            jsonPath("$.email") { value("it-user@example.com") }
            jsonPath("$.roles.length()") { value(1) }
            jsonPath("$.roles[0]") { value("USER") }
            jsonPath("$.createdAt") { exists() }
            jsonPath("$.updatedAt") { exists() }
            jsonPath("$.password") { doesNotExist() }
        }.andReturn().response.contentAsString

        meBody shouldNotContain "password"
        val roles = jsonMapper.readTree(meBody)["roles"]
        (0 until roles.size()).map { roles[it].asString() } shouldBe listOf("USER")
    }

    test("같은 이메일로 다시 가입하면 409") {
        join("it-dup@example.com").andExpect { status { isCreated() } }
        join("it-dup@example.com").andExpect {
            status { isConflict() }
            jsonPath("$.status") { value(409) }
            jsonPath("$.error") { value("Conflict") }
            jsonPath("$.message") { value("이미 가입된 이메일입니다.") }
            jsonPath("$.path") { value("/api/v1/members/join") }
        }
    }

    test("틀린 비밀번호와 없는 이메일은 같은 401") {
        join("it-login@example.com").andExpect { status { isCreated() } }

        login("it-login@example.com", "wrong-password").andExpect {
            status { isUnauthorized() }
            jsonPath("$.message") { value("이메일 또는 비밀번호가 올바르지 않습니다.") }
        }
        login("it-nobody@example.com").andExpect {
            status { isUnauthorized() }
            jsonPath("$.message") { value("이메일 또는 비밀번호가 올바르지 않습니다.") }
        }
    }

    test("입력 검증 실패는 400") {
        join("not-an-email", "short").andExpect {
            status { isBadRequest() }
            jsonPath("$.status") { value(400) }
        }
    }

    test("X-Member-Id 헤더 없이 /me 는 401") {
        mockMvc.get("/api/v1/members/me").andExpect {
            status { isUnauthorized() }
            jsonPath("$.status") { value(401) }
        }
    }

    test("없는 회원은 404") {
        mockMvc.get("/api/v1/members/${Long.MAX_VALUE}").andExpect { status { isNotFound() } }
    }

    test("관리자 목록은 PageResponse, size 는 100 으로 제한") {
        join("it-page@example.com").andExpect { status { isCreated() } }

        mockMvc.get("/api/v1/admin/members?page=0&size=500").andExpect {
            status { isOk() }
            jsonPath("$.page") { value(0) }
            jsonPath("$.size") { value(100) }
            jsonPath("$.totalElements") { exists() }
            jsonPath("$.content[0].email") { exists() }
            jsonPath("$.content[0].password") { doesNotExist() }
        }
    }

    test("/v3/api-docs 에 bearerAuth 와 서버 URL / 이 있다") {
        mockMvc.get("/v3/api-docs").andExpect {
            status { isOk() }
            jsonPath("$.info.title") { value("Member API") }
            jsonPath("$.servers[0].url") { value("/") }
            jsonPath("$.components.securitySchemes.bearerAuth.scheme") { value("bearer") }
            jsonPath("$.paths['/api/v1/members/join'].post.security.length()") { value(0) }
        }
    }
})
