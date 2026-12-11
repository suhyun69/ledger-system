package com.example.order.command.domain

data class FeeBreakdown(
    /** 수수료를 뺀 금액 (orders.amount) */
    val amount: Long,
    /** 수수료 (orders.fee) */
    val fee: Long,
)

/**
 * 수수료 = 저장 금액(예치금 + 결제 총액)의 10%, 원 미만 버림. 항상 amount + fee == total.
 * 요율이 바뀌어도 기존 주문은 저장된 fee 를 쓰므로 영향이 없다. 요율 변경은 코드 배포로 다룬다.
 */
object FeePolicy {
    const val RATE_PERCENT = 10L

    fun calculate(total: Long): FeeBreakdown {
        require(total > 0) { "결제 금액은 0보다 커야 합니다." }
        // total * 10 은 Long.MAX_VALUE / 10 을 넘으면 넘치므로 나눗셈을 먼저 한다 (양수에서 결과는 같다).
        val fee = total / 100 * RATE_PERCENT + total % 100 * RATE_PERCENT / 100
        return FeeBreakdown(amount = total - fee, fee = fee)
    }
}
