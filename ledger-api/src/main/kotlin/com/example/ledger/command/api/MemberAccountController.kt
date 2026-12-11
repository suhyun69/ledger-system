package com.example.ledger.command.api

import com.example.ledger.command.application.MemberAccountService
import com.example.ledger.query.application.LedgerQueryService
import com.example.ledger.query.dto.AccountBalanceView
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Ledger (member account)")
@RestController
@RequestMapping("/api/v1/ledger/accounts/members/{memberId}")
class MemberAccountController(
    private val memberAccountService: MemberAccountService,
    private val ledgerQueryService: LedgerQueryService,
) {

    @Operation(
        summary = "회원 계정 생성",
        description = "회원의 판매자 예치금 계정(부채, account_code 10000 부터 순번)을 만든다. 처음이면 201, 이미 있으면 200 으로 기존 계정",
    )
    @PutMapping
    fun ensure(@PathVariable memberId: Long): ResponseEntity<AccountBalanceView> {
        val result = memberAccountService.ensure(memberId)
        val view = ledgerQueryService.getAccountBalance(result.account.accountId!!)
        return ResponseEntity.status(if (result.created) HttpStatus.CREATED else HttpStatus.OK).body(view)
    }

    @Operation(summary = "회원 계정 조회", description = "잔액 포함. 없으면 404")
    @GetMapping
    fun get(@PathVariable memberId: Long): AccountBalanceView = ledgerQueryService.getMemberAccount(memberId)
}
