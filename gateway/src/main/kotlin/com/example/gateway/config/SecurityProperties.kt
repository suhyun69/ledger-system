package com.example.gateway.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 인증·인가 규칙. Bus 갱신 시 ConfigurationPropertiesRebinder 가 같은 인스턴스에 다시 바인딩하므로
 * 가변(JavaBean) 형태로 둔다. (생성자 바인딩이면 갱신되지 않는다.)
 */
@ConfigurationProperties("security")
class SecurityProperties {
    /** 토큰 없이 통과시킬 경로 패턴 (PathPattern 문법) */
    var publicPaths: List<String> = emptyList()

    /** 위에서부터 검사해 처음 일치한 규칙의 역할이 필요하다. 일치하는 규칙이 없으면 인증만 확인한다. */
    var requiredRoles: List<RoleRule> = emptyList()

    class RoleRule {
        var path: String = ""
        var role: String = ""
    }
}
