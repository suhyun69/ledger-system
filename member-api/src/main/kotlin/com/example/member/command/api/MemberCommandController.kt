package com.example.member.command.api

import com.example.member.command.application.MemberCommandService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirements
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Member (command)")
@RestController
@RequestMapping("/api/v1/members")
class MemberCommandController(
    private val memberCommandService: MemberCommandService,
) {

    @Operation(summary = "회원가입")
    @SecurityRequirements
    @PostMapping("/join")
    @ResponseStatus(HttpStatus.CREATED)
    fun join(@Valid @RequestBody request: JoinRequest): JoinResponse =
        JoinResponse(memberCommandService.join(request.email, request.password))

    @Operation(summary = "로그인 (JWT 발급)")
    @SecurityRequirements
    @PostMapping("/login")
    fun login(@Valid @RequestBody request: LoginRequest): LoginResponse =
        memberCommandService.login(request.email, request.password)
}
