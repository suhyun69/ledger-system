package com.example.order.command.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EntityListeners
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.data.annotation.CreatedDate
import org.springframework.data.jpa.domain.support.AuditingEntityListener
import java.time.LocalDateTime

/** 주문 변경 이력. INSERT 만 한다. */
@Entity
@Table(name = "order_histories")
@EntityListeners(AuditingEntityListener::class)
class OrderHistory(
    @Column(name = "order_no", nullable = false, updatable = false)
    val orderNo: Long,

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false)
    val fromStatus: OrderStatus?,

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false)
    val toStatus: OrderStatus,

    @Column(name = "changed_by", nullable = false, updatable = false)
    val changedBy: Long,

    @Column(updatable = false)
    val reason: String? = null,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: LocalDateTime? = null
        protected set
}
