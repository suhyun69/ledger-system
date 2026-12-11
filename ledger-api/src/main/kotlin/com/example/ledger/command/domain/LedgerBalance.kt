package com.example.ledger.command.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 계정별 잔액 (ledger_balances). 쓰기는 [LedgerBalanceRepository] 의 native 쿼리로만 한다
 * (행 생성 [LedgerBalanceRepository.createFor], 전기 [LedgerBalanceRepository.post]). 이 엔티티는 읽기용이다.
 */
@Entity
@Table(name = "ledger_balances")
class LedgerBalance(
    @Id
    @Column(name = "account_id")
    val accountId: Long,

    @Column(name = "debit_total", insertable = false, updatable = false)
    val debitTotal: Long = 0,

    @Column(name = "credit_total", insertable = false, updatable = false)
    val creditTotal: Long = 0,

    @Column(name = "balance", insertable = false, updatable = false)
    val balance: Long = 0,

    @Column(name = "version", insertable = false, updatable = false)
    val version: Long = 0,

    @Column(name = "updated_at", insertable = false, updatable = false)
    val updatedAt: Instant? = null,
)

/** 한 거래가 한 계정에 더하는 차변·대변 금액 (같은 계정의 분개는 합친다). */
data class BalanceDelta(val accountId: Long, val debit: Long, val credit: Long) {
    companion object {
        /**
         * 분개(계정 id, 분개)를 계정별로 합친다. account_id 오름차순으로 돌려준다:
         * 동시에 전기하는 거래들이 같은 순서로 행을 잠가야 교착 상태가 생기지 않는다.
         */
        fun of(entries: List<Pair<Long, Posting>>): List<BalanceDelta> =
            entries.groupBy({ it.first }, { it.second })
                .map { (accountId, postings) ->
                    BalanceDelta(
                        accountId = accountId,
                        debit = postings.filter { it.direction == Direction.DEBIT }.sumOf { it.amount },
                        credit = postings.filter { it.direction == Direction.CREDIT }.sumOf { it.amount },
                    )
                }
                .sortedBy { it.accountId }
    }
}
