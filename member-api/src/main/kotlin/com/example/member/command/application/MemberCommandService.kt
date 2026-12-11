package com.example.member.command.application

import com.example.member.command.domain.Member
import com.example.member.command.domain.MemberRepository
import com.example.member.common.exception.DuplicateEmailException
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

@Service
class MemberCommandService(
    private val memberRepository: MemberRepository,
    private val memberMetrics: MemberMetrics,
    private val eventPublisher: ApplicationEventPublisher,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun join(email: String): Long {
        if (memberRepository.existsByEmail(email)) {
            throw DuplicateEmailException()
        }

        val member = try {
            memberRepository.saveAndFlush(Member(email))
        } catch (e: DataIntegrityViolationException) {
            // 동시 가입으로 uk_member_email 위반
            throw DuplicateEmailException(e)
        }

        afterCommit { memberMetrics.joined() }
        eventPublisher.publishEvent(MemberJoinedEvent(member.id!!)) // 커밋 뒤 LedgerAccountListener 가 회원 계정을 만든다
        log.info("member joined: id={}", member.id)
        return member.id!!
    }

    private fun afterCommit(action: () -> Unit) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() = action()
            })
        } else {
            action()
        }
    }
}
