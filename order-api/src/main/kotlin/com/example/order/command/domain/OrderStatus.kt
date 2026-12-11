package com.example.order.command.domain

import com.example.order.command.domain.OrderActor.BUYER
import com.example.order.command.domain.OrderActor.SELLER

/**
 * 주문 상태와 전이 규칙.
 *
 * ```
 * CREATED ─→ PAID ─→ PREPARING ─→ SHIPPING ─→ DELIVERED ─→ CONFIRMED
 *    │         │         │                        │
 *    └─────────┴─────────┴──→ CANCELLED           └─→ RETURN_REQUESTED ─→ RETURNED
 * ```
 */
enum class OrderStatus {
    CREATED,
    PAID,
    PREPARING,
    SHIPPING,
    DELIVERED,
    CONFIRMED,
    CANCELLED,
    RETURN_REQUESTED,
    RETURNED;

    /** 이 상태에서 [to] 로 바꿀 수 있는 주체. 전이할 수 없으면 null. */
    fun actorFor(to: OrderStatus): OrderActor? = TRANSITIONS[this]?.get(to)

    fun canTransitionTo(to: OrderStatus): Boolean = actorFor(to) != null

    val isFinal: Boolean get() = TRANSITIONS[this].isNullOrEmpty()

    companion object {
        private val TRANSITIONS: Map<OrderStatus, Map<OrderStatus, OrderActor>> = mapOf(
            CREATED to mapOf(PAID to BUYER, CANCELLED to BUYER),
            PAID to mapOf(PREPARING to SELLER, CANCELLED to BUYER),
            PREPARING to mapOf(SHIPPING to SELLER, CANCELLED to BUYER),
            SHIPPING to mapOf(DELIVERED to SELLER),
            DELIVERED to mapOf(CONFIRMED to BUYER, RETURN_REQUESTED to BUYER),
            RETURN_REQUESTED to mapOf(RETURNED to SELLER),
        )
    }
}
