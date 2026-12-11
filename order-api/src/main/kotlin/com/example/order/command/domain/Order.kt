package com.example.order.command.domain

import com.example.order.common.BaseTimeEntity
import com.example.order.common.exception.InvalidOrderAmountException
import com.example.order.common.exception.InvalidOrderStatusTransitionException
import com.example.order.common.exception.OrderAccessDeniedException
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.Version

@Entity
@Table(name = "orders")
class Order private constructor(
    @Column(name = "buyer_id", nullable = false, updatable = false)
    val buyerId: Long,

    @Column(name = "seller_id", nullable = false, updatable = false)
    val sellerId: Long,

    @Enumerated(EnumType.STRING)
    @Column(name = "pay_method", nullable = false, updatable = false)
    val payMethod: PayMethod,

    /** 수수료를 뺀 금액 */
    @Column(nullable = false, updatable = false)
    val amount: Long,

    @Column(nullable = false, updatable = false)
    val fee: Long,

    /** 회원 예치금으로 낼 금액. 저장 금액 = 예치금 + 결제 총액. 지금은 저장만 한다 (잔액 확인·원장 반영 없음) */
    @Column(name = "deposit_amount", nullable = false, updatable = false)
    val depositAmount: Long,

    status: OrderStatus,
) : BaseTimeEntity() {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "no")
    val no: Long? = null

    @Version
    @Column(nullable = false)
    val version: Long = 0

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: OrderStatus = status
        protected set

    /** 저장 금액 = 예치금 + 결제 총액 = amount + fee */
    val totalAmount: Long get() = amount + fee

    /** 결제 총액: 결제수단으로 내는 금액 = 저장 금액 - 예치금 */
    val paymentAmount: Long get() = totalAmount - depositAmount

    fun actorOf(memberId: Long): OrderActor? = when (memberId) {
        buyerId -> OrderActor.BUYER
        sellerId -> OrderActor.SELLER
        else -> null
    }

    /** 상태를 바꾸고 이전 상태를 돌려준다. 전이·주체 규칙은 [OrderStatus] 를 따른다. */
    fun changeStatus(to: OrderStatus, actor: OrderActor): OrderStatus {
        val from = status
        val allowedActor = from.actorFor(to) ?: throw InvalidOrderStatusTransitionException(from, to)
        if (allowedActor != actor) {
            throw OrderAccessDeniedException("${actor.name} 는 주문을 ${to.name} 상태로 바꿀 수 없습니다.")
        }
        status = to
        return from
    }

    companion object {
        /**
         * [paymentAmount] 결제 총액(결제수단으로 낼 금액) + [depositAmount] 예치금 = 저장 금액.
         * 수수료는 저장 금액의 10%, orders.amount 는 저장 금액 - 수수료.
         */
        fun create(buyerId: Long, sellerId: Long, payMethod: PayMethod, paymentAmount: Long, depositAmount: Long = 0): Order {
            validateAmounts(paymentAmount, depositAmount)
            val (amount, fee) = FeePolicy.calculate(paymentAmount + depositAmount)
            return Order(buyerId, sellerId, payMethod, amount, fee, depositAmount, OrderStatus.CREATED)
        }

        fun validateAmounts(paymentAmount: Long, depositAmount: Long) {
            if (paymentAmount < 0 || depositAmount < 0 || paymentAmount + depositAmount <= 0) {
                throw InvalidOrderAmountException(paymentAmount, depositAmount)
            }
        }
    }
}
