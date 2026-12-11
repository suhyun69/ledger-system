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
    /** 저장 금액 = 예치금 + 결제 총액 = amount + fee */
    val totalAmount: Long,
    /** 예치금 사용 금액 */
    val depositAmount: Long,
    /** 결제 총액: 결제수단으로 낼 금액 = totalAmount - depositAmount */
    val paymentAmount: Long,
    val status: OrderStatus,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)
