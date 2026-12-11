package com.example.member.client.ledger

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping

/**
 * ledger-api 회원 계정 생성. gateway 를 거치지 않는 내부 호출이며 Consul 에서 ledger-service 인스턴스를 찾는다.
 * ledger-api 는 회원당 계정 하나라 (이미 있으면 200) 재시도해도 안전하다.
 *
 * 감싸는 순서: CircuitBreaker( Feign Retryer( LoadBalancer → HTTP ) ). fallback 은 두지 않는다 (실패는 호출한 쪽이 기록만 한다).
 */
@FeignClient(name = LedgerClient.SERVICE_ID, configuration = [LedgerClientConfig::class])
interface LedgerClient {

    @PutMapping("/api/v1/ledger/accounts/members/{memberId}")
    fun ensureMemberAccount(@PathVariable memberId: Long)

    companion object {
        const val SERVICE_ID = "ledger-service"
    }
}
