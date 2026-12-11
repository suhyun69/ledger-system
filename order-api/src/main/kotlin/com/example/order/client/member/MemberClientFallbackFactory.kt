package com.example.order.client.member

import com.example.order.common.exception.MemberServiceUnavailableException
import org.slf4j.LoggerFactory
import org.springframework.cloud.openfeign.FallbackFactory
import org.springframework.stereotype.Component

/**
 * 서킷브레이커 fallback. 가짜 회원 데이터를 돌려주지 않는다.
 * - [MemberNotFoundException] 은 장애가 아니므로 그대로 다시 던진다
 *   (Spring Cloud CircuitBreaker 는 ignore-exceptions 에 해당하는 예외에도 fallback 을 부른다).
 * - 그 밖(서킷 OPEN, 재시도 소진, 타임아웃, 5xx)은 [MemberServiceUnavailableException] (503).
 */
@Component
class MemberClientFallbackFactory : FallbackFactory<MemberClient> {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun create(cause: Throwable): MemberClient = object : MemberClient {
        override fun getMember(memberId: Long): MemberResponse {
            if (cause is MemberNotFoundException) throw cause
            log.warn("member-service 조회 실패: memberId={}, cause={}: {}", memberId, cause.javaClass.simpleName, cause.message)
            throw MemberServiceUnavailableException(cause)
        }
    }
}
