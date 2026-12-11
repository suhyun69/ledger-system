package com.example.order.client.ledger

/**
 * ledger-api 409: 업무 규칙상 기록할 수 없다 (예: 예치금 잔액 부족). 장애가 아니라 서킷브레이커 실패로 세지 않는다.
 * [message] 는 ledger-api 응답의 message.
 */
class LedgerConflictException(message: String) : RuntimeException(message)
