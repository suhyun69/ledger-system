package com.example.order.command

import com.example.order.command.domain.FeeBreakdown
import com.example.order.command.domain.FeePolicy
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll

class FeePolicyTest : FunSpec({

    context("결제 총액의 10% 를 버림한 값이 수수료, 나머지가 amount") {
        withTests(
            10_000L to FeeBreakdown(amount = 9_000, fee = 1_000),
            10_005L to FeeBreakdown(amount = 9_005, fee = 1_000),
            10_009L to FeeBreakdown(amount = 9_009, fee = 1_000),
            10_010L to FeeBreakdown(amount = 9_009, fee = 1_001),
            9L to FeeBreakdown(amount = 9, fee = 0),
            1L to FeeBreakdown(amount = 1, fee = 0),
        ) { (total, expected) ->
            FeePolicy.calculate(total) shouldBe expected
        }
    }

    test("어떤 금액이든 amount + fee == total, fee == floor(total * 10%), amount > 0") {
        checkAll(Arb.long(1L..Long.MAX_VALUE)) { total ->
            val (amount, fee) = FeePolicy.calculate(total)
            amount + fee shouldBe total
            fee shouldBe total.toBigInteger().multiply(10.toBigInteger()).divide(100.toBigInteger()).toLong()
            fee shouldBeGreaterThanOrEqual 0L
            amount shouldBeGreaterThan 0L
        }
    }

    test("0 이하는 거부") {
        shouldThrow<IllegalArgumentException> { FeePolicy.calculate(0) }
        shouldThrow<IllegalArgumentException> { FeePolicy.calculate(-100) }
    }
})
