package com.example.order.query.dto

import com.example.order.command.domain.OrderStatus
import java.time.LocalDateTime

data class OrderHistoryView(
    val id: Long,
    val orderNo: Long,
    val fromStatus: OrderStatus?,
    val toStatus: OrderStatus,
    val changedBy: Long,
    val reason: String?,
    val createdAt: LocalDateTime,
)
