package com.example.ledger.command.domain

import org.springframework.data.jpa.repository.JpaRepository

interface LedgerAccountRepository : JpaRepository<LedgerAccount, Long> {
    fun findByAccountCode(accountCode: String): LedgerAccount?
}

interface LedgerTransactionRepository : JpaRepository<LedgerTransaction, Long> {
    fun findByEventTypeAndEventId(eventType: String, eventId: String): LedgerTransaction?
}

interface LedgerEntryRepository : JpaRepository<LedgerEntry, Long>
