# kotlin-msa (member, order, ledger)

회원 API(`member-api`), 주문 API(`order-api`), 원장 API(`ledger-api`)와 그 주변 인프라(Gateway, Config Server, Consul, Kafka/Bus, 관측성)로 구성된 Kotlin + Spring Boot 4 MSA 예제입니다.
설계는 [docs/member-msa-design.md](docs/member-msa-design.md), [docs/order-msa-design.md](docs/order-msa-design.md), [docs/ledger-msa-design.md](docs/ledger-msa-design.md) 를 참고하세요.

```
Client ──→ gateway:8080 ──(라우팅만, 인증 없음)──┬─ lb://member-service ─→ member-api ──→ member-db
                │                                ├─ lb://order-service ──→ order-api ───→ order-db
                │                                │                            ├─ (판매자 확인: Feign + 재시도 + 서킷브레이커) → member-api
                │                                │                            └─ (결제완료·결제취소·구매확정 원장 기록: Feign, 커밋 뒤) → ledger-api
                │                                └─ lb://ledger-service ─→ ledger-api ──→ ledger-db
                └──── config-service:8888 (config-repo/) ← 모든 서비스가 설정을 받음
                         └─ Kafka(springCloudBus) 로 설정 갱신 방송
```

| 구성 | 기술 |
|---|---|
| member-api | Spring MVC, CQRS (쓰기 JPA / 읽기 MyBatis), PostgreSQL + Flyway |
| order-api | Spring MVC, CQRS (쓰기 JPA / 읽기 MyBatis), PostgreSQL + Flyway, 주문·이력 단일 트랜잭션, 수수료 10%, OpenFeign + Resilience4j |
| ledger-api | Spring MVC, CQRS (쓰기 JPA / 읽기 MyBatis), PostgreSQL + Flyway, 복식부기 원장 (거래·분개 단일 트랜잭션, event 멱등) |
| gateway | Spring Cloud Gateway (WebFlux), 라우팅·재시도, Swagger UI |
| config-service | Spring Cloud Config Server (로컬 `native`, 운영 `git` + `/monitor`) + Bus(Kafka) |
| 관측성 | OpenTelemetry → OTel Collector → Tempo / Loki, Prometheus, Grafana |

## 요구 사항

- Docker (Compose v2)
- JDK 25 (로컬에서 테스트를 돌릴 때만). 각 서비스 디렉토리에 Gradle wrapper 가 있습니다.

## 실행

```bash
make up        # 기본 프로파일 (consul, kafka, member-db, order-db, ledger-db, config-service, member-api, order-api, ledger-api, gateway)
make up-obs    # + 관측성 (otel-collector, tempo, loki, prometheus, grafana)
make ps
make logs s=member-api
make db        # psql (member-db)
make db-order  # psql (order-db)
make db-ledger # psql (ledger-db)
make refresh   # POST /actuator/busrefresh (make refresh s=member-service 로 대상 지정)
make down      # 중지
make clean     # 중지 + 볼륨 삭제
```

`make up` 은 config-service, member-api, order-api, ledger-api, gateway 의 `/actuator/health` 가 `UP` 이 되고 Consul 에서 `member-service`, `order-service`, `ledger-service` 가 passing 이 될 때까지 기다립니다.

### 테스트

각 서비스는 독립된 Gradle 프로젝트입니다. member-api, order-api, ledger-api 테스트는 Testcontainers(PostgreSQL)를 쓰므로 Docker 가 필요합니다.

```bash
(cd config-service && ./gradlew test)
(cd member-api && ./gradlew test)
(cd order-api && ./gradlew test)
(cd ledger-api && ./gradlew test)
(cd gateway && ./gradlew test)
```

## 대시보드 (`dashboard/`)

Next.js 칸반 보드(네오브루탈리즘)로 `member`, `orders`, `order_histories` 를 카드로 보고, 칸 이름 옆 `+` 로 데이터를 추가합니다.
모든 호출은 Next.js 서버에서 gateway 로 갑니다. 비밀번호 없이, 고른 회원 id 를 `X-Member-Id` 로 보내 주문하고 상태를 바꿉니다.

```bash
make up                                        # compose 의 dashboard 서비스로 함께 기동 → http://localhost:3001
```

화면을 고치며 볼 때는 compose 의 dashboard 를 멈추고 dev 서버를 띄웁니다 (포트 3001 이 겹치므로).

```bash
docker compose stop dashboard
(cd dashboard && npm install && npm run dev)   # http://localhost:3001
```

설정은 `dashboard/.env.example` 참고 (`GATEWAY_URL`).

## 포트

| 서비스 | 호스트 포트 | 비고 |
|---|---|---|
| gateway | 8080 | 유일한 외부 진입점. Swagger UI `http://localhost:8080/swagger-ui.html` |
| dashboard | 3001 | `make up` 으로 함께 기동. 개발 중엔 `npm run dev` |
| member-api | 8081 | 로컬 디버깅용. 운영에서는 외부 노출 금지 |
| order-api | 8082 | 로컬 디버깅용. 운영에서는 외부 노출 금지 |
| ledger-api | 8083 | 로컬 디버깅용. 운영에서는 외부 노출 금지 |
| config-service | 8888 | `curl localhost:8888/member-service/dev` |
| consul | 8500 | UI `http://localhost:8500` |
| kafka | 9094 | Bus 전용 |
| member-db | 5433 | DB/계정/비번 `member` |
| order-db | 5434 | DB/계정/비번 `order` |
| ledger-db | 5435 | DB/계정/비번 `ledger` |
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
| POST | `/api/v1/orders` | 구매자 | 주문 생성 `{"sellerId","payMethod","totalAmount"(결제 금액),"depositAmount"?}` → `201 {"orderNo","totalAmount"(저장 금액),"amount","fee","depositAmount","paymentAmount"}`. 저장 금액 = 예치금 + 결제 금액, 수수료 = 저장 금액의 10%. 예치금을 쓰면 생성 때 원장에 예약하고, 잔액이 모자라면 `409`, 원장 장애면 `503` |
| POST | `/api/v1/orders/{orderNo}/status` | 구매자 또는 판매자 | 상태 변경 `{"status","reason"}` (구매자/판매자 규칙 구분) |
| GET | `/api/v1/orders?as=BUYER\|SELLER` | 필요 | 내 주문 목록 |
| GET | `/api/v1/orders/{orderNo}` | 주문 당사자 | 주문 조회 |
| GET | `/api/v1/orders/{orderNo}/histories` | 주문 당사자 | 주문 변경 이력 |
| GET | `/api/v1/admin/orders?status=PAID` | - | 주문 목록 |
| GET | `/api/v1/admin/orders/histories` | - | 전체 주문 변경 이력 (최신순) |
| POST | `/api/v1/ledger/transactions` | - | 원장 기록 `{"eventType","eventId","referenceId","effectiveAt","amount","fee"?,"sellerId"?,"buyerId"?,"memberId"?,"adjustmentType"?,"memo"?}` → 처음 `201`, 같은 이벤트 `200` |
| PUT | `/api/v1/ledger/accounts/members/{memberId}` | - | 회원 계정(회원 예치금) 생성 → 처음 `201`, 이미 있으면 `200` |
| GET | `/api/v1/ledger/accounts/members/{memberId}` | - | 회원 계정과 잔액 (없으면 `404`) |
| GET | `/api/v1/ledger/transactions?referenceId=order:1` | - | 원장 거래 목록 (분개 포함, 최신순). `eventType=ADJUSTING_ENTRY` 로도 거름 |
| GET | `/api/v1/ledger/trial-balance?adjusted=true` | - | 시산표: 계정별 합계·잔액. `adjusted=false` 면 결산 정리 분개를 뺀 수정 전 시산표 |
| GET | `/api/v1/ledger/transactions/{transactionId}` | - | 원장 거래 단건 |
| GET | `/api/v1/ledger/accounts` | - | 계정별 차변·대변 합과 잔액 (`ledger_balances`) |
| GET | `/api/v1/ledger/accounts/{accountId}` | - | 계정과 잔액, 마지막 전기 시각 (없으면 `404`) |
| GET | `/api/v1/ledger/accounts/{accountId}/entries` | - | 계정별 원장: 그 계정의 분개, 최신순 (`page`, `size` 최대 100) |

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

### 원장

- 카드·계좌이체·휴대폰 주문이 결제완료(`PAID`)되면, 이력 커밋 뒤 order-api 가 ledger-api 에 원장 기록을 요청합니다.
  - `event_type` 은 결제수단별로 `CREDIT_CARD_PAYMENT_COMPLETED`(카드), `BANK_TRANSFER_PAYMENT_COMPLETED`(계좌이체), `MOBILE_PAYMENT_COMPLETED`(휴대폰)
  - `event_id=order_history:{이력 id}`, `reference_id=order:{주문 번호}`, `effective_at`=결제완료 이력 시각, `amount`=결제수단으로 낸 결제 금액(`paymentAmount`, 0원이면 보내지 않음)
  - 분개: 결제수단별 미수금 차변 / `2100 주문결제보관금` 대변, 같은 금액. 거래 1건과 분개 2건은 하나의 트랜잭션입니다.
    차변 계정은 카드 `1111 카드 매출채권`, 계좌이체 `1120 계좌이체 미수금`, 휴대폰 `1130 휴대폰 결제 미수금` 입니다.
  - 계정 `1140 선불충전금 관리 자산` 도 있지만 아직 쓰는 이벤트는 없습니다.
- 위 결제수단의 주문이 구매확정(`CONFIRMED`)되면 `PURCHASE_CONFIRMED` 를 기록합니다 (`event_id=order_history:{구매확정 이력 id}`).
  - 분개: `2100 주문결제보관금` 차변 저장 금액(예치금 + 결제 금액) / 판매자의 `회원 예치금` 대변 저장 금액 - 수수료 / `4100 판매수수료 수익` 대변 수수료
- 예치금을 쓴 주문(`depositAmount > 0`)은 예치금을 `2110 예치금 결제 예약금` 을 거쳐 주문결제보관금으로 옮깁니다 (포인트 결제는 없고 예치금이 그 역할).
  - 주문 생성: `DEPOSIT_RESERVED` 구매자 `회원 예치금` 차변 / `2110` 대변. 주문 저장 트랜잭션 안에서 동기로 부르고(`event_id=order:{주문 번호}`), 실패하면 주문도 남지 않습니다.
    예치금 잔액이 모자라면 ledger-api 가 `409` 로 기록하지 않고(잔액 갱신 쿼리가 회원 예치금이 음수가 되지 않을 때만 바꿈), order-api 도 `409` 로 응답합니다.
  - 결제완료: 결제수단별 결제완료(결제 금액) + `DEPOSIT_PAYMENT_COMPLETED` `2110` 차변 / `2100` 대변 (예치금)
  - 결제 전 취소: `DEPOSIT_RESERVATION_RELEASED` `2110` 차변 / 구매자 `회원 예치금` 대변
  - 결제 후 취소: 결제수단별 취소(결제 금액) + `DEPOSIT_PAYMENT_CANCELLED` `2100` 차변 / 구매자 `회원 예치금` 대변
- 위 결제수단의 주문을 결제 후 취소(`PAID`·`PREPARING` → `CANCELLED`)하면 결제수단별 취소 이벤트를 기록합니다. 결제 전(`CREATED`) 취소는 예치금 예약 해제만 기록합니다.
  - 카드 `CREDIT_CARD_PAYMENT_CANCELLED`, 휴대폰 `MOBILE_PAYMENT_CANCELLED`: 결제완료의 역분개 (`2100` 차변 / `1111`·`1130` 대변)
  - 계좌이체 `BANK_TRANSFER_PAYMENT_CANCELLED`: `2100` 차변 / 구매자의 `회원 예치금` 대변. 요청에 `buyerId` 가 필요합니다.
    환불금은 송금하지 않고 회원 예치금으로 남습니다. 예치금은 회원이 그대로 가지며, 결제 사용·출금 요청은 아직 없습니다.
- 예치금 충전 `DEPOSIT_CHARGED` (dashboard 회원 상세 모달): `1100 보통예금` 차변 / 그 회원의 `회원 예치금` 대변, 충전 금액.
  요청에 `memberId` 가 필요하고, `event_id=deposit_charge:{요청 UUID}`, `reference_id=member:{회원 id}` 입니다.
- 회원이 가입하면 member-api 가 ledger-api 에 회원 계정(회원 예치금, 부채)을 만듭니다. 판매 대금(구매확정)과 환불(계좌이체 취소)을 한 계정에 쌓습니다. `account_code` 는 10000 부터 순번이고 `owner_type=MEMBER`, `owner_id=회원 id` 로 잇습니다.
  가입 때 실패했거나 기능 추가 전 회원이면 구매확정·계좌이체 취소·예치금 충전 때 ledger-api 가 만듭니다. 계정 생성이 실패해도 가입은 `201` 입니다.
- 전기(Posting): 거래·분개를 기록하는 같은 트랜잭션에서 계정별 잔액(`ledger_balances`)에 차변·대변 합과 잔액을 더합니다.
  잔액 조회는 분개를 다시 더하지 않고 이 테이블을 읽습니다. 잔액 행이 없으면 거래·분개까지 롤백(`500`)됩니다.
- `(event_type, event_id)` 가 유니크라 같은 이벤트를 다시 보내도 한 번만 기록되고, 잔액에도 한 번만 전기됩니다(재시도·재전송 안전).
- ledger-api 장애여도 주문 상태 변경은 성공(`200`)합니다. 실패는 order-api 의 WARN 로그(`ledger post failed`)와 `order_ledger_post_total{result="failure"}` 로 남으니, 로그의 값으로 같은 요청을 다시 보내면 됩니다.

```bash
curl -s 'localhost:8080/api/v1/ledger/transactions?referenceId=order:1'
curl -s localhost:8080/api/v1/ledger/accounts
```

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
- Bus 로 재시작 없이 바뀌는 것: gateway 라우트, `logging.level.*`, 샘플링 비율. 바뀌지 않는 것: DataSource, `server.port`, OTLP·Kafka·Consul 접속 정보, order-api·member-api 의 Feign 타임아웃·재시도(`member-client.*`, `ledger-client.*`)·서킷브레이커(`resilience4j.*`) 설정.

## 관측성 (`make up-obs`)

- Grafana `http://localhost:3000` → 대시보드 `kotlin-msa` 폴더: **JVM / HTTP**, **Member Service**, **Order Service**, **Gateway**
- Explore → Tempo: gateway-service → member-service → SQL span 이 하나의 트레이스로 이어짐. 주문 생성은 gateway-service → order-service → member-service. Service Graph 도 제공
- Explore → Loki: `{service_name="member-service"}`. 로그의 `trace_id` 로 Tempo 트레이스 이동
- Prometheus `http://localhost:9090/targets`: `spring` job (Consul SD)
- 커스텀 메트릭: `member_joined_total`, `order_created_total{pay_method}`, `order_status_changed_total{to}`, `order_fee_won_sum`, `member_client_retry_total`, `ledger_client_retry_total`, `order_ledger_post_total{event_type,result}`, `member_ledger_account_total{result}`, `ledger_member_account_created_total`, `ledger_transaction_posted_total{event_type}`, `ledger_transaction_duplicate_total`, `resilience4j_circuitbreaker_*{name="member-service"|"ledger-service"}`

## 운영 전환 (git + webhook)

코드·이미지는 그대로이고 환경변수와 설정 저장소만 바꿉니다. 자세한 내용은 설계서 13장.

1. `config-repo/` 내용을 별도 Git 저장소 루트에 push (예: `kotlin-msa-config`), `main` 브랜치 보호
2. config-service: `SPRING_PROFILES_ACTIVE=git`, `CONFIG_GIT_URI`, `CONFIG_GIT_BRANCH`, `CONFIG_GIT_USERNAME`, `CONFIG_GIT_TOKEN`, `KAFKA_BROKERS`, `CONSUL_HOST`, `OTLP_ENDPOINT`
3. member-api, order-api, gateway: `SPRING_PROFILES_ACTIVE=prod`. member-api, order-api 는 각자의 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` 추가
4. GitHub webhook: `https://<config-service>/monitor`, `application/json`, push 이벤트만
5. push → `/monitor` → 바뀐 파일명으로 대상 판단(`member-service*.yml` → member-service, `order-service*.yml` → order-service, `application*.yml` → 전체) → Bus 로 갱신

보안 규칙: 인증이 없으므로 gateway 도 신뢰할 수 있는 망에서만 여세요. 외부 노출은 gateway 와 `/monitor`(GitHub webhook IP 대역만)뿐입니다. `/actuator/*` 와 member-api·order-api 포트는 내부망 전용이며, 비밀값은 Git 에 넣지 않습니다.
