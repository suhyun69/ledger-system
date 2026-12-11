package com.example.order.command.domain

import com.example.order.common.BaseTimeEntity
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

    val totalAmount: Long get() = amount + fee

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
        fun create(buyerId: Long, sellerId: Long, payMethod: PayMethod, totalAmount: Long): Order {
            val (amount, fee) = FeePolicy.calculate(totalAmount)
            return Order(buyerId, sellerId, payMethod, amount, fee, OrderStatus.CREATED)
        }
    }
}
