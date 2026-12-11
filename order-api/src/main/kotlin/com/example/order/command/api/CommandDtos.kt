package com.example.order.command.api

import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size

data class CreateOrderRequest(
    @field:NotNull @field:Positive
    val sellerId: Long?,

    @field:NotNull
    val payMethod: PayMethod?,

    @field:Schema(description = "결제 총액: 결제수단으로 낼 금액 (원). 저장 금액 = depositAmount + totalAmount, 수수료 = 저장 금액의 10%", example = "10000")
    @field:NotNull @field:PositiveOrZero
    val totalAmount: Long?,

    @field:Schema(description = "회원 예치금으로 낼 금액 (원, 기본 0). 지금은 저장만 한다 (잔액 확인·원장 반영 없음)", example = "0")
    @field:PositiveOrZero
    val depositAmount: Long? = null,
)

data class CreateOrderResponse(
    val orderNo: Long,
    @field:Schema(description = "저장 금액 = 예치금 + 결제 총액 = amount + fee")
    val totalAmount: Long,
    @field:Schema(description = "수수료를 뺀 금액")
    val amount: Long,
    val fee: Long,
    @field:Schema(description = "예치금 사용 금액")
    val depositAmount: Long,
    @field:Schema(description = "결제 총액: 결제수단으로 낼 금액 = totalAmount - depositAmount")
    val paymentAmount: Long,
)

data class ChangeStatusRequest(
    @field:NotNull
    val status: OrderStatus?,

    @field:Size(max = 255)
    val reason: String? = null,
)

data class OrderStatusResponse(
    val orderNo: Long,
    val status: OrderStatus,
)
