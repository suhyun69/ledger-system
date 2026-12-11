package com.example.member.query.dto

import java.time.LocalDateTime

/** 조회 모델 */
data class MemberView(
    val id: Long,
    val email: String,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)
