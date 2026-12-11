package com.example.ledger.command.domain

import jakarta.persistence.Column
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * 계정과목. 시스템 계정은 마이그레이션으로 만들고, 회원 계정(판매자 예치금)은 [memberDeposit] 로 만든다.
 * currency, created_at 은 DB 기본값을 쓴다.
 */
@Entity
@Table(name = "ledger_accounts")
class LedgerAccount(
    @Column(name = "account_code", nullable = false, updatable = false)
    val accountCode: String,

    @Column(name = "account_name", nullable = false, updatable = false)
    val accountName: String,

    @Column(name = "account_type", nullable = false, updatable = false)
    val accountType: String,

    @Enumerated(EnumType.STRING)
    @Column(name = "normal_balance", nullable = false, updatable = false)
    val normalBalance: Direction,

    @Column(name = "owner_type", updatable = false)
    val ownerType: String? = null,

    @Column(name = "owner_id", updatable = false)
    val ownerId: Long? = null,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "account_id")
    val accountId: Long? = null

    companion object {
        const val OWNER_MEMBER = "MEMBER"

        /** 회원 계정: 판매자 예치금 (부채, 대변 잔액) */
        fun memberDeposit(accountCode: String, memberId: Long) = LedgerAccount(
            accountCode = accountCode,
            accountName = "판매자 예치금 (회원 #$memberId)",
            accountType = "LIABILITY",
            normalBalance = Direction.CREDIT,
            ownerType = OWNER_MEMBER,
            ownerId = memberId,
        )
    }
}
