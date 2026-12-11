package com.example.order.client.member

import feign.RetryableException
import feign.Retryer
import io.micrometer.core.instrument.Counter

/**
 * [Retryer.Default] 에 위임하면서 재시도할 때마다 `member.client.retry` 카운터를 올린다.
 * Feign 은 요청마다 [clone] 으로 새 인스턴스를 만들어 시도 횟수를 센다.
 */
class CountingRetryer(
    private val period: Long,
    private val maxPeriod: Long,
    private val maxAttempts: Int,
    private val retryCounter: Counter,
) : Retryer {

    private val delegate = Retryer.Default(period, maxPeriod, maxAttempts)

    override fun continueOrPropagate(e: RetryableException) {
        delegate.continueOrPropagate(e) // 더 시도할 수 없으면 여기서 e 를 다시 던진다
        retryCounter.increment()
    }

    override fun clone(): Retryer = CountingRetryer(period, maxPeriod, maxAttempts, retryCounter)
}
