package com.example.ledger.query.mapper

import com.example.ledger.query.dto.AccountBalanceView
import com.example.ledger.query.dto.EntryView
import com.example.ledger.query.dto.TransactionRow
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

@Mapper
interface LedgerQueryMapper {
    fun findTransaction(@Param("transactionId") transactionId: Long): TransactionRow?

    fun findTransactions(
        @Param("referenceId") referenceId: String?,
        @Param("limit") limit: Int,
        @Param("offset") offset: Long,
    ): List<TransactionRow>

    fun countTransactions(@Param("referenceId") referenceId: String?): Long

    fun findEntries(@Param("transactionIds") transactionIds: List<Long>): List<EntryView>

    fun findAccountBalances(): List<AccountBalanceView>
}
