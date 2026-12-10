package com.example.member.query.api

import com.example.member.query.application.MemberQueryService
import com.example.member.query.dto.MemberView
import com.example.member.query.dto.PageResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Admin")
@RestController
@RequestMapping("/api/v1/admin/members")
class AdminMemberQueryController(
    private val memberQueryService: MemberQueryService,
) {

    @Operation(summary = "회원 목록 (ADMIN)", description = "size 는 최대 100")
    @GetMapping
    fun getMembers(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): PageResponse<MemberView> = memberQueryService.getMembers(page, size)
}
