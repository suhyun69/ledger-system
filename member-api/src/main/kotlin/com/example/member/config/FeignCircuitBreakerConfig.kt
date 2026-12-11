package com.example.member.config

import org.springframework.cloud.openfeign.CircuitBreakerNameResolver
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class FeignCircuitBreakerConfig {

    /**
     * 서킷 이름을 Feign 클라이언트 이름(예: ledger-service)으로 고정한다.
     * 기본 이름(LedgerClient#ensureMemberAccount(Long))은 설정 키로 쓰기 어렵다.
     */
    @Bean
    fun circuitBreakerNameResolver(): CircuitBreakerNameResolver =
        CircuitBreakerNameResolver { feignClientName, _, _ -> feignClientName }
}
