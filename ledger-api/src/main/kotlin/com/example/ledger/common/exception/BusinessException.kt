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
class AccountIdNotFoundException(accountId: Long) :
    BusinessException(HttpStatus.NOT_FOUND, "계정을 찾을 수 없습니다. (id=$accountId)")

/** 전기할 잔액 행이 없다 (계정은 있는데 ledger_balances 가 없음). 거래·분개까지 롤백한다. */
class BalanceNotFoundException(accountId: Long) :
    BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "계정 잔액을 찾을 수 없습니다. (account_id=$accountId)")

/** 회원 예치금보다 많이 쓰려 했다. 거래·분개는 기록되지 않는다. */
class InsufficientDepositException(accountId: Long, balance: Long, required: Long) :
    BusinessException(HttpStatus.CONFLICT, "예치금 잔액이 부족합니다. (잔액 ${balance}원, 사용 ${required}원, account_id=$accountId)")

class AccountNotFoundException(accountCode: String) :
    BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "계정을 찾을 수 없습니다. (account_code=$accountCode)")
