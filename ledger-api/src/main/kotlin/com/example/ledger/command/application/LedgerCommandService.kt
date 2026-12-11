package com.example.ledger.command.application

import com.example.ledger.command.domain.Direction
import com.example.ledger.command.domain.LedgerAccountRepository
import com.example.ledger.command.domain.LedgerEntry
import com.example.ledger.command.domain.LedgerEntryRepository
import com.example.ledger.command.domain.LedgerEventType
import com.example.ledger.command.domain.LedgerTransaction
import com.example.ledger.command.domain.LedgerTransactionRepository
import com.example.ledger.common.exception.AccountNotFoundException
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
    val amount: Long,
)

/** [created] 가 false 면 같은 (event_type, event_id) 가 이미 기록되어 있어 아무것도 쓰지 않았다. */
data class PostResult(val transactionId: Long, val created: Boolean)

/**
 * 원장 쓰기. ledger_transactions 1건과 ledger_entries(분개) 여러 건을 하나의 트랜잭션으로 기록한다.
 * (event_type, event_id) 가 유니크라 같은 이벤트를 다시 받아도 한 번만 기록된다 (재시도 안전).
 */
@Service
class LedgerCommandService(
    private val accountRepository: LedgerAccountRepository,
    private val transactionRepository: LedgerTransactionRepository,
    private val entryRepository: LedgerEntryRepository,
    private val transactionTemplate: TransactionTemplate,
    private val metrics: LedgerMetrics,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun post(command: PostCommand): PostResult {
        val eventType = command.eventType.name
        transactionRepository.findByEventTypeAndEventId(eventType, command.eventId)?.let {
            return duplicate(eventType, command.eventId, it.transactionId!!)
        }

        val transactionId = try {
            transactionTemplate.execute { write(command) }!!
        } catch (e: DataIntegrityViolationException) {
            // 같은 이벤트가 동시에 들어와 유니크 제약에 걸렸다. 먼저 기록된 거래를 돌려준다.
            val existing = transactionRepository.findByEventTypeAndEventId(eventType, command.eventId) ?: throw e
            return duplicate(eventType, command.eventId, existing.transactionId!!)
        }

        metrics.posted(eventType, command.amount)
        log.info(
            "ledger posted: transactionId={}, eventType={}, eventId={}, referenceId={}, amount={}",
            transactionId, eventType, command.eventId, command.referenceId, command.amount,
        )
        return PostResult(transactionId, created = true)
    }

    private fun write(command: PostCommand): Long {
        val postings = command.eventType.postings(command.amount)
        val debit = postings.filter { it.direction == Direction.DEBIT }.sumOf { it.amount }
        val credit = postings.filter { it.direction == Direction.CREDIT }.sumOf { it.amount }
        check(debit == credit) { "분개 불균형: debit=$debit, credit=$credit (${command.eventType})" }

        val transaction = transactionRepository.saveAndFlush(
            LedgerTransaction(
                eventType = command.eventType.name,
                eventId = command.eventId,
                referenceId = command.referenceId,
                effectiveAt = command.effectiveAt,
            ),
        )
        val transactionId = transaction.transactionId!!
        postings.forEach { posting ->
            val account = accountRepository.findByAccountCode(posting.accountCode)
                ?: throw AccountNotFoundException(posting.accountCode)
            entryRepository.save(LedgerEntry(transactionId, account.accountId, posting.direction, posting.amount))
        }
        entryRepository.flush()
        return transactionId
    }

    private fun duplicate(eventType: String, eventId: String, transactionId: Long): PostResult {
        metrics.duplicate(eventType)
        log.info("ledger duplicate event ignored: eventType={}, eventId={}, transactionId={}", eventType, eventId, transactionId)
        return PostResult(transactionId, created = false)
    }
}
