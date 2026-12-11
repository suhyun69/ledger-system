package com.example.order.command.application

import com.example.order.client.member.MemberClient
import com.example.order.client.member.MemberNotFoundException
import com.example.order.command.api.CreateOrderResponse
import com.example.order.command.api.OrderStatusResponse
import com.example.order.command.domain.Order
import com.example.order.command.domain.OrderHistory
import com.example.order.command.domain.OrderHistoryRepository
import com.example.order.command.domain.OrderRepository
import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import com.example.order.common.exception.OrderAccessDeniedException
import com.example.order.common.exception.OrderNotFoundException
import com.example.order.common.exception.SelfOrderNotAllowedException
import com.example.order.common.exception.SellerNotFoundException
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate

/**
 * 주문 쓰기. orders 와 order_histories 는 항상 같은 트랜잭션에서 기록한다.
 */
@Service
class OrderCommandService(
    private val orderRepository: OrderRepository,
    private val orderHistoryRepository: OrderHistoryRepository,
    private val memberClient: MemberClient,
    private val transactionTemplate: TransactionTemplate,
    private val orderMetrics: OrderMetrics,
    private val eventPublisher: ApplicationEventPublisher,
    private val depositReservation: DepositReservation,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * [paymentAmount] 결제 금액(결제수단) + [depositAmount] 예치금 = 저장 금액. 수수료는 저장 금액의 10%.
     *
     * 판매자 확인(Feign)은 트랜잭션 밖에서 먼저 한다. 원격 호출을 기다리는 동안 DB 커넥션을 잡지 않기 위해서다.
     * 예치금을 쓰면 주문 번호가 필요한 예치금 예약(ledger)은 트랜잭션 안에서 부른다: 실패하면 주문도 남지 않는다.
     * 같은 클래스 안의 @Transactional 호출은 프록시를 거치지 않으므로 TransactionTemplate 을 쓴다.
     */
    fun create(buyerId: Long, sellerId: Long, payMethod: PayMethod, paymentAmount: Long, depositAmount: Long = 0): CreateOrderResponse {
        if (buyerId == sellerId) throw SelfOrderNotAllowedException()
        Order.validateAmounts(paymentAmount, depositAmount)
        verifySeller(sellerId)

        val order = transactionTemplate.execute {
            val order = orderRepository.saveAndFlush(Order.create(buyerId, sellerId, payMethod, paymentAmount, depositAmount))
            orderHistoryRepository.save(
                OrderHistory(orderNo = order.no!!, fromStatus = null, toStatus = order.status, changedBy = buyerId),
            )
            if (order.depositAmount > 0) depositReservation.reserve(order)
            afterCommit { orderMetrics.created(order.payMethod, order.fee) }
            order
        }!!

        log.info(
            "order created: no={}, buyerId={}, sellerId={}, amount={}, fee={}, depositAmount={}",
            order.no, buyerId, sellerId, order.amount, order.fee, order.depositAmount,
        )
        return CreateOrderResponse(
            orderNo = order.no!!,
            totalAmount = order.totalAmount,
            amount = order.amount,
            fee = order.fee,
            depositAmount = order.depositAmount,
            paymentAmount = order.paymentAmount,
        )
    }

    /** 주문 상태 변경 + 이력 INSERT. 동시 변경은 @Version 충돌로 하나만 성공한다. */
    @Transactional
    fun changeStatus(orderNo: Long, memberId: Long, to: OrderStatus, reason: String?): OrderStatusResponse {
        val order = orderRepository.findById(orderNo).orElseThrow { OrderNotFoundException(orderNo) }
        val actor = order.actorOf(memberId) ?: throw OrderAccessDeniedException()

        val from = order.changeStatus(to, actor)
        orderRepository.flush() // 버전 충돌을 커밋 전에 드러낸다
        val history = orderHistoryRepository.save(
            OrderHistory(orderNo = orderNo, fromStatus = from, toStatus = to, changedBy = memberId, reason = reason),
        )
        if (OrderLedgerEvent.isLedgerTransition(from, to, order.depositAmount)) {
            // 커밋 뒤 LedgerPostingListener 가 받는다
            eventPublisher.publishEvent(
                OrderLedgerEvent(
                    orderNo = orderNo,
                    historyId = history.id!!,
                    from = from,
                    status = to,
                    payMethod = order.payMethod,
                    sellerId = order.sellerId,
                    buyerId = order.buyerId,
                    totalAmount = order.totalAmount,
                    paymentAmount = order.paymentAmount,
                    depositAmount = order.depositAmount,
                    fee = order.fee,
                    occurredAt = history.createdAt!!,
                ),
            )
        }

        afterCommit { orderMetrics.statusChanged(to) }
        log.info("order status changed: no={}, {} -> {}, by={}", orderNo, from, to, memberId)
        return OrderStatusResponse(orderNo = orderNo, status = to)
    }

    private fun verifySeller(sellerId: Long) {
        try {
            memberClient.getMember(sellerId)
        } catch (e: MemberNotFoundException) {
            throw SellerNotFoundException(sellerId)
        }
    }

    private fun afterCommit(action: () -> Unit) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() = action()
            })
        } else {
            action()
        }
    }
}
