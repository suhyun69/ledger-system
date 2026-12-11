package com.example.member.command.application

import com.example.member.client.ledger.LedgerClient
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener

/**
 * 가입이 커밋되면 ledger-api 에 회원 계정(판매자 예치금) 생성을 요청한다.
 *
 * - 커밋 뒤(AFTER_COMMIT)에 같은 스레드에서 동기로 호출한다. 롤백된 가입은 계정을 만들지 않는다.
 * - 실패해도 가입은 이미 커밋되어 성공으로 응답한다. 실패는 로그와 `member.ledger.account{result=failure}` 로 남긴다.
 *   계정이 없는 판매자는 구매확정 때 ledger-api 가 만들고, 같은 요청을 다시 보내도 된다 (회원당 하나).
 */
@Component
class LedgerAccountListener(
    private val ledgerClient: LedgerClient,
    private val meterRegistry: MeterRegistry,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @TransactionalEventListener
    fun onMemberJoined(event: MemberJoinedEvent) {
        try {
            ledgerClient.ensureMemberAccount(event.memberId)
            count("success")
            log.info("ledger member account requested: memberId={}", event.memberId)
        } catch (e: Exception) {
            count("failure")
            log.warn(
                "ledger member account failed (가입은 커밋됨): memberId={}, cause={}: {}",
                event.memberId, e.javaClass.simpleName, e.message,
            )
        }
    }

    private fun count(result: String) {
        Counter.builder("member.ledger.account")
            .description("ledger-api 회원 계정 생성 요청 결과")
            .tag("result", result)
            .register(meterRegistry)
            .increment()
    }
}
