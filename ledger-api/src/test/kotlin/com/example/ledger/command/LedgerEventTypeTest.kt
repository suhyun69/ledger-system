package com.example.ledger.command

import com.example.ledger.command.domain.Direction
import com.example.ledger.command.domain.LedgerEventType
import com.example.ledger.command.domain.Posting
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class LedgerEventTypeTest : FunSpec({

    test("신용카드 결제완료: 1111 차변 / 2100 대변, 같은 금액") {
        LedgerEventType.CREDIT_CARD_PAYMENT_COMPLETED.postings(10_000) shouldBe listOf(
            Posting("1111", Direction.DEBIT, 10_000),
            Posting("2100", Direction.CREDIT, 10_000),
        )
    }

    test("모든 이벤트의 분개는 차변 합 = 대변 합") {
        LedgerEventType.entries.forEach { type ->
            val postings = type.postings(12_345)
            postings.filter { it.direction == Direction.DEBIT }.sumOf { it.amount } shouldBe
                postings.filter { it.direction == Direction.CREDIT }.sumOf { it.amount }
        }
    }

    test("문자열 → 이벤트 타입. 모르는 값은 null") {
        LedgerEventType.from("CREDIT_CARD_PAYMENT_COMPLETED") shouldBe LedgerEventType.CREDIT_CARD_PAYMENT_COMPLETED
        LedgerEventType.from("credit_card_payment_completed") shouldBe null
    }
})
