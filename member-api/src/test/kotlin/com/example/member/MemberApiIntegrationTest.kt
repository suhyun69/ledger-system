package com.example.member

import com.example.member.common.web.MEMBER_ID_HEADER
import com.example.member.support.TestcontainersConfig
import io.kotest.core.spec.style.FunSpec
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

    fun join(email: String) =
        mockMvc.post("/api/v1/members/join") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }

    test("이메일만으로 가입 → X-Member-Id 로 /me 조회") {
        val joinBody = join("it-user@example.com").andExpect {
            status { isCreated() }
            jsonPath("$.id") { exists() }
        }.andReturn().response.contentAsString
        val memberId = jsonMapper.readTree(joinBody)["id"].asLong()

        mockMvc.get("/api/v1/members/me") {
            header(MEMBER_ID_HEADER, memberId)
        }.andExpect {
            status { isOk() }
            jsonPath("$.id") { value(memberId) }
            jsonPath("$.email") { value("it-user@example.com") }
            jsonPath("$.createdAt") { exists() }
            jsonPath("$.updatedAt") { exists() }
            jsonPath("$.password") { doesNotExist() }
            jsonPath("$.roles") { doesNotExist() }
        }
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

    test("입력 검증 실패는 400") {
        join("not-an-email").andExpect {
            status { isBadRequest() }
            jsonPath("$.status") { value(400) }
        }
    }

    test("로그인 API 는 없다") {
        mockMvc.post("/api/v1/members/login") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"a@example.com","password":"password123"}"""
        }.andExpect { status { is4xxClientError() } }
    }

    test("X-Member-Id 헤더 없이 /me 는 400") {
        mockMvc.get("/api/v1/members/me").andExpect {
            status { isBadRequest() }
            jsonPath("$.message") { value("X-Member-Id 헤더가 필요합니다.") }
        }
    }

    test("없는 회원은 404") {
        mockMvc.get("/api/v1/members/${Long.MAX_VALUE}").andExpect { status { isNotFound() } }
    }

    test("회원 목록은 PageResponse, size 는 100 으로 제한") {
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

    test("/v3/api-docs 에 서버 URL / 가 있고 보안 스킴은 없다") {
        mockMvc.get("/v3/api-docs").andExpect {
            status { isOk() }
            jsonPath("$.info.title") { value("Member API") }
            jsonPath("$.servers[0].url") { value("/") }
            jsonPath("$.components.securitySchemes") { doesNotExist() }
            jsonPath("$.paths['/api/v1/members/login']") { doesNotExist() }
        }
    }
})
