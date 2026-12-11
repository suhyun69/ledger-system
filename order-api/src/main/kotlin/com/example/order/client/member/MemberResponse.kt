package com.example.order.client.member

/** member-api MemberView 중 필요한 필드만 받는다. 나머지 필드(email 등)는 무시된다. */
data class MemberResponse(
    val id: Long,
    val roles: Set<String> = emptySet(),
)
