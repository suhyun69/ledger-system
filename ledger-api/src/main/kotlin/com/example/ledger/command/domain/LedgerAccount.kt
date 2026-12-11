package com.example.ledger.command.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** 계정과목. 마이그레이션으로 만들고 애플리케이션은 읽기만 한다. */
@Entity
@Table(name = "ledger_accounts")
class LedgerAccount(
    @Id
    @Column(name = "account_id")
    val accountId: Long,

    @Column(name = "account_code", nullable = false, updatable = false)
    val accountCode: String,
)
