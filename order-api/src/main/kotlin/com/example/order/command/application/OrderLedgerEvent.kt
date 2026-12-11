package com.example.order.command.application

import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import java.time.LocalDateTime

/**
 * 원장에 기록할 주문 상태 변경 ([isLedgerTransition]).
 * 해당 이력 INSERT 와 같은 트랜잭션에서 발행하고, 커밋 뒤 [LedgerPostingListener] 가 받는다.
 */
data class OrderLedgerEvent(
    val orderNo: Long,
    val historyId: Long,
    val from: OrderStatus,
    val status: OrderStatus,
    val payMethod: PayMethod,
    val sellerId: Long,
    val buyerId: Long,
    /** 저장 금액 = 예치금 + 결제 금액 = amount + fee */
    val totalAmount: Long,
    /** 결제수단으로 낸 금액 */
    val paymentAmount: Long,
    /** 예치금 사용 금액 */
    val depositAmount: Long,
    val fee: Long,
    /** 이력 created_at */
    val occurredAt: LocalDateTime,
) {
    companion object {
        /** 결제가 끝났고 아직 구매확정 전이라 취소하면 결제를 되돌려야 하는 상태 */
        val PAID_BEFORE_SHIPPING = setOf(OrderStatus.PAID, OrderStatus.PREPARING)

        /**
         * 결제완료(→ PAID), 구매확정(→ CONFIRMED), 결제 후 취소(PAID·PREPARING → CANCELLED),
         * 예치금을 쓴 주문의 결제 전 취소(CREATED → CANCELLED: 예약 해제). 예치금 없는 결제 전 취소는 원장에 남길 게 없다.
         */
        fun isLedgerTransition(from: OrderStatus, to: OrderStatus, depositAmount: Long): Boolean = when (to) {
            OrderStatus.PAID, OrderStatus.CONFIRMED -> true
            OrderStatus.CANCELLED -> from in PAID_BEFORE_SHIPPING || (from == OrderStatus.CREATED && depositAmount > 0)
            else -> false
        }
    }
}
