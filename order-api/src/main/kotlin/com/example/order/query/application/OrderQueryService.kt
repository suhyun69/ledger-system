package com.example.order.query.application

import com.example.order.command.domain.OrderActor
import com.example.order.command.domain.OrderStatus
import com.example.order.common.exception.OrderAccessDeniedException
import com.example.order.common.exception.OrderNotFoundException
import com.example.order.query.dto.OrderHistoryView
import com.example.order.query.dto.OrderView
import com.example.order.query.dto.PageResponse
import com.example.order.query.mapper.OrderQueryMapper
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class OrderQueryService(
    private val orderQueryMapper: OrderQueryMapper,
) {
    /** 주문 당사자(구매자·판매자)만 조회할 수 있다. */
    fun getOrder(orderNo: Long, memberId: Long): OrderView = findAccessible(orderNo, memberId)

    fun getHistories(orderNo: Long, memberId: Long): List<OrderHistoryView> {
        findAccessible(orderNo, memberId)
        return orderQueryMapper.findHistories(orderNo)
    }

    fun getMyOrders(memberId: Long, side: OrderActor, page: Int, size: Int): PageResponse<OrderView> =
        paged(page, size) { offset, limit ->
            when (side) {
                OrderActor.BUYER -> orderQueryMapper.findByBuyer(memberId, offset, limit) to orderQueryMapper.countByBuyer(memberId)
                OrderActor.SELLER -> orderQueryMapper.findBySeller(memberId, offset, limit) to orderQueryMapper.countBySeller(memberId)
            }
        }

    fun getOrders(status: OrderStatus?, page: Int, size: Int): PageResponse<OrderView> =
        paged(page, size) { offset, limit ->
            orderQueryMapper.findAll(status, offset, limit) to orderQueryMapper.count(status)
        }

    /** 관리자용 전체 변경 이력 (최신순). */
    fun getAllHistories(page: Int, size: Int): PageResponse<OrderHistoryView> =
        paged(page, size) { offset, limit ->
            orderQueryMapper.findAllHistories(offset, limit) to orderQueryMapper.countHistories()
        }

    private fun findAccessible(orderNo: Long, memberId: Long): OrderView {
        val order = orderQueryMapper.findByNo(orderNo) ?: throw OrderNotFoundException(orderNo)
        if (memberId != order.buyerId && memberId != order.sellerId) throw OrderAccessDeniedException()
        return order
    }

    private fun <T> paged(page: Int, size: Int, query: (offset: Long, limit: Int) -> Pair<List<T>, Long>): PageResponse<T> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, MAX_PAGE_SIZE)
        val (content, total) = query(safePage.toLong() * safeSize, safeSize)
        return PageResponse(content = content, page = safePage, size = safeSize, totalElements = total)
    }

    companion object {
        const val MAX_PAGE_SIZE = 100
    }
}
