package com.example.order.query.api

import com.example.order.command.domain.OrderStatus
import com.example.order.query.application.OrderQueryService
import com.example.order.query.dto.OrderHistoryView
import com.example.order.query.dto.OrderView
import com.example.order.query.dto.PageResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Admin")
@RestController
@RequestMapping("/api/v1/admin/orders")
class AdminOrderQueryController(
    private val orderQueryService: OrderQueryService,
) {

    @Operation(summary = "주문 목록", description = "status 로 거를 수 있다. size 는 최대 100")
    @GetMapping
    fun getOrders(
        @RequestParam(required = false) status: OrderStatus?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): PageResponse<OrderView> = orderQueryService.getOrders(status, page, size)

    @Operation(summary = "전체 주문 변경 이력", description = "최신순. size 는 최대 100")
    @GetMapping("/histories")
    fun getHistories(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): PageResponse<OrderHistoryView> = orderQueryService.getAllHistories(page, size)
}
