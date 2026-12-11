package com.example.order.command.application

import com.example.order.client.ledger.LedgerClient
import com.example.order.client.ledger.LedgerTransactionRequest
import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener
import java.time.ZoneId

/**
 * 카드 주문의 결제완료·구매확정 이력이 커밋되면 ledger-api 에 원장 기록을 요청한다.
 *
 * - 결제완료(PAID): CREDIT_CARD_PAYMENT_COMPLETED, 결제 총액
 * - 구매확정(CONFIRMED): PURCHASE_CONFIRMED, 결제 총액·수수료·판매자 (주문결제보관금 → 판매자 예치금 + 판매수수료 수익)
 * - 카드만 기록한다. 다른 결제수단은 결제완료 분개가 없어 구매확정 분개를 남기면 주문결제보관금이 음수가 되기 때문이다.
 * - 커밋 뒤(AFTER_COMMIT)에 같은 스레드에서 동기로 호출한다. 롤백된 이력은 원장에 가지 않는다.
 * - 실패해도 주문 상태 변경은 이미 커밋되어 성공으로 응답한다. 실패는 로그와 `order.ledger.post{result=failure}` 로 남기고,
 *   같은 event_id 로 다시 보내면 ledger 가 한 번만 기록한다.
 */
@Component
class LedgerPostingListener(
    private val ledgerClient: LedgerClient,
    private val meterRegistry: MeterRegistry,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @TransactionalEventListener
    fun onOrderLedgerEvent(event: OrderLedgerEvent) {
        if (event.payMethod != PayMethod.CARD) return
        val request = toRequest(event) ?: return

        try {
            ledgerClient.post(request)
            count(request.eventType, "success")
            log.info("ledger posted: {}", request)
        } catch (e: Exception) {
            count(request.eventType, "failure")
            log.warn(
                "ledger post failed (주문 상태 변경은 커밋됨, 재전송 필요): request={}, cause={}: {}",
                request, e.javaClass.simpleName, e.message,
            )
        }
    }

    private fun toRequest(event: OrderLedgerEvent): LedgerTransactionRequest? {
        val base = LedgerTransactionRequest(
            eventType = "",
            eventId = "order_history:${event.historyId}",
            referenceId = "order:${event.orderNo}",
            effectiveAt = event.occurredAt.atZone(ZoneId.systemDefault()).toOffsetDateTime(),
            amount = event.totalAmount,
        )
        return when (event.status) {
            OrderStatus.PAID -> base.copy(eventType = CREDIT_CARD_PAYMENT_COMPLETED)
            OrderStatus.CONFIRMED -> base.copy(eventType = PURCHASE_CONFIRMED, fee = event.fee, sellerId = event.sellerId)
            else -> null
        }
    }

    private fun count(eventType: String, result: String) {
        Counter.builder("order.ledger.post")
            .description("ledger-api 원장 기록 요청 결과")
            .tag("event_type", eventType)
            .tag("result", result)
            .register(meterRegistry)
            .increment()
    }

    companion object {
        const val CREDIT_CARD_PAYMENT_COMPLETED = "CREDIT_CARD_PAYMENT_COMPLETED"
        const val PURCHASE_CONFIRMED = "PURCHASE_CONFIRMED"
    }
}
