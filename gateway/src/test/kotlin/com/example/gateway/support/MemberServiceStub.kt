package com.example.gateway.support

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** member-service 역할을 하는 MockWebServer. 메서드+경로별 응답을 정하고 받은 요청을 기록한다. */
class MemberServiceStub : AutoCloseable {
    val server = MockWebServer()
    private val responses = ConcurrentHashMap<String, () -> MockResponse>()
    val received: MutableList<RecordedRequest> = CopyOnWriteArrayList()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                received += request
                val response = responses["${request.method} ${request.url.encodedPath}"]
                return response?.invoke() ?: json(200, """{"ok":true}""")
            }
        }
        server.start()
    }

    fun respond(method: String, path: String, response: () -> MockResponse) {
        responses["$method $path"] = response
    }

    fun requestsTo(method: String, path: String) =
        received.filter { it.method == method && it.url.encodedPath == path }

    fun reset() {
        responses.clear()
        received.clear()
    }

    override fun close() = server.close()

    companion object {
        fun json(code: Int, body: String): MockResponse =
            MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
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
