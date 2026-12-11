package com.example.order.command.application

import com.example.order.client.ledger.LedgerClient
import com.example.order.client.ledger.LedgerTransactionRequest
import com.example.order.command.domain.PayMethod
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener
import java.time.ZoneId

/**
 * 신용카드 결제완료 이력이 커밋되면 ledger-api 에 원장 기록을 요청한다.
 *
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
    fun onOrderPaid(event: OrderPaidEvent) {
        if (event.payMethod != PayMethod.CARD) return

        val request = LedgerTransactionRequest(
            eventType = CREDIT_CARD_PAYMENT_COMPLETED,
            eventId = "order_history:${event.historyId}",
            referenceId = "order:${event.orderNo}",
            effectiveAt = event.paidAt.atZone(ZoneId.systemDefault()).toOffsetDateTime(),
            amount = event.totalAmount,
        )
        try {
            ledgerClient.post(request)
            count("success")
            log.info("ledger posted: eventId={}, referenceId={}, amount={}", request.eventId, request.referenceId, request.amount)
        } catch (e: Exception) {
            count("failure")
            log.warn(
                "ledger post failed (주문 상태 변경은 커밋됨, 재전송 필요): eventId={}, referenceId={}, amount={}, cause={}: {}",
                request.eventId, request.referenceId, request.amount, e.javaClass.simpleName, e.message,
            )
        }
    }

    private fun count(result: String) {
        Counter.builder("order.ledger.post")
            .description("ledger-api 원장 기록 요청 결과")
            .tag("event_type", CREDIT_CARD_PAYMENT_COMPLETED)
            .tag("result", result)
            .register(meterRegistry)
            .increment()
    }

    companion object {
        const val CREDIT_CARD_PAYMENT_COMPLETED = "CREDIT_CARD_PAYMENT_COMPLETED"
    }
}
