package com.example.member.support

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar
import java.util.concurrent.CopyOnWriteArrayList

/** ledger-service 역할을 하는 MockWebServer. 회원 계정 생성(PUT)은 기본 201. */
class LedgerServiceStub : AutoCloseable {
    val server = MockWebServer()
    val received: MutableList<RecordedRequest> = CopyOnWriteArrayList()

    @Volatile
    var status: Int = 201

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                received += request
                return MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body("{}").build()
            }
        }
        server.start()
    }

    /** 회원 계정 생성 요청을 받은 수 (재시도 포함) */
    fun accountRequests(memberId: Long) =
        received.count { it.method == "PUT" && it.url.encodedPath == "/api/v1/ledger/accounts/members/$memberId" }

    fun reset(registry: CircuitBreakerRegistry) {
        status = 201
        received.clear()
        registry.find("ledger-service").ifPresent { it.reset() }
    }

    override fun close() = server.close()
}

@TestConfiguration(proxyBeanMethods = false)
class LedgerServiceStubConfig {
    @Bean(destroyMethod = "close")
    fun ledgerServiceStub() = LedgerServiceStub()

    @Bean
    fun ledgerServiceUri(stub: LedgerServiceStub) = DynamicPropertyRegistrar { registry ->
        registry.add("spring.cloud.discovery.client.simple.instances.ledger-service[0].uri") {
            "http://localhost:${stub.server.port}"
        }
    }
}
