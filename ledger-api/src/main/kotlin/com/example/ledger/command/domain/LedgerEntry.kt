package com.example.ledger.command.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/** 분개 한 줄. INSERT 만 한다. created_at 은 DB 기본값. */
@Entity
@Table(name = "ledger_entries")
class LedgerEntry(
    @Column(name = "transaction_id", nullable = false, updatable = false)
    val transactionId: Long,

    @Column(name = "account_id", nullable = false, updatable = false)
    val accountId: Long,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    val direction: Direction,

    @Column(nullable = false, updatable = false)
    val amount: Long,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "entry_id")
    val entryId: Long? = null
}
