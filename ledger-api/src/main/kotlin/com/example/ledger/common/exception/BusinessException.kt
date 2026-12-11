package com.example.ledger.common.exception

import org.springframework.http.HttpStatus

sealed class BusinessException(
    val status: HttpStatus,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

class UnsupportedEventTypeException(eventType: String) :
    BusinessException(HttpStatus.BAD_REQUEST, "지원하지 않는 event_type 입니다. ($eventType)")

class InvalidLedgerRequestException(message: String) : BusinessException(HttpStatus.BAD_REQUEST, message)

class MemberAccountNotFoundException(memberId: Long) :
    BusinessException(HttpStatus.NOT_FOUND, "회원 계정을 찾을 수 없습니다. (memberId=$memberId)")

class TransactionNotFoundException(transactionId: Long) :
    BusinessException(HttpStatus.NOT_FOUND, "원장 거래를 찾을 수 없습니다. (id=$transactionId)")

/** 분개 규칙이 쓰는 계정이 ledger_accounts 에 없다 (설정·마이그레이션 오류). */
class AccountNotFoundException(accountCode: String) :
    BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "계정을 찾을 수 없습니다. (account_code=$accountCode)")
