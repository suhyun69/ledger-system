package com.example.ledger

import com.example.ledger.support.TestcontainersConfig
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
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

    test("계정별 잔액: 1111 은 차변 - 대변, 2100 은 대변 - 차변") {
        post(body("order_history:${seq.incrementAndGet()}", amount = 3_000)).andExpect { status { isCreated() } }
        val accounts = jsonMapper.readTree(mockMvc.get("/api/v1/ledger/accounts").andReturn().response.contentAsString)
        val byCode = accounts.associateBy { it["accountCode"].asString() }
        val receivable = byCode.getValue("1111")
        val deposit = byCode.getValue("2100")
        receivable["normalBalance"].asString() shouldBe "DEBIT"
        deposit["normalBalance"].asString() shouldBe "CREDIT"
        receivable["balance"].asLong() shouldBe receivable["debitTotal"].asLong() - receivable["creditTotal"].asLong()
        deposit["balance"].asLong() shouldBe deposit["creditTotal"].asLong() - deposit["debitTotal"].asLong()
    }

    context("전기 (ledger_balances)") {
        /** 잔액 행이 분개를 다시 더한 값과 다른 계정 (없어야 한다) */
        fun mismatchedAccounts(): List<Map<String, Any?>> = jdbcTemplate.queryForList(
            """
            SELECT a.account_code, b.debit_total, b.credit_total, b.balance, s.debit, s.credit
            FROM ledger_accounts a
            JOIN ledger_balances b ON b.account_id = a.account_id
            CROSS JOIN LATERAL (
                SELECT COALESCE(SUM(amount) FILTER (WHERE direction = 'DEBIT'), 0)  AS debit,
                       COALESCE(SUM(amount) FILTER (WHERE direction = 'CREDIT'), 0) AS credit
                FROM ledger_entries e WHERE e.account_id = a.account_id
            ) s
            WHERE b.debit_total <> s.debit OR b.credit_total <> s.credit
               OR b.balance <> CASE a.normal_balance WHEN 'DEBIT' THEN s.debit - s.credit ELSE s.credit - s.debit END
            """,
        )

        fun balanceOf(code: String) = jdbcTemplate.queryForMap(
            "SELECT b.debit_total, b.credit_total, b.balance, b.version FROM ledger_balances b JOIN ledger_accounts a USING (account_id) WHERE a.account_code = ?",
            code,
        ).mapValues { (it.value as Number).toLong() }

        test("거래를 기록하면 계정별 잔액에 전기된다. 다시 보낸 같은 이벤트는 전기하지 않는다") {
            val before1111 = balanceOf("1111")
            val before2100 = balanceOf("2100")
            val eventId = "order_history:${seq.incrementAndGet()}"
            post(body(eventId, amount = 4_000)).andExpect { status { isCreated() } }
            post(body(eventId, amount = 4_000)).andExpect { status { isOk() } }

            balanceOf("1111") shouldBe mapOf(
                "debit_total" to before1111.getValue("debit_total") + 4_000,
                "credit_total" to before1111.getValue("credit_total"),
                "balance" to before1111.getValue("balance") + 4_000,
                "version" to before1111.getValue("version") + 1,
            )
            balanceOf("2100").getValue("balance") shouldBe before2100.getValue("balance") + 4_000
            mismatchedAccounts() shouldBe emptyList()
        }

        test("동시에 20건을 기록해도 잔액이 정확하다 (원자적 UPDATE)") {
            val before = balanceOf("2100")
            val pool = Executors.newFixedThreadPool(10)
            val statuses = try {
                pool.invokeAll((1..20).map {
                    Callable { post(body("order_history:${seq.incrementAndGet()}", amount = 1_000)).andReturn().response.status }
                }).map { it.get() }
            } finally {
                pool.shutdown()
            }
            statuses.all { it == 201 } shouldBe true
            val after = balanceOf("2100")
            after.getValue("credit_total") shouldBe before.getValue("credit_total") + 20_000
            after.getValue("version") shouldBe before.getValue("version") + 20
            mismatchedAccounts() shouldBe emptyList()
        }

        test("새 회원 계정은 0원 잔액 행과 함께 만들어진다") {
            val memberId = seq.incrementAndGet()
            val accountId = jsonMapper.readTree(
                mockMvc.put("/api/v1/ledger/accounts/members/$memberId").andReturn().response.contentAsString,
            )["accountId"].asLong()
            jdbcTemplate.queryForObject("SELECT balance FROM ledger_balances WHERE account_id = ?", Long::class.java, accountId) shouldBe 0
        }

        test("잔액 행이 없으면 500 이고 거래·분개도 남지 않는다 (같은 트랜잭션)") {
            val buyerId = seq.incrementAndGet()
            val accountId = jsonMapper.readTree(
                mockMvc.put("/api/v1/ledger/accounts/members/$buyerId").andReturn().response.contentAsString,
            )["accountId"].asLong()
            jdbcTemplate.update("DELETE FROM ledger_balances WHERE account_id = ?", accountId)
            val before2100 = balanceOf("2100")
            val eventId = "order_history:${seq.incrementAndGet()}"

            post(
                """{"eventType":"BANK_TRANSFER_PAYMENT_CANCELLED","eventId":"$eventId","referenceId":"order:1","effectiveAt":"2026-12-11T10:00:00+09:00","amount":5000,"buyerId":$buyerId}""",
            ).andExpect { status { isInternalServerError() } }

            count("SELECT count(*) FROM ledger_transactions WHERE event_id = ?", eventId) shouldBe 0
            count("SELECT count(*) FROM ledger_entries WHERE account_id = ?", accountId) shouldBe 0
            balanceOf("2100") shouldBe before2100
            jdbcTemplate.update("INSERT INTO ledger_balances (account_id) VALUES (?)", accountId) // 다른 테스트를 위해 되돌린다
        }

        test("계정 단건과 계정별 원장(최신순), 없는 계정은 404") {
            val eventId = "order_history:${seq.incrementAndGet()}"
            post(body(eventId, amount = 2_500)).andExpect { status { isCreated() } }
            val accountId = jdbcTemplate.queryForObject("SELECT account_id FROM ledger_accounts WHERE account_code = '1111'", Long::class.java)!!

            mockMvc.get("/api/v1/ledger/accounts/$accountId").andExpect {
                status { isOk() }
                jsonPath("$.accountName") { value("카드 매출채권") }
                jsonPath("$.balance") { value(balanceOf("1111").getValue("balance")) }
                jsonPath("$.updatedAt") { exists() }
            }
            mockMvc.get("/api/v1/ledger/accounts/$accountId/entries?size=1").andExpect {
                status { isOk() }
                jsonPath("$.size") { value(1) }
                jsonPath("$.content.length()") { value(1) }
                jsonPath("$.content[0].eventType") { value("CREDIT_CARD_PAYMENT_COMPLETED") }
                jsonPath("$.content[0].referenceId") { value("order:1") }
                jsonPath("$.content[0].direction") { value("DEBIT") }
                jsonPath("$.content[0].amount") { value(2_500) }
                jsonPath("$.totalElements") { value(count("SELECT count(*) FROM ledger_entries WHERE account_id = ?", accountId)!!) }
            }
            mockMvc.get("/api/v1/ledger/accounts/999999").andExpect { status { isNotFound() } }
            mockMvc.get("/api/v1/ledger/accounts/999999/entries").andExpect { status { isNotFound() } }
        }
    }

    context("회원 계정") {
        test("처음 PUT 은 201 로 회원 예치금 계정(부채, 코드 10000 이상)을 만들고, 다시 PUT 하면 200 으로 같은 계정") {
            val memberId = seq.incrementAndGet()
            val first = jsonMapper.readTree(
                mockMvc.put("/api/v1/ledger/accounts/members/$memberId").andExpect {
                    status { isCreated() }
                    jsonPath("$.accountType") { value("LIABILITY") }
                    jsonPath("$.normalBalance") { value("CREDIT") }
                    jsonPath("$.ownerType") { value("MEMBER") }
                    jsonPath("$.ownerId") { value(memberId) }
                    jsonPath("$.balance") { value(0) }
                }.andReturn().response.contentAsString,
            )
            first["accountCode"].asString().toLong() shouldBeGreaterThanOrEqual 10_000
            mockMvc.put("/api/v1/ledger/accounts/members/$memberId").andExpect {
                status { isOk() }
                jsonPath("$.accountId") { value(first["accountId"].asLong()) }
            }
            mockMvc.get("/api/v1/ledger/accounts/members/$memberId").andExpect { status { isOk() } }
            mockMvc.get("/api/v1/ledger/accounts/members/987654321").andExpect { status { isNotFound() } }
        }

        test("같은 회원 계정을 동시에 10번 만들어도 하나") {
            val memberId = seq.incrementAndGet()
            val pool = Executors.newFixedThreadPool(10)
            val statuses = try {
                pool.invokeAll((1..10).map { Callable { mockMvc.put("/api/v1/ledger/accounts/members/$memberId").andReturn().response.status } })
                    .map { it.get() }
            } finally {
                pool.shutdown()
            }
            statuses.count { it == 201 } shouldBe 1
            count("SELECT count(*) FROM ledger_accounts WHERE owner_type = 'MEMBER' AND owner_id = ?", memberId) shouldBe 1
        }
    }

    context("구매확정") {
        fun confirm(eventId: String, sellerId: Long, amount: Long = 10_000, fee: Long = 1_000) = post(
            """{"eventType":"PURCHASE_CONFIRMED","eventId":"$eventId","referenceId":"order:1","effectiveAt":"2026-12-11T10:00:00+09:00","amount":$amount,"fee":$fee,"sellerId":$sellerId}""",
        )

        test("2100 차변 총액 / 회원 예치금 대변 총액-수수료 / 4100 대변 수수료. 판매자 계정이 없으면 만든다") {
            val sellerId = seq.incrementAndGet()
            count("SELECT count(*) FROM ledger_accounts WHERE owner_type = 'MEMBER' AND owner_id = ?", sellerId) shouldBe 0

            confirm("order_history:${seq.incrementAndGet()}", sellerId).andExpect {
                status { isCreated() }
                jsonPath("$.entries.length()") { value(3) }
                jsonPath("$.entries[0].accountCode") { value("2100") }
                jsonPath("$.entries[0].direction") { value("DEBIT") }
                jsonPath("$.entries[0].amount") { value(10_000) }
                jsonPath("$.entries[1].accountName") { value("회원 예치금 (회원 #$sellerId)") }
                jsonPath("$.entries[1].direction") { value("CREDIT") }
                jsonPath("$.entries[1].amount") { value(9_000) }
                jsonPath("$.entries[2].accountCode") { value("4100") }
                jsonPath("$.entries[2].accountName") { value("판매수수료 수익") }
                jsonPath("$.entries[2].amount") { value(1_000) }
            }
            mockMvc.get("/api/v1/ledger/accounts/members/$sellerId").andExpect {
                status { isOk() }
                jsonPath("$.balance") { value(9_000) }
            }
        }

        test("sellerId·fee 가 없거나 fee 가 총액 이상이면 400") {
            val bad = """{"eventType":"PURCHASE_CONFIRMED","eventId":"order_history:z","referenceId":"order:1","effectiveAt":"2026-12-11T10:00:00+09:00","amount":10000}"""
            post(bad).andExpect {
                status { isBadRequest() }
                jsonPath("$.message") { value("sellerId 가 필요합니다.") }
            }
            confirm("order_history:z", sellerId = 1, fee = 10_000).andExpect { status { isBadRequest() } }
        }
    }

    test("계좌이체 결제완료 → 1120 차변 / 2100 대변, 휴대폰 결제완료 → 1130 차변 / 2100 대변") {
        post(body("order_history:bt", eventType = "BANK_TRANSFER_PAYMENT_COMPLETED", amount = 7_000)).andExpect {
            status { isCreated() }
            jsonPath("$.entries[0].accountCode") { value("1120") }
            jsonPath("$.entries[0].direction") { value("DEBIT") }
            jsonPath("$.entries[1].accountCode") { value("2100") }
            jsonPath("$.entries[1].amount") { value(7_000) }
        }
        post(body("order_history:mo", eventType = "MOBILE_PAYMENT_COMPLETED", amount = 3_000)).andExpect {
            status { isCreated() }
            jsonPath("$.entries[0].accountCode") { value("1130") }
            jsonPath("$.entries[1].accountCode") { value("2100") }
        }
    }

    test("결제 후 취소: 카드는 1111 역분개, 계좌이체는 구매자 회원 예치금(없으면 생성)에 환불 미지급금") {
        post(body("order_history:cc", eventType = "CREDIT_CARD_PAYMENT_CANCELLED", amount = 10_000)).andExpect {
            status { isCreated() }
            jsonPath("$.entries[0].accountCode") { value("2100") }
            jsonPath("$.entries[0].direction") { value("DEBIT") }
            jsonPath("$.entries[1].accountCode") { value("1111") }
            jsonPath("$.entries[1].direction") { value("CREDIT") }
        }

        val buyerId = 70_001L
        val transfer = """{"eventType":"BANK_TRANSFER_PAYMENT_CANCELLED","eventId":"order_history:bc","referenceId":"order:1","effectiveAt":"2026-12-11T10:00:00+09:00","amount":7000,"buyerId":$buyerId}"""
        post(transfer).andExpect {
            status { isCreated() }
            jsonPath("$.entries[0].accountCode") { value("2100") }
            jsonPath("$.entries[1].accountName") { value("회원 예치금 (회원 #$buyerId)") }
            jsonPath("$.entries[1].direction") { value("CREDIT") }
            jsonPath("$.entries[1].amount") { value(7_000) }
        }
        mockMvc.get("/api/v1/ledger/accounts/members/$buyerId").andExpect { jsonPath("$.balance") { value(7_000) } }

        post(transfer.replace(",\"buyerId\":$buyerId", "").replace("order_history:bc", "order_history:bc2"))
            .andExpect { status { isBadRequest() } }
    }

    test("예치금 충전: 보통예금 차변 / 회원 예치금 대변, 잔액 전기, 같은 eventId 는 한 번만, memberId 없으면 400") {
        val memberId = 70_002L
        fun balance1100() = jdbcTemplate.queryForObject(
            "SELECT b.balance FROM ledger_balances b JOIN ledger_accounts a USING (account_id) WHERE a.account_code = '1100'",
            Long::class.java,
        )!!
        val before1100 = balance1100()
        val charge = """{"eventType":"DEPOSIT_CHARGED","eventId":"deposit_charge:t1","referenceId":"member:$memberId","effectiveAt":"2026-12-11T10:00:00+09:00","amount":20000,"memberId":$memberId}"""
        post(charge).andExpect {
            status { isCreated() }
            jsonPath("$.entries[0].accountCode") { value("1100") }
            jsonPath("$.entries[0].direction") { value("DEBIT") }
            jsonPath("$.entries[1].accountName") { value("회원 예치금 (회원 #$memberId)") }
            jsonPath("$.entries[1].direction") { value("CREDIT") }
            jsonPath("$.entries[1].amount") { value(20_000) }
        }
        post(charge).andExpect { status { isOk() } }
        mockMvc.get("/api/v1/ledger/accounts/members/$memberId").andExpect { jsonPath("$.balance") { value(20_000) } }
        balance1100() shouldBe before1100 + 20_000

        post(charge.replace(",\"memberId\":$memberId", "").replace("deposit_charge:t1", "deposit_charge:t2"))
            .andExpect { status { isBadRequest() } }
    }

    context("예치금 사용 주문 (예약 → 결제완료 / 예약 해제 / 결제 취소)") {
        fun ev(type: String, eventId: String, amount: Long, buyerId: Long, referenceId: String = "order:900") =
            """{"eventType":"$type","eventId":"$eventId","referenceId":"$referenceId","effectiveAt":"2026-12-11T10:00:00+09:00","amount":$amount,"buyerId":$buyerId}"""
        fun charge(memberId: Long, amount: Long) =
            post("""{"eventType":"DEPOSIT_CHARGED","eventId":"deposit_charge:m$memberId","referenceId":"member:$memberId","effectiveAt":"2026-12-11T10:00:00+09:00","amount":$amount,"memberId":$memberId}""")
                .andExpect { status { isCreated() } }
        fun deposit(memberId: Long) = count(
            "SELECT b.balance FROM ledger_balances b JOIN ledger_accounts a USING (account_id) WHERE a.owner_type = 'MEMBER' AND a.owner_id = ?",
            memberId,
        )
        fun system(code: String) = count(
            "SELECT b.balance FROM ledger_balances b JOIN ledger_accounts a USING (account_id) WHERE a.account_code = ?", code,
        )

        test("예약 → 결제완료 → 결제 취소: 예치금 → 2110 → 2100 → 예치금") {
            val buyer = 80_001L
            charge(buyer, 10_000)
            val r2110 = system("2110")!!
            val h2100 = system("2100")!!

            post(ev("DEPOSIT_RESERVED", "order:901", 4_000, buyer, "order:901")).andExpect {
                status { isCreated() }
                jsonPath("$.entries[0].accountName") { value("회원 예치금 (회원 #$buyer)") }
                jsonPath("$.entries[0].direction") { value("DEBIT") }
                jsonPath("$.entries[1].accountCode") { value("2110") }
            }
            deposit(buyer) shouldBe 6_000
            system("2110") shouldBe r2110 + 4_000

            post(ev("DEPOSIT_PAYMENT_COMPLETED", "order_history:9011", 4_000, buyer, "order:901")).andExpect { status { isCreated() } }
            system("2110") shouldBe r2110
            system("2100") shouldBe h2100 + 4_000

            post(ev("DEPOSIT_PAYMENT_CANCELLED", "order_history:9012", 4_000, buyer, "order:901")).andExpect { status { isCreated() } }
            system("2100") shouldBe h2100
            deposit(buyer) shouldBe 10_000
        }

        test("예약 해제 (결제 전 취소): 2110 → 예치금") {
            val buyer = 80_002L
            charge(buyer, 5_000)
            post(ev("DEPOSIT_RESERVED", "order:902", 5_000, buyer, "order:902")).andExpect { status { isCreated() } }
            deposit(buyer) shouldBe 0
            post(ev("DEPOSIT_RESERVATION_RELEASED", "order_history:9021", 5_000, buyer, "order:902")).andExpect { status { isCreated() } }
            deposit(buyer) shouldBe 5_000
        }

        test("예치금이 모자라면 409, 거래·분개·잔액 모두 그대로. 계정이 없던 회원도 409") {
            val buyer = 80_003L
            charge(buyer, 3_000)
            val before = count("SELECT count(*) FROM ledger_transactions")
            val r2110 = system("2110")
            post(ev("DEPOSIT_RESERVED", "order:903", 3_001, buyer, "order:903")).andExpect {
                status { isConflict() }
                jsonPath("$.message") { value(org.hamcrest.Matchers.startsWith("예치금 잔액이 부족합니다. (잔액 3000원, 사용 3001원")) }
            }
            count("SELECT count(*) FROM ledger_transactions") shouldBe before
            deposit(buyer) shouldBe 3_000
            system("2110") shouldBe r2110

            post(ev("DEPOSIT_RESERVED", "order:904", 1, 80_099L, "order:904")).andExpect { status { isConflict() } }
            post(ev("DEPOSIT_RESERVED", "order:905", 1, 80_098L, "order:905").replace(",\"buyerId\":80098", ""))
                .andExpect { status { isBadRequest() } }
        }

        test("같은 예치금으로 동시에 10건 예약해도 잔액만큼만 성공한다 (음수 없음)") {
            val buyer = 80_004L
            charge(buyer, 3_000)
            val pool = Executors.newFixedThreadPool(10)
            val statuses = try {
                pool.invokeAll(
                    (1..10).map { i -> Callable { post(ev("DEPOSIT_RESERVED", "order:94$i", 1_000, buyer, "order:94$i")).andReturn().response.status } },
                ).map { it.get() }
            } finally {
                pool.shutdown()
            }
            statuses.count { it == 201 } shouldBe 3
            statuses.count { it == 409 } shouldBe 7
            deposit(buyer) shouldBe 0
        }
    }

    context("결산 정리 분개와 수정 전·후 시산표") {
        fun adjust(eventId: String, type: String, amount: Long, memo: String? = null) = post(
            """{"eventType":"ADJUSTING_ENTRY","eventId":"$eventId","referenceId":"adjustment:$type","effectiveAt":"2026-12-31T23:59:00+09:00","amount":$amount,"adjustmentType":"$type"${memo?.let { ",\"memo\":\"$it\"" } ?: ""}}""",
        )
        fun trial(adjusted: Boolean): Map<String, Map<String, Long>> {
            val body = mockMvc.get("/api/v1/ledger/trial-balance?adjusted=$adjusted").andExpect { status { isOk() } }
                .andReturn().response.contentAsString
            return jsonMapper.readTree(body).associate { node ->
                node["accountCode"].asString() to listOf("debitTotal", "creditTotal", "balance").associateWith { node[it].asLong() }
            }
        }

        test("종류별 계정으로 기록하고 메모를 남긴다. 모르는 종류는 400") {
            adjust("adjustment:t1", "ACCRUED_EXPENSE", 1_500, "12월 PG 수수료").andExpect {
                status { isCreated() }
                jsonPath("$.eventType") { value("ADJUSTING_ENTRY") }
                jsonPath("$.memo") { value("12월 PG 수수료") }
                jsonPath("$.entries[0].accountCode") { value("5100") }
                jsonPath("$.entries[0].direction") { value("DEBIT") }
                jsonPath("$.entries[1].accountCode") { value("2200") }
                jsonPath("$.entries[1].amount") { value(1_500) }
            }
            adjust("adjustment:t2", "DEPRECIATION", 100).andExpect { status { isBadRequest() } }
            mockMvc.get("/api/v1/ledger/transactions?eventType=ADJUSTING_ENTRY&size=100").andExpect {
                jsonPath("$.content[0].eventId") { value("adjustment:t1") }
                jsonPath("$.content[*].eventType") { value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.`is`("ADJUSTING_ENTRY"))) }
            }
        }

        test("수정 전 시산표는 정리 분개를 뺀 잔액, 수정 후는 지금 잔액. 둘 다 차변 합 = 대변 합") {
            adjust("adjustment:t3", "ACCRUED_REVENUE", 2_000).andExpect { status { isCreated() } }
            adjust("adjustment:t4", "BAD_DEBT_ALLOWANCE", 700).andExpect { status { isCreated() } }
            val adjustedSum = { code: String, dir: String ->
                count(
                    "SELECT COALESCE(SUM(e.amount), 0) FROM ledger_entries e JOIN ledger_transactions t USING (transaction_id) " +
                        "JOIN ledger_accounts a USING (account_id) WHERE t.event_type = 'ADJUSTING_ENTRY' AND a.account_code = ? AND e.direction = ?",
                    code, dir,
                )!!
            }
            val before = trial(adjusted = false)
            val after = trial(adjusted = true)

            after.getValue("1150").getValue("balance") - before.getValue("1150").getValue("balance") shouldBe adjustedSum("1150", "DEBIT")
            after.getValue("4100").getValue("balance") - before.getValue("4100").getValue("balance") shouldBe
                adjustedSum("4100", "CREDIT") - adjustedSum("4100", "DEBIT")
            after.getValue("1119").getValue("balance") - before.getValue("1119").getValue("balance") shouldBe adjustedSum("1119", "CREDIT")
            before.getValue("1150").getValue("debitTotal") shouldBe 0
            listOf(before, after).forEach { tb ->
                tb.values.sumOf { it.getValue("debitTotal") } shouldBe tb.values.sumOf { it.getValue("creditTotal") }
            }
        }
    }

    test("시스템 계정: 자산·부채·자본·수익·비용") {
        jdbcTemplate.queryForList("SELECT account_code, account_name, account_type, normal_balance FROM ledger_accounts WHERE owner_type IS NULL ORDER BY account_code")
            .map { "${it["account_code"]} ${it["account_name"]} ${it["account_type"]} ${it["normal_balance"]}" } shouldBe listOf(
            "1100 보통예금 ASSET DEBIT",
            "1111 카드 매출채권 ASSET DEBIT",
            "1119 대손충당금 ASSET CREDIT",
            "1120 계좌이체 미수금 ASSET DEBIT",
            "1130 휴대폰 결제 미수금 ASSET DEBIT",
            "1140 선불충전금 관리 자산 ASSET DEBIT",
            "1150 미수수익 ASSET DEBIT",
            "1160 선급비용 ASSET DEBIT",
            "2100 주문결제보관금 LIABILITY CREDIT",
            "2110 예치금 결제 예약금 LIABILITY CREDIT",
            "2200 미지급비용 LIABILITY CREDIT",
            "2300 선수수익 LIABILITY CREDIT",
            "3100 이익잉여금 EQUITY CREDIT",
            "4100 판매수수료 수익 REVENUE CREDIT",
            "5100 지급수수료 EXPENSE DEBIT",
            "5200 대손상각비 EXPENSE DEBIT",
        )
    }
})
