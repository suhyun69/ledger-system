package com.example.ledger.command.domain

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface LedgerAccountRepository : JpaRepository<LedgerAccount, Long> {
    fun findByAccountCode(accountCode: String): LedgerAccount?

    fun findByOwnerTypeAndOwnerId(ownerType: String, ownerId: Long): LedgerAccount?

    @Query(value = "SELECT nextval('member_account_code_seq')", nativeQuery = true)
    fun nextMemberAccountCode(): Long
}

interface LedgerTransactionRepository : JpaRepository<LedgerTransaction, Long> {
    fun findByEventTypeAndEventId(eventType: String, eventId: String): LedgerTransaction?
}

interface LedgerEntryRepository : JpaRepository<LedgerEntry, Long>
