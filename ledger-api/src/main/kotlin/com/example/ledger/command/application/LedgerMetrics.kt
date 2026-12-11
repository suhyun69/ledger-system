package com.example.ledger.command.application

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.stereotype.Component

@Component
class LedgerMetrics(private val registry: MeterRegistry) {

    fun posted(eventType: String, amount: Long) {
        Counter.builder("ledger.transaction.posted")
            .description("원장 거래 기록(커밋) 수")
            .tag("event_type", eventType)
            .register(registry)
            .increment()
        Counter.builder("ledger.posted.amount")
            .description("원장에 기록한 금액 합 (차변 기준, 원)")
            .baseUnit("won")
            .tag("event_type", eventType)
            .register(registry)
            .increment(amount.toDouble())
    }

    fun duplicate(eventType: String) {
        Counter.builder("ledger.transaction.duplicate")
            .description("이미 기록된 이벤트를 다시 받은 수 (멱등 처리)")
            .tag("event_type", eventType)
            .register(registry)
            .increment()
    }
}
