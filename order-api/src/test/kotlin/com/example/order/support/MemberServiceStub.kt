package com.example.order.support

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList

/**
 * member-service 역할을 하는 MockWebServer.
 * 경로별로 순서대로 쓸 응답(queue)과 기본 응답을 정할 수 있다. 정하지 않은 경로는 404.
 */
class MemberServiceStub : AutoCloseable {
    val server = MockWebServer()
    private val queued = ConcurrentHashMap<String, ConcurrentLinkedQueue<MockResponse>>()
    private val defaults = ConcurrentHashMap<String, MockResponse>()
    val received: MutableList<RecordedRequest> = CopyOnWriteArrayList()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                received += request
                val path = request.url.encodedPath
                return queued[path]?.poll() ?: defaults[path] ?: json(404, """{"status":404,"error":"Not Found"}""")
            }
        }
        server.start()
    }

    /** 회원 [memberId] 가 있는 것으로 응답한다. */
    fun memberExists(memberId: Long) {
        defaults[memberPath(memberId)] = json(200, """{"id":$memberId,"email":"m$memberId@example.com","roles":["USER"]}""")
    }

    /** [memberId] 조회의 기본 응답을 정한다. */
    fun respond(memberId: Long, response: MockResponse) {
        defaults[memberPath(memberId)] = response
    }

    /** [memberId] 조회에 대해 순서대로 쓸 응답. 다 쓰면 기본 응답으로 돌아간다. */
    fun enqueue(memberId: Long, vararg responses: MockResponse) {
        queued.computeIfAbsent(memberPath(memberId)) { ConcurrentLinkedQueue() }.addAll(responses)
    }

    fun requestsFor(memberId: Long) = received.count { it.url.encodedPath == memberPath(memberId) }

    fun reset() {
        queued.clear()
        defaults.clear()
        received.clear()
    }

    override fun close() = server.close()

    companion object {
        fun memberPath(memberId: Long) = "/api/v1/members/$memberId"

        fun json(code: Int, body: String): MockResponse =
            MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

        fun delayed(delay: Duration): MockResponse =
            MockResponse.Builder().code(200).addHeader("Content-Type", "application/json")
                .body("""{"id":0}""").headersDelay(delay.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS).build()
    }
}

@TestConfiguration(proxyBeanMethods = false)
class MemberServiceStubConfig {
    @Bean(destroyMethod = "close")
    fun memberServiceStub() = MemberServiceStub()

    @Bean
    fun memberServiceUri(stub: MemberServiceStub) = DynamicPropertyRegistrar { registry ->
        registry.add("spring.cloud.discovery.client.simple.instances.member-service[0].uri") {
            "http://localhost:${stub.server.port}"
        }
    }
}

/** 테스트 사이에 서킷 상태가 이어지지 않도록 CLOSED 로 되돌린다. */
fun CircuitBreakerRegistry.resetMemberCircuit() {
    find("member-service").ifPresent { it.reset() }
}
