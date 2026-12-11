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
    @field:Schema(description = "금액 (원): 결제 총액, 충전 금액 등. 분개 규칙이 계정과 차변·대변을 정한다", example = "10000")
    @field:NotNull @field:Positive val amount: Long?,
    @field:Schema(description = "판매수수료 (원). PURCHASE_CONFIRMED 에 필요", example = "1000")
    val fee: Long? = null,
    @field:Schema(description = "판매자 회원 id. PURCHASE_CONFIRMED 에 필요 (회원 예치금 계정)", example = "3")
    val sellerId: Long? = null,
    @field:Schema(description = "구매자 회원 id. BANK_TRANSFER_PAYMENT_CANCELLED, DEPOSIT_RESERVED·RESERVATION_RELEASED·PAYMENT_CANCELLED 에 필요 (회원 예치금 계정)", example = "5")
    val buyerId: Long? = null,
    @field:Schema(description = "예치금 충전 회원 id. DEPOSIT_CHARGED 에 필요 (회원 예치금 계정)", example = "5")
    val memberId: Long? = null,
    @field:Schema(description = "결산 정리 분개 종류. ADJUSTING_ENTRY 에 필요", example = "ACCRUED_REVENUE")
    val adjustmentType: String? = null,
    @field:Schema(description = "메모 (결산 정리 분개 등)", example = "12월 PG 수수료 미지급분")
    @field:Size(max = 200) val memo: String? = null,
)
