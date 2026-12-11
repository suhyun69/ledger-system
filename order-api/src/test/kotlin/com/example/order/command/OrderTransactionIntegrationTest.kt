package com.example.order.command

import com.example.order.command.application.OrderCommandService
import com.example.order.command.domain.OrderStatus
import com.example.order.command.domain.PayMethod
import com.example.order.common.exception.InvalidOrderStatusTransitionException
import com.example.order.support.MemberServiceStub
import com.example.order.support.MemberServiceStubConfig
import com.example.order.support.TestcontainersConfig
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.orm.ObjectOptimisticLockingFailureException
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/** orders 와 order_histories 가 하나의 트랜잭션으로 묶여 있는지 실제 DB 로 확인한다. */
@SpringBootTest
@Import(TestcontainersConfig::class, MemberServiceStubConfig::class)
class OrderTransactionIntegrationTest(
    private val service: OrderCommandService,
    private val stub: MemberServiceStub,
    private val jdbcTemplate: JdbcTemplate,
) : FunSpec({

    fun ordersOf(buyerId: Long) =
        jdbcTemplate.queryForObject("SELECT count(*) FROM orders WHERE buyer_id = ?", Long::class.java, buyerId)

    fun historiesOf(orderNo: Long) =
        jdbcTemplate.queryForList("SELECT from_status, to_status FROM order_histories WHERE order_no = ? ORDER BY id", orderNo)

    beforeTest {
        stub.reset()
        stub.memberExists(2000)
    }

    test("생성 이력 INSERT 가 실패하면 orders 도 남지 않는다") {
        val buyerId = 999_001L
        // 이 구매자의 이력 INSERT 만 DB 에서 실패하게 만든다
        jdbcTemplate.execute("ALTER TABLE order_histories ADD CONSTRAINT ck_test_reject CHECK (changed_by <> $buyerId)")
        try {
            shouldThrowAny { service.create(buyerId, 2000, PayMethod.CARD, 10_000) }
        } finally {
            jdbcTemplate.execute("ALTER TABLE order_histories DROP CONSTRAINT ck_test_reject")
        }

        ordersOf(buyerId) shouldBe 0
    }

    test("상태 변경 이력 INSERT 가 실패하면 주문 상태도 그대로다") {
        val orderNo = service.create(999_002, 2000, PayMethod.CARD, 10_000).orderNo

        // reason 은 varchar(255). API 검증을 거치지 않고 서비스에 직접 넣어 DB 에서 실패시킨다.
        shouldThrowAny { service.changeStatus(orderNo, 999_002, OrderStatus.PAID, "x".repeat(300)) }

        jdbcTemplate.queryForObject("SELECT status FROM orders WHERE no = ?", String::class.java, orderNo) shouldBe "CREATED"
        historiesOf(orderNo) shouldHaveSize 1
    }

    test("상태 변경이 성공하면 주문 상태와 이력이 함께 반영된다") {
        val orderNo = service.create(999_003, 2000, PayMethod.CARD, 10_000).orderNo
        service.changeStatus(orderNo, 999_003, OrderStatus.PAID, null)

        jdbcTemplate.queryForObject("SELECT status FROM orders WHERE no = ?", String::class.java, orderNo) shouldBe "PAID"
        historiesOf(orderNo).map { it["from_status"] to it["to_status"] } shouldBe listOf(null to "CREATED", "CREATED" to "PAID")
    }

    test("같은 주문을 동시에 바꾸면 하나만 성공하고 이력도 하나만 남는다") {
        val orderNo = service.create(999_004, 2000, PayMethod.CARD, 10_000).orderNo
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val tasks = listOf(OrderStatus.PAID, OrderStatus.CANCELLED).map { to ->
            pool.submit(Callable { start.await(); runCatching { service.changeStatus(orderNo, 999_004, to, null) } })
        }
        start.countDown()
        val results = tasks.map { it.get() }
        pool.shutdown()

        results.count { it.isSuccess } shouldBe 1
        // 늦게 온 쪽은 버전 충돌이거나, 먼저 커밋된 상태를 읽고 전이 불가로 실패한다
        results.single { it.isFailure }.exceptionOrNull()!!.let {
            (it is ObjectOptimisticLockingFailureException || it is InvalidOrderStatusTransitionException) shouldBe true
        }
        historiesOf(orderNo) shouldHaveSize 2
    }
})
