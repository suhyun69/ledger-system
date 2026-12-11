package com.example.member.client.ledger

import feign.FeignException
import feign.Response
import feign.RetryableException
import feign.codec.ErrorDecoder

/**
 * - 502, 503, 504 → [RetryableException] (Feign Retryer 가 재시도)
 * - 그 밖 (4xx 등) → [FeignException] (재시도해도 같으므로 바로 실패)
 *
 * 연결 실패·read 타임아웃은 Feign 이 직접 RetryableException 으로 바꾼다. ledger 가 멱등이라 응답 유실 후 재시도해도 안전하다.
 */
class LedgerErrorDecoder : ErrorDecoder {

    override fun decode(methodKey: String, response: Response): Exception {
        val request = response.request()
        return if (response.status() in RETRYABLE_STATUSES) {
            RetryableException(
                response.status(),
                "ledger-api ${response.status()}: ${request.httpMethod()} ${request.url()}",
                request.httpMethod(),
                null as Long?,
                request,
            )
        } else {
            FeignException.errorStatus(methodKey, response)
        }
    }

    companion object {
        private val RETRYABLE_STATUSES = setOf(502, 503, 504)
    }
}
