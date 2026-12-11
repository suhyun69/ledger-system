package com.example.order.client.ledger

import com.example.order.client.member.CountingRetryer
import feign.Retryer
import feign.codec.ErrorDecoder
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.context.annotation.Bean

/** [LedgerClient] 전용 Feign 설정. @Configuration 을 붙이지 않는다 (붙이면 모든 Feign 클라이언트에 적용된다). */
class LedgerClientConfig {

    @Bean
    fun ledgerErrorDecoder(): ErrorDecoder = LedgerErrorDecoder()

    @Bean
    fun ledgerRetryer(properties: LedgerClientProperties, meterRegistry: MeterRegistry): Retryer =
        CountingRetryer(
            period = properties.retry.period.toMillis(),
            maxPeriod = properties.retry.maxPeriod.toMillis(),
            maxAttempts = properties.retry.maxAttempts,
            retryCounter = Counter.builder("ledger.client.retry")
                .description("ledger-api 호출 재시도 수")
                .register(meterRegistry),
        )
}
