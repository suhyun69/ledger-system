package com.example.order.client.ledger

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * ledger-api 호출 재시도 설정 (`ledger-client.retry.*`).
 * 호출은 주문 상태 변경 응답 전에 (커밋 뒤) 동기로 하므로, 최악 지연이 gateway response-timeout(5s)보다 짧아야 한다.
 */
@ConfigurationProperties("ledger-client")
data class LedgerClientProperties(
    val retry: Retry = Retry(),
) {
    data class Retry(
        val period: Duration = Duration.ofMillis(100),
        val maxPeriod: Duration = Duration.ofMillis(200),
        val maxAttempts: Int = 3,
    )
}
