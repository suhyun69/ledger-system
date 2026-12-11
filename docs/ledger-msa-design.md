# ledger-api 설계

복식부기 원장 서비스. 다른 서비스의 업무 이벤트(예: 신용카드 결제완료)를 받아 **거래(ledger_transactions) 1건 + 분개(ledger_entries) 여러 건**을 하나의 트랜잭션으로 기록한다.
member-api, order-api 와 같은 구조다 (Spring MVC, CQRS: 쓰기 JPA / 읽기 MyBatis, PostgreSQL + Flyway, Config Server, Consul, 관측성).

## 1. 흐름: 결제완료 (카드·계좌이체·휴대폰)

```
구매자 ─ POST /api/v1/orders/{no}/status {"status":"PAID"} ─→ order-api
  order-api  [트랜잭션] orders.status=PAID, order_histories INSERT (id=19), OrderLedgerEvent 발행
             [커밋 뒤, 같은 스레드] LedgerPostingListener: payMethod 가 CARD·BANK_TRANSFER·MOBILE 일 때만
               POST lb://ledger-service/api/v1/ledger/transactions
               {"eventType":"CREDIT_CARD_PAYMENT_COMPLETED","eventId":"order_history:19",
                "referenceId":"order:8","effectiveAt":<이력 created_at>,"amount":<totalAmount>}
  ledger-api [트랜잭션] ledger_transactions 1건 + ledger_entries 2건
               1111 카드 매출채권  DEBIT  25,000
               2100 주문결제보관금    CREDIT 25,000
```

| 필드 | 값 |
|---|---|
| event_type | 카드 `CREDIT_CARD_PAYMENT_COMPLETED`, 계좌이체 `BANK_TRANSFER_PAYMENT_COMPLETED`, 휴대폰 `MOBILE_PAYMENT_COMPLETED` |
| event_id | `order_history:{order_histories.id}` (결제완료 이력) |
| reference_id | `order:{orders.no}` |
| effective_at | 결제완료 이력 INSERT 시각 (`order_histories.created_at`) |
| recorded_at | ledger 가 기록한 시각, DB `NOW()` |
| amount | 결제수단으로 낸 결제 금액 `paymentAmount` (= `orders.amount + fee - deposit_amount`). 0원이면 보내지 않는다 |

| 결제수단 | 차변 | 대변 |
|---|---|---|
| CARD | `1111 카드 매출채권` | `2100 주문결제보관금` |
| BANK_TRANSFER | `1120 계좌이체 미수금` | `2100 주문결제보관금` |
| MOBILE | `1130 휴대폰 결제 미수금` | `2100 주문결제보관금` |

포인트 결제는 없다 (결제수단에서 삭제). 회원 예치금 사용이 그 역할을 한다 (1-4b).

계정과 차변·대변은 **ledger 가 정한다** (`LedgerEventType` 의 분개 규칙). 호출하는 서비스는 이벤트와 금액만 보낸다.
새 이벤트를 추가할 때는 `LedgerEventType` 에 규칙을 하나 더하면 되고, 모든 규칙은 차변 합 = 대변 합이어야 한다(기록 전에 검사).

## 1-2. 흐름: 회원 가입 → 회원 계정

```
POST /api/v1/members/join ─→ member-api [트랜잭션] member INSERT, MemberJoinedEvent 발행
  [커밋 뒤, 같은 스레드] LedgerAccountListener → PUT lb://ledger-service/api/v1/ledger/accounts/members/{memberId}
  ledger-api: 회원 예치금 계정 (LIABILITY, normal_balance CREDIT, account_code 10000 부터 순번, owner_type=MEMBER, owner_id=회원 id)
```

- 회원당 하나 (`UNIQUE (owner_type, owner_id)`). 이미 있으면 `200` 으로 기존 계정을 돌려주므로 재시도·재전송이 안전하다.
- 실패해도 가입은 `201` (WARN 로그, `member_ledger_account_total{result="failure"}`). member-api 도 order-api 와 같은 Feign 재시도·서킷브레이커를 쓴다.
- 가입 때 실패했거나 이 기능 전에 가입한 회원은 구매확정 때 ledger-api 가 판매자 계정을 만든다.
  분개 트랜잭션에 앞서 자기 트랜잭션에서 만든다 (동시에 만들다 유니크에 걸려도 분개까지 실패하지 않게).

## 1-3. 흐름: 구매확정 (카드·계좌이체·휴대폰 주문)

order-api 가 CONFIRMED 이력 커밋 뒤 `PURCHASE_CONFIRMED` 를 보낸다: `event_id=order_history:{구매확정 이력 id}`, `reference_id=order:{no}`, `amount=totalAmount`, `fee`, `sellerId`.

```
2100 주문결제보관금          DEBIT   30,000   (결제완료 때 쌓인 금액을 뺀다)
10001 회원 예치금(회원 #6) CREDIT  27,000   (총액 - 수수료)
4100 판매수수료 수익         CREDIT   3,000   (수수료. 0원이면 이 줄은 생략)
```

- `sellerId`, `fee` 가 없거나 `fee` 가 0 미만·총액 이상이면 `400`.
- 결제완료 분개가 있는 결제수단(카드·계좌이체·휴대폰)만 보낸다. 없는 결제수단에 구매확정 분개를 남기면 주문결제보관금이 음수가 된다.

## 1-4. 흐름: 결제 후 취소 (카드·계좌이체·휴대폰 주문)

order-api 가 `PAID`·`PREPARING` → `CANCELLED` 이력 커밋 뒤 결제수단별 취소 이벤트를 보낸다: `event_id=order_history:{취소 이력 id}`, `amount=totalAmount`, `buyerId`.
결제 전(`CREATED` → `CANCELLED`) 취소는 결제완료 분개가 없으니 보내지 않는다.

| 결제수단 | event_type | 차변 | 대변 |
|---|---|---|---|
| CARD | `CREDIT_CARD_PAYMENT_CANCELLED` | `2100 주문결제보관금` | `1111 카드 매출채권` |
| MOBILE | `MOBILE_PAYMENT_CANCELLED` | `2100 주문결제보관금` | `1130 휴대폰 결제 미수금` |
| BANK_TRANSFER | `BANK_TRANSFER_PAYMENT_CANCELLED` | `2100 주문결제보관금` | 구매자 `회원 예치금` |

- 카드·휴대폰은 승인 취소라 받을 돈(미수금)이 없어진다: 결제완료의 역분개.
- 계좌이체는 이미 이체된 돈이라 미수금을 줄이지 않고, 환불금을 구매자의 회원 예치금으로 넣는다. `buyerId` 가 없으면 `400`.
  환불금은 송금하지 않는다. 예치금은 회원이 그대로 가지며, 나중에 결제에 쓰거나 출금 요청할 수 있게 할 예정이다 (지금은 없음).
  구매자 계정이 없으면 판매자 계정처럼 분개 전에 만든다. 회원 예치금은 판매 대금과 환불을 함께 쌓는 회원당 하나의 부채 계정이다.

## 1-4a. 흐름: 예치금 충전

회원이 회사 보통예금 계좌로 입금한 돈을 회원 예치금으로 넣는다. 지금은 dashboard 회원 상세 모달에서 직접 기록한다 (입금 확인 연동 없음).

| event_type | 차변 | 대변 | 필요 값 |
|---|---|---|---|
| `DEPOSIT_CHARGED` | `1100 보통예금` | 충전 회원 `회원 예치금` | `memberId` (없으면 `400`) |

- `event_id=deposit_charge:{요청 UUID}`, `reference_id=member:{회원 id}`. 폼을 열 때 만든 UUID 라 같은 제출을 다시 보내도 한 번만 기록되고, 성공하면 새 UUID 를 만든다.
- 회원 계정이 없으면 다른 회원 계정 이벤트처럼 분개 전에 만든다.

## 1-4b. 흐름: 예치금을 쓴 주문 (예약 → 결제완료 / 취소)

`2110 예치금 결제 예약금` (부채, V6): 주문 생성부터 결제완료까지 예치금을 묶어 둔다. 예 (예치금 4,000 + 카드 6,000 = 저장 금액 10,000):

| 시점 | event_type | 차변 | 대변 | 금액 |
|---|---|---|---|---|
| 주문 생성 | `DEPOSIT_RESERVED` | 구매자 `회원 예치금` | `2110` | 4,000 |
| 결제완료 | `CREDIT_CARD_PAYMENT_COMPLETED` | `1111` | `2100` | 6,000 |
| 〃 | `DEPOSIT_PAYMENT_COMPLETED` | `2110` | `2100` | 4,000 |
| 구매확정 | `PURCHASE_CONFIRMED` | `2100` 10,000 | 판매자 `회원 예치금` 9,000 / `4100` 1,000 | 10,000 |
| 결제 전 취소 | `DEPOSIT_RESERVATION_RELEASED` | `2110` | 구매자 `회원 예치금` | 4,000 |
| 결제 후 취소 | 결제수단별 취소 | `2100` | `1111` (계좌이체는 구매자 `회원 예치금`) | 6,000 |
| 〃 | `DEPOSIT_PAYMENT_CANCELLED` | `2100` | 구매자 `회원 예치금` | 4,000 |

- 결제완료 뒤 `2100` 에는 저장 금액 전체가 쌓이므로 구매확정 분개는 예치금 사용과 무관하다.
- `DEPOSIT_RESERVED`·`DEPOSIT_RESERVATION_RELEASED`·`DEPOSIT_PAYMENT_CANCELLED` 는 `buyerId` 가 필요하다 (없으면 `400`).
- 같은 이력에서 나가는 두 요청은 `event_id` 가 같고 `event_type` 이 달라 각각 한 번씩 기록된다.
- **잔액 부족**: 전기 쿼리는 회원 계정(`owner_type IS NOT NULL`)의 잔액이 음수가 되면 바꾸지 않는다. 그러면 `409 예치금 잔액이 부족합니다` 로 거래·분개까지 롤백한다.
  조건 검사와 갱신이 한 UPDATE 라 행 잠금 안에서 판단되므로 동시에 예약해도 잔액보다 많이 빠지지 않는다.
- **주문 생성과의 일관성**: order-api 는 주문·이력을 저장한 트랜잭션 안에서 예약을 동기 호출한다. 409 면 주문도 `409`, 그 밖의 실패면 `503` 이고 주문은 롤백된다.
  예약은 기록됐는데 주문 커밋이 실패하면 예약만 남는다. 자동 해제는 하지 않고 ERROR 로그로 남긴다
  (예약 여부를 모르는 채로 해제를 보내면 예치금을 만들어 낼 수 있어서다). 409 는 서킷브레이커 실패로 세지 않는다.

## 1-5. 전기 (Posting): 계정별 잔액

거래·분개 INSERT 와 **같은 트랜잭션**에서 `ledger_balances` 를 갱신한다 (`LedgerCommandService.postToBalances`).

1. 분개를 계정별로 합친다 (`BalanceDelta.of`: 한 거래에 같은 계정이 여러 번 나와도 계정당 한 번 갱신).
2. `account_id` 오름차순으로 원자적 UPDATE:
   `debit_total += 차변, credit_total += 대변, balance += (정상 잔액 방향 기준 증감), version += 1, updated_at = NOW()`
3. 갱신된 행이 0개(잔액 행 없음)면 `BalanceNotFoundException` → 거래·분개까지 롤백, `500`.

- 동시성: 낙관적 잠금이 아니라 UPDATE 의 행 잠금으로 줄을 세운다. `2100` 처럼 거의 모든 거래가 쓰는 계정에서 충돌·재시도가 없다.
  모든 거래가 같은 순서(`account_id` 오름차순)로 잠그므로 교착 상태가 생기지 않는다. `version` 은 잔액이 바뀐 횟수다.
- 멱등: 같은 이벤트는 거래를 기록하지 않으므로 전기도 하지 않는다.
- 잔액 행은 계정과 같이 만든다: 시스템 계정은 V5 마이그레이션, 회원 계정은 `MemberAccountService` 가 계정 INSERT 와 같은 트랜잭션에서.
- 잔액 조회(`/accounts`, `/accounts/{id}`, `/accounts/members/{id}`)는 분개를 다시 더하지 않고 `ledger_balances` 를 읽는다.
- 잔액과 분개 합계가 어긋났는지 맞춰 보는 배치는 아직 없다 (통합 테스트가 매번 전체 계정을 대조한다).

## 1-6. 결산: 정리 분개 → 수정 후 시산표 → 재무제표

수정 전 시산표에 빠진 발생주의 항목과 가치 변동을 `ADJUSTING_ENTRY` 로 추가 기록한다 (dashboard `결산 정리 분개`). 종류(`adjustmentType`)가 계정을 정한다:

| adjustmentType | 이름 | 차변 | 대변 |
|---|---|---|---|
| `ACCRUED_REVENUE` | 미수수익 계상 | `1150 미수수익` | `4100 판매수수료 수익` |
| `ACCRUED_EXPENSE` | 미지급비용 계상 | `5100 지급수수료` | `2200 미지급비용` |
| `PREPAID_EXPENSE` | 선급비용 정리 | `1160 선급비용` | `5100 지급수수료` |
| `UNEARNED_REVENUE` | 선수수익 정리 | `4100 판매수수료 수익` | `2300 선수수익` |
| `BAD_DEBT_ALLOWANCE` | 대손충당금 설정 | `5200 대손상각비` | `1119 대손충당금` (자산 차감, 정상 잔액 대변) |

- V7 이 위 계정과 `3100 이익잉여금`(자본), `ledger_transactions.memo` 를 추가했다. 감가상각·재고 평가는 대상 자산이 없어 넣지 않았다.
- `event_id=adjustment:{요청 UUID}`, `reference_id=adjustment:{종류}`, `memo` 는 200자까지. 정리 분개는 지우지 않는다 (반대 종류로 상쇄).
- `GET /trial-balance?adjusted=true` 는 `ledger_balances` 그대로(수정 후), `false` 는 계정별로 정리 분개 금액을 뺀 값(수정 전)이다.
- 재무제표는 dashboard 가 수정 후 시산표로 계산한다: 손익계산서(수익 - 비용 = 당기순이익), 재무상태표(자산 - 차감 계정 = 부채 + 자본 + 당기순이익).
- 결산 기간이 없다: 처음부터 지금까지 전체가 한 기간이다. 마감 분개(수익·비용 → 이익잉여금)와 다음 기간 재수정 분개는 하지 않는다.

## 2. 스키마 (`V1__create_ledger.sql` ~ `V7__closing_adjustment_accounts.sql`)

- V2: `ledger_accounts.owner_type`, `owner_id` 추가 (둘 다 있거나 둘 다 없음, 쌍으로 유니크), 시퀀스 `member_account_code_seq START 10000`,
  2100 이름을 `주문결제보관금` 으로, `4100 판매수수료 수익 (REVENUE, CREDIT)` 추가.
- V3: 자산 계정 `1100 보통예금`, `1120 계좌이체 미수금`, `1130 휴대폰 결제 미수금`, `1140 선불충전금 관리 자산` (모두 ASSET, DEBIT). 1100·1140 은 아직 쓰는 이벤트가 없다.
- V4: 회원 계정 이름을 `판매자 예치금 (회원 #N)` 에서 `회원 예치금 (회원 #N)` 으로 (판매 대금과 환불을 함께 쌓는다).
- V5: `ledger_balances (account_id PK·FK, debit_total, credit_total, balance, version, updated_at)`. 기존 계정은 지금까지의 분개 합으로 채운다 (version = 반영된 분개 수).

- `ledger_accounts`: 계정과목. `account_code` 유니크, `account_type`(ASSET/LIABILITY/REVENUE/EXPENSE/EQUITY), `normal_balance`(DEBIT/CREDIT), `currency`(기본 KRW).
  마이그레이션에서 `1111 카드 매출채권(ASSET, DEBIT)`, `2100 주문결제보관금(LIABILITY, CREDIT)` 을 넣는다. 분개 규칙은 `account_code` 로 계정을 찾는다.
- `ledger_transactions`: `UNIQUE (event_type, event_id)`. `reference_id` 조회용 인덱스 추가.
- `ledger_entries`: `amount > 0`, `direction IN ('DEBIT','CREDIT')`, 거래·계정 FK.
- 세 테이블 모두 INSERT 만 한다. 되돌릴 때는 반대 분개를 새 거래로 기록한다 (예: 카드·휴대폰 결제 후 취소).
  UPDATE 하는 테이블은 전기로 갱신하는 `ledger_balances` 하나다.

## 3. 멱등성

- 기록 전에 `(event_type, event_id)` 로 찾고, 있으면 쓰지 않고 기존 거래를 돌려준다 → `200`.
- 동시에 같은 이벤트가 들어오면 하나는 유니크 제약에 걸린다(`DataIntegrityViolationException`). 롤백 후 기존 거래를 다시 찾아 `200` 으로 돌려준다.
- 그래서 order-api 의 재시도, 응답 유실 후 재전송, 수동 재전송이 모두 안전하다 (테스트: 같은 이벤트 동시 10회 → 201 한 번, 200 아홉 번, 거래 1건, 분개 2건).

## 4. order-api 연동과 실패 처리

- 결정: **ledger 기록이 실패해도 주문 상태 변경은 성공**한다. 원장 장애가 결제완료 처리를 막지 않게 하기 위해서다.
- `OrderCommandService.changeStatus` 가 PAID 로 바꿀 때 `OrderPaidEvent` 를 발행하고, `@TransactionalEventListener`(AFTER_COMMIT) 인 `LedgerPostingListener` 가 받는다.
  롤백된 결제완료는 원장에 가지 않는다.
- Feign `LedgerClient`: 서킷브레이커(`ledger-service`) → Retryer(최대 3회, 502·503·504·연결 실패·타임아웃만) → LoadBalancer(Consul). 4xx 는 재시도하지 않는다.
  최악 지연은 member 호출과 같은 약 4.15s 이고, 서킷이 열리면 바로 실패한다.
- 실패는 WARN 로그 `ledger post failed (...): eventId=..., referenceId=..., amount=...` 와 `order_ledger_post_total{result="failure"}` 로 남는다.
  로그의 값으로 같은 요청을 다시 보내면 한 번만 기록된다.
- 한계: 커밋과 호출 사이에 order-api 가 죽거나 재시도가 모두 실패하면 원장이 빠진다. 자동 복구가 필요하면 outbox(이력과 같은 트랜잭션에 기록) + 재전송 작업이나 Kafka 로 바꾼다.

## 5. API

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/api/v1/ledger/transactions` | 원장 기록. 처음 `201`, 같은 이벤트 `200`, 모르는 eventType·검증 실패 `400`. 응답은 분개 포함 거래 |
| GET | `/api/v1/ledger/transactions?referenceId=&eventType=&page=&size=` | 거래 목록 (분개·메모 포함, 최신순, size 최대 100) |
| GET | `/api/v1/ledger/trial-balance?adjusted=` | 시산표. `true`(기본) 수정 후, `false` 결산 정리 분개를 뺀 수정 전 |
| GET | `/api/v1/ledger/transactions/{transactionId}` | 거래 단건, 없으면 `404` |
| GET | `/api/v1/ledger/accounts` | 계정별 차변 합, 대변 합, 잔액 (정상 잔액 방향 기준), 마지막 전기 시각 (`ledger_balances`) |
| GET | `/api/v1/ledger/accounts/{accountId}` | 계정 단건과 잔액, 없으면 `404` |
| GET | `/api/v1/ledger/accounts/{accountId}/entries` | 계정별 원장: 분개와 원장 거래(event_type, reference_id, effective_at), 최신순, `size` 최대 100 |
| PUT | `/api/v1/ledger/accounts/members/{memberId}` | 회원 계정 생성. 처음 `201`, 이미 있으면 `200` |
| GET | `/api/v1/ledger/accounts/members/{memberId}` | 회원 계정과 잔액, 없으면 `404` |

gateway 는 `/api/v1/ledger/**` 를 `lb://ledger-service` 로 보내고, Swagger UI 에 `ledger` 정의(`/ledger/v3/api-docs`)를 추가했다.
인증은 없다 (member·order 와 같음). 원장 기록 API 도 gateway 로 열려 있으니 운영에서는 내부 호출만 허용하도록 막아야 한다.

## 6. 인프라·설정

- compose: `ledger-db`(5435, DB/계정/비번 `ledger`), `ledger-api`(8083). `make db-ledger`, `make wait` 에 ledger 추가.
- config-repo: `ledger-service.yml`, `ledger-service-prod.yml`. order-service.yml 에 `ledger-client.retry.*`, Feign `ledger-service` 타임아웃, 서킷 `ledger-service` 추가.
- 메트릭: `ledger_transaction_posted_total{event_type}`, `ledger_posted_amount_won_total{event_type}`, `ledger_transaction_duplicate_total{event_type}`,
  order-api 의 `order_ledger_post_total{result}`, `ledger_client_retry_total`.

## 7. 테스트

- ledger-api (10): 분개 규칙 균형, 201 + 분개 2건·effective_at·recorded_at, 재전송 200, 동시 10회, 400(모르는 eventType, 금액 0, 필수값), referenceId 조회·404, 계정 잔액.
- order-api (+5): 결제완료 이벤트 발행(단위), 카드 PAID 시 요청 본문, 카드 아닌 결제·PAID 아닌 변경은 요청 없음, ledger 503 → 3회 시도 후에도 200 커밋, ledger 400 → 재시도 없음.
- gateway (+1): `/api/v1/ledger/**` 라우팅.
