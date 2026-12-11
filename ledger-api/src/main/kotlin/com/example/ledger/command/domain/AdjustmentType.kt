package com.example.ledger.command.domain

/**
 * 결산 정리 분개 종류와 계정 (ADJUSTING_ENTRY). 차변 [debitCode] / 대변 [creditCode], 같은 금액.
 * 수정 전 시산표에 빠진 발생주의 항목과 가치 변동을 결산 때 추가로 기록한다.
 */
enum class AdjustmentType(val label: String, val debitCode: String, val creditCode: String) {
    /** 발생했지만 아직 못 받은 수익 (예: 배송완료·구매확정 전 주문의 수수료) */
    ACCRUED_REVENUE("미수수익 계상", "1150", "4100"),

    /** 발생했지만 아직 안 낸 비용 (예: 이번 달 PG 수수료, 청구는 다음 달) */
    ACCRUED_EXPENSE("미지급비용 계상", "5100", "2200"),

    /** 비용으로 낸 금액 중 다음 기간 몫 */
    PREPAID_EXPENSE("선급비용 정리", "1160", "5100"),

    /** 수익으로 받은 금액 중 다음 기간 몫 */
    UNEARNED_REVENUE("선수수익 정리", "4100", "2300"),

    /** 미수금 중 못 받을 것으로 보는 금액 */
    BAD_DEBT_ALLOWANCE("대손충당금 설정", "5200", "1119"),
    ;

    companion object {
        fun from(value: String?): AdjustmentType? = entries.firstOrNull { it.name == value }
    }
}
