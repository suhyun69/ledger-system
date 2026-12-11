package com.example.order.command.api

import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size

data class CreateOrderRequest(
    @field:NotNull @field:Positive
    val sellerId: Long?,

    @field:NotNull
    val payMethod: PayMethod?,

    @field:Schema(description = "결제 총액 (수수료 포함, 원). 수수료 10% 를 뺀 금액이 amount 로 저장된다.")
    @field:NotNull @field:Positive
    val totalAmount: Long?,
)

data class CreateOrderResponse(
    val orderNo: Long,
    val totalAmount: Long,
    @field:Schema(description = "수수료를 뺀 금액")
    val amount: Long,
    val fee: Long,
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
