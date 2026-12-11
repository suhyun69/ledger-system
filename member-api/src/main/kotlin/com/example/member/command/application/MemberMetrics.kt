package com.example.member.command.application

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.stereotype.Component

@Component
class MemberMetrics(registry: MeterRegistry) {

    private val joined: Counter = Counter.builder("member.joined")
        .description("가입 완료(커밋) 수")
        .register(registry)

    fun joined() = joined.increment()
}
