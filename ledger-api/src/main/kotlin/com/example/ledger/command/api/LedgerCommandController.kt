package com.example.ledger.command.api

import com.example.ledger.command.application.LedgerCommandService
import com.example.ledger.command.application.PostCommand
import com.example.ledger.command.domain.LedgerEventType
import com.example.ledger.command.domain.PostingInput
import com.example.ledger.common.exception.InvalidLedgerRequestException
import com.example.ledger.common.exception.UnsupportedEventTypeException
import com.example.ledger.query.application.LedgerQueryService
import com.example.ledger.query.dto.TransactionView
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Ledger (command)")
@RestController
@RequestMapping("/api/v1/ledger/transactions")
class LedgerCommandController(
    private val ledgerCommandService: LedgerCommandService,
    private val ledgerQueryService: LedgerQueryService,
) {

    @Operation(
        summary = "원장 거래 기록",
        description = "event_type 의 분개 규칙대로 거래 1건과 분개를 하나의 트랜잭션으로 기록한다. " +
            "처음이면 201, 같은 (eventType, eventId) 가 이미 있으면 기록하지 않고 200 으로 기존 거래를 돌려준다.",
    )
    @PostMapping
    fun post(@Valid @RequestBody request: PostTransactionRequest): ResponseEntity<TransactionView> {
        val eventType = LedgerEventType.from(request.eventType!!) ?: throw UnsupportedEventTypeException(request.eventType)
        val input = PostingInput(amount = request.amount!!, fee = request.fee, sellerId = request.sellerId, buyerId = request.buyerId, memberId = request.memberId,
            adjustmentType = request.adjustmentType,
        )
        eventType.validate(input)?.let { throw InvalidLedgerRequestException(it) }
        val result = ledgerCommandService.post(
            PostCommand(
                eventType = eventType,
                eventId = request.eventId!!,
                referenceId = request.referenceId!!,
                effectiveAt = request.effectiveAt!!.toInstant(),
                input = input,
                memo = request.memo?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
        val view = ledgerQueryService.getTransaction(result.transactionId)
        return ResponseEntity.status(if (result.created) HttpStatus.CREATED else HttpStatus.OK).body(view)
    }
}
