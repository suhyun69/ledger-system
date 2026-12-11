package com.example.member.command.api

import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank

data class JoinRequest(
    @field:NotBlank @field:Email val email: String,
)

data class JoinResponse(val id: Long)
