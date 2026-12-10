package com.example.member.common.web

/** gateway 가 JWT 검증 후 넣어주는 회원 ID 헤더. member-api 는 이 값을 신뢰하므로 외부에 직접 노출하지 않는다. */
const val MEMBER_ID_HEADER = "X-Member-Id"
