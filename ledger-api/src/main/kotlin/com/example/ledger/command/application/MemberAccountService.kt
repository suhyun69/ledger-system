package com.example.ledger.command.application

import com.example.ledger.command.domain.LedgerAccount
import com.example.ledger.command.domain.LedgerAccountRepository
import com.example.ledger.command.domain.LedgerBalanceRepository
import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

/** [created] 가 false 면 이미 있던 계정이다. */
data class MemberAccountResult(val account: LedgerAccount, val created: Boolean)

/**
 * 회원 계정(회원 예치금, 부채). 회원당 하나이며 account_code 는 10000 부터 순번이다.
 * 가입 때 member-api 가 만들고, 구매확정 때 판매자 계정이 없으면(가입 때 실패, 기존 회원) 여기서 만든다.
 */
@Service
class MemberAccountService(
    private val accountRepository: LedgerAccountRepository,
    private val balanceRepository: LedgerBalanceRepository,
    private val transactionTemplate: TransactionTemplate,
    private val meterRegistry: MeterRegistry,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 있으면 그대로, 없으면 만든다. 동시에 불려도 회원당 하나만 생긴다 (owner 유니크). */
    fun ensure(memberId: Long): MemberAccountResult {
        find(memberId)?.let { return MemberAccountResult(it, created = false) }
        val account = try {
            transactionTemplate.execute {
                val code = accountRepository.nextMemberAccountCode().toString()
                accountRepository.saveAndFlush(LedgerAccount.memberDeposit(code, memberId)).also {
                    balanceRepository.createFor(it.accountId!!) // 잔액 행도 같은 트랜잭션에서 (전기는 있는 행만 갱신한다)
                }
            }!!
        } catch (e: DataIntegrityViolationException) {
            // 동시에 만들어졌다. 먼저 만든 계정을 쓴다 (이번에 받은 순번은 건너뛴다).
            return MemberAccountResult(find(memberId) ?: throw e, created = false)
        }
        Counter.builder("ledger.member.account.created").description("만든 회원 계정 수").register(meterRegistry).increment()
        log.info("member account created: memberId={}, accountId={}, accountCode={}", memberId, account.accountId, account.accountCode)
        return MemberAccountResult(account, created = true)
    }

    fun find(memberId: Long): LedgerAccount? =
        accountRepository.findByOwnerTypeAndOwnerId(LedgerAccount.OWNER_MEMBER, memberId)
}
