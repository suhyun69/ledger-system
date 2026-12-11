package com.example.ledger.command.domain

/** 분개가 쓰는 계정: 시스템 계정(코드) 또는 회원 계정(회원 예치금: 판매 대금, 환불금. 회원이 그대로 가진다). */
sealed interface AccountRef {
    data class System(val code: String) : AccountRef
    data class Member(val memberId: Long) : AccountRef
}

/** 분개의 한 줄: [account] 에 [direction] 으로 [amount]. */
data class Posting(val account: AccountRef, val direction: Direction, val amount: Long)

/** 분개 규칙에 넣는 값. 이벤트마다 필요한 값이 다르다 ([LedgerEventType.validate]). */
data class PostingInput(
    /** 결제 총액 */
    val amount: Long,
    /** 판매수수료 */
    val fee: Long? = null,
    val sellerId: Long? = null,
    val buyerId: Long? = null,
    /** 예치금 충전 회원 id (DEPOSIT_CHARGED) */
    val memberId: Long? = null,
    /** 결산 정리 분개 종류 ([AdjustmentType] 이름, ADJUSTING_ENTRY) */
    val adjustmentType: String? = null,
)

/**
 * 원장에 기록하는 업무 이벤트와 분개 규칙. 계정과 차변·대변은 ledger 가 정한다 (호출하는 서비스는 값만 보낸다).
 * 모든 규칙은 차변 합 = 대변 합 이어야 한다.
 */
enum class LedgerEventType {
    /** 신용카드 결제완료: 카드 매출채권(1111) 차변 / 주문결제보관금(2100) 대변, 결제 총액 */
    CREDIT_CARD_PAYMENT_COMPLETED {
        override fun validate(input: PostingInput): String? = null
        override fun postings(input: PostingInput) = paymentCompleted(CARD_RECEIVABLE, input.amount)
    },

    /** 계좌이체 결제완료: 계좌이체 미수금(1120) 차변 / 주문결제보관금(2100) 대변, 결제 총액 */
    BANK_TRANSFER_PAYMENT_COMPLETED {
        override fun validate(input: PostingInput): String? = null
        override fun postings(input: PostingInput) = paymentCompleted(BANK_TRANSFER_RECEIVABLE, input.amount)
    },

    /** 휴대폰 결제완료: 휴대폰 결제 미수금(1130) 차변 / 주문결제보관금(2100) 대변, 결제 총액 */
    MOBILE_PAYMENT_COMPLETED {
        override fun validate(input: PostingInput): String? = null
        override fun postings(input: PostingInput) = paymentCompleted(MOBILE_RECEIVABLE, input.amount)
    },

    /** 카드 결제 후 취소 (승인 취소): 결제완료의 역분개. 주문결제보관금(2100) 차변 / 카드 매출채권(1111) 대변 */
    CREDIT_CARD_PAYMENT_CANCELLED {
        override fun validate(input: PostingInput): String? = null
        override fun postings(input: PostingInput) = paymentReversed(CARD_RECEIVABLE, input.amount)
    },

    /** 휴대폰 결제 후 취소: 결제완료의 역분개. 주문결제보관금(2100) 차변 / 휴대폰 결제 미수금(1130) 대변 */
    MOBILE_PAYMENT_CANCELLED {
        override fun validate(input: PostingInput): String? = null
        override fun postings(input: PostingInput) = paymentReversed(MOBILE_RECEIVABLE, input.amount)
    },

    /**
     * 계좌이체 결제 후 취소: 이체된 돈은 송금으로 돌려주지 않고 구매자의 회원 예치금으로 넣는다 (회원이 그대로 가진다).
     * 주문결제보관금(2100) 차변 / 회원 예치금(구매자 회원 계정) 대변, 결제 총액
     */
    BANK_TRANSFER_PAYMENT_CANCELLED {
        override fun validate(input: PostingInput): String? =
            if (input.buyerId == null) "buyerId 가 필요합니다." else null

        override fun postings(input: PostingInput) = listOf(
            Posting(AccountRef.System(ORDER_PAYMENT_HOLDING), Direction.DEBIT, input.amount),
            Posting(AccountRef.Member(input.buyerId!!), Direction.CREDIT, input.amount),
        )
    },

    /**
     * 구매확정: 주문결제보관금(2100) 차변 결제 총액 /
     * 회원 예치금(판매자 회원 계정) 대변 총액 - 수수료, 판매수수료 수익(4100) 대변 수수료 (0원이면 생략)
     */
    PURCHASE_CONFIRMED {
        override fun validate(input: PostingInput): String? = when {
            input.sellerId == null -> "sellerId 가 필요합니다."
            input.fee == null -> "fee 가 필요합니다."
            input.fee < 0 || input.fee >= input.amount -> "fee 는 0 이상, amount 보다 작아야 합니다."
            else -> null
        }

        override fun postings(input: PostingInput): List<Posting> {
            val fee = input.fee!!
            return listOfNotNull(
                Posting(AccountRef.System(ORDER_PAYMENT_HOLDING), Direction.DEBIT, input.amount),
                Posting(AccountRef.Member(input.sellerId!!), Direction.CREDIT, input.amount - fee),
                if (fee > 0) Posting(AccountRef.System(FEE_REVENUE), Direction.CREDIT, fee) else null,
            )
        }
    },

    /**
     * 예치금 충전: 회원이 회사 보통예금 계좌로 입금한 돈을 회원 예치금으로 넣는다.
     * 보통예금(1100) 차변 / 회원 예치금(충전 회원 계정) 대변, 충전 금액
     */
    DEPOSIT_CHARGED {
        override fun validate(input: PostingInput): String? =
            if (input.memberId == null) "memberId 가 필요합니다." else null

        override fun postings(input: PostingInput) = listOf(
            Posting(AccountRef.System(ORDINARY_DEPOSIT), Direction.DEBIT, input.amount),
            Posting(AccountRef.Member(input.memberId!!), Direction.CREDIT, input.amount),
        )
    },

    /**
     * 예치금 사용 예약 (예치금을 쓴 주문 생성): 회원 예치금(구매자) 차변 / 예치금 결제 예약금(2110) 대변, 예치금 사용 금액.
     * 예치금이 모자라면 409 로 기록하지 않는다.
     */
    DEPOSIT_RESERVED {
        override fun validate(input: PostingInput) = requireBuyer(input)
        override fun postings(input: PostingInput) = listOf(
            Posting(AccountRef.Member(input.buyerId!!), Direction.DEBIT, input.amount),
            Posting(AccountRef.System(DEPOSIT_RESERVATION), Direction.CREDIT, input.amount),
        )
    },

    /** 예치금 결제완료 (결제완료): 예치금 결제 예약금(2110) 차변 / 주문결제보관금(2100) 대변, 예치금 사용 금액 */
    DEPOSIT_PAYMENT_COMPLETED {
        override fun validate(input: PostingInput): String? = null
        override fun postings(input: PostingInput) = listOf(
            Posting(AccountRef.System(DEPOSIT_RESERVATION), Direction.DEBIT, input.amount),
            Posting(AccountRef.System(ORDER_PAYMENT_HOLDING), Direction.CREDIT, input.amount),
        )
    },

    /** 예치금 예약 해제 (결제 전 취소): 예치금 결제 예약금(2110) 차변 / 회원 예치금(구매자) 대변 */
    DEPOSIT_RESERVATION_RELEASED {
        override fun validate(input: PostingInput) = requireBuyer(input)
        override fun postings(input: PostingInput) = listOf(
            Posting(AccountRef.System(DEPOSIT_RESERVATION), Direction.DEBIT, input.amount),
            Posting(AccountRef.Member(input.buyerId!!), Direction.CREDIT, input.amount),
        )
    },

    /** 예치금 결제 취소 (결제 후 취소): 주문결제보관금(2100) 차변 / 회원 예치금(구매자) 대변. 예치금으로 돌려준다 */
    DEPOSIT_PAYMENT_CANCELLED {
        override fun validate(input: PostingInput) = requireBuyer(input)
        override fun postings(input: PostingInput) = listOf(
            Posting(AccountRef.System(ORDER_PAYMENT_HOLDING), Direction.DEBIT, input.amount),
            Posting(AccountRef.Member(input.buyerId!!), Direction.CREDIT, input.amount),
        )
    },

    /** 결산 정리 분개: 종류([AdjustmentType])가 정한 차변 계정 / 대변 계정, 같은 금액 */
    ADJUSTING_ENTRY {
        override fun validate(input: PostingInput): String? = when {
            input.adjustmentType == null -> "adjustmentType 이 필요합니다."
            AdjustmentType.from(input.adjustmentType) == null ->
                "지원하지 않는 adjustmentType 입니다. (${input.adjustmentType}, 가능: ${AdjustmentType.entries.joinToString { it.name }})"
            else -> null
        }

        override fun postings(input: PostingInput): List<Posting> {
            val type = AdjustmentType.from(input.adjustmentType)!!
            return listOf(
                Posting(AccountRef.System(type.debitCode), Direction.DEBIT, input.amount),
                Posting(AccountRef.System(type.creditCode), Direction.CREDIT, input.amount),
            )
        }
    };

    /** 이 이벤트에 맞지 않는 입력이면 사유, 맞으면 null */
    abstract fun validate(input: PostingInput): String?

    abstract fun postings(input: PostingInput): List<Posting>

    companion object {
        const val ORDINARY_DEPOSIT = "1100"
        const val CARD_RECEIVABLE = "1111"
        const val BANK_TRANSFER_RECEIVABLE = "1120"
        const val MOBILE_RECEIVABLE = "1130"
        const val ORDER_PAYMENT_HOLDING = "2100"
        const val DEPOSIT_RESERVATION = "2110"
        const val FEE_REVENUE = "4100"

        /** 결제완료: 결제수단별 미수금 차변 / 주문결제보관금 대변, 결제 총액 */
        private fun paymentCompleted(receivable: String, amount: Long) = listOf(
            Posting(AccountRef.System(receivable), Direction.DEBIT, amount),
            Posting(AccountRef.System(ORDER_PAYMENT_HOLDING), Direction.CREDIT, amount),
        )

        /** 결제 취소 역분개: 주문결제보관금 차변 / 결제수단별 미수금 대변, 결제 총액 */
        private fun paymentReversed(receivable: String, amount: Long) = listOf(
            Posting(AccountRef.System(ORDER_PAYMENT_HOLDING), Direction.DEBIT, amount),
            Posting(AccountRef.System(receivable), Direction.CREDIT, amount),
        )

        private fun requireBuyer(input: PostingInput): String? = if (input.buyerId == null) "buyerId 가 필요합니다." else null

        fun from(value: String): LedgerEventType? = entries.firstOrNull { it.name == value }
    }
}
