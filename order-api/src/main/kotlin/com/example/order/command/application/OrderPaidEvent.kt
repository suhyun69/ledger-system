package com.example.order.command.application

import com.example.order.command.domain.PayMethod
import java.time.LocalDateTime

/** 주문이 결제완료(PAID)로 바뀌었다. 결제완료 이력 INSERT 와 같은 트랜잭션에서 발행한다. */
data class OrderPaidEvent(
    val orderNo: Long,
    val historyId: Long,
    val payMethod: PayMethod,
    val totalAmount: Long,
    val paidAt: LocalDateTime,
)
