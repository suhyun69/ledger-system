package com.example.order.query.dto

import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import java.time.LocalDateTime

data class OrderView(
    val no: Long,
    val buyerId: Long,
    val sellerId: Long,
    val payMethod: PayMethod,
    /** 수수료를 뺀 금액 */
    val amount: Long,
    val fee: Long,
    /** 결제 총액 = amount + fee */
    val totalAmount: Long,
    val status: OrderStatus,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)
