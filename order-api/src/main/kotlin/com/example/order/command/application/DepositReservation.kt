package com.example.order.command.application

import com.example.order.client.ledger.LedgerClient
import com.example.order.client.ledger.LedgerConflictException
import com.example.order.client.ledger.LedgerTransactionRequest
import com.example.order.command.domain.Order
import com.example.order.common.exception.InsufficientDepositException
import com.example.order.common.exception.LedgerServiceUnavailableException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.OffsetDateTime

/**
 * 예치금을 쓰는 주문 생성 때 ledger-api 에 예치금 예약(DEPOSIT_RESERVED: 회원 예치금 → 2110 예치금 결제 예약금)을 동기로 기록한다.
 * 주문 저장 트랜잭션 안에서 부르므로, 예약에 실패하면 예외로 주문까지 롤백된다.
 *
 * - 잔액 부족(ledger 409) → [InsufficientDepositException] 409
 * - 그 밖의 실패(장애, 서킷 열림, 재시도 소진) → [LedgerServiceUnavailableException] 503
 * - eventId 가 order:{주문 번호} 라 재시도해도 한 번만 예약된다.
 * - 예약은 됐는데 주문 커밋이 실패하면 예약만 남는다. 자동으로 풀지 않고 ERROR 로그로 남긴다
 *   (풀기(예약 해제)는 실제 예약이 있었는지 모르는 채로 보내면 예치금을 만들어 낼 수 있어서다).
 */
@Component
class DepositReservation(private val ledgerClient: LedgerClient) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun reserve(order: Order) {
        val request = LedgerTransactionRequest(
            eventType = DEPOSIT_RESERVED,
            eventId = "order:${order.no}",
            referenceId = "order:${order.no}",
            effectiveAt = OffsetDateTime.now(),
            amount = order.depositAmount,
            buyerId = order.buyerId,
        )
        try {
            ledgerClient.post(request)
        } catch (e: Exception) {
            // 서킷브레이커가 fallback 없는 실패를 NoFallbackAvailableException 으로 감싸므로 원인까지 본다
            val conflict = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<LedgerConflictException>().firstOrNull()
            if (conflict != null) {
                log.info("deposit reservation rejected: orderNo={}, buyerId={}, reason={}", order.no, order.buyerId, conflict.message)
                throw InsufficientDepositException(conflict.message ?: "예치금 잔액이 부족합니다.")
            }
            log.warn("deposit reservation failed: request={}, cause={}: {}", request, e.javaClass.simpleName, e.cause?.message ?: e.message)
            throw LedgerServiceUnavailableException(e)
        }
        log.info("deposit reserved: orderNo={}, buyerId={}, amount={}", order.no, order.buyerId, order.depositAmount)
        warnIfRolledBack(request)
    }

    private fun warnIfRolledBack(request: LedgerTransactionRequest) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCompletion(status: Int) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    log.error("주문은 롤백됐지만 예치금 예약은 원장에 남음 (수동 해제 필요): request={}", request)
                }
            }
        })
    }

    companion object {
        const val DEPOSIT_RESERVED = "DEPOSIT_RESERVED"
    }
}
