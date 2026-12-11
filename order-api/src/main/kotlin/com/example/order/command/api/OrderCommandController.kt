package com.example.order.command.api

import com.example.order.command.application.OrderCommandService
import com.example.order.common.web.MEMBER_ID_HEADER
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Order (command)")
@RestController
@RequestMapping("/api/v1/orders")
class OrderCommandController(
    private val orderCommandService: OrderCommandService,
) {

    @Operation(
        summary = "주문 생성",
        description = "요청한 회원이 구매자. 저장 금액 = 예치금(depositAmount) + 결제 총액(totalAmount), 수수료 = 저장 금액의 10%(버림), amount = 저장 금액 - 수수료",
    )
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @Parameter(description = "요청한 회원 id (인증 없음: 호출자가 직접 보낸다)") @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
        @Valid @RequestBody request: CreateOrderRequest,
    ): CreateOrderResponse = orderCommandService.create(
        buyerId = memberId,
        sellerId = request.sellerId!!,
        payMethod = request.payMethod!!,
        paymentAmount = request.totalAmount!!,
        depositAmount = request.depositAmount ?: 0,
    )

    @Operation(summary = "주문 상태 변경", description = "결제·취소·구매확정·반품요청은 구매자, 상품준비·배송·배송완료·반품완료는 판매자")
    @PostMapping("/{orderNo}/status")
    fun changeStatus(
        @Parameter(description = "요청한 회원 id (인증 없음: 호출자가 직접 보낸다)") @RequestHeader(MEMBER_ID_HEADER) memberId: Long,
        @PathVariable orderNo: Long,
        @Valid @RequestBody request: ChangeStatusRequest,
    ): OrderStatusResponse = orderCommandService.changeStatus(orderNo, memberId, request.status!!, request.reason)
}
