package com.example.member.query.dto

import com.example.member.command.domain.Role
import java.time.LocalDateTime

/** 조회 모델. password 는 포함하지 않는다. */
data class MemberView(
    val id: Long,
    val email: String,
    val roles: Set<Role>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)
