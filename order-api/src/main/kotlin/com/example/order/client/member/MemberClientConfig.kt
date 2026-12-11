package com.example.order.client.member

import feign.Retryer
import feign.codec.ErrorDecoder
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.context.annotation.Bean

/**
 * [MemberClient] 전용 Feign 설정. @Configuration 을 붙이지 않는다
 * (붙이면 컴포넌트 스캔으로 모든 Feign 클라이언트에 적용된다).
 * Feign 자식 컨텍스트에서 만들어지며, [MemberClientProperties] 와 [MeterRegistry] 는 부모 컨텍스트에서 받는다.
 */
class MemberClientConfig {

    @Bean
    fun memberErrorDecoder(): ErrorDecoder = MemberErrorDecoder()

    @Bean
    fun memberRetryer(properties: MemberClientProperties, meterRegistry: MeterRegistry): Retryer =
        CountingRetryer(
            period = properties.retry.period.toMillis(),
            maxPeriod = properties.retry.maxPeriod.toMillis(),
            maxAttempts = properties.retry.maxAttempts,
            retryCounter = Counter.builder("member.client.retry")
                .description("member-api 호출 재시도 수")
                .register(meterRegistry),
        )
}
