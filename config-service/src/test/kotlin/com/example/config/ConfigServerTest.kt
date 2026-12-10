package com.example.config

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import org.springframework.boot.resttestclient.TestRestTemplate
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cloud.config.environment.Environment

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.profiles.active=native",
        "spring.cloud.config.server.native.search-locations=classpath:/config-repo/",
        "spring.cloud.consul.enabled=false",
        "spring.cloud.bus.enabled=false",
        "management.tracing.export.enabled=false",
        "management.logging.export.enabled=false",
    ],
)
@AutoConfigureTestRestTemplate
class ConfigServerTest(
    private val rest: TestRestTemplate,
) : FunSpec({

    // Spring Cloud Config 의 실제 우선순위: 프로파일 파일이 애플리케이션 이름보다 우선한다.
    // member-service-dev > application-dev > member-service > application
    test("GET /member-service/dev 는 우선순위 순서대로 설정 파일을 반환한다") {
        val env = rest.getForObject("/member-service/dev", Environment::class.java)!!

        env.name shouldBe "member-service"
        env.profiles.toList() shouldBe listOf("dev")

        val names = env.propertySources.map { it.name }
        names shouldHaveSize 4
        names[0] shouldEndWith "member-service-dev.yml"
        names[1] shouldEndWith "application-dev.yml"
        names[2] shouldEndWith "member-service.yml"
        names[3] shouldEndWith "application.yml"
    }

    test("프로파일별 값이 공통 값보다 우선한다") {
        val env = rest.getForObject("/member-service/dev", Environment::class.java)!!

        val byFile = env.propertySources.associateBy { it.name.substringAfterLast('/') }

        env.propertySources.first().source["admin.email"] shouldBe "dev@example.com"
        byFile.getValue("member-service.yml").source["admin.email"] shouldBe "common@example.com"
    }
})
