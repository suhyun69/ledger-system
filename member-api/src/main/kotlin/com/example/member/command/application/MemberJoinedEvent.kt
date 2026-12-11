package com.example.member.command.application

/** 회원이 가입했다. 가입 트랜잭션 안에서 발행한다. */
data class MemberJoinedEvent(val memberId: Long)
