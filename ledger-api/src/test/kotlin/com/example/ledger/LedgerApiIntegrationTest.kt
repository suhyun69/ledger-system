package com.example.ledger

import com.example.ledger.support.TestcontainersConfig
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig::class)
class LedgerApiIntegrationTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val jdbcTemplate: JdbcTemplate,
) : FunSpec({

    val seq = AtomicLong(1_000)

    fun body(eventId: String, referenceId: String = "order:1", amount: Long = 10_000, eventType: String = "CREDIT_CARD_PAYMENT_COMPLETED") =
        """{"eventType":"$eventType","eventId":"$eventId","referenceId":"$referenceId","effectiveAt":"2026-12-11T10:00:00+09:00","amount":$amount}"""

    fun post(json: String) = mockMvc.post("/api/v1/ledger/transactions") {
        contentType = MediaType.APPLICATION_JSON
        content = json
    }

    fun count(sql: String, vararg args: Any) = jdbcTemplate.queryForObject(sql, Long::class.java, *args)

    test("신용카드 결제완료 → 거래 1건 + 분개 2건 (1111 차변 / 2100 대변, 결제금액)") {
        val eventId = "order_history:${seq.incrementAndGet()}"
        val response = post(body(eventId, "order:7", 10_000)).andExpect {
            status { isCreated() }
            jsonPath("$.eventType") { value("CREDIT_CARD_PAYMENT_COMPLETED") }
            jsonPath("$.eventId") { value(eventId) }
            jsonPath("$.referenceId") { value("order:7") }
            jsonPath("$.entries.length()") { value(2) }
            jsonPath("$.entries[0].accountCode") { value("1111") }
            jsonPath("$.entries[0].direction") { value("DEBIT") }
            jsonPath("$.entries[0].amount") { value(10_000) }
            jsonPath("$.entries[1].accountCode") { value("2100") }
            jsonPath("$.entries[1].direction") { value("CREDIT") }
            jsonPath("$.entries[1].amount") { value(10_000) }
        }.andReturn().response.contentAsString
        val transactionId = jsonMapper.readTree(response)["transactionId"].asLong()

        // effective_at 은 요청 값 그대로, recorded_at 은 DB NOW()
        jdbcTemplate.queryForMap(
            "SELECT effective_at = TIMESTAMPTZ '2026-12-11T01:00:00Z' AS same, recorded_at > effective_at AS later FROM ledger_transactions WHERE transaction_id = ?",
            transactionId,
        ).let {
            it["same"] shouldBe true
            it["later"] shouldBe true
        }
        count(
            "SELECT SUM(CASE direction WHEN 'DEBIT' THEN amount ELSE -amount END) FROM ledger_entries WHERE transaction_id = ?",
            transactionId,
        ) shouldBe 0
    }

    test("같은 (eventType, eventId) 재전송 → 200, 같은 거래를 돌려주고 새로 쓰지 않는다") {
        val eventId = "order_history:${seq.incrementAndGet()}"
        val first = jsonMapper.readTree(post(body(eventId)).andExpect { status { isCreated() } }.andReturn().response.contentAsString)
        post(body(eventId)).andExpect {
            status { isOk() }
            jsonPath("$.transactionId") { value(first["transactionId"].asLong()) }
        }
        count("SELECT count(*) FROM ledger_transactions WHERE event_id = ?", eventId) shouldBe 1
        count(
            "SELECT count(*) FROM ledger_entries e JOIN ledger_transactions t USING (transaction_id) WHERE t.event_id = ?",
            eventId,
        ) shouldBe 2
    }

    test("같은 이벤트를 동시에 10번 보내도 거래 1건, 분개 2건") {
        val eventId = "order_history:${seq.incrementAndGet()}"
        val pool = Executors.newFixedThreadPool(10)
        val statuses = try {
            pool.invokeAll((1..10).map { Callable { post(body(eventId)).andReturn().response.status } }).map { it.get() }
        } finally {
            pool.shutdown()
        }
        statuses.count { it == 201 } shouldBe 1
        statuses.count { it == 200 } shouldBe 9
        count("SELECT count(*) FROM ledger_transactions WHERE event_id = ?", eventId) shouldBe 1
        count(
            "SELECT count(*) FROM ledger_entries e JOIN ledger_transactions t USING (transaction_id) WHERE t.event_id = ?",
            eventId,
        ) shouldBe 2
    }

    test("지원하지 않는 eventType → 400, 아무것도 쓰지 않는다") {
        val before = count("SELECT count(*) FROM ledger_transactions")
        post(body("order_history:x", eventType = "UNKNOWN")).andExpect {
            status { isBadRequest() }
            jsonPath("$.message") { value("지원하지 않는 event_type 입니다. (UNKNOWN)") }
        }
        count("SELECT count(*) FROM ledger_transactions") shouldBe before
    }

    test("금액 0 이하·필수값 누락 → 400") {
        post(body("order_history:y", amount = 0)).andExpect {
            status { isBadRequest() }
            jsonPath("$.message") { value(org.hamcrest.Matchers.startsWith("amount:")) } // 문구는 로케일에 따라 다르다
        }
        post("""{"eventType":"CREDIT_CARD_PAYMENT_COMPLETED","amount":1}""").andExpect { status { isBadRequest() } }
    }

    test("referenceId 로 거래 목록 조회 (분개 포함)") {
        val reference = "order:${seq.incrementAndGet()}"
        post(body("order_history:${seq.incrementAndGet()}", reference, 5_000)).andExpect { status { isCreated() } }
        mockMvc.get("/api/v1/ledger/transactions") { param("referenceId", reference) }.andExpect {
            status { isOk() }
            jsonPath("$.totalElements") { value(1) }
            jsonPath("$.content[0].referenceId") { value(reference) }
            jsonPath("$.content[0].entries.length()") { value(2) }
        }
        mockMvc.get("/api/v1/ledger/transactions/999999").andExpect { status { isNotFound() } }
    }

    test("계정별 잔액: 1111 은 차변 - 대변, 2100 은 대변 - 차변. 두 잔액이 같다") {
        post(body("order_history:${seq.incrementAndGet()}", amount = 3_000)).andExpect { status { isCreated() } }
        val accounts = jsonMapper.readTree(mockMvc.get("/api/v1/ledger/accounts").andReturn().response.contentAsString)
        val byCode = accounts.associateBy { it["accountCode"].asString() }
        val receivable = byCode.getValue("1111")
        val deposit = byCode.getValue("2100")
        receivable["normalBalance"].asString() shouldBe "DEBIT"
        deposit["normalBalance"].asString() shouldBe "CREDIT"
        receivable["balance"].asLong() shouldBe receivable["debitTotal"].asLong()
        deposit["balance"].asLong() shouldBe receivable["balance"].asLong()
    }
})
