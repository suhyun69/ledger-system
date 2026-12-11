package com.example.order.client.member

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable

/**
 * member-api 동기 조회. gateway 를 거치지 않는 내부 호출이며 Consul 에서 member-service 인스턴스를 찾는다.
 *
 * 감싸는 순서: CircuitBreaker( Feign Retryer( LoadBalancer → HTTP ) )
 */
@FeignClient(
    name = MemberClient.SERVICE_ID,
    configuration = [MemberClientConfig::class],
    fallbackFactory = MemberClientFallbackFactory::class,
)
interface MemberClient {

    /** 회원이 없으면 [MemberNotFoundException], 조회할 수 없으면 [com.example.order.common.exception.MemberServiceUnavailableException]. */
    @GetMapping("/api/v1/members/{memberId}")
    fun getMember(@PathVariable memberId: Long): MemberResponse

    companion object {
        const val SERVICE_ID = "member-service"
    }
}
