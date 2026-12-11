package com.example.ledger.query.application

import com.example.ledger.command.domain.LedgerAccount
import com.example.ledger.common.exception.AccountIdNotFoundException
import com.example.ledger.common.exception.MemberAccountNotFoundException
import com.example.ledger.common.exception.TransactionNotFoundException
import com.example.ledger.query.dto.AccountBalanceView
import com.example.ledger.query.dto.AccountEntryView
import com.example.ledger.query.dto.PageResponse
import com.example.ledger.query.dto.TransactionView
import com.example.ledger.query.mapper.LedgerQueryMapper
import org.springframework.stereotype.Service

/** 원장 읽기 (MyBatis). */
@Service
class LedgerQueryService(private val mapper: LedgerQueryMapper) {

    fun getTransaction(transactionId: Long): TransactionView {
        val row = mapper.findTransaction(transactionId) ?: throw TransactionNotFoundException(transactionId)
        return TransactionView.of(row, mapper.findEntries(listOf(transactionId)))
    }

    fun getTransactions(referenceId: String?, page: Int, size: Int, eventType: String? = null): PageResponse<TransactionView> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, MAX_PAGE_SIZE)
        val reference = referenceId?.takeIf { it.isNotBlank() }
        val type = eventType?.takeIf { it.isNotBlank() }
        val rows = mapper.findTransactions(reference, type, safeSize, safePage.toLong() * safeSize)
        val entries = if (rows.isEmpty()) emptyMap() else mapper.findEntries(rows.map { it.transactionId }).groupBy { it.transactionId }
        return PageResponse(
            content = rows.map { TransactionView.of(it, entries[it.transactionId].orEmpty()) },
            page = safePage,
            size = safeSize,
            totalElements = mapper.countTransactions(reference, type),
        )
    }

    /** 시산표: 수정 후는 지금 잔액, 수정 전은 결산 정리 분개를 뺀 잔액 */
    fun getTrialBalance(adjusted: Boolean): List<AccountBalanceView> = mapper.findTrialBalance(adjusted)

    fun getAccountBalances(): List<AccountBalanceView> = mapper.findAccountBalances()

    fun getAccountBalance(accountId: Long): AccountBalanceView =
        mapper.findAccountBalances(accountId = accountId).singleOrNull() ?: throw AccountIdNotFoundException(accountId)

    /** 계정별 원장 (분개 최신순). 없는 계정이면 404 */
    fun getAccountEntries(accountId: Long, page: Int, size: Int): PageResponse<AccountEntryView> {
        getAccountBalance(accountId)
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, MAX_PAGE_SIZE)
        return PageResponse(
            content = mapper.findAccountEntries(accountId, safeSize, safePage.toLong() * safeSize),
            page = safePage,
            size = safeSize,
            totalElements = mapper.countAccountEntries(accountId),
        )
    }

    fun getMemberAccount(memberId: Long): AccountBalanceView =
        mapper.findAccountBalances(ownerType = LedgerAccount.OWNER_MEMBER, ownerId = memberId).singleOrNull()
            ?: throw MemberAccountNotFoundException(memberId)

    companion object {
        const val MAX_PAGE_SIZE = 100
    }
}
