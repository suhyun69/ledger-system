package com.example.ledger.query.mapper

import com.example.ledger.query.dto.AccountBalanceView
import com.example.ledger.query.dto.AccountEntryView
import com.example.ledger.query.dto.EntryView
import com.example.ledger.query.dto.TransactionRow
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

@Mapper
interface LedgerQueryMapper {
    fun findTransaction(@Param("transactionId") transactionId: Long): TransactionRow?

    fun findTransactions(
        @Param("referenceId") referenceId: String?,
        @Param("eventType") eventType: String?,
        @Param("limit") limit: Int,
        @Param("offset") offset: Long,
    ): List<TransactionRow>

    fun countTransactions(@Param("referenceId") referenceId: String?, @Param("eventType") eventType: String?): Long

    /** 시산표: [adjusted] 가 false 면 결산 정리 분개를 뺀 수정 전 잔액 */
    fun findTrialBalance(@Param("adjusted") adjusted: Boolean): List<AccountBalanceView>

    fun findEntries(@Param("transactionIds") transactionIds: List<Long>): List<EntryView>

    /** 조건 없이 부르면 전체. accountId 또는 (ownerType, ownerId) 로 한 계정만 거를 수 있다. */
    fun findAccountBalances(
        @Param("accountId") accountId: Long? = null,
        @Param("ownerType") ownerType: String? = null,
        @Param("ownerId") ownerId: Long? = null,
    ): List<AccountBalanceView>

    fun findAccountEntries(
        @Param("accountId") accountId: Long,
        @Param("limit") limit: Int,
        @Param("offset") offset: Long,
    ): List<AccountEntryView>

    fun countAccountEntries(@Param("accountId") accountId: Long): Long
}
