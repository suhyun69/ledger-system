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
 * 주문의 결제완료·구매확정 이력이 커밋되면 ledger-api 에 원장 기록을 요청한다.
 *
 * - 결제완료(PAID): 결제수단별 이벤트, 결제 총액 ([PAYMENT_COMPLETED])
 *   카드 CREDIT_CARD_PAYMENT_COMPLETED(1111), 계좌이체 BANK_TRANSFER_PAYMENT_COMPLETED(1120), 휴대폰 MOBILE_PAYMENT_COMPLETED(1130)
 * - 구매확정(CONFIRMED): PURCHASE_CONFIRMED, 결제 총액·수수료·판매자 (주문결제보관금 → 판매자 예치금 + 판매수수료 수익)
 * - [PAYMENT_COMPLETED] 에 있는 결제수단만 기록한다. 결제완료 분개가 없는 결제수단(포인트)에
 *   구매확정 분개를 남기면 주문결제보관금이 음수가 되기 때문이다.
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
        val paymentCompleted = PAYMENT_COMPLETED[event.payMethod] ?: return
        val request = toRequest(event, paymentCompleted) ?: return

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

    private fun toRequest(event: OrderLedgerEvent, paymentCompleted: String): LedgerTransactionRequest? {
        val base = LedgerTransactionRequest(
            eventType = "",
            eventId = "order_history:${event.historyId}",
            referenceId = "order:${event.orderNo}",
            effectiveAt = event.occurredAt.atZone(ZoneId.systemDefault()).toOffsetDateTime(),
            amount = event.totalAmount,
        )
        return when (event.status) {
            OrderStatus.PAID -> base.copy(eventType = paymentCompleted)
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
        const val BANK_TRANSFER_PAYMENT_COMPLETED = "BANK_TRANSFER_PAYMENT_COMPLETED"
        const val MOBILE_PAYMENT_COMPLETED = "MOBILE_PAYMENT_COMPLETED"
        const val PURCHASE_CONFIRMED = "PURCHASE_CONFIRMED"

        /** 원장에 기록하는 결제수단과 그 결제완료 이벤트 */
        val PAYMENT_COMPLETED = mapOf(
            PayMethod.CARD to CREDIT_CARD_PAYMENT_COMPLETED,
            PayMethod.BANK_TRANSFER to BANK_TRANSFER_PAYMENT_COMPLETED,
            PayMethod.MOBILE to MOBILE_PAYMENT_COMPLETED,
        )
    }
}
