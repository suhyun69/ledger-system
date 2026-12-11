package com.example.ledger.query.api

import com.example.ledger.query.application.LedgerQueryService
import com.example.ledger.query.dto.AccountBalanceView
import com.example.ledger.query.dto.AccountEntryView
import com.example.ledger.query.dto.PageResponse
import com.example.ledger.query.dto.TransactionView
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Ledger (query)")
@RestController
@RequestMapping("/api/v1/ledger")
class LedgerQueryController(
    private val ledgerQueryService: LedgerQueryService,
) {

    @Operation(
        summary = "원장 거래 목록",
        description = "분개 포함, 최신순. referenceId(예: order:1), eventType(예: ADJUSTING_ENTRY)으로 거를 수 있다. size 는 최대 100",
    )
    @GetMapping("/transactions")
    fun getTransactions(
        @RequestParam(required = false) referenceId: String?,
        @RequestParam(required = false) eventType: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): PageResponse<TransactionView> = ledgerQueryService.getTransactions(referenceId, page, size, eventType)

    @Operation(
        summary = "시산표",
        description = "모든 계정의 차변·대변 합계와 잔액. adjusted=true(기본) 수정 후 시산표, false 면 결산 정리 분개(ADJUSTING_ENTRY)를 뺀 수정 전 시산표",
    )
    @GetMapping("/trial-balance")
    fun getTrialBalance(@RequestParam(defaultValue = "true") adjusted: Boolean): List<AccountBalanceView> =
        ledgerQueryService.getTrialBalance(adjusted)

    @Operation(summary = "원장 거래 단건", description = "분개 포함")
    @GetMapping("/transactions/{transactionId}")
    fun getTransaction(@PathVariable transactionId: Long): TransactionView =
        ledgerQueryService.getTransaction(transactionId)

    @Operation(summary = "계정별 잔액", description = "ledger_balances: 차변 합, 대변 합, 정상 잔액 방향 기준 잔액, 마지막 전기 시각")
    @GetMapping("/accounts")
    fun getAccounts(): List<AccountBalanceView> = ledgerQueryService.getAccountBalances()

    @Operation(summary = "계정 단건", description = "계정 정보와 잔액. 없으면 404")
    @GetMapping("/accounts/{accountId}")
    fun getAccount(@PathVariable accountId: Long): AccountBalanceView = ledgerQueryService.getAccountBalance(accountId)

    @Operation(summary = "계정별 원장", description = "한 계정의 분개(원장 거래 포함), 최신순. size 는 최대 100")
    @GetMapping("/accounts/{accountId}/entries")
    fun getAccountEntries(
        @PathVariable accountId: Long,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): PageResponse<AccountEntryView> = ledgerQueryService.getAccountEntries(accountId, page, size)
}
