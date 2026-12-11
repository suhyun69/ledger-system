package com.example.order.command.application

import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import java.time.LocalDateTime

/**
 * 원장에 기록할 수 있는 주문 상태 변경 (결제완료 PAID, 구매확정 CONFIRMED).
 * 해당 이력 INSERT 와 같은 트랜잭션에서 발행하고, 커밋 뒤 [LedgerPostingListener] 가 받는다.
 */
data class OrderLedgerEvent(
    val orderNo: Long,
    val historyId: Long,
    val status: OrderStatus,
    val payMethod: PayMethod,
    val sellerId: Long,
    /** 결제 총액 = amount + fee */
    val totalAmount: Long,
    val fee: Long,
    /** 이력 created_at */
    val occurredAt: LocalDateTime,
) {
    companion object {
        val LEDGER_STATUSES = setOf(OrderStatus.PAID, OrderStatus.CONFIRMED)
    }
}
