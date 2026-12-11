package com.example.order.query

import com.example.order.command.domain.Order
import com.example.order.command.domain.OrderActor
import com.example.order.command.domain.OrderHistory
import com.example.order.command.domain.OrderHistoryRepository
import com.example.order.command.domain.OrderRepository
import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import com.example.order.query.mapper.OrderQueryMapper
import com.example.order.support.MemberServiceStubConfig
import com.example.order.support.TestcontainersConfig
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainInOrder
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import java.time.LocalDateTime

@SpringBootTest
@Import(TestcontainersConfig::class, MemberServiceStubConfig::class)
class OrderQueryMapperTest(
    private val mapper: OrderQueryMapper,
    private val orderRepository: OrderRepository,
    private val historyRepository: OrderHistoryRepository,
) : FunSpec({

    fun save(buyerId: Long, sellerId: Long, total: Long = 10_005, payMethod: PayMethod = PayMethod.CARD): Order =
        orderRepository.saveAndFlush(Order.create(buyerId, sellerId, payMethod, total))

    test("enum, LocalDateTime, amount/fee/totalAmount 가 매핑된다") {
        val no = save(buyerId = 101, sellerId = 201, total = 10_005, payMethod = PayMethod.VIRTUAL_ACCOUNT).no!!

        val view = mapper.findByNo(no).shouldNotBeNull()

        view.no shouldBe no
        view.buyerId shouldBe 101
        view.sellerId shouldBe 201
        view.payMethod shouldBe PayMethod.VIRTUAL_ACCOUNT
        view.amount shouldBe 9_005
        view.fee shouldBe 1_000
        view.totalAmount shouldBe 10_005
        view.status shouldBe OrderStatus.CREATED
        view.createdAt.isAfter(LocalDateTime.now().minusMinutes(1)) shouldBe true
        view.updatedAt.isAfter(LocalDateTime.now().minusMinutes(1)) shouldBe true
    }

    test("없는 주문은 null") {
        mapper.findByNo(Long.MAX_VALUE).shouldBeNull()
    }

    test("이력은 id 순, 생성 이력의 fromStatus 는 null") {
        val order = save(buyerId = 102, sellerId = 202)
        historyRepository.save(OrderHistory(order.no!!, null, OrderStatus.CREATED, 102))
        historyRepository.save(OrderHistory(order.no!!, OrderStatus.CREATED, OrderStatus.PAID, 102, "결제"))
        historyRepository.flush()

        val histories = mapper.findHistories(order.no!!)

        histories.map { it.fromStatus } shouldBe listOf(null, OrderStatus.CREATED)
        histories.map { it.toStatus } shouldBe listOf(OrderStatus.CREATED, OrderStatus.PAID)
        histories.map { it.reason } shouldBe listOf(null, "결제")
        histories.all { it.changedBy == 102L } shouldBe true
        histories.all { it.orderNo == order.no } shouldBe true

        val latest = mapper.findAllHistories(offset = 0, limit = 1).single()
        latest.toStatus shouldBe OrderStatus.PAID
        latest.orderNo shouldBe order.no
        mapper.countHistories() shouldBeGreaterThanOrEqual 2L
    }

    test("구매자·판매자별 목록은 no 내림차순 + limit/offset, count") {
        val nos = (1..3).map { save(buyerId = 103, sellerId = 203L + it).no!! }

        mapper.findByBuyer(103, offset = 0, limit = 10).map { it.no } shouldBe nos.reversed()
        mapper.findByBuyer(103, offset = 1, limit = 1).single().no shouldBe nos[1]
        mapper.countByBuyer(103) shouldBe 3
        mapper.findBySeller(204, offset = 0, limit = 10).map { it.no } shouldBe listOf(nos[0])
        mapper.countBySeller(204) shouldBe 1
    }

    test("관리자 목록은 status 로 거를 수 있다") {
        val paid = save(buyerId = 104, sellerId = 204)
        paid.changeStatus(OrderStatus.PAID, OrderActor.BUYER)
        orderRepository.saveAndFlush(paid)

        mapper.findAll(OrderStatus.PAID, offset = 0, limit = 100).map { it.no } shouldContainInOrder listOf(paid.no!!)
        mapper.findAll(OrderStatus.PAID, offset = 0, limit = 100).all { it.status == OrderStatus.PAID } shouldBe true
        mapper.count(OrderStatus.PAID) shouldBeGreaterThanOrEqual 1L
        mapper.count(null) shouldBeGreaterThanOrEqual mapper.count(OrderStatus.PAID)
    }
})
