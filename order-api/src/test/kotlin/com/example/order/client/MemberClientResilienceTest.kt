package com.example.order.client

import com.example.order.client.member.MemberClient
import com.example.order.client.member.MemberNotFoundException
import com.example.order.common.exception.MemberServiceUnavailableException
import com.example.order.support.MemberServiceStub
import com.example.order.support.MemberServiceStub.Companion.delayed
import com.example.order.support.MemberServiceStub.Companion.json
import com.example.order.support.MemberServiceStubConfig
import com.example.order.support.TestcontainersConfig
import com.example.order.support.resetMemberCircuit
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import java.time.Duration

/**
 * 재시도(Feign Retryer)와 서킷브레이커(Resilience4j) 동작.
 * 테스트 설정: 최대 3회 시도, read 타임아웃 300ms, 서킷 window 4 / minimum 2 / 실패율 50% / OPEN 대기 1s / HALF_OPEN 허용 1회.
 */
@SpringBootTest
@Import(TestcontainersConfig::class, MemberServiceStubConfig::class)
class MemberClientResilienceTest(
    private val client: MemberClient,
    private val stub: MemberServiceStub,
    private val circuitBreakerRegistry: CircuitBreakerRegistry,
    private val meterRegistry: MeterRegistry,
) : FunSpec({

    val circuit: () -> CircuitBreaker = { circuitBreakerRegistry.circuitBreaker("member-service") }
    fun retryCount() = meterRegistry.find("member.client.retry").counter()?.count() ?: 0.0

    beforeTest {
        stub.reset()
        circuitBreakerRegistry.resetMemberCircuit()
    }


    test("서킷 설정은 config 의 member-service 인스턴스 값을 쓴다") {
        val config = circuit().circuitBreakerConfig
        config.slidingWindowSize shouldBe 4
        config.minimumNumberOfCalls shouldBe 2
        config.failureRateThreshold shouldBe 50f
    }

    test("503 → 503 → 200 이면 재시도 끝에 성공하고 요청은 3번 간다") {
        stub.enqueue(1, json(503, "{}"), json(503, "{}"))
        stub.memberExists(1)
        val before = retryCount()

        client.getMember(1).id shouldBe 1
        stub.requestsFor(1) shouldBe 3
        (retryCount() - before) shouldBe 2.0
        circuit().metrics.numberOfSuccessfulCalls shouldBe 1
    }

    test("404 면 재시도하지 않고 MemberNotFoundException, 서킷 실패로 세지 않는다") {
        shouldThrow<MemberNotFoundException> { client.getMember(2) }
        shouldThrow<MemberNotFoundException> { client.getMember(2) }
        shouldThrow<MemberNotFoundException> { client.getMember(2) }

        stub.requestsFor(2) shouldBe 3
        circuit().metrics.numberOfFailedCalls shouldBe 0
        circuit().state shouldBe CircuitBreaker.State.CLOSED
    }

    test("read 타임아웃이 계속되면 3번 시도한 뒤 503 예외") {
        stub.respond(3, delayed(Duration.ofSeconds(1)))

        shouldThrow<MemberServiceUnavailableException> { client.getMember(3) }
        stub.requestsFor(3) shouldBe 3
    }

    test("400 같은 그 밖의 오류는 재시도 없이 503 예외") {
        stub.respond(4, json(400, "{}"))

        shouldThrow<MemberServiceUnavailableException> { client.getMember(4) }
        stub.requestsFor(4) shouldBe 1
    }

    test("장애가 이어지면 서킷이 열리고, 열린 동안은 member-api 로 요청이 가지 않는다. 대기 후 성공하면 닫힌다") {
        stub.respond(5, json(503, "{}"))

        repeat(2) { shouldThrow<MemberServiceUnavailableException> { client.getMember(5) } }
        circuit().state shouldBe CircuitBreaker.State.OPEN
        val requestsWhenOpened = stub.requestsFor(5)
        requestsWhenOpened shouldBe 6 // 2건 × 3회 시도

        val rejected = shouldThrow<MemberServiceUnavailableException> { client.getMember(5) }
        rejected.cause.shouldBeInstanceOf<CallNotPermittedException>()
        stub.requestsFor(5) shouldBe requestsWhenOpened

        Thread.sleep(1_200) // wait-duration-in-open-state: 1s
        stub.memberExists(5)
        client.getMember(5).id shouldBe 5
        circuit().state shouldBe CircuitBreaker.State.CLOSED
    }
})
