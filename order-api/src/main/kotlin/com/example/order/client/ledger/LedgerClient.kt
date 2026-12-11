package com.example.order.client.ledger

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

/**
 * ledger-api 원장 기록. gateway 를 거치지 않는 내부 호출이며 Consul 에서 ledger-service 인스턴스를 찾는다.
 * ledger-api 는 (eventType, eventId) 로 멱등이라 재시도해도 한 번만 기록된다.
 *
 * 감싸는 순서: CircuitBreaker( Feign Retryer( LoadBalancer → HTTP ) ). fallback 은 두지 않는다 (실패는 호출한 쪽이 기록만 한다).
 */
@FeignClient(name = LedgerClient.SERVICE_ID, configuration = [LedgerClientConfig::class])
interface LedgerClient {

    @PostMapping("/api/v1/ledger/transactions")
    fun post(@RequestBody request: LedgerTransactionRequest)

    companion object {
        const val SERVICE_ID = "ledger-service"
    }
}

data class LedgerTransactionRequest(
    val eventType: String,
    val eventId: String,
    val referenceId: String,
    val effectiveAt: java.time.OffsetDateTime,
    val amount: Long,
)
