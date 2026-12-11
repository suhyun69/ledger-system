package com.example.order

import com.example.order.common.web.MEMBER_ID_HEADER
import com.example.order.support.MemberServiceStub
import com.example.order.support.MemberServiceStub.Companion.json
import com.example.order.support.MemberServiceStubConfig
import com.example.order.support.TestcontainersConfig
import com.example.order.support.resetMemberCircuit
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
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

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig::class, MemberServiceStubConfig::class)
class OrderApiIntegrationTest(
    private val mockMvc: MockMvc,
    private val jsonMapper: JsonMapper,
    private val stub: MemberServiceStub,
    private val circuitBreakerRegistry: CircuitBreakerRegistry,
    private val jdbcTemplate: JdbcTemplate,
) : FunSpec({

    val buyer = 1001L
    val seller = 2001L
    val stranger = 3001L

    fun create(buyerId: Long = buyer, sellerId: Long = seller, totalAmount: Long = 10_000) =
        mockMvc.post("/api/v1/orders") {
            header(MEMBER_ID_HEADER, buyerId)
            contentType = MediaType.APPLICATION_JSON
            content = """{"sellerId":$sellerId,"payMethod":"CARD","totalAmount":$totalAmount}"""
        }

    fun createdOrderNo(buyerId: Long = buyer, sellerId: Long = seller): Long =
        jsonMapper.readTree(create(buyerId, sellerId).andReturn().response.contentAsString)["orderNo"].asLong()

    fun change(orderNo: Long, memberId: Long, status: String, reason: String? = null) =
        mockMvc.post("/api/v1/orders/$orderNo/status") {
            header(MEMBER_ID_HEADER, memberId)
            contentType = MediaType.APPLICATION_JSON
            content = if (reason == null) """{"status":"$status"}""" else """{"status":"$status","reason":"$reason"}"""
        }

    fun countRows(table: String, column: String, value: Long) =
        jdbcTemplate.queryForObject("SELECT count(*) FROM $table WHERE $column = ?", Long::class.java, value)

    beforeTest {
        stub.reset()
        stub.memberExists(seller)
        stub.memberExists(buyer)
        circuitBreakerRegistry.resetMemberCircuit()
    }

    test("10,000원 주문 → amount 9,000 / fee 1,000 저장, 조회 totalAmount 10,000") {
        val body = create().andExpect {
            status { isCreated() }
            jsonPath("$.orderNo") { exists() }
            jsonPath("$.totalAmount") { value(10_000) }
            jsonPath("$.amount") { value(9_000) }
            jsonPath("$.fee") { value(1_000) }
        }.andReturn().response.contentAsString
        val orderNo = jsonMapper.readTree(body)["orderNo"].asLong()

        jdbcTemplate.queryForMap("SELECT amount, fee FROM orders WHERE no = ?", orderNo).let {
            (it["amount"] as Number).toLong() shouldBe 9_000
            (it["fee"] as Number).toLong() shouldBe 1_000
        }

        mockMvc.get("/api/v1/orders/$orderNo") { header(MEMBER_ID_HEADER, seller) }.andExpect {
            status { isOk() }
            jsonPath("$.buyerId") { value(buyer) }
            jsonPath("$.sellerId") { value(seller) }
            jsonPath("$.amount") { value(9_000) }
            jsonPath("$.fee") { value(1_000) }
            jsonPath("$.totalAmount") { value(10_000) }
            jsonPath("$.status") { value("CREATED") }
        }
    }

    context("예치금 사용 금액") {
        fun createWith(totalAmount: Long, depositAmount: String) = mockMvc.post("/api/v1/orders") {
            header(MEMBER_ID_HEADER, buyer)
            contentType = MediaType.APPLICATION_JSON
            content = """{"sellerId":$seller,"payMethod":"CARD","totalAmount":$totalAmount$depositAmount}"""
        }

        test("저장 금액 = 예치금 + 결제 총액, 수수료 = 저장 금액의 10%, amount = 저장 금액 - 수수료") {
            val body = createWith(6_000, ""","depositAmount":4000""").andExpect {
                status { isCreated() }
                jsonPath("$.depositAmount") { value(4_000) }
                jsonPath("$.paymentAmount") { value(6_000) }
                jsonPath("$.totalAmount") { value(10_000) }
                jsonPath("$.fee") { value(1_000) }
                jsonPath("$.amount") { value(9_000) }
            }.andReturn().response.contentAsString
            val orderNo = jsonMapper.readTree(body)["orderNo"].asLong()
            jdbcTemplate.queryForMap("SELECT amount, fee, deposit_amount FROM orders WHERE no = ?", orderNo)
                .mapValues { (it.value as Number).toLong() } shouldBe mapOf("amount" to 9_000L, "fee" to 1_000L, "deposit_amount" to 4_000L)
            mockMvc.get("/api/v1/orders/$orderNo") { header(MEMBER_ID_HEADER, buyer) }.andExpect {
                jsonPath("$.depositAmount") { value(4_000) }
                jsonPath("$.paymentAmount") { value(6_000) }
                jsonPath("$.totalAmount") { value(10_000) }
            }
        }

        test("예치금이 없으면 0 (결제 총액 = 저장 금액), 전액 예치금(결제 총액 0)도 된다") {
            createWith(10_000, "").andExpect {
                status { isCreated() }
                jsonPath("$.depositAmount") { value(0) }
                jsonPath("$.paymentAmount") { value(10_000) }
                jsonPath("$.totalAmount") { value(10_000) }
            }
            createWith(0, ""","depositAmount":5000""").andExpect {
                status { isCreated() }
                jsonPath("$.paymentAmount") { value(0) }
                jsonPath("$.totalAmount") { value(5_000) }
                jsonPath("$.fee") { value(500) }
            }
        }

        test("음수이거나 합이 0원이면 400") {
            createWith(10_000, ""","depositAmount":-1""").andExpect { status { isBadRequest() } }
            createWith(0, ""","depositAmount":0""").andExpect {
                status { isBadRequest() }
                jsonPath("$.message") { value("결제 총액과 예치금은 0 이상이고, 합(저장 금액)은 1원 이상이어야 합니다. (totalAmount=0, depositAmount=0)") }
            }
        }
    }

    test("생성 → 결제 → 준비 → 배송 → 배송완료 → 구매확정, 이력 6건") {
        val orderNo = createdOrderNo()

        change(orderNo, buyer, "PAID", "카드 결제").andExpect {
            status { isOk() }
            jsonPath("$.status") { value("PAID") }
        }
        change(orderNo, seller, "PREPARING").andExpect { status { isOk() } }
        change(orderNo, seller, "SHIPPING").andExpect { status { isOk() } }
        change(orderNo, seller, "DELIVERED").andExpect { status { isOk() } }
        change(orderNo, buyer, "CONFIRMED").andExpect { status { isOk() } }

        mockMvc.get("/api/v1/orders/$orderNo/histories") { header(MEMBER_ID_HEADER, buyer) }.andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(6) }
            jsonPath("$[0].fromStatus") { value(null) }
            jsonPath("$[0].toStatus") { value("CREATED") }
            jsonPath("$[0].changedBy") { value(buyer) }
            jsonPath("$[1].fromStatus") { value("CREATED") }
            jsonPath("$[1].toStatus") { value("PAID") }
            jsonPath("$[1].reason") { value("카드 결제") }
            jsonPath("$[2].changedBy") { value(seller) }
            jsonPath("$[5].toStatus") { value("CONFIRMED") }
        }
    }

    test("권한과 전이 규칙: 판매자가 결제 403, 되돌리기 409, 제3자 403") {
        val orderNo = createdOrderNo()

        change(orderNo, seller, "PAID").andExpect { status { isForbidden() } }
        change(orderNo, stranger, "PAID").andExpect { status { isForbidden() } }
        change(orderNo, buyer, "PAID").andExpect { status { isOk() } }
        change(orderNo, buyer, "CREATED").andExpect {
            status { isConflict() }
            jsonPath("$.status") { value(409) }
        }
        countRows("order_histories", "order_no", orderNo) shouldBe 2
    }

    test("제3자는 주문·이력을 조회할 수 없다 (403), 없는 주문은 404") {
        val orderNo = createdOrderNo()
        mockMvc.get("/api/v1/orders/$orderNo") { header(MEMBER_ID_HEADER, stranger) }.andExpect { status { isForbidden() } }
        mockMvc.get("/api/v1/orders/$orderNo/histories") { header(MEMBER_ID_HEADER, stranger) }.andExpect { status { isForbidden() } }
        mockMvc.get("/api/v1/orders/${Long.MAX_VALUE}") { header(MEMBER_ID_HEADER, buyer) }.andExpect { status { isNotFound() } }
    }

    test("없는 판매자는 400 이고 두 테이블 모두 행이 없다") {
        val buyerId = 1002L
        create(buyerId = buyerId, sellerId = 9_999).andExpect {
            status { isBadRequest() }
            jsonPath("$.message") { value("판매자를 찾을 수 없습니다. (id=9999)") }
        }
        countRows("orders", "buyer_id", buyerId) shouldBe 0
        countRows("order_histories", "changed_by", buyerId) shouldBe 0
    }

    test("자기 자신에게 주문하면 400") {
        create(buyerId = seller, sellerId = seller).andExpect { status { isBadRequest() } }
    }

    test("member-service 장애로 서킷이 열리면 생성은 503 이고 두 테이블 모두 행이 없다. 조회·상태 변경은 정상") {
        val orderNo = createdOrderNo()
        val buyerId = 1003L
        stub.respond(seller, json(503, "{}"))

        repeat(3) { create(buyerId = buyerId).andExpect { status { isServiceUnavailable() } } }
        circuitBreakerRegistry.circuitBreaker("member-service").state.name shouldBe "OPEN"

        countRows("orders", "buyer_id", buyerId) shouldBe 0
        countRows("order_histories", "changed_by", buyerId) shouldBe 0

        mockMvc.get("/api/v1/orders/$orderNo") { header(MEMBER_ID_HEADER, buyer) }.andExpect { status { isOk() } }
        change(orderNo, buyer, "CANCELLED").andExpect { status { isOk() } }
    }

    test("입력 검증: totalAmount 0, 필드 누락, 잘못된 enum, X-Member-Id 누락은 400") {
        create(totalAmount = 0).andExpect { status { isBadRequest() } }
        mockMvc.post("/api/v1/orders") {
            header(MEMBER_ID_HEADER, buyer)
            contentType = MediaType.APPLICATION_JSON
            content = """{"sellerId":$seller}"""
        }.andExpect { status { isBadRequest() } }
        mockMvc.post("/api/v1/orders") {
            header(MEMBER_ID_HEADER, buyer)
            contentType = MediaType.APPLICATION_JSON
            content = """{"sellerId":$seller,"payMethod":"BITCOIN","totalAmount":1000}"""
        }.andExpect { status { isBadRequest() } }
        mockMvc.post("/api/v1/orders") {
            header(MEMBER_ID_HEADER, buyer)
            contentType = MediaType.APPLICATION_JSON
            content = """{"sellerId":$seller,"payMethod":"VIRTUAL_ACCOUNT","totalAmount":1000}""" // 삭제된 결제수단
        }.andExpect { status { isBadRequest() } }
        mockMvc.post("/api/v1/orders") {
            header(MEMBER_ID_HEADER, buyer)
            contentType = MediaType.APPLICATION_JSON
            content = """{"sellerId":$seller,"payMethod":"POINT","totalAmount":1000}""" // 삭제된 결제수단 (포인트 = 예치금)
        }.andExpect { status { isBadRequest() } }
        mockMvc.post("/api/v1/orders") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"sellerId":$seller,"payMethod":"CARD","totalAmount":1000}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.message") { value("X-Member-Id 헤더가 필요합니다.") }
        }
    }

    test("내 주문 목록: as=BUYER / as=SELLER, 관리자 목록 status 필터와 size 제한") {
        val buyerId = 1004L
        val orderNo = createdOrderNo(buyerId = buyerId)

        mockMvc.get("/api/v1/orders") { header(MEMBER_ID_HEADER, buyerId) }.andExpect {
            status { isOk() }
            jsonPath("$.totalElements") { value(1) }
            jsonPath("$.content[0].no") { value(orderNo) }
        }
        mockMvc.get("/api/v1/orders?as=SELLER") { header(MEMBER_ID_HEADER, buyerId) }.andExpect {
            jsonPath("$.totalElements") { value(0) }
        }
        mockMvc.get("/api/v1/orders?as=SELLER&size=500") { header(MEMBER_ID_HEADER, seller) }.andExpect {
            jsonPath("$.size") { value(100) }
        }
        mockMvc.get("/api/v1/admin/orders?status=CREATED") .andExpect {
            status { isOk() }
            jsonPath("$.content[0].status") { value("CREATED") }
        }
    }

    test("관리자 전체 이력: 최신순, orderNo 포함") {
        val orderNo = createdOrderNo()
        change(orderNo, buyer, "PAID").andExpect { status { isOk() } }

        mockMvc.get("/api/v1/admin/orders/histories?size=1").andExpect {
            status { isOk() }
            jsonPath("$.size") { value(1) }
            jsonPath("$.content[0].orderNo") { value(orderNo) }
            jsonPath("$.content[0].fromStatus") { value("CREATED") }
            jsonPath("$.content[0].toStatus") { value("PAID") }
        }
    }

    test("/v3/api-docs: Order API, 보안 스킴 없음, X-Member-Id 헤더 파라미터, totalAmount 요청 필드") {
        mockMvc.get("/v3/api-docs").andExpect {
            status { isOk() }
            jsonPath("$.info.title") { value("Order API") }
            jsonPath("$.servers[0].url") { value("/") }
            jsonPath("$.components.securitySchemes") { doesNotExist() }
            jsonPath("$.paths['/api/v1/orders'].post.parameters[0].name") { value("X-Member-Id") }
            jsonPath("$.components.schemas.CreateOrderRequest.properties.totalAmount") { exists() }
        }
    }

    fun orderPaidWith(payMethod: String): Long {
        val body = mockMvc.post("/api/v1/orders") {
            header(MEMBER_ID_HEADER, buyer)
            contentType = MediaType.APPLICATION_JSON
            content = """{"sellerId":$seller,"payMethod":"$payMethod","totalAmount":10000}"""
        }.andReturn().response.contentAsString
        return jsonMapper.readTree(body)["orderNo"].asLong()
    }

    context("결제완료·구매확정 → ledger-api 원장 기록") {
        test("카드 주문이 PAID 가 되면 결제완료 이력 id·주문 번호·결제 총액으로 한 번 요청한다") {
            val orderNo = createdOrderNo()
            change(orderNo, buyer, "PAID").andExpect { status { isOk() } }

            val history = jdbcTemplate.queryForMap(
                "SELECT id, created_at FROM order_histories WHERE order_no = ? AND to_status = 'PAID'", orderNo,
            )
            val sent = stub.ledgerRequests().map { jsonMapper.readTree(it) }
            sent.size shouldBe 1
            sent[0]["eventType"].asString() shouldBe "CREDIT_CARD_PAYMENT_COMPLETED"
            sent[0]["eventId"].asString() shouldBe "order_history:${history["id"]}"
            sent[0]["referenceId"].asString() shouldBe "order:$orderNo"
            sent[0]["amount"].asLong() shouldBe 10_000 // 수수료를 포함한 결제 총액
            java.time.OffsetDateTime.parse(sent[0]["effectiveAt"].asString()).toLocalDateTime() shouldBe
                (history["created_at"] as java.sql.Timestamp).toLocalDateTime()
        }

        test("카드 주문을 구매확정하면 구매확정 이력 id·판매자·수수료로 PURCHASE_CONFIRMED 를 요청한다") {
            val orderNo = createdOrderNo()
            change(orderNo, buyer, "PAID").andExpect { status { isOk() } }
            change(orderNo, seller, "PREPARING").andExpect { status { isOk() } }
            change(orderNo, seller, "SHIPPING").andExpect { status { isOk() } }
            change(orderNo, seller, "DELIVERED").andExpect { status { isOk() } }
            change(orderNo, buyer, "CONFIRMED").andExpect { status { isOk() } }

            val historyId = jdbcTemplate.queryForObject(
                "SELECT id FROM order_histories WHERE order_no = ? AND to_status = 'CONFIRMED'", Long::class.java, orderNo,
            )
            val sent = stub.ledgerRequests().map { jsonMapper.readTree(it) }
            sent.map { it["eventType"].asString() } shouldBe listOf("CREDIT_CARD_PAYMENT_COMPLETED", "PURCHASE_CONFIRMED")
            val confirmed = sent[1]
            confirmed["eventId"].asString() shouldBe "order_history:$historyId"
            confirmed["referenceId"].asString() shouldBe "order:$orderNo"
            confirmed["amount"].asLong() shouldBe 10_000
            confirmed["fee"].asLong() shouldBe 1_000
            confirmed["sellerId"].asLong() shouldBe seller
        }

        test("계좌이체는 BANK_TRANSFER_PAYMENT_COMPLETED, 휴대폰은 MOBILE_PAYMENT_COMPLETED 로 요청한다") {
            val transferOrder = orderPaidWith("BANK_TRANSFER")
            change(transferOrder, buyer, "PAID").andExpect { status { isOk() } }
            val mobileOrder = orderPaidWith("MOBILE")
            change(mobileOrder, buyer, "PAID").andExpect { status { isOk() } }

            val sent = stub.ledgerRequests().map { jsonMapper.readTree(it) }
            sent.map { it["eventType"].asString() to it["referenceId"].asString() } shouldBe listOf(
                "BANK_TRANSFER_PAYMENT_COMPLETED" to "order:$transferOrder",
                "MOBILE_PAYMENT_COMPLETED" to "order:$mobileOrder",
            )
        }

        test("결제 후 취소: 카드·휴대폰·계좌이체별 취소 이벤트, 구매자 id 를 보낸다. 결제 전 취소는 요청하지 않는다") {
            val card = orderPaidWith("CARD")
            change(card, buyer, "PAID").andExpect { status { isOk() } }
            change(card, buyer, "CANCELLED").andExpect { status { isOk() } }
            val mobile = orderPaidWith("MOBILE")
            change(mobile, buyer, "PAID").andExpect { status { isOk() } }
            change(mobile, seller, "PREPARING").andExpect { status { isOk() } }
            change(mobile, buyer, "CANCELLED").andExpect { status { isOk() } }
            val transfer = orderPaidWith("BANK_TRANSFER")
            change(transfer, buyer, "PAID").andExpect { status { isOk() } }
            change(transfer, buyer, "CANCELLED").andExpect { status { isOk() } }
            change(orderPaidWith("CARD"), buyer, "CANCELLED").andExpect { status { isOk() } } // 결제 전 취소

            val cancelled = stub.ledgerRequests().map { jsonMapper.readTree(it) }.filter { it["eventType"].asString().endsWith("_CANCELLED") }
            cancelled.map { it["eventType"].asString() to it["referenceId"].asString() } shouldBe listOf(
                "CREDIT_CARD_PAYMENT_CANCELLED" to "order:$card",
                "MOBILE_PAYMENT_CANCELLED" to "order:$mobile",
                "BANK_TRANSFER_PAYMENT_CANCELLED" to "order:$transfer",
            )
            val historyId = jdbcTemplate.queryForObject(
                "SELECT id FROM order_histories WHERE order_no = ? AND to_status = 'CANCELLED'", Long::class.java, transfer,
            )
            cancelled[2]["eventId"].asString() shouldBe "order_history:$historyId"
            cancelled[2]["amount"].asLong() shouldBe 10_000
            cancelled[2]["buyerId"].asLong() shouldBe buyer
        }

        test("ledger-api 가 503 이면 재시도하고, 그래도 실패해도 상태 변경은 200 으로 커밋된다") {
            stub.respondLedger(json(503, "{}"))
            val orderNo = createdOrderNo()

            change(orderNo, buyer, "PAID").andExpect {
                status { isOk() }
                jsonPath("$.status") { value("PAID") }
            }

            stub.ledgerRequests().size shouldBe 3 // max-attempts
            jdbcTemplate.queryForObject("SELECT status FROM orders WHERE no = ?", String::class.java, orderNo) shouldBe "PAID"
            countRows("order_histories", "order_no", orderNo) shouldBe 2
        }

        test("예치금 없는 카드 주문: 결제 전 취소는 원장에 아무것도 보내지 않는다") {
            change(createdOrderNo(), buyer, "CANCELLED").andExpect { status { isOk() } }
            stub.ledgerRequests().size shouldBe 0
        }

        test("ledger-api 가 400 이면 재시도하지 않는다") {
            stub.respondLedger(json(400, "{}"))
            change(createdOrderNo(), buyer, "PAID").andExpect { status { isOk() } }
            stub.ledgerRequests().size shouldBe 1
        }
    }

    context("예치금 사용 주문 → ledger-api (예약·결제완료·취소)") {
        fun createWithDeposit(payment: Long = 6_000, deposit: Long = 4_000, payMethod: String = "CARD") = mockMvc.post("/api/v1/orders") {
            header(MEMBER_ID_HEADER, buyer)
            contentType = MediaType.APPLICATION_JSON
            content = """{"sellerId":$seller,"payMethod":"$payMethod","totalAmount":$payment,"depositAmount":$deposit}"""
        }
        fun orderNoOf(payment: Long = 6_000, deposit: Long = 4_000, payMethod: String = "CARD"): Long =
            jsonMapper.readTree(createWithDeposit(payment, deposit, payMethod).andReturn().response.contentAsString)["orderNo"].asLong()
        fun sent() = stub.ledgerRequests().map { jsonMapper.readTree(it) }
        fun historyId(orderNo: Long, status: String) = jdbcTemplate.queryForObject(
            "SELECT id FROM order_histories WHERE order_no = ? AND to_status = ?", Long::class.java, orderNo, status,
        )
        fun resetStub() { // 받은 요청을 비우되 회원 응답은 유지한다
            stub.reset()
            stub.memberExists(seller)
            stub.memberExists(buyer)
        }
        fun orderCount() = jdbcTemplate.queryForObject("SELECT count(*) FROM orders", Long::class.java)

        test("생성 때 DEPOSIT_RESERVED 를 주문 번호·예치금·구매자로 한 번 요청한다. 예치금 0원이면 요청하지 않는다") {
            val orderNo = orderNoOf()
            sent().size shouldBe 1
            sent()[0]["eventType"].asString() shouldBe "DEPOSIT_RESERVED"
            sent()[0]["eventId"].asString() shouldBe "order:$orderNo"
            sent()[0]["referenceId"].asString() shouldBe "order:$orderNo"
            sent()[0]["amount"].asLong() shouldBe 4_000
            sent()[0]["buyerId"].asLong() shouldBe buyer

            createWithDeposit(10_000, 0).andExpect { status { isCreated() } }
            sent().size shouldBe 1
        }

        test("예치금이 모자라면(ledger 409) 409 와 ledger 메시지, 주문·이력은 남지 않고 재시도하지 않는다") {
            stub.respondLedger(json(409, """{"status":409,"message":"예치금 잔액이 부족합니다. (잔액 3000원, 사용 4000원, account_id=1)"}"""))
            val before = orderCount()
            createWithDeposit().andExpect {
                status { isConflict() }
                jsonPath("$.message") { value("예치금 잔액이 부족합니다. (잔액 3000원, 사용 4000원, account_id=1)") }
            }
            orderCount() shouldBe before
            stub.ledgerRequests().size shouldBe 1
        }

        test("ledger 장애(503)면 재시도 후 503, 주문은 남지 않는다") {
            stub.respondLedger(json(503, "{}"))
            val before = orderCount()
            createWithDeposit().andExpect { status { isServiceUnavailable() } }
            orderCount() shouldBe before
            stub.ledgerRequests().size shouldBe 3 // max-attempts
        }

        test("결제완료: 카드 결제 금액 + 예치금 결제완료. 전액 예치금이면 예치금 결제완료만") {
            val orderNo = orderNoOf()
            change(orderNo, buyer, "PAID").andExpect { status { isOk() } }
            val paid = sent().drop(1)
            paid.map { it["eventType"].asString() to it["amount"].asLong() } shouldBe listOf(
                "CREDIT_CARD_PAYMENT_COMPLETED" to 6_000L,
                "DEPOSIT_PAYMENT_COMPLETED" to 4_000L,
            )
            paid.map { it["eventId"].asString() }.toSet() shouldBe setOf("order_history:${historyId(orderNo, "PAID")}")

            resetStub()
            val full = orderNoOf(payment = 0, deposit = 5_000)
            change(full, buyer, "PAID").andExpect { status { isOk() } }
            sent().map { it["eventType"].asString() to it["amount"].asLong() } shouldBe listOf(
                "DEPOSIT_RESERVED" to 5_000L,
                "DEPOSIT_PAYMENT_COMPLETED" to 5_000L,
            )
        }

        test("결제 전 취소는 예약 해제, 결제 후 취소는 결제수단 취소(결제 금액) + 예치금 결제 취소") {
            val before = orderNoOf()
            change(before, buyer, "CANCELLED").andExpect { status { isOk() } }
            sent().last().let {
                it["eventType"].asString() shouldBe "DEPOSIT_RESERVATION_RELEASED"
                it["amount"].asLong() shouldBe 4_000
                it["buyerId"].asLong() shouldBe buyer
            }

            resetStub()
            val after = orderNoOf(payMethod = "BANK_TRANSFER")
            change(after, buyer, "PAID").andExpect { status { isOk() } }
            change(after, seller, "PREPARING").andExpect { status { isOk() } }
            change(after, buyer, "CANCELLED").andExpect { status { isOk() } }
            sent().takeLast(2).map { Triple(it["eventType"].asString(), it["amount"].asLong(), it["buyerId"].asLong()) } shouldBe listOf(
                Triple("BANK_TRANSFER_PAYMENT_CANCELLED", 6_000L, buyer),
                Triple("DEPOSIT_PAYMENT_CANCELLED", 4_000L, buyer),
            )
        }

        test("구매확정은 저장 금액(예치금 + 결제 금액)과 수수료로 요청한다") {
            val orderNo = orderNoOf()
            change(orderNo, buyer, "PAID").andExpect { status { isOk() } }
            change(orderNo, seller, "PREPARING").andExpect { status { isOk() } }
            change(orderNo, seller, "SHIPPING").andExpect { status { isOk() } }
            change(orderNo, seller, "DELIVERED").andExpect { status { isOk() } }
            change(orderNo, buyer, "CONFIRMED").andExpect { status { isOk() } }
            sent().last().let {
                it["eventType"].asString() shouldBe "PURCHASE_CONFIRMED"
                it["amount"].asLong() shouldBe 10_000
                it["fee"].asLong() shouldBe 1_000
            }
        }
    }
})
