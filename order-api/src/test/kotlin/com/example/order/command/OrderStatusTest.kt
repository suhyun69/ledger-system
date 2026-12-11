package com.example.order.command

import com.example.order.command.domain.Order
import com.example.order.command.domain.OrderActor
import com.example.order.command.domain.OrderActor.BUYER
import com.example.order.command.domain.OrderActor.SELLER
import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.OrderStatus.CANCELLED
import com.example.order.command.domain.OrderStatus.CONFIRMED
import com.example.order.command.domain.OrderStatus.CREATED
import com.example.order.command.domain.OrderStatus.DELIVERED
import com.example.order.command.domain.OrderStatus.PAID
import com.example.order.command.domain.OrderStatus.PREPARING
import com.example.order.command.domain.OrderStatus.RETURNED
import com.example.order.command.domain.OrderStatus.RETURN_REQUESTED
import com.example.order.command.domain.OrderStatus.SHIPPING
import com.example.order.command.domain.PayMethod
import com.example.order.common.exception.InvalidOrderStatusTransitionException
import com.example.order.common.exception.OrderAccessDeniedException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class OrderStatusTest : FunSpec({

    // 설계서 4.5 표
    val allowed: Map<Pair<OrderStatus, OrderStatus>, OrderActor> = mapOf(
        (CREATED to PAID) to BUYER,
        (CREATED to CANCELLED) to BUYER,
        (PAID to CANCELLED) to BUYER,
        (PREPARING to CANCELLED) to BUYER,
        (PAID to PREPARING) to SELLER,
        (PREPARING to SHIPPING) to SELLER,
        (SHIPPING to DELIVERED) to SELLER,
        (DELIVERED to CONFIRMED) to BUYER,
        (DELIVERED to RETURN_REQUESTED) to BUYER,
        (RETURN_REQUESTED to RETURNED) to SELLER,
    )

    test("표에 있는 전이만 허용되고 주체도 표와 같다 (전체 조합 확인)") {
        for (from in OrderStatus.entries) {
            for (to in OrderStatus.entries) {
                from.actorFor(to) shouldBe allowed[from to to]
                from.canTransitionTo(to) shouldBe ((from to to) in allowed)
            }
        }
    }

    test("종료 상태") {
        OrderStatus.entries.filter { it.isFinal }.toSet() shouldBe setOf(CONFIRMED, CANCELLED, RETURNED)
    }

    test("Order.changeStatus: 허용 전이는 이전 상태를 돌려준다") {
        val order = Order.create(buyerId = 1, sellerId = 2, payMethod = PayMethod.CARD, paymentAmount = 10_000)
        order.changeStatus(PAID, BUYER) shouldBe CREATED
        order.status shouldBe PAID
    }

    test("Order.changeStatus: 주체가 다르면 403, 전이 불가면 409 이고 상태는 그대로") {
        val order = Order.create(buyerId = 1, sellerId = 2, payMethod = PayMethod.CARD, paymentAmount = 10_000)

        shouldThrow<OrderAccessDeniedException> { order.changeStatus(PAID, SELLER) }
        shouldThrow<InvalidOrderStatusTransitionException> { order.changeStatus(SHIPPING, SELLER) }
        order.status shouldBe CREATED
    }

    test("Order.actorOf") {
        val order = Order.create(buyerId = 1, sellerId = 2, payMethod = PayMethod.CARD, paymentAmount = 10_000)
        order.actorOf(1) shouldBe BUYER
        order.actorOf(2) shouldBe SELLER
        order.actorOf(3).shouldBeNull()
    }

    test("Order.create 는 수수료를 떼고 CREATED 로 시작한다") {
        val order = Order.create(buyerId = 1, sellerId = 2, payMethod = PayMethod.CARD, paymentAmount = 10_000)
        order.amount shouldBe 9_000
        order.fee shouldBe 1_000
        order.totalAmount shouldBe 10_000
        order.status shouldBe CREATED
    }
})
