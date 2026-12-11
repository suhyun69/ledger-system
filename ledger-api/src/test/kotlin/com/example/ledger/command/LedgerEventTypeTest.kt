package com.example.ledger.command

import com.example.ledger.command.domain.AccountRef
import com.example.ledger.command.domain.BalanceDelta
import com.example.ledger.command.domain.Direction
import com.example.ledger.command.domain.LedgerEventType
import com.example.ledger.command.domain.Posting
import com.example.ledger.command.domain.PostingInput
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe

class LedgerEventTypeTest : FunSpec({

    test("신용카드 결제완료: 1111 차변 / 2100 대변, 같은 금액") {
        LedgerEventType.CREDIT_CARD_PAYMENT_COMPLETED.postings(PostingInput(10_000)) shouldBe listOf(
            Posting(AccountRef.System("1111"), Direction.DEBIT, 10_000),
            Posting(AccountRef.System("2100"), Direction.CREDIT, 10_000),
        )
    }

    test("계좌이체 결제완료 1120, 휴대폰 결제완료 1130 차변 / 2100 대변") {
        LedgerEventType.BANK_TRANSFER_PAYMENT_COMPLETED.postings(PostingInput(7_000)) shouldBe listOf(
            Posting(AccountRef.System("1120"), Direction.DEBIT, 7_000),
            Posting(AccountRef.System("2100"), Direction.CREDIT, 7_000),
        )
        LedgerEventType.MOBILE_PAYMENT_COMPLETED.postings(PostingInput(3_000)) shouldBe listOf(
            Posting(AccountRef.System("1130"), Direction.DEBIT, 3_000),
            Posting(AccountRef.System("2100"), Direction.CREDIT, 3_000),
        )
    }

    test("카드·휴대폰 결제 후 취소: 결제완료의 역분개 (2100 차변 / 1111·1130 대변)") {
        LedgerEventType.CREDIT_CARD_PAYMENT_CANCELLED.postings(PostingInput(10_000)) shouldBe listOf(
            Posting(AccountRef.System("2100"), Direction.DEBIT, 10_000),
            Posting(AccountRef.System("1111"), Direction.CREDIT, 10_000),
        )
        LedgerEventType.MOBILE_PAYMENT_CANCELLED.postings(PostingInput(3_000)) shouldBe listOf(
            Posting(AccountRef.System("2100"), Direction.DEBIT, 3_000),
            Posting(AccountRef.System("1130"), Direction.CREDIT, 3_000),
        )
    }

    test("계좌이체 결제 후 취소: 2100 차변 / 구매자 회원 예치금 대변, buyerId 필수") {
        val type = LedgerEventType.BANK_TRANSFER_PAYMENT_CANCELLED
        type.postings(PostingInput(7_000, buyerId = 5)) shouldBe listOf(
            Posting(AccountRef.System("2100"), Direction.DEBIT, 7_000),
            Posting(AccountRef.Member(5), Direction.CREDIT, 7_000),
        )
        type.validate(PostingInput(7_000)).shouldNotBeNull()
        type.validate(PostingInput(7_000, buyerId = 5)).shouldBeNull()
    }

    test("예치금 충전: 1100 보통예금 차변 / 회원 예치금 대변, memberId 필수") {
        val type = LedgerEventType.DEPOSIT_CHARGED
        type.postings(PostingInput(20_000, memberId = 5)) shouldBe listOf(
            Posting(AccountRef.System("1100"), Direction.DEBIT, 20_000),
            Posting(AccountRef.Member(5), Direction.CREDIT, 20_000),
        )
        type.validate(PostingInput(20_000)).shouldNotBeNull()
        type.validate(PostingInput(20_000, memberId = 5)).shouldBeNull()
    }

    test("예치금 사용 주문: 예약·결제완료·예약 해제·결제 취소 분개, 구매자 필요한 이벤트 검사") {
        val input = PostingInput(4_000, buyerId = 5)
        LedgerEventType.DEPOSIT_RESERVED.postings(input) shouldBe listOf(
            Posting(AccountRef.Member(5), Direction.DEBIT, 4_000),
            Posting(AccountRef.System("2110"), Direction.CREDIT, 4_000),
        )
        LedgerEventType.DEPOSIT_PAYMENT_COMPLETED.postings(PostingInput(4_000)) shouldBe listOf(
            Posting(AccountRef.System("2110"), Direction.DEBIT, 4_000),
            Posting(AccountRef.System("2100"), Direction.CREDIT, 4_000),
        )
        LedgerEventType.DEPOSIT_RESERVATION_RELEASED.postings(input) shouldBe listOf(
            Posting(AccountRef.System("2110"), Direction.DEBIT, 4_000),
            Posting(AccountRef.Member(5), Direction.CREDIT, 4_000),
        )
        LedgerEventType.DEPOSIT_PAYMENT_CANCELLED.postings(input) shouldBe listOf(
            Posting(AccountRef.System("2100"), Direction.DEBIT, 4_000),
            Posting(AccountRef.Member(5), Direction.CREDIT, 4_000),
        )
        listOf(LedgerEventType.DEPOSIT_RESERVED, LedgerEventType.DEPOSIT_RESERVATION_RELEASED, LedgerEventType.DEPOSIT_PAYMENT_CANCELLED)
            .forEach { it.validate(PostingInput(4_000)).shouldNotBeNull() }
        LedgerEventType.DEPOSIT_PAYMENT_COMPLETED.validate(PostingInput(4_000)).shouldBeNull()
    }

    test("결산 정리 분개: 종류별 차변·대변 계정, 종류 필수·모르는 종류는 사유") {
        val type = LedgerEventType.ADJUSTING_ENTRY
        mapOf(
            "ACCRUED_REVENUE" to ("1150" to "4100"),
            "ACCRUED_EXPENSE" to ("5100" to "2200"),
            "PREPAID_EXPENSE" to ("1160" to "5100"),
            "UNEARNED_REVENUE" to ("4100" to "2300"),
            "BAD_DEBT_ALLOWANCE" to ("5200" to "1119"),
        ).forEach { (adjustment, accounts) ->
            type.validate(PostingInput(3_000, adjustmentType = adjustment)).shouldBeNull()
            type.postings(PostingInput(3_000, adjustmentType = adjustment)) shouldBe listOf(
                Posting(AccountRef.System(accounts.first), Direction.DEBIT, 3_000),
                Posting(AccountRef.System(accounts.second), Direction.CREDIT, 3_000),
            )
        }
        type.validate(PostingInput(3_000)).shouldNotBeNull()
        type.validate(PostingInput(3_000, adjustmentType = "DEPRECIATION")).shouldNotBeNull()
    }

    test("구매확정: 2100 차변 총액 / 회원 예치금 대변 총액-수수료, 4100 대변 수수료") {
        LedgerEventType.PURCHASE_CONFIRMED.postings(PostingInput(10_000, fee = 1_000, sellerId = 3)) shouldBe listOf(
            Posting(AccountRef.System("2100"), Direction.DEBIT, 10_000),
            Posting(AccountRef.Member(3), Direction.CREDIT, 9_000),
            Posting(AccountRef.System("4100"), Direction.CREDIT, 1_000),
        )
    }

    test("구매확정 수수료 0원이면 수수료 분개를 생략한다") {
        LedgerEventType.PURCHASE_CONFIRMED.postings(PostingInput(5, fee = 0, sellerId = 3)).size shouldBe 2
    }

    test("구매확정 입력 검사: sellerId·fee 필수, 0 <= fee < amount") {
        val type = LedgerEventType.PURCHASE_CONFIRMED
        type.validate(PostingInput(10_000, fee = 1_000)).shouldNotBeNull()
        type.validate(PostingInput(10_000, sellerId = 3)).shouldNotBeNull()
        type.validate(PostingInput(10_000, fee = 10_000, sellerId = 3)).shouldNotBeNull()
        type.validate(PostingInput(10_000, fee = -1, sellerId = 3)).shouldNotBeNull()
        type.validate(PostingInput(10_000, fee = 1_000, sellerId = 3)).shouldBeNull()
    }

    test("전기 금액: 같은 계정의 분개는 합치고 account_id 오름차순") {
        BalanceDelta.of(
            listOf(
                30L to Posting(AccountRef.System("x"), Direction.CREDIT, 700),
                10L to Posting(AccountRef.System("y"), Direction.DEBIT, 1_000),
                30L to Posting(AccountRef.System("x"), Direction.CREDIT, 300),
                20L to Posting(AccountRef.System("z"), Direction.DEBIT, 5),
                10L to Posting(AccountRef.System("y"), Direction.CREDIT, 5),
            ),
        ) shouldBe listOf(
            BalanceDelta(10, debit = 1_000, credit = 5),
            BalanceDelta(20, debit = 5, credit = 0),
            BalanceDelta(30, debit = 0, credit = 1_000),
        )
    }

    test("모든 이벤트의 분개는 차변 합 = 대변 합") {
        val input = PostingInput(12_345, fee = 1_234, sellerId = 1, buyerId = 2, memberId = 3, adjustmentType = "ACCRUED_REVENUE")
        LedgerEventType.entries.forEach { type ->
            val postings = type.postings(input)
            postings.filter { it.direction == Direction.DEBIT }.sumOf { it.amount } shouldBe
                postings.filter { it.direction == Direction.CREDIT }.sumOf { it.amount }
        }
    }

    test("문자열 → 이벤트 타입. 모르는 값은 null") {
        LedgerEventType.from("PURCHASE_CONFIRMED") shouldBe LedgerEventType.PURCHASE_CONFIRMED
        LedgerEventType.from("credit_card_payment_completed") shouldBe null
    }
})
