package com.example.order.query.api

import com.example.order.command.domain.OrderActor
import com.example.order.common.web.MEMBER_ID_HEADER
import com.example.order.query.application.OrderQueryService
import com.example.order.query.dto.OrderHistoryView
import com.example.order.query.dto.OrderView
import com.example.order.query.dto.PageResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Order (query)")
@RestController
@RequestMapping("/api/v1/orders")
class OrderQueryController(
    private val orderQueryService: OrderQueryService,
) {

    @Operation(summary = "내 주문 목록", description = "as=BUYER(기본): 내가 산 주문, as=SELLER: 내가 판 주문. size 는 최대 100")
    @GetMapping
    fun getMyOrders(
        @Parameter(description = "요청한 회원 id (인증 없음: 호출자가 직접 보낸다)") @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
        @RequestParam(name = "as", defaultValue = "BUYER") side: OrderActor,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): PageResponse<OrderView> = orderQueryService.getMyOrders(memberId, side, page, size)

    @Operation(summary = "주문 조회 (주문 당사자만)")
    @GetMapping("/{orderNo}")
    fun getOrder(
        @Parameter(description = "요청한 회원 id (인증 없음: 호출자가 직접 보낸다)") @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
        @PathVariable orderNo: Long,
    ): OrderView = orderQueryService.getOrder(orderNo, memberId)

    @Operation(summary = "주문 변경 이력 (주문 당사자만)")
    @GetMapping("/{orderNo}/histories")
    fun getHistories(
        @Parameter(description = "요청한 회원 id (인증 없음: 호출자가 직접 보낸다)") @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
        @PathVariable orderNo: Long,
    ): List<OrderHistoryView> = orderQueryService.getHistories(orderNo, memberId)
}
