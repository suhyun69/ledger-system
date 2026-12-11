package com.example.order.client.member

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * member-api 호출 재시도 설정 (`member-client.retry.*`).
 * 최악 지연 = maxAttempts × (connect-timeout + read-timeout) + 대기 합. gateway response-timeout(5s)보다 짧게 유지한다.
 */
@ConfigurationProperties("member-client")
data class MemberClientProperties(
    val retry: Retry = Retry(),
) {
    data class Retry(
        val period: Duration = Duration.ofMillis(100),
        val maxPeriod: Duration = Duration.ofMillis(200),
        val maxAttempts: Int = 3,
    )
}
