package com.example.ledger.command.application

import com.example.ledger.command.domain.AccountRef
import com.example.ledger.command.domain.BalanceDelta
import com.example.ledger.command.domain.Direction
import com.example.ledger.command.domain.LedgerAccountRepository
import com.example.ledger.command.domain.LedgerBalanceRepository
import com.example.ledger.command.domain.LedgerEntry
import com.example.ledger.command.domain.LedgerEntryRepository
import com.example.ledger.command.domain.LedgerEventType
import com.example.ledger.command.domain.LedgerTransaction
import com.example.ledger.command.domain.LedgerTransactionRepository
import com.example.ledger.command.domain.Posting
import com.example.ledger.command.domain.PostingInput
import com.example.ledger.common.exception.AccountNotFoundException
import com.example.ledger.common.exception.BalanceNotFoundException
import com.example.ledger.common.exception.InsufficientDepositException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

data class PostCommand(
    val eventType: LedgerEventType,
    val eventId: String,
    val referenceId: String,
    val effectiveAt: Instant,
    val input: PostingInput,
    val memo: String? = null,
)

/** [created] 가 false 면 같은 (event_type, event_id) 가 이미 기록되어 있어 아무것도 쓰지 않았다. */
data class PostResult(val transactionId: Long, val created: Boolean)

/**
 * 원장 쓰기. ledger_transactions 1건과 ledger_entries(분개) 여러 건을 기록하고,
 * 같은 트랜잭션에서 계정별 잔액(ledger_balances)에 전기한다. 셋 중 하나라도 실패하면 모두 롤백된다.
 * (event_type, event_id) 가 유니크라 같은 이벤트를 다시 받아도 한 번만 기록된다 (재시도 안전).
 */
@Service
class LedgerCommandService(
    private val accountRepository: LedgerAccountRepository,
    private val transactionRepository: LedgerTransactionRepository,
    private val entryRepository: LedgerEntryRepository,
    private val balanceRepository: LedgerBalanceRepository,
    private val transactionTemplate: TransactionTemplate,
    private val metrics: LedgerMetrics,
    private val memberAccountService: MemberAccountService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun post(command: PostCommand): PostResult {
        val eventType = command.eventType.name
        transactionRepository.findByEventTypeAndEventId(eventType, command.eventId)?.let {
            return duplicate(eventType, command.eventId, it.transactionId!!)
        }

        val postings = command.eventType.postings(command.input)
        // 회원 계정은 먼저 (자기 트랜잭션에서) 확보한다. 분개 트랜잭션 안에서 만들다 경합하면 분개까지 실패하기 때문이다.
        val memberAccounts = postings.mapNotNull { it.account as? AccountRef.Member }
            .associate { it.memberId to memberAccountService.ensure(it.memberId).account.accountId!! }

        val transactionId = try {
            transactionTemplate.execute { write(command, postings, memberAccounts) }!!
        } catch (e: DataIntegrityViolationException) {
            // 같은 이벤트가 동시에 들어와 유니크 제약에 걸렸다. 먼저 기록된 거래를 돌려준다.
            val existing = transactionRepository.findByEventTypeAndEventId(eventType, command.eventId) ?: throw e
            return duplicate(eventType, command.eventId, existing.transactionId!!)
        }

        metrics.posted(eventType, command.input.amount)
        log.info(
            "ledger posted: transactionId={}, eventType={}, eventId={}, referenceId={}, input={}",
            transactionId, eventType, command.eventId, command.referenceId, command.input,
        )
        return PostResult(transactionId, created = true)
    }

    private fun write(command: PostCommand, postings: List<Posting>, memberAccounts: Map<Long, Long>): Long {
        val debit = postings.filter { it.direction == Direction.DEBIT }.sumOf { it.amount }
        val credit = postings.filter { it.direction == Direction.CREDIT }.sumOf { it.amount }
        check(debit == credit) { "분개 불균형: debit=$debit, credit=$credit (${command.eventType})" }

        val transaction = transactionRepository.saveAndFlush(
            LedgerTransaction(
                eventType = command.eventType.name,
                eventId = command.eventId,
                referenceId = command.referenceId,
                effectiveAt = command.effectiveAt,
                memo = command.memo,
            ),
        )
        val transactionId = transaction.transactionId!!
        val resolved = postings.map { posting ->
            val accountId = when (val ref = posting.account) {
                is AccountRef.System ->
                    accountRepository.findByAccountCode(ref.code)?.accountId ?: throw AccountNotFoundException(ref.code)
                is AccountRef.Member -> memberAccounts.getValue(ref.memberId)
            }
            entryRepository.save(LedgerEntry(transactionId, accountId, posting.direction, posting.amount))
            accountId to posting
        }
        entryRepository.flush()
        postToBalances(resolved)
        return transactionId
    }

    /**
     * 전기: 계정별로 합친 금액을 account_id 순서로 잔액에 더한다 (같은 순서로 잠가 교착 상태를 피한다).
     * 갱신이 안 되면 잔액 행이 없거나(500) 회원 예치금이 모자란 것(409)이다. 어느 쪽이든 거래·분개까지 롤백된다.
     */
    private fun postToBalances(entries: List<Pair<Long, Posting>>) {
        BalanceDelta.of(entries).forEach { delta ->
            if (balanceRepository.post(delta.accountId, delta.debit, delta.credit) == 0) {
                val balance = balanceRepository.findById(delta.accountId).orElse(null) ?: throw BalanceNotFoundException(delta.accountId)
                throw InsufficientDepositException(delta.accountId, balance.balance, delta.debit - delta.credit)
            }
        }
    }

    private fun duplicate(eventType: String, eventId: String, transactionId: Long): PostResult {
        metrics.duplicate(eventType)
        log.info("ledger duplicate event ignored: eventType={}, eventId={}, transactionId={}", eventType, eventId, transactionId)
        return PostResult(transactionId, created = false)
    }
}
