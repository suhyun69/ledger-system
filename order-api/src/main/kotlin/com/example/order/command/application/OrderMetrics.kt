package com.example.order.command.application

import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.DistributionSummary
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.stereotype.Component

@Component
class OrderMetrics(private val registry: MeterRegistry) {

    private val fee: DistributionSummary = DistributionSummary.builder("order.fee")
        .description("주문 수수료 (원)")
        .baseUnit("won")
        .register(registry)

    fun created(payMethod: PayMethod, feeAmount: Long) {
        Counter.builder("order.created")
            .description("주문 생성(커밋) 수")
            .tag("pay_method", payMethod.name)
            .register(registry)
            .increment()
        fee.record(feeAmount.toDouble())
    }

    fun statusChanged(to: OrderStatus) {
        Counter.builder("order.status.changed")
            .description("주문 상태 변경(커밋) 수")
            .tag("to", to.name)
            .register(registry)
            .increment()
    }
}
