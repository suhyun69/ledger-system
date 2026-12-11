package com.example.ledger.command.domain

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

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

interface LedgerBalanceRepository : JpaRepository<LedgerBalance, Long> {
    /** 새 계정의 잔액 행 (0원). 계정을 만드는 트랜잭션에서 부른다. */
    @Modifying
    @Query(value = "INSERT INTO ledger_balances (account_id) VALUES (:accountId)", nativeQuery = true)
    fun createFor(@Param("accountId") accountId: Long): Int

    /**
     * 전기: 원자적 UPDATE 로 차변·대변 합과 잔액을 더한다. 행 잠금으로 동시 전기가 줄을 서므로 재시도가 필요 없다.
     * 잔액은 계정의 정상 잔액 방향 기준. 바뀐 행 수(1, 잔액 행이 없으면 0)를 돌려준다.
     * 회원 계정(회원 예치금)은 잔액이 음수가 되면 바꾸지 않고 0 을 돌려준다 (예치금보다 많이 쓸 수 없다).
     * 조건 검사와 갱신이 한 문장이라 행 잠금 안에서 판단되므로, 동시에 써도 잔액보다 많이 빠지지 않는다.
     */
    @Modifying
    @Query(
        value = """
            UPDATE ledger_balances b
            SET debit_total  = b.debit_total + :debit,
                credit_total = b.credit_total + :credit,
                balance      = b.balance + CASE a.normal_balance WHEN 'DEBIT' THEN :debit - :credit ELSE :credit - :debit END,
                version      = b.version + 1,
                updated_at   = NOW()
            FROM ledger_accounts a
            WHERE a.account_id = b.account_id AND b.account_id = :accountId
              AND (a.owner_type IS NULL OR b.balance + :credit - :debit >= 0)
        """,
        nativeQuery = true,
    )
    fun post(@Param("accountId") accountId: Long, @Param("debit") debit: Long, @Param("credit") credit: Long): Int
}
