package com.example.member.common.exception

import org.springframework.http.HttpStatus

sealed class BusinessException(
    val status: HttpStatus,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

class DuplicateEmailException(cause: Throwable? = null) :
    BusinessException(HttpStatus.CONFLICT, "이미 가입된 이메일입니다.", cause)

class MemberNotFoundException(memberId: Long) :
    BusinessException(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다. (id=$memberId)")
