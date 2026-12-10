package com.example.member.command.application

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.stereotype.Component

@Component
class MemberMetrics(registry: MeterRegistry) {

    private val joined: Counter = Counter.builder("member.joined")
        .description("가입 완료(커밋) 수")
        .register(registry)

    private val loginSuccess: Counter = loginCounter(registry, "success")
    private val loginFailure: Counter = loginCounter(registry, "failure")

    fun joined() = joined.increment()

    fun login(success: Boolean) = (if (success) loginSuccess else loginFailure).increment()

    private fun loginCounter(registry: MeterRegistry, result: String): Counter =
        Counter.builder("member.login")
            .description("로그인 시도 수")
            .tag("result", result)
            .register(registry)
}
