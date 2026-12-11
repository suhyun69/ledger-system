package com.example.order.common.exception

import com.example.order.command.domain.OrderStatus
import org.springframework.http.HttpStatus

sealed class BusinessException(
    val status: HttpStatus,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

class InvalidOrderAmountException(paymentAmount: Long, depositAmount: Long) :
    BusinessException(
        HttpStatus.BAD_REQUEST,
        "결제 총액과 예치금은 0 이상이고, 합(저장 금액)은 1원 이상이어야 합니다. (totalAmount=$paymentAmount, depositAmount=$depositAmount)",
    )

class SelfOrderNotAllowedException :
    BusinessException(HttpStatus.BAD_REQUEST, "자기 자신에게 주문할 수 없습니다.")

class SellerNotFoundException(sellerId: Long) :
    BusinessException(HttpStatus.BAD_REQUEST, "판매자를 찾을 수 없습니다. (id=$sellerId)")

class OrderAccessDeniedException(message: String = "주문에 접근할 권한이 없습니다.") :
    BusinessException(HttpStatus.FORBIDDEN, message)

class OrderNotFoundException(orderNo: Long) :
    BusinessException(HttpStatus.NOT_FOUND, "주문을 찾을 수 없습니다. (no=$orderNo)")

class InvalidOrderStatusTransitionException(from: OrderStatus, to: OrderStatus) :
    BusinessException(HttpStatus.CONFLICT, "주문 상태를 ${from.name} 에서 ${to.name} 로 바꿀 수 없습니다.")

/** 구매자 예치금이 주문의 예치금 사용 금액보다 적다 (ledger-api 409). [message] 는 ledger-api 메시지 */
class InsufficientDepositException(message: String) : BusinessException(HttpStatus.CONFLICT, message)

/** 예치금 예약을 ledger-api 에 기록하지 못했다. 주문은 만들지 않는다. */
class LedgerServiceUnavailableException(cause: Throwable? = null) :
    BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "원장 서비스를 일시적으로 사용할 수 없어 예치금을 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.", cause)

class MemberServiceUnavailableException(cause: Throwable? = null) :
    BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "회원 서비스를 일시적으로 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.", cause)
