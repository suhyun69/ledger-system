# member MSA 설계서

> **변경 (2026-12-11): 인증·인가 제거.** 이 문서의 로그인·JWT·BCrypt·비밀번호·역할(ADMIN/USER)·관리자 계정·gateway 인증 필터 설명은 더 이상 유효하지 않습니다.
> - member: `password`, `roles` 컬럼 삭제(`V2__drop_member_auth.sql`). 가입은 `{"email"}` 만 받고, `/api/v1/members/login` 은 없습니다. `MemberView` 는 `id, email, createdAt, updatedAt`.
> - gateway: 인증 필터·`security.*`·`jwt.*` 설정 삭제. 라우팅·재시도만 합니다. 클라이언트가 보낸 `X-Member-Id` 를 그대로 전달합니다(검증하지 않음).
> - `/api/v1/admin/**` 경로는 그대로이며 역할 확인 없이 열려 있습니다.
> - `X-Member-Id` 가 필요한 API 에 헤더가 없으면 `400` (이전 `401`).
> - 메트릭 `member.login` 과 Grafana 로그인 패널 삭제. `JWT_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD` 환경변수 삭제.

> 이 문서만으로 프로젝트 전체를 처음부터 생성할 수 있도록 작성한 구현 명세입니다.
> 구현하는 사람(또는 AI 세션)은 **11장 구현 순서**대로 진행하고, **12장 완료 기준**을 모두 통과시키면 됩니다.
> 문서에 적힌 이름(디렉토리, 패키지, 서비스명, 경로, 포트, 컬럼명)은 그대로 사용합니다.

---

## 0. 요약

| 항목 | 결정 |
|---|---|
| 백엔드 서비스 | `member-api` 하나 (Consul/Config 서비스 이름: `member-service`) |
| 언어 / 프레임워크 | Kotlin, Spring Boot, Spring Cloud |
| 웹 스택 | member-api: Spring MVC (블로킹). gateway: Spring Cloud Gateway (WebFlux) |
| CQRS | 쓰기(command) = JPA, 읽기(query) = MyBatis. 같은 DB, 같은 DataSource |
| DB | PostgreSQL, 스키마는 Flyway 로 관리 |
| 인프라 | Gateway, Config Server, Consul, Kafka(Spring Cloud Bus 전용) |
| 인증/인가 | member-api 가 JWT 발급, gateway 가 검증·역할 인가 후 `X-Member-Id` 헤더 전달 |
| API 문서 | member-api 는 `/v3/api-docs` 생성만, Swagger UI 는 gateway 에서 제공 |
| 설정 | 로컬: Config Server `native` (리포 루트 `config-repo/` 마운트). 운영: `git` + GitHub webhook(`/monitor`) + Bus |
| 관측성 | OpenTelemetry → OTel Collector → Tempo(트레이스), Loki(로그). Prometheus(메트릭 scrape). Grafana 로 통합 조회 |

---

## 1. 기술 스택과 버전

모든 Gradle 프로젝트 공통. 아래 버전을 그대로 사용합니다.

| 항목 | 버전 |
|---|---|
| JDK (toolchain) | 25 |
| Kotlin | 2.4.21 (`kotlin("jvm")`, `kotlin("plugin.spring")`, member-api 는 `kotlin("plugin.jpa")` 추가) |
| Spring Boot | 4.2.0 |
| io.spring.dependency-management | 1.1.7 |
| Spring Cloud BOM | 2026.0.0 |
| springdoc-openapi | 3.2.1 |
| jjwt | 0.13.0 (`jjwt-api` implementation, `jjwt-impl`·`jjwt-jackson` runtimeOnly) |
| Kotest | 6.2.7 (`kotest-runner-junit5`, `kotest-assertions-core`, `kotest-extensions-spring`) |
| MockK | 1.14.13 |
| MyBatis Spring Boot Starter | 4.1.0 (`org.mybatis.spring.boot:mybatis-spring-boot-starter`) |
| datasource-micrometer | 2.3.1 (`net.ttddyy.observation:datasource-micrometer-spring-boot`) |
| OTel logback appender | 2.34.0-alpha (`io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0`, Boot BOM 의 OpenTelemetry 1.68.0 과 짝) |
| okhttp | 5.5.1 (`extra["okhttp.version"]` 로 고정. 아래 참고) |
| mockwebserver3 (gateway 테스트) | 5.5.1 |
| Gradle wrapper | 9.9.3 |

Docker 이미지:

| 용도 | 이미지 |
|---|---|
| Consul | `hashicorp/consul:2.1` |
| Kafka (KRaft) | `apache/kafka:4.3.1` |
| PostgreSQL | `postgres:17-alpine` |
| 빌드 / 런타임 | `eclipse-temurin:25-jdk` / `eclipse-temurin:25-jre` |
| OTel Collector | `otel/opentelemetry-collector-contrib:0.166.0` |
| Tempo | `grafana/tempo:2.10.11` (3.x 가 있으나 설정 형식이 달라 2.x 최신으로 고정) |
| Loki | `grafana/loki:3.7.11` |
| Prometheus | `prom/prometheus:v3.16.0` |
| Grafana | `grafana/grafana:13.4.0` |

> `latest` 태그는 쓰지 않습니다. 위 태그는 2026-12 구현 시점의 최신 안정 버전입니다.

공통 Gradle 설정:

```kotlin
kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xemit-jvm-type-annotations")
        javaParameters = true // MyBatis 생성자 매핑이 파라미터 이름을 쓰므로 필요 (member-api)
    }
}
tasks.withType<Test> { useJUnitPlatform() }

extra["springCloudVersion"] = "2026.0.0"
// Spring Cloud BOM(spring-cloud-commons-dependencies)이 okhttp 를 4.12.1 로 고정한다.
// OpenTelemetry OTLP exporter(okhttp sender)와 mockwebserver3 는 okhttp 5 가 필요하므로 덮어쓴다.
// 이 줄이 없으면 OTLP 트레이스·로그 전송과 gateway 테스트(MockWebServer)가 NoClassDefFoundError 로 깨진다.
extra["okhttp.version"] = "5.5.1"
```

---

## 2. 디렉토리 구조

각 서비스는 **독립된 Gradle 프로젝트**입니다(루트 멀티모듈 아님). 각자 `gradlew`, `settings.gradle.kts`, `build.gradle.kts`, `Dockerfile` 을 가집니다.

```
kotlin-msa/
├─ config-repo/                         # 설정 저장소. 운영에서는 이 디렉토리 내용이 별도 Git 저장소가 됨
│  ├─ application.yml
│  ├─ application-dev.yml
│  ├─ application-prod.yml
│  ├─ member-service.yml
│  ├─ member-service-dev.yml
│  ├─ member-service-prod.yml
│  ├─ gateway-service.yml
│  └─ gateway-service-prod.yml
├─ config-service/                      # Spring Cloud Config Server (+ Bus, config-monitor)
├─ gateway/                             # Spring Cloud Gateway (+ Swagger UI)
├─ member-api/                          # 회원 API (MVC + JPA + MyBatis)
├─ observability/
│  ├─ otel-collector.yml
│  ├─ tempo.yml
│  ├─ loki.yml
│  ├─ prometheus.yml
│  └─ grafana/
│     ├─ provisioning/
│     │  ├─ datasources/datasources.yml
│     │  └─ dashboards/dashboards.yml
│     └─ dashboards/
│        ├─ jvm-http.json
│        ├─ member-service.json
│        └─ gateway.json
├─ docs/
│  └─ member-msa-design.md              # 이 문서
├─ docker-compose.yml
├─ Makefile
└─ README.md
```

`settings.gradle.kts` 의 `rootProject.name`: `config-service`, `gateway`, `member-api`.

---

## 3. 런타임 구성

### 3.1 요청 흐름

```
Client ──→ gateway:8080 ──(JWT 검증, 역할 인가, Consul 조회 lb://member-service)──→ member-api:8080 ──→ member-db
```

### 3.2 설정 흐름

```
기동 시:   gateway, member-api ──(설정 요청)──→ config-service:8888 ──→ config-repo (로컬: 파일 / 운영: Git)
설정 변경: (운영) git push → GitHub webhook → POST config-service/monitor
          → Kafka 토픽 springCloudBus 로 갱신 이벤트 방송 → 대상 서비스가 설정 다시 받음
```

### 3.3 관측성 흐름

```
gateway, member-api, config-service
   ├─ 트레이스 ──OTLP/HTTP──→ otel-collector:4318 ──→ tempo:4317
   ├─ 로그     ──OTLP/HTTP──→ otel-collector:4318 ──→ loki:3100/otlp
   └─ 메트릭   ←──scrape──── prometheus (Consul SD, /actuator/prometheus)
tempo metrics-generator ──remote write──→ prometheus
grafana ──→ prometheus, loki, tempo
```

### 3.4 컨테이너와 포트

| compose 서비스 | 컨테이너 포트 | 호스트 포트 | 프로파일 | 비고 |
|---|---|---|---|---|
| consul | 8500 | 8500 | 기본 | UI 포함 |
| kafka | 9092 (내부), 9094 (외부) | 9094 | 기본 | Bus 전용 |
| member-db | 5432 | 5433 | 기본 | DB/계정/비번 모두 `member` |
| config-service | 8888 | 8888 | 기본 | |
| member-api | 8080 | 8081 | 기본 | 로컬 디버깅용 노출. 운영에서는 외부 노출 금지 |
| gateway | 8080 | 8080 | 기본 | 유일한 외부 진입점 |
| otel-collector | 4317, 4318 | 4317, 4318 | observability | |
| tempo | 3200, 4317 | 3200 | observability | 4317 은 내부 전용 |
| loki | 3100 | 3100 | observability | |
| prometheus | 9090 | 9090 | observability | |
| grafana | 3000 | 3000 | observability | 익명 Admin 로그인 (로컬 전용) |

기동 순서(`depends_on` + healthcheck): consul, kafka, member-db → config-service → member-api(Flyway 실행) → gateway.

---

## 4. member-api

### 4.1 의존성 (`member-api/build.gradle.kts`)

```kotlin
plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.spring") version "2.4.21"
    kotlin("plugin.jpa") version "2.4.21"          // @Entity 에 no-arg 생성자
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

allOpen { // JPA 프록시용
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.mybatis.spring.boot:mybatis-spring-boot-starter:4.1.0")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.cloud:spring-cloud-starter-consul-discovery")
    implementation("org.springframework.cloud:spring-cloud-starter-config")
    implementation("org.springframework.cloud:spring-cloud-starter-bus-kafka")

    implementation("org.springframework.security:spring-security-crypto")  // BCrypt 만 사용 (Spring Security 전체 X)
    implementation("io.jsonwebtoken:jjwt-api:0.13.0")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.13.0")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.13.0")

    implementation("org.springdoc:springdoc-openapi-starter-webmvc-api:3.2.1") // UI 없이 /v3/api-docs 만

    // 관측성
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    implementation("io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0:2.34.0-alpha") // Boot BOM 미관리
    implementation("io.micrometer:micrometer-registry-prometheus")
    implementation("net.ttddyy.observation:datasource-micrometer-spring-boot:2.3.1")

    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("io.kotest:kotest-runner-junit5:6.2.7")
    testImplementation("io.kotest:kotest-assertions-core:6.2.7")
    testImplementation("io.kotest:kotest-extensions-spring:6.2.7")
    testImplementation("io.mockk:mockk:1.14.13")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
```

> `spring-boot-starter-opentelemetry` 는 OTLP 메트릭 내보내기(`OtlpMeterRegistry`)도 켭니다. 메트릭은 Prometheus scrape 로만 수집하므로 `management.otlp.metrics.export.enabled: false` 로 끕니다(6.2, 7.1).
>
> Spring Boot 4 의 스타터/모듈 이름이 위와 다르면(예: `spring-boot-starter-opentelemetry` 가 OTLP exporter 를 포함하지 않는 경우) Boot 4.2 문서 기준으로 맞추되, 기능(OTLP 트레이스·로그 내보내기)은 그대로 유지합니다.

### 4.2 패키지 구조

```
member-api/src/main/kotlin/com/example/member/
├─ MemberApplication.kt                 # @SpringBootApplication, @EnableJpaAuditing, @MapperScan("com.example.member.query.mapper")
├─ command/                             # ── 쓰기 (JPA) ──
│  ├─ api/
│  │  ├─ MemberCommandController.kt     # POST /api/v1/members/join, POST /api/v1/members/login
│  │  └─ CommandDtos.kt                 # JoinRequest, JoinResponse, LoginRequest, LoginResponse
│  ├─ application/
│  │  ├─ MemberCommandService.kt        # @Transactional: join, login
│  │  └─ MemberMetrics.kt               # member.joined, member.login 카운터
│  └─ domain/
│     ├─ Member.kt                      # @Entity
│     ├─ Role.kt                        # enum USER, ADMIN
│     └─ MemberRepository.kt            # JpaRepository<Member, Long>
├─ query/                               # ── 읽기 (MyBatis) ──
│  ├─ api/
│  │  ├─ MemberQueryController.kt       # GET /api/v1/members/me, GET /api/v1/members/{memberId}
│  │  └─ AdminMemberQueryController.kt  # GET /api/v1/admin/members
│  ├─ application/
│  │  └─ MemberQueryService.kt          # @Transactional(readOnly = true)
│  ├─ mapper/
│  │  ├─ MemberQueryMapper.kt           # @Mapper 인터페이스
│  │  └─ RoleSetTypeHandler.kt          # varchar[] → Set<Role>
│  └─ dto/
│     ├─ MemberView.kt                  # 조회 모델 (password 없음)
│     └─ PageResponse.kt
├─ auth/
│  ├─ JwtProvider.kt                    # @RefreshScope, JWT 발급
│  ├─ PasswordConfig.kt                 # PasswordEncoder 빈 (BCrypt)
│  └─ AdminInitializer.kt               # ApplicationRunner, 관리자 계정 생성
├─ config/
│  ├─ OpenApiConfig.kt
│  └─ OpenTelemetryAppenderInstaller.kt # Logback OTel appender 에 OpenTelemetry 인스턴스 연결
└─ common/
   ├─ BaseTimeEntity.kt                 # @MappedSuperclass, created_at / updated_at
   ├─ exception/
   │  ├─ BusinessException.kt           # DuplicateEmailException, InvalidCredentialsException, MemberNotFoundException
   │  └─ GlobalExceptionHandler.kt      # @RestControllerAdvice
   └─ web/
      └─ Headers.kt                     # const val MEMBER_ID_HEADER = "X-Member-Id"

member-api/src/main/resources/
├─ application.yml
├─ logback-spring.xml
├─ mapper/MemberQueryMapper.xml
└─ db/migration/V1__create_member.sql
```

**CQRS 규칙**
- `command` 패키지는 JPA(`MemberRepository`)만 사용합니다. 조회 API 를 위해 JPA 를 쓰지 않습니다.
- `query` 패키지는 MyBatis(`MemberQueryMapper`)만 사용합니다. 쓰기 SQL 을 두지 않습니다.
- 로그인은 비밀번호 검증이 필요하므로 **command 쪽**에서 `MemberRepository.findByEmail` 로 처리합니다.
- 두 쪽은 같은 DataSource 를 씁니다. 트랜잭션 매니저는 `JpaTransactionManager`(Boot 자동 구성) 하나이며, MyBatis(`SqlSessionTemplate`)도 같은 커넥션·트랜잭션에 참여합니다.
- command → query 간 직접 호출은 하지 않습니다. 같은 테이블을 읽으므로 동기화 장치(이벤트, 별도 read 테이블)는 두지 않습니다.

### 4.3 DB 스키마 (`V1__create_member.sql`)

```sql
CREATE TABLE member
(
    id         BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    email      VARCHAR(255)  NOT NULL,
    password   VARCHAR(255)  NOT NULL,                  -- BCrypt 해시
    roles      VARCHAR(20)[] NOT NULL DEFAULT '{USER}', -- 예: {USER}, {ADMIN,USER}
    created_at TIMESTAMP(6)  NOT NULL DEFAULT now(),
    updated_at TIMESTAMP(6)  NOT NULL DEFAULT now(),
    CONSTRAINT uk_member_email UNIQUE (email)
);
```

### 4.4 도메인 (JPA)

`BaseTimeEntity`
```kotlin
@MappedSuperclass
@EntityListeners(AuditingEntityListener::class)
abstract class BaseTimeEntity {
    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: LocalDateTime? = null
        protected set

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime? = null
        protected set
}
```

`Member`
```kotlin
@Entity
@Table(name = "member")
class Member(
    @Column(nullable = false, unique = true)
    val email: String,

    @Column(nullable = false)
    var password: String,          // BCrypt 해시

    roles: Set<Role> = setOf(Role.USER),
) : BaseTimeEntity() {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    // PostgreSQL varchar[] 매핑. enum 배열 직접 매핑 대신 문자열 배열로 저장하고 도메인에서 변환한다.
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "roles", columnDefinition = "varchar(20)[]", nullable = false)
    private var roleNames: Array<String> = roles.map { it.name }.sorted().toTypedArray()

    val roles: Set<Role> get() = roleNames.map(Role::valueOf).toSet()
}
```

`MemberRepository`
```kotlin
interface MemberRepository : JpaRepository<Member, Long> {
    fun findByEmail(email: String): Member?
    fun existsByEmail(email: String): Boolean
}
```

### 4.5 조회 모델 (MyBatis)

`MemberView`
```kotlin
data class MemberView(
    val id: Long,
    val email: String,
    val roles: Set<Role>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)
```

`MemberQueryMapper`
```kotlin
@Mapper
interface MemberQueryMapper {
    fun findById(id: Long): MemberView?
    fun findAll(@Param("offset") offset: Long, @Param("limit") limit: Int): List<MemberView>
    fun count(): Long
}
```

`mapper/MemberQueryMapper.xml`
```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "https://mybatis.org/dtd/mybatis-3-mapper.dtd">
<mapper namespace="com.example.member.query.mapper.MemberQueryMapper">

    <resultMap id="memberView" type="com.example.member.query.dto.MemberView">
        <constructor>
            <idArg column="id" javaType="_long" name="id"/> <!-- _long = 원시 long (MyBatis 별칭 "long" 은 java.lang.Long) -->
            <arg column="email" javaType="string" name="email"/>
            <arg column="roles" javaType="java.util.Set" name="roles"
                 typeHandler="com.example.member.query.mapper.RoleSetTypeHandler"/>
            <arg column="created_at" javaType="java.time.LocalDateTime" name="createdAt"/>
            <arg column="updated_at" javaType="java.time.LocalDateTime" name="updatedAt"/>
        </constructor>
    </resultMap>

    <select id="findById" resultMap="memberView">
        SELECT id, email, roles, created_at, updated_at
        FROM member
        WHERE id = #{id}
    </select>

    <select id="findAll" resultMap="memberView">
        SELECT id, email, roles, created_at, updated_at
        FROM member
        ORDER BY id DESC
        LIMIT #{limit} OFFSET #{offset}
    </select>

    <select id="count" resultType="long">
        SELECT count(*) FROM member
    </select>
</mapper>
```

> `javaType` 은 MyBatis 타입 별칭입니다. `long` 은 `java.lang.Long` 이고 원시 타입은 `_long` 입니다. Kotlin 의 non-null `Long` 생성자 파라미터는 원시 `long` 으로 컴파일되므로 `long` 을 쓰면 "Failed to find a constructor" 로 기동에 실패합니다.

`RoleSetTypeHandler`: `BaseTypeHandler<Set<Role>>`. 읽기 시 `java.sql.Array.getArray()` 를 `Array<String>` 으로 받아 `Role.valueOf` 로 변환합니다. 쓰기 메서드(`setNonNullParameter`)는 `connection.createArrayOf("varchar", ...)` 로 구현합니다(조회 전용이지만 인터페이스 요구사항).

`PageResponse`
```kotlin
data class PageResponse<T>(val content: List<T>, val page: Int, val size: Int, val totalElements: Long)
```

### 4.6 API 명세

모든 경로는 gateway 기준이며 gateway 가 그대로 member-api 로 전달합니다(경로 재작성 없음).

| 메서드 | 경로 | 인증 | 역할 | 쪽 | 요청 | 응답 |
|---|---|---|---|---|---|---|
| POST | `/api/v1/members/join` | 불필요 | - | command | `JoinRequest` | `201` `JoinResponse` |
| POST | `/api/v1/members/login` | 불필요 | - | command | `LoginRequest` | `200` `LoginResponse` |
| GET | `/api/v1/members/me` | 필요 | 인증만 | query | 헤더 `X-Member-Id` | `200` `MemberView` |
| GET | `/api/v1/members/{memberId}` | 필요 | 인증만 | query | - | `200` `MemberView` |
| GET | `/api/v1/admin/members?page=0&size=20` | 필요 | ADMIN | query | - | `200` `PageResponse<MemberView>` |

DTO:

```kotlin
data class JoinRequest(
    @field:NotBlank @field:Email val email: String,
    @field:NotBlank @field:Size(min = 8, max = 64) val password: String,
)
data class JoinResponse(val id: Long)

data class LoginRequest(
    @field:NotBlank @field:Email val email: String,
    @field:NotBlank val password: String,
)
data class LoginResponse(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val expiresIn: Long, // 초
)
```

- `page` 기본 0, `size` 기본 20, 최대 100 (`size` 가 100 을 넘으면 100 으로 자름).
- `/me` 의 `X-Member-Id` 는 `@Parameter(hidden = true)` 로 문서에서 숨깁니다.

에러 응답 형식 (`GlobalExceptionHandler`):

```json
{ "status": 409, "error": "Conflict", "message": "이미 가입된 이메일입니다.", "path": "/api/v1/members/join" }
```

| 상황 | 예외 | 상태 |
|---|---|---|
| 입력 검증 실패 | `MethodArgumentNotValidException` | 400 |
| 이메일 중복 (사전 확인 또는 `uk_member_email` 위반 `DataIntegrityViolationException`) | `DuplicateEmailException` | 409 |
| 이메일 없음 또는 비밀번호 불일치 (구분하지 않음) | `InvalidCredentialsException` | 401, 메시지 "이메일 또는 비밀번호가 올바르지 않습니다." |
| 회원 없음 | `MemberNotFoundException` | 404 |
| `X-Member-Id` 헤더 없음 | `MissingRequestHeaderException` | 401 |

### 4.7 비즈니스 로직

**회원가입** (`MemberCommandService.join`, `@Transactional`)
1. `existsByEmail` 이면 `DuplicateEmailException`.
2. `passwordEncoder.encode(password)` 로 해시.
3. `Member(email, hash, setOf(Role.USER))` 저장. 동시 가입으로 unique 위반 시 `DuplicateEmailException` 으로 변환.
4. 커밋 후 `member.joined` 카운터 +1 (`TransactionSynchronizationManager.registerSynchronization` 의 `afterCommit` 또는 `@TransactionalEventListener(phase = AFTER_COMMIT)`).
5. `JoinResponse(id)` 반환.

**로그인** (`MemberCommandService.login`, `@Transactional(readOnly = true)`)
1. `findByEmail` → 없으면 `InvalidCredentialsException`.
2. `passwordEncoder.matches` 실패 → `InvalidCredentialsException`.
3. `jwtProvider.createToken(member.id, member.roles)` 발급.
4. `member.login` 카운터 (`result=success` 또는 `result=failure`).

**관리자 계정** (`AdminInitializer`, `ApplicationRunner`)
- `admin.email`, `admin.password` 가 둘 다 비어 있지 않고, 해당 이메일이 없을 때만 `roles = {ADMIN, USER}` 로 생성합니다.
- dev 프로파일에서만 기본값이 있습니다 (`config-repo/member-service-dev.yml`).

### 4.8 JWT

`JwtProvider` (`@RefreshScope @Component`)
- 생성자: `@Value("\${jwt.secret}") secret: String`, `@Value("\${jwt.expiration:PT1H}") expiration: Duration`
- 키: `Keys.hmacShaKeyFor(secret.toByteArray(UTF_8))` (HS256 이상, 비밀 키 32바이트 이상)
- 클레임:
  - `sub`: 회원 ID (문자열)
  - `roles`: 역할 이름 배열, 정렬 (예: `["ADMIN","USER"]`)
  - `iat`, `exp`
- `expiresInSeconds` 를 `LoginResponse.expiresIn` 으로 사용합니다.

### 4.9 OpenAPI (`OpenApiConfig`)

- 제목 `Member API`, 버전 `v1`.
- 서버 URL 을 `/` 로 지정합니다. Swagger UI 가 gateway 에서 열리므로 "Try it out" 요청이 gateway 로 갑니다.
- `bearerAuth` 보안 스킴(HTTP bearer, JWT)을 등록하고 전역 보안 요구사항으로 설정합니다.
- `/join`, `/login` 에는 `@SecurityRequirements` (빈 값)를 붙여 인증 불필요로 표시합니다.

### 4.10 `application.yml` (member-api)

```yaml
spring:
  application:
    name: member-service
  profiles:
    default: dev
  config:
    import: optional:configserver:${CONFIG_SERVER_URI:http://localhost:8888}
  cloud:
    config:
      fail-fast: true
```

나머지 설정은 전부 `config-repo` 에 둡니다.

### 4.11 로그 (`logback-spring.xml`)

- Spring Boot 기본 콘솔 appender 를 유지합니다(로그 줄에 traceId, spanId 포함 — Boot 의 로그 상관관계 기본 동작).
- `io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender` 를 추가하고 root 에 연결합니다.
- `OpenTelemetryAppenderInstaller`: 애플리케이션 기동 시 Spring 의 `OpenTelemetry` 빈으로 `OpenTelemetryAppender.install(openTelemetry)` 를 호출합니다.
- 결과: 같은 로그가 콘솔과 OTLP(→ Loki) 양쪽으로 나가며, OTLP 로그에는 `trace_id`, `span_id` 가 붙습니다.

gateway, config-service 도 같은 방식으로 구성합니다.

### 4.12 테스트 (member-api)

Kotest + Testcontainers(PostgreSQL, `@ServiceConnection`). Config Server 는 테스트에서 끕니다(`spring.cloud.config.enabled=false`, Consul·Bus 비활성화, 필요한 설정은 `src/test/resources/application.yml` 에).

필수 테스트:
- **`MemberCommandServiceTest`** (MockK 단위 테스트)
  - 가입 성공 시 비밀번호가 해시되어 저장됨
  - 중복 이메일이면 409 예외
  - 이메일 없음과 비밀번호 불일치가 같은 예외
- **`MemberApiIntegrationTest`** (Testcontainers)
  - 가입 → 로그인 → `X-Member-Id` 로 `/me` 조회까지 성공
  - 응답에 `password` 필드 없음
  - `roles` 가 `["USER"]`
- **`MemberQueryMapperTest`**: MyBatis 가 `varchar[]` 와 `LocalDateTime` 을 올바르게 매핑
- **`JwtProviderTest`**: `sub` 와 `roles` 클레임, 만료 시간
- **`AdminInitializerTest`**: 설정이 있으면 ADMIN 생성, 이미 있으면 생성 안 함, 설정이 비어 있으면 생성 안 함

---

## 5. gateway

### 5.1 의존성

```kotlin
implementation("org.springframework.cloud:spring-cloud-starter-gateway-server-webflux")
implementation("org.springframework.cloud:spring-cloud-starter-consul-discovery")
implementation("org.springframework.cloud:spring-cloud-starter-config")
implementation("org.springframework.cloud:spring-cloud-starter-bus-kafka")
implementation("org.springframework.boot:spring-boot-starter-actuator")
implementation("org.springdoc:springdoc-openapi-starter-webflux-ui:3.2.1")
implementation("io.jsonwebtoken:jjwt-api:0.13.0")
runtimeOnly("io.jsonwebtoken:jjwt-impl:0.13.0")
runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.13.0")
implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
implementation("io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0")
implementation("io.micrometer:micrometer-registry-prometheus")
implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")
implementation("org.jetbrains.kotlin:kotlin-reflect")
// test: spring-boot-starter-webflux-test, kotest, com.squareup.okhttp3:mockwebserver3
```

### 5.2 구조

```
gateway/src/main/kotlin/com/example/gateway/
├─ GatewayApplication.kt
├─ config/SecurityProperties.kt        # @ConfigurationProperties("security"): publicPaths, requiredRoles
├─ filter/AuthenticationFilter.kt      # AbstractGatewayFilterFactory, default-filters 로 모든 라우트에 적용
├─ util/JwtUtil.kt                     # JWT 파싱, memberId(sub)·roles 추출
└─ config/OpenTelemetryAppenderInstaller.kt
```

`application.yml` 은 member-api 와 같은 형식이며 `spring.application.name: gateway-service` 입니다.

### 5.3 `AuthenticationFilter` 동작

1. 들어온 요청의 `X-Member-Id` 헤더를 **항상 제거**합니다(클라이언트 위조 방지).
2. 경로가 `security.public-paths` 와 일치하면 그대로 통과합니다.
3. `Authorization: Bearer <token>` 이 없거나 형식이 틀리면 401.
4. JWT 서명·만료 검증 실패면 401.
5. `security.required-roles` 를 위에서부터 검사해 처음 일치한 규칙의 역할이 토큰 `roles` 에 없으면 403. 일치하는 규칙이 없으면 인증만으로 통과합니다.
6. `X-Member-Id: <sub>` 헤더를 추가해 전달합니다.
7. 에러 응답 본문: `{"status":401,"error":"Unauthorized","path":"/api/v1/..."}`. 로그는 WARN.
8. `SecurityProperties` 변경(Bus 갱신)이 다음 요청부터 반영되어야 합니다. 경로 패턴 파싱 결과를 캐시하더라도 원본 리스트가 바뀌면 다시 파싱합니다.

### 5.4 테스트 (gateway)

- **`AuthenticationFilterTest`**
  - 공개 경로는 토큰 없이 통과
  - 토큰 없음/형식 오류/서명 오류/만료 → 401
  - USER 토큰으로 `/api/v1/admin/**` → 403, ADMIN 토큰 → 통과
  - 클라이언트가 보낸 `X-Member-Id` 는 제거되고 토큰의 `sub` 로 대체
- **`GatewayRoutingTest`**: MockWebServer 를 member-service 로 두고 라우팅, 헤더 전달 확인
- **`GatewayRetryTest`**: GET 503 은 재시도, POST 는 재시도 안 함

---

## 6. config-service

### 6.1 의존성

```kotlin
implementation("org.springframework.cloud:spring-cloud-config-server")
implementation("org.springframework.cloud:spring-cloud-config-monitor")   // POST /monitor (Git webhook 수신)
implementation("org.springframework.cloud:spring-cloud-starter-bus-kafka")
implementation("org.springframework.cloud:spring-cloud-starter-consul-discovery")
implementation("org.springframework.boot:spring-boot-starter-actuator")
implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
implementation("io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0")
implementation("io.micrometer:micrometer-registry-prometheus")
implementation("org.jetbrains.kotlin:kotlin-reflect")
```

`ConfigApplication` 에 `@EnableConfigServer`.

### 6.2 `config-service/src/main/resources/application.yml`

config-service 자신의 설정은 config-repo 에서 받지 않고 이 파일에 모두 둡니다.

```yaml
server:
  port: 8888

spring:
  application:
    name: config-service
  profiles:
    default: native            # 로컬. 운영은 SPRING_PROFILES_ACTIVE=git
  cloud:
    stream:
      kafka:
        binder:
          brokers: ${KAFKA_BROKERS:localhost:9094}
    consul:
      host: ${CONSUL_HOST:localhost}
      port: ${CONSUL_PORT:8500}
      discovery:
        health-check-path: /actuator/health
        health-check-interval: 10s
        instance-id: ${spring.application.name}:${random.value}
        prefer-ip-address: true
        health-check-critical-timeout: 1m

management:
  endpoints:
    web:
      exposure:
        include: health, info, prometheus, busrefresh   # /monitor 는 actuator 가 아닌 일반 엔드포인트라 여기 넣지 않음
  tracing:
    sampling:
      probability: ${TRACING_SAMPLING_PROBABILITY:1.0}
  opentelemetry:                # Boot 4.2 키 확인 완료
    resource-attributes:
      deployment.environment: ${SPRING_PROFILES_ACTIVE:native}
    tracing:
      export:
        otlp:
          endpoint: ${OTLP_ENDPOINT:http://localhost:4318}/v1/traces
    logging:
      export:
        otlp:
          endpoint: ${OTLP_ENDPOINT:http://localhost:4318}/v1/logs
  otlp:
    metrics:
      export:
        enabled: false                # 메트릭은 Prometheus 가 /actuator/prometheus 를 scrape
  metrics:
    tags:
      application: ${spring.application.name}

---
spring:
  config:
    activate:
      on-profile: native
  cloud:
    config:
      server:
        native:
          search-locations: file:${CONFIG_REPO_PATH:../config-repo}/

---
spring:
  config:
    activate:
      on-profile: git
  cloud:
    config:
      server:
        git:
          uri: ${CONFIG_GIT_URI}
          default-label: ${CONFIG_GIT_BRANCH:main}
          username: ${CONFIG_GIT_USERNAME:}
          password: ${CONFIG_GIT_TOKEN:}
          clone-on-start: true
          force-pull: true
          timeout: 10
```

- config-service 의 프로파일(`native` / `git`)은 **설정 저장소 종류**입니다. 각 서비스가 요청하는 프로파일(`dev` / `prod`)과는 별개입니다.
- 로컬 compose 에서는 `CONFIG_REPO_PATH=/config-repo` 로 지정하고, `./config-repo:/config-repo:ro` 로 마운트합니다.
- 로컬에서는 설정 변경을 하지 않습니다. `/monitor`, `/actuator/busrefresh` 는 존재만 하고 쓰지 않습니다. 운영과 같은 경로를 확인하고 싶으면 `make refresh` 로 테스트할 수 있습니다.

### 6.3 테스트

- **`ConfigServerTest`**: native 프로파일로 테스트용 config-repo 디렉토리(`src/test/resources/config-repo`)를 지정한 뒤, `GET /member-service/dev` 가 `member-service-dev.yml`, `application-dev.yml`, `member-service.yml`, `application.yml` 을 우선순위 순서대로 반환하는지 확인. Kafka·Consul 은 비활성화합니다.
  - Spring Cloud Config 는 **프로파일 파일이 애플리케이션 이름보다 우선**합니다. 즉 `application-dev.yml` 이 `member-service.yml` 보다 앞섭니다. 서비스 전용 기본값을 공통 dev 설정이 덮어쓸 수 있다는 점에 주의합니다.
  - 테스트는 `src/test/resources/application.yml` 이 main 의 `application.yml` 을 가리므로 `@SpringBootTest(properties = [...])` 로 native 프로파일과 `search-locations=classpath:/config-repo/` 를 지정합니다.

---

## 7. config-repo (설정 파일 내용)

> 플레이스홀더 `${...}` 는 설정을 **받는 서비스**가 자기 환경변수로 해석합니다.
> 운영 비밀값(JWT 비밀 키, DB 비밀번호, Git 토큰)은 Git 에 평문으로 넣지 않고 환경변수로만 주입합니다.

### 7.1 `application.yml` (모든 서비스 공통)

```yaml
spring:
  cloud:
    consul:
      host: ${CONSUL_HOST:localhost}
      port: ${CONSUL_PORT:8500}
      discovery:
        health-check-path: /actuator/health
        health-check-interval: 10s
        instance-id: ${spring.application.name}:${random.value}
        prefer-ip-address: true
        health-check-critical-timeout: 1m
    stream:
      kafka:
        binder:
          brokers: ${KAFKA_BROKERS:localhost:9094}
  kafka:
    bootstrap-servers: ${KAFKA_BROKERS:localhost:9094}
    listener:
      observation-enabled: true   # Bus 이벤트 수신도 트레이스
    template:
      observation-enabled: true
  reactor:
    context-propagation: auto     # gateway(WebFlux)에서 traceId 를 MDC 로 전달

jwt:
  secret: ${JWT_SECRET}           # 기본값 없음. dev 는 application-dev.yml 에서 기본값 제공

management:
  endpoints:
    web:
      exposure:
        include: health, info, prometheus
  otlp:
    metrics:
      export:
        enabled: false                # 메트릭은 Prometheus 가 /actuator/prometheus 를 scrape
  metrics:
    tags:
      application: ${spring.application.name}
    distribution:
      percentiles-histogram:
        http.server.requests: true    # p95/p99, exemplar 용 히스토그램
  tracing:
    sampling:
      probability: 0.1
  opentelemetry:                      # Boot 4.2 키 확인 완료
    resource-attributes:
      deployment.environment: ${SPRING_PROFILES_ACTIVE:dev}
    tracing:
      export:
        otlp:
          endpoint: ${OTLP_ENDPOINT:http://localhost:4318}/v1/traces
    logging:
      export:
        otlp:
          endpoint: ${OTLP_ENDPOINT:http://localhost:4318}/v1/logs
```

### 7.2 `application-dev.yml`

```yaml
jwt:
  secret: ${JWT_SECRET:local-dev-secret-key-for-kotlin-msa-must-be-at-least-256-bits}

management:
  tracing:
    sampling:
      probability: 1.0
  endpoints:
    web:
      exposure:
        include: health, info, prometheus, refresh, busrefresh

logging:
  level:
    com.example: DEBUG
```

### 7.3 `application-prod.yml`

```yaml
management:
  tracing:
    sampling:
      probability: 0.1
logging:
  level:
    root: INFO
```

### 7.4 `member-service.yml`

```yaml
server:
  port: 8080

spring:
  datasource:
    url: ${DB_URL:jdbc:postgresql://localhost:5433/member}
    username: ${DB_USERNAME:member}
    password: ${DB_PASSWORD:member}
  jpa:
    open-in-view: false
    hibernate:
      ddl-auto: validate
  flyway:
    enabled: true
    locations: classpath:db/migration

mybatis:
  mapper-locations: classpath:mapper/**/*.xml
  configuration:
    map-underscore-to-camel-case: true

jwt:
  expiration: ${JWT_EXPIRATION:PT1H}

admin:
  email: ${ADMIN_EMAIL:}
  password: ${ADMIN_PASSWORD:}
```

### 7.5 `member-service-dev.yml`

```yaml
admin:
  email: ${ADMIN_EMAIL:admin@example.com}
  password: ${ADMIN_PASSWORD:admin1234}
```

### 7.6 `member-service-prod.yml`

```yaml
spring:
  datasource:
    url: ${DB_URL}
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
```

### 7.7 `gateway-service.yml`

```yaml
server:
  port: 8080

spring:
  cloud:
    consul:
      discovery:
        query-passing: true      # 헬스 체크 통과 인스턴스로만 라우팅
    gateway:
      server:
        webflux:
          metrics:
            enabled: true          # spring_cloud_gateway_requests_seconds (라우트별 요청 수·지연, 기본값 false)
          httpclient:
            connect-timeout: 1000
            response-timeout: 5s
          default-filters:
            - AuthenticationFilter
            - name: Retry
              args:
                retries: 3
                statuses: [BAD_GATEWAY, SERVICE_UNAVAILABLE, GATEWAY_TIMEOUT]
                series: []
                methods: [GET]   # 멱등 메서드만 재시도
                backoff:
                  firstBackoff: 100ms
                  maxBackoff: 500ms
                  factor: 2
                  basedOnPreviousValue: true
          routes:
            - id: member-service-route
              uri: lb://member-service
              predicates:
                - Path=/api/v1/members/**, /api/v1/admin/members/**
            - id: member-api-docs-route
              uri: lb://member-service
              predicates:
                - Path=/member/v3/api-docs
              filters:
                - RewritePath=/member/v3/api-docs, /v3/api-docs
              metadata:
                response-timeout: 10000
                connect-timeout: 2000

security:
  public-paths:
    - /api/v1/members/join
    - /api/v1/members/login
    - /*/v3/api-docs
  required-roles:
    - path: /api/v1/admin/**
      role: ADMIN

springdoc:
  swagger-ui:
    urls:
      - name: member
        url: /member/v3/api-docs
    urls-primary-name: member
```

### 7.8 `gateway-service-prod.yml`

```yaml
springdoc:
  swagger-ui:
    enabled: false   # 운영에서 Swagger UI 를 열지 않으려면 false (정책에 따라 조정)
```

### 7.9 Bus 로 갱신되는 것과 안 되는 것

| 갱신됨 (재시작 불필요) | 갱신 안 됨 (재시작 필요) |
|---|---|
| `jwt.secret`, `jwt.expiration` (`JwtProvider` 가 `@RefreshScope`) | DataSource 접속 정보 |
| gateway `security.public-paths`, `security.required-roles` | `server.port` |
| gateway 라우트 | OTLP 엔드포인트, Kafka 접속 정보 |
| `logging.level.*` | Consul 등록 정보 |
| 샘플링 비율 | |

`jwt.secret` 은 member-api 와 gateway 가 반드시 같아야 하므로 공통 `application.yml` 에만 둡니다. 바꾸면 기존 토큰이 모두 무효가 됩니다.

---

## 8. 관측성

### 8.1 앱 공통 (gateway, member-api, config-service)

| 신호 | 앱 구성 | 내보내기 |
|---|---|---|
| 트레이스 | Micrometer Tracing + OpenTelemetry 브리지 (`spring-boot-starter-opentelemetry`) | OTLP/HTTP → `otel-collector:4318/v1/traces` |
| 로그 | Logback + `OpenTelemetryAppender` | OTLP/HTTP → `otel-collector:4318/v1/logs` |
| 메트릭 | Micrometer + `micrometer-registry-prometheus` | `/actuator/prometheus` (Prometheus 가 scrape). OTLP 메트릭 내보내기는 끔 |

- 전파 형식: W3C `traceparent`. gateway → member-api 호출이 하나의 트레이스로 이어집니다.
- member-api 의 SQL 실행(JPA, MyBatis 모두)은 `datasource-micrometer` 로 span 이 남습니다.
- Bus 이벤트(Kafka)는 `spring.kafka.listener/template.observation-enabled` 로 트레이스됩니다.
- 샘플링: dev 1.0, prod 0.1.
- compose 에서 모든 앱에 `OTLP_ENDPOINT=http://otel-collector:4318` 을 줍니다. observability 프로파일을 띄우지 않았을 때 OTLP 전송 실패 로그가 나와도 앱 동작에는 영향이 없어야 합니다.

**커스텀 메트릭 (member-api, `MemberMetrics`)**

| 이름 | 타입 | 태그 | 시점 |
|---|---|---|---|
| `member.joined` | Counter | - | 가입 트랜잭션 커밋 후 |
| `member.login` | Counter | `result=success\|failure` | 로그인 처리 직후 |

Prometheus 에서는 `member_joined_total`, `member_login_total` 로 보입니다.

### 8.2 `observability/otel-collector.yml`

```yaml
receivers:
  otlp:
    protocols:
      grpc:
        endpoint: 0.0.0.0:4317
      http:
        endpoint: 0.0.0.0:4318

processors:
  memory_limiter:
    check_interval: 1s
    limit_mib: 256
  batch: {}

exporters:
  otlp/tempo:
    endpoint: tempo:4317
    tls:
      insecure: true
  otlphttp/loki:
    endpoint: http://loki:3100/otlp

service:
  pipelines:
    traces:
      receivers: [otlp]
      processors: [memory_limiter, batch]
      exporters: [otlp/tempo]
    logs:
      receivers: [otlp]
      processors: [memory_limiter, batch]
      exporters: [otlphttp/loki]
```

### 8.3 `observability/tempo.yml`

`grafana/tempo:2.10.11` 단일 바이너리, 로컬 파일 저장, metrics-generator 로 서비스 그래프·span 메트릭을 Prometheus 에 remote write.

```yaml
stream_over_http_enabled: true

server:
  http_listen_port: 3200

distributor:
  receivers:
    otlp:
      protocols:
        grpc:
          endpoint: 0.0.0.0:4317

storage:
  trace:
    backend: local
    local:
      path: /var/tempo/traces
    wal:
      path: /var/tempo/wal

metrics_generator:
  registry:
    external_labels:
      source: tempo
  storage:
    path: /var/tempo/generator/wal
    remote_write:
      - url: http://prometheus:9090/api/v1/write
        send_exemplars: true
  traces_storage:
    path: /var/tempo/generator/traces   # local-blocks 프로세서용

overrides:
  defaults:
    metrics_generator:
      processors: [service-graphs, span-metrics, local-blocks]
```

> Tempo 3.x 는 아키텍처와 설정 형식이 바뀌어 위 설정이 맞지 않습니다. 3.x 로 올릴 때는 3.x 예제 설정 기준으로 다시 작성합니다.
> Tempo 이미지는 uid 10001 로 실행되어 named volume(`/var/tempo`)에 쓰지 못하므로 compose 에서 `user: "0"` 으로 실행합니다(로컬 전용).

### 8.4 `observability/loki.yml`

단일 바이너리, 파일시스템 저장, TSDB 스키마 v13, OTLP 수신(structured metadata 허용).

```yaml
auth_enabled: false

server:
  http_listen_port: 3100

common:
  path_prefix: /loki
  replication_factor: 1
  ring:
    kvstore:
      store: inmemory
  storage:
    filesystem:
      chunks_directory: /loki/chunks
      rules_directory: /loki/rules

schema_config:
  configs:
    - from: 2024-01-01
      store: tsdb
      object_store: filesystem
      schema: v13
      index:
        prefix: index_
        period: 24h

limits_config:
  allow_structured_metadata: true
```

OTLP 로그의 `service.name` 은 Loki 라벨 `service_name` 이 되고, `trace_id`·`span_id` 는 structured metadata 로 저장됩니다.

### 8.5 `observability/prometheus.yml`

```yaml
global:
  scrape_interval: 15s

scrape_configs:
  - job_name: spring
    metrics_path: /actuator/prometheus
    consul_sd_configs:
      - server: consul:8500
    relabel_configs:
      - source_labels: [__meta_consul_service]
        regex: consul
        action: drop
      - source_labels: [__meta_consul_service]
        target_label: service
```

Prometheus 실행 옵션:
- `--config.file=/etc/prometheus/prometheus.yml`
- `--web.enable-remote-write-receiver`: Tempo metrics-generator 수신
- `--enable-feature=exemplar-storage`: 지연 그래프의 exemplar → Tempo 링크

### 8.6 Grafana provisioning

`provisioning/datasources/datasources.yml`:

| 데이터소스 | uid | URL | 연동 |
|---|---|---|---|
| Prometheus | `prometheus` | `http://prometheus:9090` | `exemplarTraceIdDestinations`: `trace_id` → `tempo` |
| Loki | `loki` | `http://loki:3100` | `derivedFields`: structured metadata `trace_id` → `tempo` (matcherType `label`) |
| Tempo | `tempo` | `http://tempo:3200` | `tracesToLogsV2` → `loki` (traceId 로 필터), `serviceMap` → `prometheus`, `nodeGraph` 활성화 |

`provisioning/dashboards/dashboards.yml`: `/var/lib/grafana/dashboards` 의 JSON 을 자동 로드.

대시보드 (`observability/grafana/dashboards/`):

| 파일 | 패널 |
|---|---|
| `jvm-http.json` | 서비스 선택 변수(`application`). HTTP 요청 수, 에러율(5xx), p95/p99 지연(exemplar 표시), 힙 사용량, GC 일시정지, 라이브 스레드 |
| `member-service.json` | 가입 수(`member_joined_total` rate), 로그인 성공/실패(`member_login_total` by result), DB 커넥션 풀(HikariCP) |
| `gateway.json` | 라우트별 요청 수·업스트림 지연(`spring_cloud_gateway_requests_seconds`, 7.7 의 `metrics.enabled` 필요), 401·403 비율, Retry 발생(업스트림 호출 수 `http_client_requests_seconds_count` − 라우트 요청 수로 근사) |

Grafana 환경변수(로컬): `GF_AUTH_ANONYMOUS_ENABLED=true`, `GF_AUTH_ANONYMOUS_ORG_ROLE=Admin`, `GF_AUTH_DISABLE_LOGIN_FORM=true`.

---

## 9. docker-compose.yml

- 프로젝트 이름 `kotlin-msa`.
- 기본 프로파일: consul, kafka, member-db, config-service, member-api, gateway.
- `observability` 프로파일: otel-collector, tempo, loki, prometheus, grafana.
- 볼륨: `member-db-data`, `tempo-data`, `loki-data`, `prometheus-data`, `grafana-data`.

서비스별 핵심 설정:

**consul**: `agent -server -ui -node=server-1 -bootstrap-expect=1 -client=0.0.0.0`. healthcheck `consul members`.

**kafka**: KRaft 단일 노드.
- 리스너: `PLAINTEXT://:9092`(컨테이너 간), `CONTROLLER://:9093`, `EXTERNAL://:9094`(호스트 → `localhost:9094`).
- 내부 토픽 복제 수 1.
- healthcheck `kafka-broker-api-versions.sh --bootstrap-server localhost:9092`.

**member-db**: `POSTGRES_DB/USER/PASSWORD=member`, 호스트 5433. healthcheck `pg_isready -U member -d member`.

**config-service**:
- `build: ./config-service`
- `depends_on`: consul, kafka (healthy)
- 환경변수: `SPRING_PROFILES_ACTIVE=native`, `CONFIG_REPO_PATH=/config-repo`, `CONSUL_HOST=consul`, `KAFKA_BROKERS=kafka:9092`, `OTLP_ENDPOINT=http://otel-collector:4318`
- 볼륨 `./config-repo:/config-repo:ro`
- healthcheck: JRE 이미지에 curl 이 없으므로 bash `/dev/tcp` 로 `/actuator/health` 의 `UP` 확인

**member-api**:
- `build: ./member-api`
- `depends_on`: member-db, consul, config-service, kafka (healthy)
- 환경변수:
  - `SPRING_PROFILES_ACTIVE=${SPRING_PROFILES_ACTIVE:-dev}`
  - `CONFIG_SERVER_URI=http://config-service:8888`
  - `DB_URL=jdbc:postgresql://member-db:5432/member`, `DB_USERNAME=member`, `DB_PASSWORD=member`
  - `CONSUL_HOST=consul`, `KAFKA_BROKERS=kafka:9092`
  - `OTLP_ENDPOINT=http://otel-collector:4318`
  - `JWT_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`: 값 없이 선언(호스트 셸에 있을 때만 전달)
- 포트 `8081:8080`

**gateway**:
- `build: ./gateway`
- `depends_on`: consul, config-service, kafka (healthy), member-api (started)
- 환경변수:
  - `SPRING_PROFILES_ACTIVE`, `CONFIG_SERVER_URI`, `CONSUL_HOST`, `KAFKA_BROKERS`, `OTLP_ENDPOINT`
  - `JWT_SECRET`: 값 없이 선언
- 포트 `8080:8080`

**observability 프로파일**:
- **otel-collector:** `./observability/otel-collector.yml` 을 설정 파일로 마운트, 4317·4318 노출
- **tempo:** `-config.file=/etc/tempo.yml`, 3200 노출, `tempo-data:/var/tempo`
- **loki:** `-config.file=/etc/loki/local-config.yaml` 로 `loki.yml` 마운트, 3100 노출, `loki-data:/loki`
- **prometheus:** 8.5 의 실행 옵션, 9090 노출, `prometheus-data:/prometheus`
- **grafana:** provisioning 과 dashboards 마운트, 3000 노출, 8.6 의 환경변수

**Dockerfile** (세 서비스 공통 형식):

```dockerfile
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN ./gradlew dependencies --no-daemon -q > /dev/null
COPY src src
RUN ./gradlew bootJar --no-daemon -q -x test

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /workspace/build/libs/*-SNAPSHOT.jar app.jar
EXPOSE 8080          # config-service 는 8888
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
```

---

## 10. Makefile

| 타겟 | 동작 |
|---|---|
| `make up` | `docker compose up -d --build` 후 config-service, member-api(`localhost:8081`), gateway 의 `/actuator/health` 가 `UP` 이 될 때까지 대기. 이어서 Consul 에서 `member-service` 가 passing 이 될 때까지 대기 |
| `make up-obs` | `docker compose --profile observability up -d --build` 후 `make up` 과 같은 대기. Grafana `http://localhost:3000` 안내 |
| `make down` | `docker compose --profile observability down` |
| `make clean` | `down` + 볼륨 삭제 (`-v`) |
| `make logs s=<서비스>` | `docker compose logs -f <서비스>` |
| `make ps` | `docker compose ps` |
| `make db` | `docker compose exec member-db psql -U member -d member` |
| `make refresh [s=member-service]` | `POST localhost:8888/actuator/busrefresh` (s 가 있으면 `/actuator/busrefresh/<s>:**`) |

대기 로직: 최대 60회 × 2초 동안 `curl -fs <url> | grep -q '"UP"'`. 실패하면 `make logs s=<이름>` 을 안내하고 exit 1.

---

## 11. 구현 순서

1. **골격**: 루트 디렉토리 구조, 세 Gradle 프로젝트 생성(wrapper 포함), Dockerfile, `.gitignore`.
2. **config-service + config-repo**: 6장, 7장. `ConfigServerTest` 통과.
3. **member-api 도메인·DB**: Flyway V1, `Member`, `BaseTimeEntity`, `MemberRepository`, MyBatis 매퍼·XML·TypeHandler. `MemberQueryMapperTest` 통과.
4. **member-api command/query API**: 서비스, 컨트롤러, DTO, 예외 처리, JWT, AdminInitializer, OpenAPI. 4.12 테스트 통과.
5. **gateway**: 인증 필터, 라우트, Swagger UI. 5.4 테스트 통과.
6. **docker-compose + Makefile (기본 프로파일)**: `make up` 후 12.1 확인.
7. **관측성**: 앱에 OTel·Prometheus 의존성과 logback 설정, `observability/` 파일, compose observability 프로파일. `make up-obs` 후 12.2 확인.
8. **README.md**: 실행 방법, 포트 표, API 예시(curl), 운영 전환 절차(13장) 요약.

각 단계마다 해당 프로젝트에서 `./gradlew test` 가 통과해야 다음 단계로 넘어갑니다.

---

## 12. 완료 기준

### 12.1 기본 기능 (`make up`)

```bash
# 가입
curl -s -X POST localhost:8080/api/v1/members/join \
  -H 'Content-Type: application/json' \
  -d '{"email":"user@example.com","password":"password123"}'
# → 201 {"id":<n>}

# 같은 이메일 재가입 → 409

# 로그인
TOKEN=$(curl -s -X POST localhost:8080/api/v1/members/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"user@example.com","password":"password123"}' | jq -r .accessToken)

# 틀린 비밀번호 → 401

# 내 정보
curl -s localhost:8080/api/v1/members/me -H "Authorization: Bearer $TOKEN"
# → 200 {"id":..,"email":"user@example.com","roles":["USER"],"createdAt":..,"updatedAt":..}  (password 없음)

# 토큰 없이 /me → 401
# X-Member-Id 위조 (토큰 없이 헤더만) → 401

# USER 토큰으로 관리자 API → 403
curl -s -o /dev/null -w '%{http_code}' localhost:8080/api/v1/admin/members -H "Authorization: Bearer $TOKEN"

# ADMIN (dev 기본 계정 admin@example.com / admin1234) 로그인 후 관리자 API → 200, PageResponse
```

- Swagger UI `http://localhost:8080/swagger-ui.html` 에서 member 문서가 보이고, Authorize 에 토큰을 넣은 뒤 `/me` 호출이 성공합니다.
- Consul UI `http://localhost:8500` 에 `config-service`, `member-service`, `gateway-service` 가 passing 상태로 보입니다.
- `curl localhost:8888/member-service/dev` 가 config-repo 의 설정을 반환합니다.
- `make refresh` 가 204/200 을 반환하고, member-api·gateway 로그에 refresh 이벤트 수신이 남습니다.

### 12.2 관측성 (`make up-obs`)

- **Prometheus** `http://localhost:9090/targets`: `spring` job 에 세 서비스가 UP.
- **Grafana Explore → Tempo:** `/me` 요청의 트레이스가 `gateway-service` → `member-service` → SQL span 으로 이어집니다.
- **Grafana Explore → Loki:** `{service_name="member-service"}` 로 로그가 조회되고, 로그의 `trace_id` 링크로 Tempo 트레이스가 열립니다.
- **트레이스 → 로그:** Tempo 트레이스 화면에서 "Logs for this span" 으로 Loki 로그가 열립니다.
- **대시보드:** 세 대시보드가 자동 등록되어 있고, 가입/로그인 후 `member_joined_total`, `member_login_total` 이 증가합니다.
- **서비스 그래프:** Tempo 의 Service Graph 에 gateway → member-service 가 보입니다.

---

## 13. 운영 전환 (git + webhook)

로컬과 같은 코드·이미지를 쓰며, 아래만 바꿉니다. 코드 수정은 없습니다.

1. `config-repo/` 내용을 별도 Git 저장소(예: `kotlin-msa-config`)의 루트에 push 합니다. 파일 구조는 그대로 둡니다.
2. config-service 환경변수:
   - `SPRING_PROFILES_ACTIVE=git`
   - `CONFIG_GIT_URI`, `CONFIG_GIT_BRANCH`(기본 `main`)
   - `CONFIG_GIT_USERNAME`, `CONFIG_GIT_TOKEN`
   - `KAFKA_BROKERS`, `CONSUL_HOST`, `OTLP_ENDPOINT`
3. member-api, gateway 환경변수:
   - `SPRING_PROFILES_ACTIVE=prod`
   - `JWT_SECRET`(두 서비스 같은 값, 32바이트 이상)
   - member-api 는 추가로 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`
4. GitHub 저장소 webhook:
   - Payload URL `https://<config-service>/monitor`
   - Content type `application/json`
   - 이벤트 push 만
5. 동작: push → `/monitor` → config-monitor 가 바뀐 파일명으로 대상 판단
   - `member-service*.yml` → member-service 만
   - `application*.yml` → 전체 서비스
   
   → Bus(Kafka)로 갱신 방송.

**운영 보안 규칙**
- `/monitor` 만 인그레스로 외부에 노출하고 GitHub webhook IP 대역만 허용합니다(config-monitor 는 webhook 서명을 검증하지 않음).
- `/actuator/busrefresh` 와 나머지 actuator 는 내부망에서만 접근합니다.
- gateway 라우트에 config-service 를 넣지 않습니다. 외부 진입점은 gateway 와 `/monitor` 뿐입니다.
- member-api 포트는 외부에 노출하지 않습니다(`X-Member-Id` 를 신뢰하기 때문).
- 설정 저장소의 `main` 브랜치는 보호하고 PR 리뷰를 거쳐 병합합니다.
- 비밀값은 Git 에 넣지 않습니다. 필요하면 Config Server 암호화(`{cipher}...` + `ENCRYPT_KEY`)로 확장합니다.

---

## 부록 A. 기존 리포에서 이 설계로 옮길 때

이 문서는 빈 디렉토리에서 생성하는 기준으로 작성했습니다. 기존 `kotlin-msa` 리포를 이 구조로 바꾸는 경우 다음을 정리합니다.

| 처리 | 대상 |
|---|---|
| 삭제 | `order/`, `payment/`, `product/`, `shipping/`, `debezium/`, `logging/` |
| 삭제 (compose) | redis, connect(Debezium), product·order·payment·shipping 과 각 DB, elasticsearch, fluent-bit, kibana |
| 이동 | `config-service/src/main/resources/config-repo/` → 루트 `config-repo/` (내용은 7장으로 교체) |
| 이름 변경 | `member/` → `member-api/` (`rootProject.name = "member-api"`) |
| 재작성 | member-api: WebFlux·R2DBC·코루틴 → MVC·JPA·MyBatis. Flyway V1~V4 삭제 후 V1 하나로 (기존 DB 볼륨은 `make clean` 으로 삭제) |
| 축소 | gateway: member 외 라우트·역할 규칙·Swagger 항목 제거 |
| 추가 | `observability/`, compose observability 프로파일, OTel 의존성 |

---

## 부록 B. 구현 중 바로잡은 내용 (2026-12)

처음 작성한 설계와 달리 실제 구현·검증 과정에서 바꾼 내용입니다. 본문에는 이미 반영되어 있습니다.

| # | 항목 | 처음 설계 | 바뀐 내용 | 이유 |
|---|---|---|---|---|
| 1 | Config Server 우선순위 (6.3) | `member-service-dev` → `member-service` → `application-dev` → `application` | `member-service-dev` → `application-dev` → `member-service` → `application` | Spring Cloud Config 는 프로파일 파일을 애플리케이션 이름보다 우선한다 |
| 2 | MyBatis `idArg` (4.5) | `javaType="long"` | `javaType="_long"` | MyBatis 별칭 `long` 은 `java.lang.Long`. Kotlin non-null `Long` 은 원시 `long` 이라 생성자를 찾지 못해 기동 실패 |
| 3 | okhttp 버전 (1장) | 언급 없음 | `extra["okhttp.version"] = "5.5.1"` (세 프로젝트) | Spring Cloud BOM 이 4.12.1 로 고정 → OTLP exporter·mockwebserver3 가 `NoClassDefFoundError` |
| 4 | OTLP 메트릭 (4.1, 6.2, 7.1) | 언급 없음 | `management.otlp.metrics.export.enabled: false` | `spring-boot-starter-opentelemetry` 가 OTLP 메트릭도 내보내 Prometheus scrape 와 중복 |
| 5 | gateway 메트릭 (7.7) | 언급 없음 | `spring.cloud.gateway.server.webflux.metrics.enabled: true` | 기본값 false. gateway 대시보드의 라우트별 요청 수·지연에 필요 |
| 6 | Tempo (1장, 8.3) | 최신 안정 태그 | `2.10.11` + `stream_over_http_enabled`, `local-blocks`, `user: "0"` | 3.x 는 설정 형식이 달라 본문 설정을 쓸 수 없음 |
| 7 | 라이브러리·이미지 버전 (1장) | "최신 안정" | 구체 버전으로 고정 | 재현 가능한 빌드 |
