package com.example.ledger.query.dto

import com.example.ledger.command.domain.Direction
import java.time.OffsetDateTime

data class EntryView(
    val entryId: Long,
    val transactionId: Long,
    val accountId: Long,
    val accountCode: String,
    val accountName: String,
    val direction: Direction,
    val amount: Long,
    val createdAt: OffsetDateTime,
)

data class TransactionRow(
    val transactionId: Long,
    val eventType: String,
    val eventId: String,
    val referenceId: String,
    val effectiveAt: OffsetDateTime,
    val recordedAt: OffsetDateTime,
    val memo: String?,
)

data class TransactionView(
    val transactionId: Long,
    val eventType: String,
    val eventId: String,
    val referenceId: String,
    val effectiveAt: OffsetDateTime,
    val recordedAt: OffsetDateTime,
    /** 결산 정리 분개의 메모 (없으면 null) */
    val memo: String?,
    val entries: List<EntryView>,
) {
    companion object {
        fun of(row: TransactionRow, entries: List<EntryView>) = TransactionView(
            row.transactionId, row.eventType, row.eventId, row.referenceId, row.effectiveAt, row.recordedAt, row.memo, entries,
        )
    }
}

/**
 * 계정 잔액 (ledger_balances). balance 는 계정의 정상 잔액 방향 기준 (DEBIT 계정 = 차변 - 대변, CREDIT 계정 = 대변 - 차변).
 * updatedAt 은 마지막 전기 시각 (분개가 없으면 잔액 행을 만든 시각).
 */
data class AccountBalanceView(
    val accountId: Long,
    val accountCode: String,
    val accountName: String,
    val accountType: String,
    val normalBalance: Direction,
    val currency: String,
    /** 회원 계정이면 MEMBER, 시스템 계정이면 null */
    val ownerType: String?,
    val ownerId: Long?,
    val debitTotal: Long,
    val creditTotal: Long,
    val balance: Long,
    val updatedAt: OffsetDateTime,
)

/** 계정별 원장: 한 계정의 분개와 그 분개가 속한 원장 거래 */
data class AccountEntryView(
    val entryId: Long,
    val transactionId: Long,
    val eventType: String,
    val referenceId: String,
    val effectiveAt: OffsetDateTime,
    val direction: Direction,
    val amount: Long,
    val createdAt: OffsetDateTime,
)
