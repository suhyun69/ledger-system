package com.example.order.client.member

/**
 * member-api 가 404 를 돌려줬다. 장애가 아니므로 재시도하지 않고 서킷브레이커 실패로도 세지 않는다(ignore-exceptions).
 * 호출한 쪽에서 의미에 맞는 업무 예외(예: SellerNotFoundException)로 바꾼다.
 */
class MemberNotFoundException(message: String) : RuntimeException(message)
