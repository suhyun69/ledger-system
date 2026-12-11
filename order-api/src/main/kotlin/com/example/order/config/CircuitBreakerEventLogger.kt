package com.example.order.config

import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.InitializingBean
import org.springframework.stereotype.Component

/** 서킷 상태 전이(CLOSED/OPEN/HALF_OPEN)를 WARN 로그로 남긴다. */
@Component
class CircuitBreakerEventLogger(
    private val registry: CircuitBreakerRegistry,
) : InitializingBean {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun afterPropertiesSet() {
        registry.allCircuitBreakers.forEach(::subscribe)
        registry.eventPublisher.onEntryAdded { subscribe(it.addedEntry) }
    }

    private fun subscribe(circuitBreaker: CircuitBreaker) {
        circuitBreaker.eventPublisher.onStateTransition { event ->
            val transition = event.stateTransition
            log.warn("circuit {} {} -> {}", event.circuitBreakerName, transition.fromState, transition.toState)
        }
    }
}
