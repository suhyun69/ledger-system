package com.example.order.client.member

import feign.FeignException
import feign.Response
import feign.RetryableException
import feign.codec.ErrorDecoder

/**
 * - 404 → [MemberNotFoundException] (재시도 안 함)
 * - 502, 503, 504 → [RetryableException] (Feign Retryer 가 재시도)
 * - 그 밖 → [FeignException] (재시도 안 함. 서킷브레이커 실패로 기록되고 fallback 에서 503 으로 바뀜)
 *
 * 연결 실패·read 타임아웃(IOException)은 Feign 이 직접 RetryableException 으로 바꾸므로 여기를 거치지 않는다.
 */
class MemberErrorDecoder : ErrorDecoder {

    override fun decode(methodKey: String, response: Response): Exception {
        val request = response.request()
        return when (response.status()) {
            404 -> MemberNotFoundException("member-api 404: ${request.httpMethod()} ${request.url()}")
            in RETRYABLE_STATUSES -> RetryableException(
                response.status(),
                "member-api ${response.status()}: ${request.httpMethod()} ${request.url()}",
                request.httpMethod(),
                null as Long?,
                request,
            )
            else -> FeignException.errorStatus(methodKey, response)
        }
    }

    companion object {
        private val RETRYABLE_STATUSES = setOf(502, 503, 504)
    }
}
