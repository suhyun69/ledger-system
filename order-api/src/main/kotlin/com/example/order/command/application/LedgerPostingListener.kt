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
 * 주문 상태 변경 이력이 커밋되면 ledger-api 에 원장 기록을 요청한다. 한 이력에서 여러 건을 보낼 수 있다.
 *
 * - 결제완료(PAID): 결제수단별 결제완료(결제 금액, 0원이면 생략) + 예치금 결제완료 DEPOSIT_PAYMENT_COMPLETED(예치금, 0원이면 생략)
 *   카드 CREDIT_CARD_PAYMENT_COMPLETED(1111), 계좌이체 BANK_TRANSFER_PAYMENT_COMPLETED(1120), 휴대폰 MOBILE_PAYMENT_COMPLETED(1130)
 * - 결제 후 취소(PAID·PREPARING → CANCELLED): 결제수단별 취소(결제 금액) + 예치금 결제 취소 DEPOSIT_PAYMENT_CANCELLED(예치금)
 *   카드·휴대폰은 결제완료의 역분개, 계좌이체는 구매자 회원 예치금으로 환불, 예치금은 구매자 회원 예치금으로 돌려준다
 * - 결제 전 취소(CREATED → CANCELLED): 예치금을 썼으면 예약 해제 DEPOSIT_RESERVATION_RELEASED(예치금)
 * - 구매확정(CONFIRMED): PURCHASE_CONFIRMED, 저장 금액·수수료·판매자 (주문결제보관금 → 회원 예치금 + 판매수수료 수익)
 * - 예치금 예약(DEPOSIT_RESERVED)은 주문 생성 때 [DepositReservation] 이 동기로 보낸다.
 * - 같은 이력의 요청들은 event_id 가 같고 event_type 이 달라 각각 한 번씩만 기록된다.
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
        toRequests(event).forEach { request ->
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
    }

    fun toRequests(event: OrderLedgerEvent): List<LedgerTransactionRequest> {
        val paymentEvents = PAYMENT_EVENTS.getValue(event.payMethod)
        val base = LedgerTransactionRequest(
            eventType = "",
            eventId = "order_history:${event.historyId}",
            referenceId = "order:${event.orderNo}",
            effectiveAt = event.occurredAt.atZone(ZoneId.systemDefault()).toOffsetDateTime(),
            amount = 0,
        )
        val payment = event.paymentAmount.takeIf { it > 0 }
        val deposit = event.depositAmount.takeIf { it > 0 }
        return when (event.status) {
            OrderStatus.PAID -> listOfNotNull(
                payment?.let { base.copy(eventType = paymentEvents.completed, amount = it) },
                deposit?.let { base.copy(eventType = DEPOSIT_PAYMENT_COMPLETED, amount = it) },
            )
            OrderStatus.CANCELLED -> if (event.from in OrderLedgerEvent.PAID_BEFORE_SHIPPING) {
                listOfNotNull(
                    payment?.let { base.copy(eventType = paymentEvents.cancelled, amount = it, buyerId = event.buyerId) },
                    deposit?.let { base.copy(eventType = DEPOSIT_PAYMENT_CANCELLED, amount = it, buyerId = event.buyerId) },
                )
            } else {
                listOfNotNull(deposit?.let { base.copy(eventType = DEPOSIT_RESERVATION_RELEASED, amount = it, buyerId = event.buyerId) })
            }
            OrderStatus.CONFIRMED -> listOf(
                base.copy(eventType = PURCHASE_CONFIRMED, amount = event.totalAmount, fee = event.fee, sellerId = event.sellerId),
            )
            else -> emptyList()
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
        const val CREDIT_CARD_PAYMENT_CANCELLED = "CREDIT_CARD_PAYMENT_CANCELLED"
        const val BANK_TRANSFER_PAYMENT_CANCELLED = "BANK_TRANSFER_PAYMENT_CANCELLED"
        const val MOBILE_PAYMENT_CANCELLED = "MOBILE_PAYMENT_CANCELLED"
        const val PURCHASE_CONFIRMED = "PURCHASE_CONFIRMED"
        const val DEPOSIT_PAYMENT_COMPLETED = "DEPOSIT_PAYMENT_COMPLETED"
        const val DEPOSIT_PAYMENT_CANCELLED = "DEPOSIT_PAYMENT_CANCELLED"
        const val DEPOSIT_RESERVATION_RELEASED = "DEPOSIT_RESERVATION_RELEASED"

        /** 결제수단별 결제완료·결제취소 이벤트 (모든 결제수단) */
        val PAYMENT_EVENTS = mapOf(
            PayMethod.CARD to PaymentEvents(CREDIT_CARD_PAYMENT_COMPLETED, CREDIT_CARD_PAYMENT_CANCELLED),
            PayMethod.BANK_TRANSFER to PaymentEvents(BANK_TRANSFER_PAYMENT_COMPLETED, BANK_TRANSFER_PAYMENT_CANCELLED),
            PayMethod.MOBILE to PaymentEvents(MOBILE_PAYMENT_COMPLETED, MOBILE_PAYMENT_CANCELLED),
        )
    }
}

data class PaymentEvents(val completed: String, val cancelled: String)
