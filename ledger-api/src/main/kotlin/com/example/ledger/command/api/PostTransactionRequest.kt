package com.example.ledger.command.api

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size
import java.time.OffsetDateTime

data class PostTransactionRequest(
    @field:Schema(example = "CREDIT_CARD_PAYMENT_COMPLETED")
    @field:NotBlank val eventType: String?,
    @field:Schema(example = "order_history:1")
    @field:NotBlank @field:Size(max = 100) val eventId: String?,
    @field:Schema(example = "order:1")
    @field:NotBlank @field:Size(max = 100) val referenceId: String?,
    @field:Schema(description = "업무상 발생 시각 (예: 주문 이력 INSERT 시각)", example = "2026-12-11T10:00:00+09:00")
    @field:NotNull val effectiveAt: OffsetDateTime?,
    @field:Schema(description = "금액 (원). 분개 규칙이 계정과 차변·대변을 정한다", example = "10000")
    @field:NotNull @field:Positive val amount: Long?,
)
