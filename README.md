# kotlin-msa (member, order)

회원 API(`member-api`), 주문 API(`order-api`)와 그 주변 인프라(Gateway, Config Server, Consul, Kafka/Bus, 관측성)로 구성된 Kotlin + Spring Boot 4 MSA 예제입니다.
설계는 [docs/member-msa-design.md](docs/member-msa-design.md), [docs/order-msa-design.md](docs/order-msa-design.md) 를 참고하세요.

```
Client ──→ gateway:8080 ──(라우팅만, 인증 없음)──┬─ lb://member-service ─→ member-api ──→ member-db
                │                                └─ lb://order-service ──→ order-api ───→ order-db
                │                                                             │ (판매자 확인: Feign + 재시도 + 서킷브레이커)
                │                                                             └──────→ member-api
                └──── config-service:8888 (config-repo/) ← 모든 서비스가 설정을 받음
                         └─ Kafka(springCloudBus) 로 설정 갱신 방송
```

| 구성 | 기술 |
|---|---|
| member-api | Spring MVC, CQRS (쓰기 JPA / 읽기 MyBatis), PostgreSQL + Flyway |
| order-api | Spring MVC, CQRS (쓰기 JPA / 읽기 MyBatis), PostgreSQL + Flyway, 주문·이력 단일 트랜잭션, 수수료 10%, OpenFeign + Resilience4j |
| gateway | Spring Cloud Gateway (WebFlux), 라우팅·재시도, Swagger UI |
| config-service | Spring Cloud Config Server (로컬 `native`, 운영 `git` + `/monitor`) + Bus(Kafka) |
| 관측성 | OpenTelemetry → OTel Collector → Tempo / Loki, Prometheus, Grafana |

## 요구 사항

- Docker (Compose v2)
- JDK 25 (로컬에서 테스트를 돌릴 때만). 각 서비스 디렉토리에 Gradle wrapper 가 있습니다.

## 실행

```bash
make up        # 기본 프로파일 (consul, kafka, member-db, order-db, config-service, member-api, order-api, gateway)
make up-obs    # + 관측성 (otel-collector, tempo, loki, prometheus, grafana)
make ps
make logs s=member-api
make db        # psql (member-db)
make db-order  # psql (order-db)
make refresh   # POST /actuator/busrefresh (make refresh s=member-service 로 대상 지정)
make down      # 중지
make clean     # 중지 + 볼륨 삭제
```

`make up` 은 config-service, member-api, order-api, gateway 의 `/actuator/health` 가 `UP` 이 되고 Consul 에서 `member-service`, `order-service` 가 passing 이 될 때까지 기다립니다.

### 테스트

각 서비스는 독립된 Gradle 프로젝트입니다. member-api, order-api 테스트는 Testcontainers(PostgreSQL)를 쓰므로 Docker 가 필요합니다.

```bash
(cd config-service && ./gradlew test)
(cd member-api && ./gradlew test)
(cd order-api && ./gradlew test)
(cd gateway && ./gradlew test)
```

## 대시보드 (`dashboard/`)

Next.js 칸반 보드(네오브루탈리즘)로 `member`, `orders`, `order_histories` 를 카드로 보고, 칸 이름 옆 `+` 로 데이터를 추가합니다.
모든 호출은 Next.js 서버에서 gateway 로 갑니다. 비밀번호 없이, 고른 회원 id 를 `X-Member-Id` 로 보내 주문하고 상태를 바꿉니다.

```bash
make up
(cd dashboard && npm install && npm run dev)   # http://localhost:3001
```

설정은 `dashboard/.env.example` 참고 (`GATEWAY_URL`).

## 포트

| 서비스 | 호스트 포트 | 비고 |
|---|---|---|
| gateway | 8080 | 유일한 외부 진입점. Swagger UI `http://localhost:8080/swagger-ui.html` |
| dashboard | 3001 | `npm run dev` (compose 밖에서 실행) |
| member-api | 8081 | 로컬 디버깅용. 운영에서는 외부 노출 금지 |
| order-api | 8082 | 로컬 디버깅용. 운영에서는 외부 노출 금지 |
| config-service | 8888 | `curl localhost:8888/member-service/dev` |
| consul | 8500 | UI `http://localhost:8500` |
| kafka | 9094 | Bus 전용 |
| member-db | 5433 | DB/계정/비번 `member` |
| order-db | 5434 | DB/계정/비번 `order` |
| otel-collector | 4317, 4318 | observability 프로파일 |
| tempo | 3200 | observability 프로파일 |
| loki | 3100 | observability 프로파일 |
| prometheus | 9090 | observability 프로파일 |
| grafana | 3000 | observability 프로파일, 익명 Admin (로컬 전용) |

## API

인증·인가는 없습니다. 회원이 필요한 API 는 호출자가 회원 id 를 `X-Member-Id` 헤더로 직접 보냅니다(검증하지 않음). 로컬 개발·예제용입니다.

| 메서드 | 경로 | `X-Member-Id` | 설명 |
|---|---|---|---|
| POST | `/api/v1/members/join` | - | 가입 `{"email"}` → `201 {"id":..}` |
| GET | `/api/v1/members/me` | 필요 | 내 정보 |
| GET | `/api/v1/members/{memberId}` | - | 회원 조회 |
| GET | `/api/v1/admin/members?page=0&size=20` | - | 회원 목록 (`size` 최대 100) |
| POST | `/api/v1/orders` | 구매자 | 주문 생성 → `201 {"orderNo","totalAmount","amount","fee"}` |
| POST | `/api/v1/orders/{orderNo}/status` | 구매자 또는 판매자 | 상태 변경 `{"status","reason"}` (구매자/판매자 규칙 구분) |
| GET | `/api/v1/orders?as=BUYER\|SELLER` | 필요 | 내 주문 목록 |
| GET | `/api/v1/orders/{orderNo}` | 주문 당사자 | 주문 조회 |
| GET | `/api/v1/orders/{orderNo}/histories` | 주문 당사자 | 주문 변경 이력 |
| GET | `/api/v1/admin/orders?status=PAID` | - | 주문 목록 |
| GET | `/api/v1/admin/orders/histories` | - | 전체 주문 변경 이력 (최신순) |

`X-Member-Id` 가 필요한 API 에 헤더가 없으면 `400` 입니다.

```bash
# 가입
curl -s -X POST localhost:8080/api/v1/members/join \
  -H 'Content-Type: application/json' -d '{"email":"user@example.com"}'
# → {"id":1}

# 내 정보
curl -s localhost:8080/api/v1/members/me -H 'X-Member-Id: 1'

# 회원 목록
curl -s 'localhost:8080/api/v1/admin/members?page=0&size=20'
```

### 주문

- 수수료는 결제 총액(`totalAmount`)의 10%(원 미만 버림)이고, `orders.amount` 에는 수수료를 **뺀** 금액이 저장됩니다. 항상 `amount + fee = totalAmount`.
- 상태: `CREATED → PAID → PREPARING → SHIPPING → DELIVERED → CONFIRMED`, 취소 `CANCELLED`(CREATED·PAID·PREPARING 에서), 반품 `RETURN_REQUESTED → RETURNED`.
  결제·취소·구매확정·반품요청은 구매자, 상품준비·배송·배송완료·반품완료는 판매자만 할 수 있습니다.
- 주문 생성·상태 변경은 `orders` 와 `order_histories` 를 하나의 트랜잭션으로 기록합니다.
- 주문 생성 시 판매자를 member-api 에서 확인합니다(Feign, 최대 3회 시도, 서킷브레이커). member-api 장애면 생성만 `503` 이고 조회·상태 변경은 계속 동작합니다.

```bash
# 회원 1(구매자)이 판매자 SELLER_ID 에게 10,000원 주문
curl -s -X POST localhost:8080/api/v1/orders -H 'X-Member-Id: 1' \
  -H 'Content-Type: application/json' \
  -d '{"sellerId":<SELLER_ID>,"payMethod":"CARD","totalAmount":10000}'
# → {"orderNo":1,"totalAmount":10000,"amount":9000,"fee":1000}

# 결제 (구매자)
curl -s -X POST localhost:8080/api/v1/orders/1/status -H 'X-Member-Id: 1' \
  -H 'Content-Type: application/json' -d '{"status":"PAID"}'

# 이력
curl -s localhost:8080/api/v1/orders/1/histories -H 'X-Member-Id: 1'
```

에러 응답 형식: `{"status":409,"error":"Conflict","message":"이미 가입된 이메일입니다.","path":"/api/v1/members/join"}`

## 설정

- 각 서비스의 `application.yml` 에는 이름과 Config Server 주소만 있고, 나머지는 모두 [`config-repo/`](config-repo) 에 있습니다.
- 로컬은 config-service 가 `native` 프로파일로 `./config-repo` 를 읽습니다(읽기 전용 마운트).
- Bus 로 재시작 없이 바뀌는 것: gateway 라우트, `logging.level.*`, 샘플링 비율. 바뀌지 않는 것: DataSource, `server.port`, OTLP·Kafka·Consul 접속 정보, order-api 의 Feign 타임아웃·재시도(`member-client.*`)·서킷브레이커(`resilience4j.*`) 설정.

## 관측성 (`make up-obs`)

- Grafana `http://localhost:3000` → 대시보드 `kotlin-msa` 폴더: **JVM / HTTP**, **Member Service**, **Order Service**, **Gateway**
- Explore → Tempo: gateway-service → member-service → SQL span 이 하나의 트레이스로 이어짐. 주문 생성은 gateway-service → order-service → member-service. Service Graph 도 제공
- Explore → Loki: `{service_name="member-service"}`. 로그의 `trace_id` 로 Tempo 트레이스 이동
- Prometheus `http://localhost:9090/targets`: `spring` job (Consul SD)
- 커스텀 메트릭: `member_joined_total`, `order_created_total{pay_method}`, `order_status_changed_total{to}`, `order_fee_won_sum`, `member_client_retry_total`, `resilience4j_circuitbreaker_*{name="member-service"}`

## 운영 전환 (git + webhook)

코드·이미지는 그대로이고 환경변수와 설정 저장소만 바꿉니다. 자세한 내용은 설계서 13장.

1. `config-repo/` 내용을 별도 Git 저장소 루트에 push (예: `kotlin-msa-config`), `main` 브랜치 보호
2. config-service: `SPRING_PROFILES_ACTIVE=git`, `CONFIG_GIT_URI`, `CONFIG_GIT_BRANCH`, `CONFIG_GIT_USERNAME`, `CONFIG_GIT_TOKEN`, `KAFKA_BROKERS`, `CONSUL_HOST`, `OTLP_ENDPOINT`
3. member-api, order-api, gateway: `SPRING_PROFILES_ACTIVE=prod`. member-api, order-api 는 각자의 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` 추가
4. GitHub webhook: `https://<config-service>/monitor`, `application/json`, push 이벤트만
5. push → `/monitor` → 바뀐 파일명으로 대상 판단(`member-service*.yml` → member-service, `order-service*.yml` → order-service, `application*.yml` → 전체) → Bus 로 갱신

보안 규칙: 인증이 없으므로 gateway 도 신뢰할 수 있는 망에서만 여세요. 외부 노출은 gateway 와 `/monitor`(GitHub webhook IP 대역만)뿐입니다. `/actuator/*` 와 member-api·order-api 포트는 내부망 전용이며, 비밀값은 Git 에 넣지 않습니다.
