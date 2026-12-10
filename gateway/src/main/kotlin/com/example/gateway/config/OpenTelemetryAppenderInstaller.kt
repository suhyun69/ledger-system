package com.example.gateway.config

import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender
import org.springframework.beans.factory.InitializingBean
import org.springframework.stereotype.Component

/**
 * logback-spring.xml 에 선언한 OpenTelemetryAppender 에 Spring 이 만든 OpenTelemetry 인스턴스를 연결한다.
 * 연결 전까지의 로그는 appender 가 버퍼링하지 않고 버린다(콘솔에는 그대로 남는다).
 */
@Component
class OpenTelemetryAppenderInstaller(
    private val openTelemetry: OpenTelemetry,
) : InitializingBean {
    override fun afterPropertiesSet() {
        OpenTelemetryAppender.install(openTelemetry)
    }
}
