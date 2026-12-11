package com.example.order.query.mapper

import com.example.order.command.domain.OrderStatus
import com.example.order.query.dto.OrderHistoryView
import com.example.order.query.dto.OrderView
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

@Mapper
interface OrderQueryMapper {
    fun findByNo(no: Long): OrderView?

    fun findByBuyer(@Param("buyerId") buyerId: Long, @Param("offset") offset: Long, @Param("limit") limit: Int): List<OrderView>

    fun countByBuyer(buyerId: Long): Long

    fun findBySeller(@Param("sellerId") sellerId: Long, @Param("offset") offset: Long, @Param("limit") limit: Int): List<OrderView>

    fun countBySeller(sellerId: Long): Long

    fun findAll(@Param("status") status: OrderStatus?, @Param("offset") offset: Long, @Param("limit") limit: Int): List<OrderView>

    fun count(@Param("status") status: OrderStatus?): Long

    fun findHistories(orderNo: Long): List<OrderHistoryView>

    fun findAllHistories(@Param("offset") offset: Long, @Param("limit") limit: Int): List<OrderHistoryView>

    fun countHistories(): Long
}
