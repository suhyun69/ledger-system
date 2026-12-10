package com.example.member.query.application

import com.example.member.common.exception.MemberNotFoundException
import com.example.member.query.dto.MemberView
import com.example.member.query.dto.PageResponse
import com.example.member.query.mapper.MemberQueryMapper
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class MemberQueryService(
    private val memberQueryMapper: MemberQueryMapper,
) {
    fun getMember(memberId: Long): MemberView =
        memberQueryMapper.findById(memberId) ?: throw MemberNotFoundException(memberId)

    fun getMembers(page: Int, size: Int): PageResponse<MemberView> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, MAX_PAGE_SIZE)
        val content = memberQueryMapper.findAll(offset = safePage.toLong() * safeSize, limit = safeSize)
        return PageResponse(
            content = content,
            page = safePage,
            size = safeSize,
            totalElements = memberQueryMapper.count(),
        )
    }

    companion object {
        const val MAX_PAGE_SIZE = 100
    }
}
