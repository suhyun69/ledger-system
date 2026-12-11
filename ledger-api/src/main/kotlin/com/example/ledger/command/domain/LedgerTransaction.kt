package com.example.ledger.command.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** 원장 거래 (분개 묶음). INSERT 만 한다. recorded_at 은 DB 의 NOW() 기본값을 쓴다. */
@Entity
@Table(name = "ledger_transactions")
class LedgerTransaction(
    @Column(name = "event_type", nullable = false, updatable = false)
    val eventType: String,

    @Column(name = "event_id", nullable = false, updatable = false)
    val eventId: String,

    @Column(name = "reference_id", nullable = false, updatable = false)
    val referenceId: String,

    @Column(name = "effective_at", nullable = false, updatable = false)
    val effectiveAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "transaction_id")
    val transactionId: Long? = null
}
