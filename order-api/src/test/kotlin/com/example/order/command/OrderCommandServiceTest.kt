package com.example.order.command

import com.example.order.client.member.MemberClient
import com.example.order.client.member.MemberNotFoundException
import com.example.order.client.member.MemberResponse
import com.example.order.command.application.OrderCommandService
import com.example.order.command.application.OrderMetrics
import com.example.order.command.application.OrderLedgerEvent
import com.example.order.command.domain.Order
import com.example.order.command.domain.OrderHistory
import com.example.order.command.domain.OrderHistoryRepository
import com.example.order.command.domain.OrderRepository
import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import com.example.order.common.exception.InvalidOrderStatusTransitionException
import com.example.order.common.exception.MemberServiceUnavailableException
import com.example.order.common.exception.OrderAccessDeniedException
import com.example.order.common.exception.OrderNotFoundException
import com.example.order.common.exception.SelfOrderNotAllowedException
import com.example.order.common.exception.SellerNotFoundException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.springframework.context.ApplicationEventPublisher
import org.springframework.test.util.ReflectionTestUtils
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDateTime
import java.util.Optional

class OrderCommandServiceTest : FunSpec({

    val orderRepository = mockk<OrderRepository>(relaxed = true)
    val historyRepository = mockk<OrderHistoryRepository>(relaxed = true)
    val memberClient = mockk<MemberClient>()
    val metrics = mockk<OrderMetrics>(relaxed = true)
    val eventPublisher = mockk<ApplicationEventPublisher>(relaxed = true)
    val service = OrderCommandService(
        orderRepository = orderRepository,
        orderHistoryRepository = historyRepository,
        memberClient = memberClient,
        transactionTemplate = TransactionTemplate(mockk(relaxed = true)),
        orderMetrics = metrics,
        eventPublisher = eventPublisher,
    )

    fun order(no: Long = 10, buyerId: Long = 1, sellerId: Long = 2, status: OrderStatus = OrderStatus.CREATED): Order =
        Order.create(buyerId, sellerId, PayMethod.CARD, 10_000).also {
            ReflectionTestUtils.setField(it, "no", no)
            ReflectionTestUtils.setField(it, "status", status)
        }

    beforeTest { clearAllMocks() }

    context("주문 생성") {
        test("판매자 확인 후 주문과 생성 이력(null → CREATED)을 저장하고, 수수료를 뗀 금액을 돌려준다") {
            every { memberClient.getMember(2) } returns MemberResponse(2)
            val saved = slot<Order>()
            every { orderRepository.saveAndFlush(capture(saved)) } answers {
                saved.captured.also { ReflectionTestUtils.setField(it, "no", 10L) }
            }
            val history = slot<OrderHistory>()
            every { historyRepository.save(capture(history)) } answers { history.captured }

            val response = service.create(buyerId = 1, sellerId = 2, payMethod = PayMethod.CARD, paymentAmount = 10_000)

            response.orderNo shouldBe 10
            response.totalAmount shouldBe 10_000
            response.amount shouldBe 9_000
            response.fee shouldBe 1_000
            saved.captured.amount shouldBe 9_000
            saved.captured.fee shouldBe 1_000
            history.captured.orderNo shouldBe 10
            history.captured.fromStatus.shouldBeNull()
            history.captured.toStatus shouldBe OrderStatus.CREATED
            history.captured.changedBy shouldBe 1
        }

        test("판매자가 없으면 SellerNotFoundException 이고 저장하지 않는다") {
            every { memberClient.getMember(2) } throws MemberNotFoundException("404")

            shouldThrow<SellerNotFoundException> { service.create(1, 2, PayMethod.CARD, 10_000) }
            verify(exactly = 0) { orderRepository.saveAndFlush(any()) }
            verify(exactly = 0) { historyRepository.save(any()) }
        }

        test("회원 서비스 장애면 503 예외가 그대로 나가고 저장하지 않는다") {
            every { memberClient.getMember(2) } throws MemberServiceUnavailableException()

            shouldThrow<MemberServiceUnavailableException> { service.create(1, 2, PayMethod.CARD, 10_000) }
            verify(exactly = 0) { orderRepository.saveAndFlush(any()) }
        }

        test("자기 자신에게 주문하면 400 이고 회원 서비스를 호출하지 않는다") {
            shouldThrow<SelfOrderNotAllowedException> { service.create(1, 1, PayMethod.CARD, 10_000) }
            verify(exactly = 0) { memberClient.getMember(any()) }
        }
    }

    context("상태 변경") {
        test("구매자가 결제하면 상태가 바뀌고 이력(CREATED → PAID)을 남기고, 결제완료 이벤트를 발행한다") {
            val order = order()
            every { orderRepository.findById(10) } returns Optional.of(order)
            val history = slot<OrderHistory>()
            every { historyRepository.save(capture(history)) } answers {
                history.captured.also {
                    ReflectionTestUtils.setField(it, "id", 55L)
                    ReflectionTestUtils.setField(it, "createdAt", LocalDateTime.of(2026, 12, 11, 10, 0))
                }
            }

            val response = service.changeStatus(orderNo = 10, memberId = 1, to = OrderStatus.PAID, reason = "카드 결제")

            response.status shouldBe OrderStatus.PAID
            order.status shouldBe OrderStatus.PAID
            history.captured.fromStatus shouldBe OrderStatus.CREATED
            history.captured.toStatus shouldBe OrderStatus.PAID
            history.captured.changedBy shouldBe 1
            history.captured.reason shouldBe "카드 결제"
            verify(exactly = 1) {
                eventPublisher.publishEvent(
                    OrderLedgerEvent(
                        orderNo = 10,
                        historyId = 55,
                        status = OrderStatus.PAID,
                        payMethod = PayMethod.CARD,
                        sellerId = 2,
                        buyerId = 1,
                        totalAmount = 10_000,
                        fee = 1_000,
                        occurredAt = LocalDateTime.of(2026, 12, 11, 10, 0),
                    ),
                )
            }
        }

        test("구매확정하면 판매자·수수료를 담은 원장 이벤트를 발행한다") {
            every { orderRepository.findById(10) } returns Optional.of(order(status = OrderStatus.DELIVERED))
            every { historyRepository.save(any()) } answers {
                firstArg<OrderHistory>().also {
                    ReflectionTestUtils.setField(it, "id", 77L)
                    ReflectionTestUtils.setField(it, "createdAt", LocalDateTime.of(2026, 12, 12, 9, 0))
                }
            }
            service.changeStatus(10, memberId = 1, to = OrderStatus.CONFIRMED, reason = null)
            verify(exactly = 1) {
                eventPublisher.publishEvent(
                    OrderLedgerEvent(10, 77, OrderStatus.CONFIRMED, PayMethod.CARD, 2, 1, 10_000, 1_000, LocalDateTime.of(2026, 12, 12, 9, 0)),
                )
            }
        }

        test("결제 후 취소(PREPARING → CANCELLED)는 원장 이벤트를 발행하고, 결제 전 취소는 발행하지 않는다") {
            every { orderRepository.findById(10) } returns Optional.of(order(status = OrderStatus.PREPARING))
            every { historyRepository.save(any()) } answers {
                firstArg<OrderHistory>().also {
                    ReflectionTestUtils.setField(it, "id", 88L)
                    ReflectionTestUtils.setField(it, "createdAt", LocalDateTime.of(2026, 12, 12, 9, 0))
                }
            }
            service.changeStatus(10, memberId = 1, to = OrderStatus.CANCELLED, reason = null)
            verify(exactly = 1) {
                eventPublisher.publishEvent(
                    OrderLedgerEvent(10, 88, OrderStatus.CANCELLED, PayMethod.CARD, 2, 1, 10_000, 1_000, LocalDateTime.of(2026, 12, 12, 9, 0)),
                )
            }

            every { orderRepository.findById(11) } returns Optional.of(order(no = 11, status = OrderStatus.CREATED))
            service.changeStatus(11, memberId = 1, to = OrderStatus.CANCELLED, reason = null)
            verify(exactly = 1) { eventPublisher.publishEvent(any<Any>()) }
        }

        test("결제완료·구매확정·결제 후 취소가 아닌 상태 변경은 원장 이벤트를 발행하지 않는다") {
            every { orderRepository.findById(10) } returns Optional.of(order(status = OrderStatus.PAID))
            every { historyRepository.save(any()) } answers { firstArg() }
            service.changeStatus(10, memberId = 2, to = OrderStatus.PREPARING, reason = null)
            verify(exactly = 0) { eventPublisher.publishEvent(any<Any>()) }
        }

        test("주문 당사자가 아니면 403") {
            every { orderRepository.findById(10) } returns Optional.of(order())
            shouldThrow<OrderAccessDeniedException> { service.changeStatus(10, memberId = 3, to = OrderStatus.PAID, reason = null) }
            verify(exactly = 0) { historyRepository.save(any()) }
        }

        test("판매자가 구매자 권한 전이(PAID)를 하면 403") {
            every { orderRepository.findById(10) } returns Optional.of(order())
            shouldThrow<OrderAccessDeniedException> { service.changeStatus(10, memberId = 2, to = OrderStatus.PAID, reason = null) }
        }

        test("허용되지 않은 전이는 409 이고 이력을 남기지 않는다") {
            every { orderRepository.findById(10) } returns Optional.of(order(status = OrderStatus.CONFIRMED))
            shouldThrow<InvalidOrderStatusTransitionException> {
                service.changeStatus(10, memberId = 1, to = OrderStatus.CANCELLED, reason = null)
            }
            verify(exactly = 0) { historyRepository.save(any()) }
        }

        test("주문이 없으면 404") {
            every { orderRepository.findById(99) } returns Optional.empty()
            shouldThrow<OrderNotFoundException> { service.changeStatus(99, 1, OrderStatus.PAID, null) }
        }
    }
})
