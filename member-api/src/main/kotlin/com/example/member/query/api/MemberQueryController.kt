package com.example.member.query.api

import com.example.member.common.web.MEMBER_ID_HEADER
import com.example.member.query.application.MemberQueryService
import com.example.member.query.dto.MemberView
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Member (query)")
@RestController
@RequestMapping("/api/v1/members")
class MemberQueryController(
    private val memberQueryService: MemberQueryService,
) {

    @Operation(summary = "내 정보 조회", description = "X-Member-Id 헤더의 회원 (인증 없음: 호출자가 직접 보낸다)")
    @GetMapping("/me")
    fun me(@Parameter(description = "회원 id") @RequestHeader(MEMBER_ID_HEADER) memberId: Long): MemberView =
        memberQueryService.getMember(memberId)

    @Operation(summary = "회원 조회")
    @GetMapping("/{memberId}")
    fun getMember(@PathVariable memberId: Long): MemberView =
        memberQueryService.getMember(memberId)
}
