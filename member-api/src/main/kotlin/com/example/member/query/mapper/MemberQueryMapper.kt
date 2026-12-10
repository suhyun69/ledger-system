package com.example.member.query.mapper

import com.example.member.query.dto.MemberView
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

@Mapper
interface MemberQueryMapper {
    fun findById(id: Long): MemberView?
    fun findAll(@Param("offset") offset: Long, @Param("limit") limit: Int): List<MemberView>
    fun count(): Long
}
