# order MSA 설계서

> **변경 (2026-12-11): 인증·인가 제거.** gateway 가 JWT 검증과 역할 확인을 하지 않습니다. order-api 는 여전히 `X-Member-Id` 로 요청 회원을 알지만, 이제 호출자가 직접 보내며 검증되지 않습니다.
> 헤더가 없으면 `400`(이전 `401`), Swagger 에 `X-Member-Id` 헤더 파라미터가 보이고 `bearerAuth` 는 없습니다. 구매자/판매자 전이 규칙과 주문 당사자 확인은 그대로입니다.
> `/api/v1/admin/orders/**` 는 역할 확인 없이 열려 있습니다. 회원 응답에서 `roles` 가 빠져 `MemberResponse` 는 `id` 만 받습니다.

> `member-api` 와 같은 방식으로 `order-api` 를 추가하기 위한 구현 명세입니다.
> 공통 사항(기술 스택 버전, 로그 설정, Dockerfile 형식, config-service 동작)은 [member MSA 설계서](member-msa-design.md)를 따르며, 여기서는 **다른 점과 추가되는 것**만 적습니다.
> 구현하는 사람(또는 AI 세션)은 **12장 구현 순서**대로 진행하고, **13장 완료 기준**을 모두 통과시키면 됩니다.
> 문서에 적힌 이름(디렉토리, 패키지, 서비스명, 경로, 포트, 컬럼명)은 그대로 사용합니다.

---

## 0. 요약

| 항목 | 결정 |
|---|---|
| 백엔드 서비스 | `order-api` (Consul/Config 서비스 이름: `order-service`) |
| 언어 / 프레임워크 | Kotlin, Spring Boot, Spring Cloud (member-api 와 같은 버전) |
| 웹 스택 | Spring MVC (블로킹) |
| CQRS | 쓰기(command) = JPA, 읽기(query) = MyBatis. 같은 DB, 같은 DataSource |
| DB | PostgreSQL (`order-db`, DB-per-service), 스키마는 Flyway 로 관리 |
| 테이블 | `orders`, `order_histories`. 주문 생성·상태 변경 시 두 테이블을 **하나의 트랜잭션**으로 기록 |
| 수수료 | 결제 총액의 10% (버림). `orders.amount` 는 수수료를 **제외한** 금액, `orders.fee` 는 수수료 |
| 인증/인가 | order-api 는 JWT 를 다루지 않음. gateway 가 넣어 주는 `X-Member-Id` 를 신뢰 |
| 회원 조회 | member-api 를 **OpenFeign 동기 호출** (`lb://member-service`, Consul) |
| 장애 대응 | Feign `Retryer` 재시도 + Resilience4j 서킷브레이커 (Spring Cloud CircuitBreaker) |
| API 문서 | `/v3/api-docs` 생성만, Swagger UI 는 gateway 에서 제공 (`order` 항목 추가) |
| 관측성 | member-api 와 동일 (OTel 트레이스·로그, Prometheus 메트릭) + 주문·수수료·서킷브레이커 메트릭 |

---

## 1. 기술 스택과 버전

[member 설계서 1장](member-msa-design.md#1-기술-스택과-버전)과 같습니다. 추가되는 의존성:

| 항목 | 버전 |
|---|---|
| `spring-cloud-starter-openfeign` | Spring Cloud BOM 2026.0.0 관리 |
| `spring-cloud-starter-loadbalancer` | Spring Cloud BOM 관리 |
| `spring-cloud-starter-circuitbreaker-resilience4j` | Spring Cloud BOM 관리 |
| mockwebserver3 (테스트) | 5.5.1 |

member-api 에서 **빼는** 의존성: `spring-security-crypto`, `jjwt-*` (order-api 는 비밀번호·JWT 를 다루지 않음).

---

## 2. 디렉토리 구조 (추가분)

```
ledger-system/
├─ config-repo/
│  ├─ order-service.yml                 # 추가
│  └─ order-service-prod.yml            # 추가
├─ order-api/                           # 추가. 독립 Gradle 프로젝트 (gradlew, settings.gradle.kts, Dockerfile)
├─ observability/grafana/dashboards/
│  └─ order-service.json                # 추가
└─ docs/
   └─ order-msa-design.md               # 이 문서
```

`order-api/settings.gradle.kts` 의 `rootProject.name = "order-api"`.

---

## 3. 런타임 구성

### 3.1 요청 흐름

```
Client ──→ gateway:8080 ──(JWT 검증, X-Member-Id 주입, lb://order-service)──→ order-api:8080 ──→ order-db
                                                                                  │
                                                     (주문 생성 시 판매자 확인, Feign) └──→ member-api:8080 (lb://member-service)
```

- order-api → member-api 호출은 gateway 를 거치지 않는 **내부 호출**입니다. member-api 와 같은 신뢰 모델(내부망 전용)입니다.
- 트레이스는 gateway → order-service → member-service 가 하나로 이어집니다 (Feign Micrometer observation 기본 활성).

### 3.2 컨테이너와 포트 (추가분)

| compose 서비스 | 컨테이너 포트 | 호스트 포트 | 비고 |
|---|---|---|---|
| order-db | 5432 | 5434 | DB/계정/비번 모두 `order` |
| order-api | 8080 | 8082 | 로컬 디버깅용 노출. 운영에서는 외부 노출 금지 |

기동 순서: consul, kafka, member-db, order-db → config-service → member-api → order-api → gateway.

---

## 4. order-api

### 4.1 의존성 (`order-api/build.gradle.kts`)

member-api 의 `build.gradle.kts` 를 복사한 뒤 아래만 바꿉니다.

```kotlin
dependencies {
    // 제거: spring-security-crypto, jjwt-api, jjwt-impl, jjwt-jackson

    // 추가
    implementation("org.springframework.cloud:spring-cloud-starter-openfeign")
    implementation("org.springframework.cloud:spring-cloud-starter-loadbalancer")
    implementation("org.springframework.cloud:spring-cloud-starter-circuitbreaker-resilience4j")

    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
}
```

`extra["okhttp.version"] = "5.5.1"`, `javaParameters = true`, `allOpen` 설정은 member-api 와 같습니다.

### 4.2 패키지 구조

```
order-api/src/main/kotlin/com/example/order/
├─ OrderApplication.kt                  # @SpringBootApplication, @EnableJpaAuditing, @EnableFeignClients,
│                                       # @ConfigurationPropertiesScan, @MapperScan("com.example.order.query.mapper")
├─ command/                             # ── 쓰기 (JPA) ──
│  ├─ api/
│  │  ├─ OrderCommandController.kt      # POST /api/v1/orders, POST /api/v1/orders/{orderNo}/status
│  │  └─ CommandDtos.kt                 # CreateOrderRequest, CreateOrderResponse, ChangeStatusRequest
│  ├─ application/
│  │  ├─ OrderCommandService.kt         # create (Feign → TransactionTemplate), changeStatus (@Transactional)
│  │  └─ OrderMetrics.kt                # order.created, order.status.changed, order.fee
│  └─ domain/
│     ├─ Order.kt                       # @Entity (orders)
│     ├─ OrderHistory.kt                # @Entity (order_histories), INSERT 전용
│     ├─ OrderStatus.kt                 # enum + 전이 규칙
│     ├─ OrderActor.kt                  # enum BUYER, SELLER (전이 권한)
│     ├─ PayMethod.kt                   # enum
│     ├─ FeePolicy.kt                   # 수수료 계산
│     ├─ OrderRepository.kt
│     └─ OrderHistoryRepository.kt
├─ query/                               # ── 읽기 (MyBatis) ──
│  ├─ api/
│  │  ├─ OrderQueryController.kt        # GET /api/v1/orders, /{orderNo}, /{orderNo}/histories
│  │  └─ AdminOrderQueryController.kt   # GET /api/v1/admin/orders
│  ├─ application/
│  │  └─ OrderQueryService.kt           # @Transactional(readOnly = true)
│  ├─ mapper/
│  │  └─ OrderQueryMapper.kt            # @Mapper
│  └─ dto/
│     ├─ OrderView.kt
│     ├─ OrderHistoryView.kt
│     └─ PageResponse.kt
├─ client/member/                       # ── member-api 연동 (Feign) ──
│  ├─ MemberClient.kt                   # @FeignClient(name = "member-service")
│  ├─ MemberResponse.kt
│  ├─ MemberNotFoundException.kt        # member-api 404 (서킷 ignore 대상)
│  ├─ MemberClientConfig.kt             # ErrorDecoder, Retryer 빈 (Feign 자식 컨텍스트 전용, @Configuration 없음)
│  ├─ MemberClientProperties.kt         # @ConfigurationProperties("member-client"): retry.period / max-period / max-attempts
│  ├─ MemberErrorDecoder.kt
│  ├─ CountingRetryer.kt                # Retryer.Default 위임 + 재시도 카운터
│  └─ MemberClientFallbackFactory.kt
├─ config/
│  ├─ OpenApiConfig.kt                  # 제목 "Order API", 버전 v1, bearerAuth (member 와 같은 방식)
│  ├─ FeignCircuitBreakerConfig.kt      # CircuitBreakerNameResolver 빈 (서킷 이름 = Feign 클라이언트 이름)
│  ├─ CircuitBreakerEventLogger.kt      # 서킷 상태 전이 WARN 로그
│  └─ OpenTelemetryAppenderInstaller.kt
└─ common/
   ├─ BaseTimeEntity.kt
   ├─ exception/
   │  ├─ BusinessException.kt
   │  └─ GlobalExceptionHandler.kt
   └─ web/
      └─ Headers.kt                     # const val MEMBER_ID_HEADER = "X-Member-Id"

order-api/src/main/resources/
├─ application.yml
├─ logback-spring.xml
├─ mapper/OrderQueryMapper.xml
└─ db/migration/V1__create_orders.sql
```

**CQRS 규칙**은 member-api 와 같습니다. command 는 JPA 만, query 는 MyBatis 만 사용하고, command → query 직접 호출은 하지 않습니다.

### 4.3 DB 스키마 (`V1__create_orders.sql`)

```sql
CREATE TABLE orders
(
    no         BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, -- 주문번호
    buyer_id   BIGINT       NOT NULL,
    seller_id  BIGINT       NOT NULL,
    pay_method VARCHAR(30)  NOT NULL,                  -- PayMethod enum 이름
    amount     BIGINT       NOT NULL,                  -- 수수료 제외 금액 (원)
    fee        BIGINT       NOT NULL,                  -- 수수료 (원)
    status     VARCHAR(30)  NOT NULL,                  -- OrderStatus enum 이름
    version    BIGINT       NOT NULL DEFAULT 0,        -- 낙관적 락
    created_at TIMESTAMP(6) NOT NULL DEFAULT now(),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT now(),
    CONSTRAINT ck_orders_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_orders_fee_non_negative CHECK (fee >= 0),
    CONSTRAINT ck_orders_buyer_ne_seller CHECK (buyer_id <> seller_id)
);

CREATE INDEX ix_orders_buyer ON orders (buyer_id, no DESC);
CREATE INDEX ix_orders_seller ON orders (seller_id, no DESC);
CREATE INDEX ix_orders_status ON orders (status, no DESC);

CREATE TABLE order_histories
(
    id          BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    order_no    BIGINT       NOT NULL,
    from_status VARCHAR(30),                           -- 생성 이력은 NULL
    to_status   VARCHAR(30)  NOT NULL,
    changed_by  BIGINT       NOT NULL,                 -- 변경한 회원 ID (X-Member-Id)
    reason      VARCHAR(255),
    created_at  TIMESTAMP(6) NOT NULL DEFAULT now(),
    CONSTRAINT fk_order_histories_order FOREIGN KEY (order_no) REFERENCES orders (no)
);

CREATE INDEX ix_order_histories_order ON order_histories (order_no, id);
```

- `version`, `created_at`, `updated_at` 은 기술용 컬럼입니다.
- `order_histories` 는 **INSERT 만** 합니다. UPDATE·DELETE 하는 코드를 두지 않습니다.

### 4.4 수수료 (`FeePolicy`)

| 항목 | 규칙 |
|---|---|
| 입력 | 결제 총액 `total` (요청 DTO 의 `totalAmount`) |
| 수수료 | `fee = floor(total × 10 / 100)` (Long 정수 연산, 버림. 넘침을 피하려고 100 단위로 나눠 계산) |
| 저장 금액 | `amount = total - fee` |
| 불변 조건 | 항상 `amount + fee == total` |
| 요율 | `FeePolicy.RATE_PERCENT = 10` 상수. 이미 만든 주문은 저장된 `fee` 를 쓰므로 요율을 바꿔도 영향 없음. 요율 변경은 코드 배포로 다룸 |

```kotlin
data class FeeBreakdown(val amount: Long, val fee: Long)

object FeePolicy {
    const val RATE_PERCENT = 10L

    fun calculate(total: Long): FeeBreakdown {
        require(total > 0) { "결제 금액은 0보다 커야 합니다." }
        // total * 10 은 Long.MAX_VALUE / 10 을 넘으면 넘치므로 나눗셈을 먼저 한다 (양수에서 결과는 같다).
        val fee = total / 100 * RATE_PERCENT + total % 100 * RATE_PERCENT / 100
        return FeeBreakdown(amount = total - fee, fee = fee)
    }
}
```

| 결제 총액 | amount | fee |
|---|---|---|
| 10,000 | 9,000 | 1,000 |
| 10,005 | 9,005 | 1,000 |
| 9 | 9 | 0 |
| 1 | 1 | 0 |

부동소수점(`Double`)은 쓰지 않습니다. 결제 총액이 1원 이상이면 `amount > 0` 이 항상 성립합니다.

### 4.5 주문 상태 (`OrderStatus`)

| 상태 | 의미 |
|---|---|
| `CREATED` | 주문 생성 (결제 대기) |
| `PAID` | 결제 완료 |
| `PREPARING` | 상품 준비 중 |
| `SHIPPING` | 배송 중 |
| `DELIVERED` | 배송 완료 |
| `CONFIRMED` | 구매 확정 (종료) |
| `CANCELLED` | 주문 취소 (종료) |
| `RETURN_REQUESTED` | 반품 요청 |
| `RETURNED` | 반품 완료 (종료) |

```
CREATED ─→ PAID ─→ PREPARING ─→ SHIPPING ─→ DELIVERED ─→ CONFIRMED
   │         │         │                        │
   └─────────┴─────────┴──→ CANCELLED           └─→ RETURN_REQUESTED ─→ RETURNED
```

전이 규칙과 권한:

| from | to | 변경 가능 주체 |
|---|---|---|
| `CREATED` | `PAID` | BUYER |
| `CREATED`, `PAID`, `PREPARING` | `CANCELLED` | BUYER |
| `PAID` | `PREPARING` | SELLER |
| `PREPARING` | `SHIPPING` | SELLER |
| `SHIPPING` | `DELIVERED` | SELLER |
| `DELIVERED` | `CONFIRMED` | BUYER |
| `DELIVERED` | `RETURN_REQUESTED` | BUYER |
| `RETURN_REQUESTED` | `RETURNED` | SELLER |

- 규칙은 `OrderStatus` 안에 둡니다: `fun canTransitionTo(to: OrderStatus): Boolean`, `fun allowedActor(to: OrderStatus): OrderActor`.
- 요청한 회원이 주문의 `buyer_id`/`seller_id` 어느 쪽인지로 `OrderActor` 를 정합니다. 둘 다 아니면 403.
- 표에 없는 전이는 `InvalidOrderStatusTransitionException` (409), 주체가 맞지 않으면 `OrderAccessDeniedException` (403).

`PayMethod`: `CARD`, `BANK_TRANSFER`, `MOBILE`. 포인트 결제는 없고, 회원 예치금 사용(`depositAmount`)이 그 역할을 한다.

### 4.6 도메인 (JPA)

`Order`
```kotlin
@Entity
@Table(name = "orders")
class Order private constructor(
    @Column(name = "buyer_id", nullable = false, updatable = false) val buyerId: Long,
    @Column(name = "seller_id", nullable = false, updatable = false) val sellerId: Long,
    @Enumerated(EnumType.STRING)
    @Column(name = "pay_method", nullable = false, updatable = false) val payMethod: PayMethod,
    @Column(nullable = false, updatable = false) val amount: Long,   // 수수료 제외
    @Column(nullable = false, updatable = false) val fee: Long,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false) var status: OrderStatus,
) : BaseTimeEntity() {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "no")
    val no: Long? = null

    @Version
    val version: Long = 0

    fun changeStatus(to: OrderStatus, actor: OrderActor) { /* 4.5 규칙 검증 후 status = to */ }
    fun actorOf(memberId: Long): OrderActor? = when (memberId) { buyerId -> BUYER; sellerId -> SELLER; else -> null }

    companion object {
        fun create(buyerId: Long, sellerId: Long, payMethod: PayMethod, totalAmount: Long): Order {
            val (amount, fee) = FeePolicy.calculate(totalAmount)
            return Order(buyerId, sellerId, payMethod, amount, fee, OrderStatus.CREATED)
        }
    }
}
```

`OrderHistory`: `id`, `orderNo`, `fromStatus`(nullable), `toStatus`, `changedBy`, `reason`, `createdAt`(`@CreatedDate`). 모든 필드 `val`, `updatable = false`.

### 4.7 트랜잭션

**주문 생성** (`OrderCommandService.create`, 메서드에 `@Transactional` 없음)
1. `buyerId == sellerId` 면 `SelfOrderNotAllowedException` (400).
2. **트랜잭션 밖에서** `memberClient.getMember(sellerId)` 로 판매자를 확인합니다. Feign 호출을 기다리는 동안 DB 커넥션을 잡지 않기 위해서입니다. `MemberNotFoundException` 은 `SellerNotFoundException(sellerId)` (400) 으로 바꿉니다.
3. `transactionTemplate.execute { ... }` 안에서:
   - `orderRepository.saveAndFlush(Order.create(...))`
   - `orderHistoryRepository.save(OrderHistory(orderNo, from = null, to = CREATED, changedBy = buyerId))`
4. 커밋 후 `order.created`, `order.fee` 메트릭을 기록합니다.
5. `CreateOrderResponse(orderNo, totalAmount, amount, fee, depositAmount, paymentAmount)` 를 반환합니다.

### 예치금 사용 금액 (`orders.deposit_amount`, V2)

| 이름 | 뜻 | 예 |
|---|---|---|
| 예치금 사용 `depositAmount` | 회원 예치금으로 낼 금액 (`orders.deposit_amount`) | 4,000 |
| 결제 총액 요청 `totalAmount`, 응답·조회 `paymentAmount` | 결제수단으로 낼 금액 | 6,000 |
| 저장 금액 응답·조회 `totalAmount` | 예치금 + 결제 총액 = `amount + fee` | 10,000 |
| 수수료 `fee` | 저장 금액의 10% (버림) | 1,000 |
| `amount` | 저장 금액 - 수수료 (`orders.amount`) | 9,000 |

- 예치금·결제 총액은 0 이상, 합(저장 금액)은 1원 이상이어야 합니다 (아니면 `400`). 전액 예치금(결제 총액 0)도 됩니다.
- 요청의 `totalAmount` 는 결제 총액, 응답·조회의 `totalAmount` 는 저장 금액입니다. 예치금이 0 이면 둘이 같아 기존 호출과 호환됩니다.
- 예치금을 쓰면 주문 생성 트랜잭션 안에서 ledger-api 에 예치금 예약(`DEPOSIT_RESERVED`)을 동기로 기록합니다 (`DepositReservation`).
  예치금이 모자라면 `409`, 원장 장애면 `503` 이고 주문은 남지 않습니다. 결제완료·취소 때의 원장 기록은 `docs/ledger-msa-design.md` 1-4b.

> 같은 클래스 안에서 `@Transactional` 메서드를 호출하면 프록시를 거치지 않아 트랜잭션이 적용되지 않습니다. 그래서 생성은 `TransactionTemplate` 을 씁니다.

**상태 변경** (`OrderCommandService.changeStatus`, `@Transactional`)
1. `orderRepository.findById(orderNo)` → 없으면 `OrderNotFoundException` (404).
2. `order.actorOf(memberId)` → null 이면 `OrderAccessDeniedException` (403).
3. `order.changeStatus(to, actor)` (전이·주체 검증).
4. `orderHistoryRepository.save(OrderHistory(orderNo, from, to, memberId, reason))`.
5. 커밋 후 `order.status.changed{to}` 메트릭.

**보장**
- `orders` 와 `order_histories` 쓰기 중 하나라도 실패하면 둘 다 롤백됩니다.
- 동시에 같은 주문의 상태를 바꾸면 `@Version` 충돌(`ObjectOptimisticLockingFailureException`)이 나고 409 로 응답합니다. 이력도 함께 롤백됩니다.

### 4.8 회원 조회 (OpenFeign)

```kotlin
@FeignClient(
    name = "member-service",
    configuration = [MemberClientConfig::class],
    fallbackFactory = MemberClientFallbackFactory::class,
)
interface MemberClient {
    @GetMapping("/api/v1/members/{memberId}")
    fun getMember(@PathVariable memberId: Long): MemberResponse
}

data class MemberResponse(val id: Long, val roles: Set<String>)   // 나머지 필드는 무시
```

- member-api 에 이미 있는 `GET /api/v1/members/{memberId}` 를 재사용합니다. **member-api 는 수정하지 않습니다.**
- 구매자(`X-Member-Id`)는 gateway 에서 JWT 로 검증했으므로 다시 조회하지 않습니다.
- 상태 변경·조회 API 에서는 member-api 를 호출하지 않습니다.

`MemberErrorDecoder`:

| member-api 응답 | 결과 |
|---|---|
| 404 | `MemberNotFoundException` (재시도 안 함. 서비스에서 `SellerNotFoundException` 으로 변환) |
| 502, 503, 504 | `RetryableException` (재시도 대상) |
| 그 밖의 응답 | `FeignException` (재시도 안 함. 서킷 실패로 기록되고 fallback 에서 `MemberServiceUnavailableException`) |

연결 실패·read 타임아웃(`IOException`)은 Feign 이 `RetryableException` 으로 바꾸므로 재시도 대상입니다.

### 4.9 재시도와 서킷브레이커

**감싸는 순서**

```
CircuitBreaker( Feign Retryer( LoadBalancer → HTTP 호출 ) )
```

- 재시도는 Feign `Retryer` 가 합니다. 시도할 때마다 LoadBalancer 가 인스턴스를 다시 고르므로 다른 인스턴스로 갈 수 있습니다.
- 서킷브레이커는 재시도까지 끝난 결과를 **1건**으로 기록합니다.

**재시도** (`CountingRetryer`, `Retryer.Default(period = 100ms, maxPeriod = 200ms, maxAttempts = 3)` 에 위임. 값은 `member-client.retry.*` 로 설정)

| 항목 | 값 |
|---|---|
| 대상 | `GET /api/v1/members/{id}` (멱등) |
| 최대 시도 | 3회 (처음 호출 포함) |
| 간격 | 100ms → 150ms (`Retryer.Default` 는 1.5배씩 증가, 최대 200ms) |
| 타임아웃 | connect 300ms, read 1000ms |
| 카운터 | 재시도할 때마다 `member.client.retry` +1 |

- `CountingRetryer.clone()` 은 새 인스턴스를 돌려줘야 합니다. Feign 이 요청마다 `clone()` 으로 상태를 새로 만듭니다.
- 재시도 값은 `@Value` 가 아니라 `MemberClientProperties` 로 받습니다. Feign 자식 컨텍스트에서는 `@Value` 문자열을 `Duration` 으로 바꾸지 못해 기동에 실패합니다.
- **최악 지연**: 3 × (0.3s + 1.0s) + 0.25s ≈ **4.15초**. gateway `response-timeout: 5s` 보다 짧아야 합니다. 타임아웃·횟수를 바꿀 때 이 합이 5초를 넘지 않게 합니다.

**서킷브레이커** (Resilience4j, 인스턴스 이름 `member-service`)

- `CircuitBreakerNameResolver` 빈을 등록해 서킷 이름을 Feign 클라이언트 이름(`member-service`)으로 고정합니다. 기본 이름(`MemberClient#getMember(Long)`)은 설정 키로 쓰기 어렵습니다.
- Resilience4j TimeLimiter 는 끕니다 (`spring.cloud.circuitbreaker.resilience4j.disable-time-limiter: true`). 기본값 1초가 재시도 전체 시간보다 짧아 재시도 도중에 호출이 끊기기 때문입니다. 시간 제한은 Feign 타임아웃이 맡습니다.
- 스레드 풀도 끕니다 (`disable-thread-pool: true`). 호출 스레드에서 실행해야 트레이스·MDC 가 이어집니다.
- 404(`MemberNotFoundException`)는 장애가 아니므로 `ignore-exceptions` 로 실패율 계산에서 뺍니다.

**Fallback** (`MemberClientFallbackFactory`)
- 원인이 `MemberNotFoundException` 이면 그대로 다시 던집니다. Spring Cloud CircuitBreaker 는 무시 대상 예외에도 fallback 을 호출합니다.
- 그 밖에는(서킷 OPEN 의 `CallNotPermittedException`, 재시도 소진, 타임아웃) `MemberServiceUnavailableException` (503) 을 던집니다.
- 가짜 회원 데이터를 돌려주지 않습니다. 판매자를 확인하지 못한 주문은 만들지 않습니다.

**헬스 체크**: 서킷 상태를 `/actuator/health` 에 넣지 않습니다 (`management.health.circuitbreakers.enabled: false`). member 장애 때문에 order-service 까지 Consul 에서 빠지는 연쇄 장애를 막기 위해서입니다.

**로그**: `CircuitBreakerEventLogger` 가 `CircuitBreakerRegistry` 의 `onStateTransition` 이벤트를 WARN 으로 남깁니다 (예: `circuit member-service CLOSED -> OPEN`).

### 4.10 조회 모델 (MyBatis)

```kotlin
data class OrderView(
    val no: Long,
    val buyerId: Long,
    val sellerId: Long,
    val payMethod: PayMethod,
    val amount: Long,       // 수수료 제외
    val fee: Long,
    val totalAmount: Long,  // amount + fee (SQL 에서 계산)
    val status: OrderStatus,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)

data class OrderHistoryView(
    val id: Long,
    val orderNo: Long,
    val fromStatus: OrderStatus?,
    val toStatus: OrderStatus,
    val changedBy: Long,
    val reason: String?,
    val createdAt: LocalDateTime,
)
```

```kotlin
@Mapper
interface OrderQueryMapper {
    fun findByNo(no: Long): OrderView?
    fun findByBuyer(@Param("buyerId") buyerId: Long, @Param("offset") offset: Long, @Param("limit") limit: Int): List<OrderView>
    fun countByBuyer(buyerId: Long): Long
    fun findBySeller(@Param("sellerId") sellerId: Long, @Param("offset") offset: Long, @Param("limit") limit: Int): List<OrderView>
    fun countBySeller(sellerId: Long): Long
    fun findAll(@Param("status") status: OrderStatus?, @Param("offset") offset: Long, @Param("limit") limit: Int): List<OrderView>
    fun count(@Param("status") status: OrderStatus?): Long
    fun findHistories(orderNo: Long): List<OrderHistoryView>
    fun findAllHistories(@Param("offset") offset: Long, @Param("limit") limit: Int): List<OrderHistoryView>  // 최신순
    fun countHistories(): Long
}
```

- XML 의 `resultMap` 은 생성자 매핑(`<constructor>`)을 쓰고, non-null `Long` 은 `javaType="_long"` 으로 적습니다 ([member 설계서 부록 B #2](member-msa-design.md#부록-b-구현-중-바로잡은-내용-2026-12)).
- enum 은 MyBatis 기본 `EnumTypeHandler`(이름 매핑)를 씁니다.
- `totalAmount` 는 `SELECT amount + fee AS total_amount` 로 계산합니다.
- 이력은 `ORDER BY id` (오래된 것부터).

### 4.11 API 명세

모든 경로는 gateway 기준이며 경로 재작성 없이 order-api 로 전달됩니다. 모든 API 는 인증이 필요합니다.

| 메서드 | 경로 | 역할 | 쪽 | 요청 | 응답 |
|---|---|---|---|---|---|
| POST | `/api/v1/orders` | 인증만 | command | `CreateOrderRequest` | `201` `CreateOrderResponse` |
| POST | `/api/v1/orders/{orderNo}/status` | 인증만 (주문 당사자) | command | `ChangeStatusRequest` | `200` `OrderStatusResponse` |
| GET | `/api/v1/orders?as=BUYER&page=0&size=20` | 인증만 | query | `as`: `BUYER`(기본) / `SELLER` | `200` `PageResponse<OrderView>` |
| GET | `/api/v1/orders/{orderNo}` | 인증만 (주문 당사자) | query | - | `200` `OrderView` |
| GET | `/api/v1/orders/{orderNo}/histories` | 인증만 (주문 당사자) | query | - | `200` `List<OrderHistoryView>` |
| GET | `/api/v1/admin/orders?status=PAID&page=0&size=20` | ADMIN | query | `status` 선택 | `200` `PageResponse<OrderView>` |
| GET | `/api/v1/admin/orders/histories?page=0&size=20` | ADMIN | query | - | `200` `PageResponse<OrderHistoryView>` (전체 이력, 최신순. dashboard 용) |

DTO:

```kotlin
data class CreateOrderRequest(
    @field:NotNull @field:Positive val sellerId: Long?,      // nullable + @NotNull: 누락 시 Jackson 오류 대신 검증 400
    @field:NotNull val payMethod: PayMethod?,
    @field:NotNull @field:PositiveOrZero val totalAmount: Long?,   // 결제 총액: 결제수단으로 낼 금액
    @field:PositiveOrZero val depositAmount: Long? = null,         // 예치금 사용 금액 (기본 0). 저장 금액 = 예치금 + 결제 총액
)
data class CreateOrderResponse(
    val orderNo: Long, val totalAmount: Long /* 저장 금액 */, val amount: Long, val fee: Long,
    val depositAmount: Long, val paymentAmount: Long /* 결제 총액 */,
)

data class ChangeStatusRequest(
    @field:NotNull val status: OrderStatus?,
    @field:Size(max = 255) val reason: String? = null,
)
data class OrderStatusResponse(val orderNo: Long, val status: OrderStatus)
```

- `buyerId` 는 요청 본문이 아니라 `X-Member-Id` 헤더에서 가져옵니다 (`@Parameter(hidden = true)`).
- `page` 기본 0, `size` 기본 20, 최대 100.
- 주문 당사자 확인(조회 API)은 query 쪽 `OrderQueryService` 에서 `OrderView.buyerId/sellerId` 로 합니다.

에러 응답 형식은 member-api 와 같습니다: `{ "status": 409, "error": "Conflict", "message": "...", "path": "..." }`

| 상황 | 예외 | 상태 |
|---|---|---|
| 입력 검증 실패 | `MethodArgumentNotValidException` | 400 |
| 구매자 = 판매자 | `SelfOrderNotAllowedException` | 400 |
| 판매자 회원 없음 | `SellerNotFoundException` | 400 "판매자를 찾을 수 없습니다. (id=..)" |
| `X-Member-Id` 헤더 없음 | `MissingRequestHeaderException` | 401 |
| 주문 당사자가 아님 / 전이 주체가 아님 | `OrderAccessDeniedException` | 403 |
| 주문 없음 | `OrderNotFoundException` | 404 |
| 허용되지 않은 상태 전이 | `InvalidOrderStatusTransitionException` | 409 |
| 동시 수정 (`@Version`) | `ObjectOptimisticLockingFailureException` | 409 "다른 요청이 먼저 주문을 변경했습니다." |
| member-api 장애·타임아웃·서킷 OPEN | `MemberServiceUnavailableException` | 503 |

### 4.12 `application.yml` (order-api)

```yaml
spring:
  application:
    name: order-service
  profiles:
    default: dev
  config:
    import: optional:configserver:${CONFIG_SERVER_URI:http://localhost:8888}
  cloud:
    config:
      fail-fast: true
```

나머지 설정은 전부 `config-repo` 에 둡니다 (7장). `logback-spring.xml`, `OpenTelemetryAppenderInstaller` 는 member-api 와 같습니다.

---

## 5. gateway 변경

`config-repo/gateway-service.yml` 에 추가합니다. 코드 변경은 없습니다.

```yaml
spring:
  cloud:
    gateway:
      server:
        webflux:
          routes:
            # ... 기존 member 라우트 유지
            - id: order-service-route
              uri: lb://order-service
              predicates:
                - Path=/api/v1/orders/**, /api/v1/admin/orders/**
            - id: order-api-docs-route
              uri: lb://order-service
              predicates:
                - Path=/order/v3/api-docs
              filters:
                - RewritePath=/order/v3/api-docs, /v3/api-docs
              metadata:
                response-timeout: 10000
                connect-timeout: 2000

springdoc:
  swagger-ui:
    urls:
      - name: member
        url: /member/v3/api-docs
      - name: order
        url: /order/v3/api-docs
    urls-primary-name: member
```

- `security.public-paths` 는 바꾸지 않습니다. 주문 API 는 모두 인증이 필요하고, `/*/v3/api-docs` 는 이미 공개입니다.
- `security.required-roles` 의 `/api/v1/admin/**` → ADMIN 규칙이 `/api/v1/admin/orders` 에도 그대로 적용됩니다.
- 기존 Retry 필터는 GET 만 재시도하므로 주문 생성(POST)은 gateway 에서 재시도되지 않습니다.
- 테스트: `GatewayRoutingTest` 에 MockWebServer 를 `order-service` 로 두고 `/api/v1/orders/**` 라우팅과 `X-Member-Id` 전달을 확인하는 케이스를 추가합니다.

---

## 6. 관측성

### 6.1 커스텀 메트릭

| 이름 | 타입 | 태그 | 시점 |
|---|---|---|---|
| `order.created` | Counter | `pay_method` | 생성 트랜잭션 커밋 후 |
| `order.status.changed` | Counter | `to` | 상태 변경 트랜잭션 커밋 후 |
| `order.fee` | DistributionSummary (`baseUnit = won` → `order_fee_won_*`) | - | 생성 트랜잭션 커밋 후 (수수료 금액) |
| `member.client.retry` | Counter | - | Feign 재시도할 때마다 |

Resilience4j 가 자동으로 내보내는 메트릭: `resilience4j_circuitbreaker_state`, `resilience4j_circuitbreaker_calls_seconds`(결과별), `resilience4j_circuitbreaker_failure_rate`, `resilience4j_circuitbreaker_not_permitted_calls_total`.

### 6.2 수집

- Prometheus 는 Consul SD 로 `order-service` 를 자동으로 scrape 합니다. `prometheus.yml` 은 바꾸지 않습니다.
- 트레이스·로그는 member-api 와 같은 경로(OTLP → otel-collector → Tempo/Loki)로 나갑니다.

### 6.3 대시보드 (`observability/grafana/dashboards/order-service.json`)

| 패널 | 쿼리 |
|---|---|
| 주문 생성 수 (결제수단별) | `sum by (pay_method) (rate(order_created_total[5m]))` |
| 상태 변경 수 (상태별) | `sum by (to) (rate(order_status_changed_total[5m]))` |
| 수수료 합계 추이 | `rate(order_fee_won_sum[5m])` (DistributionSummary `baseUnit = won`) |
| member 서킷 상태 | `resilience4j_circuitbreaker_state{name="member-service"}` |
| member 호출 실패율 | `resilience4j_circuitbreaker_failure_rate{name="member-service"}` |
| 서킷 거부 호출 수 | `rate(resilience4j_circuitbreaker_not_permitted_calls_total[5m])` |
| Feign 재시도 수 | `rate(member_client_retry_total[5m])` |
| DB 커넥션 풀 | HikariCP (member-service 대시보드와 같은 패널) |

---

## 7. config-repo

### 7.1 `order-service.yml`

```yaml
server:
  port: 8080

spring:
  datasource:
    url: ${DB_URL:jdbc:postgresql://localhost:5434/order}
    username: ${DB_USERNAME:order}
    password: ${DB_PASSWORD:order}
  jpa:
    open-in-view: false
    hibernate:
      ddl-auto: validate
  flyway:
    enabled: true
    locations: classpath:db/migration
  cloud:
    openfeign:
      circuitbreaker:
        enabled: true
      client:
        config:
          member-service:
            connect-timeout: 300
            read-timeout: 1000
            logger-level: basic
    circuitbreaker:
      resilience4j:
        disable-time-limiter: true
        disable-thread-pool: true

mybatis:
  mapper-locations: classpath:mapper/**/*.xml
  configuration:
    map-underscore-to-camel-case: true

member-client:
  retry:
    period: 100ms
    max-period: 200ms
    max-attempts: 3

resilience4j:
  circuitbreaker:
    instances:
      member-service:
        sliding-window-type: COUNT_BASED
        sliding-window-size: 20
        minimum-number-of-calls: 10
        failure-rate-threshold: 50
        slow-call-duration-threshold: 2s
        slow-call-rate-threshold: 80
        wait-duration-in-open-state: 10s
        permitted-number-of-calls-in-half-open-state: 3
        automatic-transition-from-open-to-half-open-enabled: true
        ignore-exceptions:
          - com.example.order.client.member.MemberNotFoundException

management:
  health:
    circuitbreakers:
      enabled: false
```

### 7.2 `order-service-prod.yml`

```yaml
spring:
  datasource:
    url: ${DB_URL}
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
```

### 7.3 Bus 로 갱신되는 것과 안 되는 것 (추가분)

| 갱신됨 | 갱신 안 됨 (재시작 필요) |
|---|---|
| `logging.level.*`, 샘플링 비율 | DataSource 접속 정보 |
| gateway 의 order 라우트 | Feign 타임아웃, Feign Retryer 설정 |
| | Resilience4j 서킷브레이커 설정 |
| | 수수료 요율 (코드 상수) |

---

## 8. docker-compose.yml 변경

```yaml
  order-db:
    image: postgres:17-alpine
    environment:
      POSTGRES_DB: order
      POSTGRES_USER: order
      POSTGRES_PASSWORD: order
    ports:
      - "5434:5432"
    volumes:
      - order-db-data:/var/lib/postgresql/data
    healthcheck:
      test: ["CMD", "pg_isready", "-U", "order", "-d", "order"]
      interval: 5s
      timeout: 3s
      retries: 30

  order-api:
    build: ./order-api
    depends_on:
      order-db: { condition: service_healthy }
      consul: { condition: service_healthy }
      config-service: { condition: service_healthy }
      kafka: { condition: service_healthy }
      member-api: { condition: service_healthy }
    environment:
      SPRING_PROFILES_ACTIVE: ${SPRING_PROFILES_ACTIVE:-dev}
      CONFIG_SERVER_URI: http://config-service:8888
      DB_URL: jdbc:postgresql://order-db:5432/order
      DB_USERNAME: order
      DB_PASSWORD: order
      CONSUL_HOST: consul
      KAFKA_BROKERS: kafka:9092
      OTLP_ENDPOINT: http://otel-collector:4318
    ports:
      - "8082:8080"   # 로컬 디버깅용. 운영에서는 외부 노출 금지 (X-Member-Id 를 신뢰하기 때문)
    healthcheck:
      <<: *spring-healthcheck
      test: ["CMD", "bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /actuator/health HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && grep -q '\"UP\"' <&3"]
```

- gateway 의 `depends_on` 에 `order-api: { condition: service_started }` 추가.
- 볼륨에 `order-db-data` 추가.
- `order-api/Dockerfile` 은 member-api 와 같은 형식입니다.

---

## 9. Makefile 변경

| 타겟 | 변경 |
|---|---|
| `wait` | `order-api` (`http://localhost:8082/actuator/health`) 대기 추가, Consul 에서 `order-service` passing 대기 추가 |
| `make db-order` | 추가. `docker compose exec order-db psql -U order -d order` |

---

## 10. 테스트 (order-api)

Kotest + Testcontainers(PostgreSQL, `@ServiceConnection`). Config Server·Consul·Bus 는 테스트에서 끕니다. member-service 는 MockWebServer 로 대신하고, `spring.cloud.discovery.client.simple.instances.member-service[0].uri` 로 연결합니다. 서킷브레이커 테스트는 작은 설정(window 4, minimum 2, open 대기 1s)을 씁니다.

| 테스트 | 확인 내용 |
|---|---|
| `FeePolicyTest` | 10,000 → 9,000/1,000, 10,005 → 9,005/1,000, 9 → 9/0, 1 → 1/0. 여러 금액에서 `amount + fee == total` (property 테스트). 0 이하는 예외 |
| `OrderStatusTest` | 4.5 표의 허용 전이는 모두 통과, 나머지는 전부 거부. 주체 규칙 |
| `OrderCommandServiceTest` (MockK) | 생성 시 이력(null → CREATED) 저장. 판매자 없음이면 repository 호출 안 함. member 장애면 503 예외. 제3자 상태 변경 403. 잘못된 전이 409 |
| `OrderTransactionIntegrationTest` | 이력 저장이 실패하면(`OrderHistoryRepository` 를 실패하도록 대체) `orders` 에도 행이 남지 않음. 상태 변경 시 주문 상태와 이력이 함께 반영. 동시 상태 변경 시 하나만 성공하고 나머지는 409, 이력도 하나만 남음 |
| `MemberClientResilienceTest` | 503 → 503 → 200 이면 성공, 요청 3번. 404 면 요청 1번, `MemberNotFoundException`, 서킷 실패 건수 0. 400 등 그 밖의 오류는 재시도 없이 503. read 타임아웃이 계속되면 3번 시도 후 503. 503 이 계속되면 서킷 OPEN, 이후 호출은 서버 요청 수가 늘지 않은 채 503. 대기 후 HALF_OPEN → 성공하면 CLOSED |
| `OrderApiIntegrationTest` | 생성(10,000원) → DB 에 amount 9,000 / fee 1,000. 결제 → 준비 → 배송 → 배송완료 → 구매확정 → 이력 6건 조회. 조회 응답 `totalAmount` 10,000. 판매자 없음 400 이고 두 테이블 모두 행 없음. 서킷 OPEN 일 때 생성 503 이고 두 테이블 모두 행 없음. 남의 주문 조회 403 |
| `OrderQueryMapperTest` | enum, `LocalDateTime`, `fee`, `totalAmount`, nullable `fromStatus` 매핑 |

---

## 11. README 변경

- 포트 표에 `order-db`(5434), `order-api`(8082) 추가.
- API 예시에 주문 생성 → 상태 변경 → 이력 조회 curl 추가.
- `make db-order` 안내.

---

## 12. 구현 순서

1. **골격**: `order-api/` Gradle 프로젝트(wrapper 포함), `Dockerfile`, `.dockerignore`, `application.yml`, `logback-spring.xml`.
2. **도메인·DB**: Flyway V1, `FeePolicy`, `OrderStatus`, `Order`, `OrderHistory`, repository, MyBatis 매퍼·XML. `FeePolicyTest`, `OrderStatusTest`, `OrderQueryMapperTest` 통과.
3. **member 연동**: `MemberClient`, ErrorDecoder, Retryer, 서킷브레이커, fallback. `MemberClientResilienceTest` 통과.
4. **command/query API**: 서비스, 컨트롤러, DTO, 예외 처리, OpenAPI, 메트릭. 10장 나머지 테스트 통과.
5. **config-repo + gateway**: `order-service*.yml`, `gateway-service.yml`. gateway 테스트 통과.
6. **docker-compose + Makefile**: `make up` 후 13.1 확인.
7. **관측성**: `order-service.json` 대시보드. `make up-obs` 후 13.2 확인.
8. **README** 갱신.

각 단계마다 해당 프로젝트에서 `./gradlew test` 가 통과해야 다음 단계로 넘어갑니다.

---

## 13. 완료 기준

### 13.1 기본 기능 (`make up`)

```bash
# 구매자·판매자 가입 후 로그인
curl -s -X POST localhost:8080/api/v1/members/join -H 'Content-Type: application/json' \
  -d '{"email":"buyer@example.com","password":"password123"}'      # → {"id":<BUYER_ID>}
curl -s -X POST localhost:8080/api/v1/members/join -H 'Content-Type: application/json' \
  -d '{"email":"seller@example.com","password":"password123"}'     # → {"id":<SELLER_ID>}
BUYER=$(curl -s -X POST localhost:8080/api/v1/members/login -H 'Content-Type: application/json' \
  -d '{"email":"buyer@example.com","password":"password123"}' | jq -r .accessToken)
SELLER=$(curl -s -X POST localhost:8080/api/v1/members/login -H 'Content-Type: application/json' \
  -d '{"email":"seller@example.com","password":"password123"}' | jq -r .accessToken)

# 주문 생성 (결제 총액 10,000)
curl -s -X POST localhost:8080/api/v1/orders -H "Authorization: Bearer $BUYER" \
  -H 'Content-Type: application/json' \
  -d '{"sellerId":<SELLER_ID>,"payMethod":"CARD","totalAmount":10000}'
# → 201 {"orderNo":<n>,"totalAmount":10000,"amount":9000,"fee":1000}

# 없는 판매자 → 400, 자기 자신에게 주문 → 400

# 결제 (구매자)
curl -s -X POST localhost:8080/api/v1/orders/<n>/status -H "Authorization: Bearer $BUYER" \
  -H 'Content-Type: application/json' -d '{"status":"PAID"}'       # → 200
# 판매자가 PAID 로 변경 시도 → 403, CREATED 로 되돌리기 → 409

# 상품 준비 (판매자)
curl -s -X POST localhost:8080/api/v1/orders/<n>/status -H "Authorization: Bearer $SELLER" \
  -H 'Content-Type: application/json' -d '{"status":"PREPARING"}'  # → 200

# 이력 조회
curl -s localhost:8080/api/v1/orders/<n>/histories -H "Authorization: Bearer $BUYER"
# → [{"fromStatus":null,"toStatus":"CREATED",...},{"fromStatus":"CREATED","toStatus":"PAID",...},
#    {"fromStatus":"PAID","toStatus":"PREPARING",...}]

# 주문 조회 → amount 9000, fee 1000, totalAmount 10000
# 토큰 없이 → 401, 제3자 토큰으로 조회 → 403
# USER 토큰으로 /api/v1/admin/orders → 403, ADMIN → 200
```

- `make db-order` 에서 `SELECT amount, fee FROM orders` 가 `9000 | 1000` 입니다.
- Swagger UI 에서 `order` 문서를 선택할 수 있습니다.
- Consul UI 에 `order-service` 가 passing 으로 보입니다.
- **장애 확인**: `docker compose stop member-api` 후 주문 생성을 반복하면 503 이 나고, order-api 로그에 `circuit member-service CLOSED -> OPEN` 이 남습니다. 이후 호출은 바로 503 입니다. 조회·상태 변경 API 는 계속 정상입니다. `docker compose start member-api` 후 10초 정도 지나면 생성이 다시 성공합니다.

### 13.2 관측성 (`make up-obs`)

- Prometheus targets 에 `order-service` 가 UP.
- Tempo 에서 주문 생성 트레이스가 `gateway-service` → `order-service` → `member-service` → SQL span 으로 이어집니다. 재시도가 있었다면 member 호출 span 이 여러 개 보입니다.
- Tempo Service Graph 에 `gateway → order-service → member-service` 가 보입니다.
- Loki 에서 `{service_name="order-service"}` 로그가 조회되고 trace 링크가 열립니다.
- `order-service` 대시보드에서 주문 생성 수, 수수료 합계, 서킷 상태(장애 확인 시 OPEN 으로 바뀜)가 보입니다.

---

## 14. 결정 기록 (2026-12-11)

| # | 항목 | 결정 | 검토했던 대안 |
|---|---|---|---|
| 1 | `orders.no` | BIGINT 자동 증가 PK 를 주문번호로 사용 | `id` PK + 외부용 문자열 주문번호 `no` (예: `20261211-000123`) |
| 2 | 상태 변경 권한 | 4.5 표처럼 구매자/판매자 구분 | 주문 당사자면 누구나 변경 가능 |
| 3 | 요청 필드 이름 | `CreateOrderRequest.totalAmount` = 결제 총액. 저장되는 `amount`(수수료 제외)와 이름을 구분 | `amount` 를 그대로 결제 총액으로 사용 |
| 4 | member-api 호출 경로 | 기존 API `GET /api/v1/members/{id}` 재사용. member-api 수정 없음 | 내부 전용 경로 `/internal/v1/members/{id}` 를 member-api 에 추가 |

---

## 부록 A. 구현 중 바로잡은 내용 (2026-12-11)

| # | 항목 | 처음 설계 | 바뀐 내용 | 이유 |
|---|---|---|---|---|
| 1 | 404 예외 (4.8, 4.9) | ErrorDecoder 가 `SellerNotFoundException` 을 던지고 서킷 ignore 대상도 이 예외 | client 패키지의 `MemberNotFoundException` 을 던지고, 서비스에서 `SellerNotFoundException(sellerId)` 로 변환 | ErrorDecoder 는 어떤 의미의 회원(판매자)인지 모른다. client 계층이 업무 예외에 의존하지 않게 함 |
| 2 | 재시도 설정 (4.9, 7.1) | `Retryer.Default` 값을 코드에 고정 | `member-client.retry.*` (`MemberClientProperties`) | 테스트에서 간격을 줄이기 위해. `@Value` + `Duration` 은 Feign 자식 컨텍스트에서 변환되지 않아 기동 실패 |
| 3 | 서킷 스레드 풀 (4.9, 7.1) | 언급 없음 | `spring.cloud.circuitbreaker.resilience4j.disable-thread-pool: true` | 호출 스레드에서 실행해야 트레이스·MDC 가 이어진다 |
| 4 | 수수료 계산 (4.4) | `total * 10 / 100` | `total / 100 * 10 + total % 100 * 10 / 100` | 큰 금액에서 Long 곱셈이 넘치지 않게. 결과는 같다 (property 테스트로 확인) |
| 5 | 요청 DTO (4.11) | non-null 필드 | nullable 필드 + `@NotNull` | 필드 누락 시 Jackson 역직렬화 오류 대신 검증 메시지가 있는 400 |
| 6 | ErrorDecoder 그 밖의 응답 (4.8) | `MemberServiceUnavailableException` 직접 | `FeignException` → 서킷 실패 기록 → fallback 에서 503 | 서킷이 실패로 세도록 |
| 7 | 수수료 메트릭 이름 (6.3) | `order_fee_sum` | `order_fee_won_sum` | Micrometer 가 `baseUnit` 을 이름에 붙인다 |
