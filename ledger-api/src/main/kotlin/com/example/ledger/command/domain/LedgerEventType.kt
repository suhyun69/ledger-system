package com.example.ledger.command.domain

/** 분개의 한 줄: [accountCode] 계정에 [direction] 으로 [amount]. */
data class Posting(val accountCode: String, val direction: Direction, val amount: Long)

/**
 * 원장에 기록하는 업무 이벤트와 분개 규칙. 계정과 차변·대변은 ledger 가 정한다 (호출하는 서비스는 금액만 보낸다).
 * 모든 규칙은 차변 합 = 대변 합 이어야 한다.
 */
enum class LedgerEventType {
    /** 신용카드 결제완료: 카드 매출채권(1111) 차변 / 판매 예수금(2100) 대변, 결제 총액 */
    CREDIT_CARD_PAYMENT_COMPLETED {
        override fun postings(amount: Long) = listOf(
            Posting(CARD_RECEIVABLE, Direction.DEBIT, amount),
            Posting(SALES_DEPOSIT, Direction.CREDIT, amount),
        )
    };

    abstract fun postings(amount: Long): List<Posting>

    companion object {
        const val CARD_RECEIVABLE = "1111"
        const val SALES_DEPOSIT = "2100"

        fun from(value: String): LedgerEventType? = entries.firstOrNull { it.name == value }
    }
}
