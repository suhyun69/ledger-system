# dashboard

`member`, `orders`, `order_histories`, `ledger_transactions`, `ledger_entries` 칸을 칸반 보드로 보여주는 로컬 개발용 Next.js 대시보드입니다. 스타일은 네오브루탈리즘입니다.

```bash
# 루트에서 백엔드 스택 먼저
make up
npm install
npm run dev   # http://localhost:3001
```

- 데이터는 Next.js 서버(Server Component, Server Action)가 gateway(`GATEWAY_URL`, 기본 `http://localhost:8080`)를 호출해서 가져옵니다. 브라우저는 gateway 를 직접 부르지 않습니다.
- 인증이 없습니다. 조회는 `/api/v1/admin/members`, `/api/v1/admin/orders`, `/api/v1/admin/orders/histories`, `/api/v1/ledger/transactions` 를 그대로 읽고, 쓰기는 회원 id 를 `X-Member-Id` 헤더로 보냅니다.
- 추가 (칸 이름 옆 `+`)
  - member: 이메일만으로 `POST /api/v1/members/join`
  - orders: 고른 구매자 id 를 `X-Member-Id` 로 `POST /api/v1/orders`. 수수료(10%)와 저장 금액을 미리 보여줍니다.
  - order_histories: 주문 상태 변경 `POST /api/v1/orders/{no}/status`. 고른 전이에 맞는 주체(구매자/판매자) id 를 `X-Member-Id` 로 보냅니다.
- 구매자/판매자 규칙은 order-api 가 판단합니다. 화면의 전이 규칙(`lib/order-rules.ts`)은 선택지를 거르고 주체를 고르는 용도입니다.
- 각 칸은 최근 100건까지 표시합니다.
- `ledger_transactions`, `ledger_entries` 칸은 읽기 전용(`자동`)입니다. 카드 주문을 결제완료하면 ledger-api 가 기록합니다.
  분개는 거래 응답에 들어 있어 따로 부르지 않고 펼쳐서 보여주므로, 분개 칸은 불러온 최근 거래 100건의 분개입니다.
  ledger-api 를 부를 수 없으면 두 칸에만 오류를 보여주고 나머지 칸은 그대로입니다.
- 원장 거래 상세는 분개 표(차변·대변 합계)와 근거 주문·결제완료 이력을, 주문 상세는 맨 아래 `분개` 표에 그 주문의 모든 분개를 보여줍니다. 표의 분개·원장 거래 번호를 누르면 해당 모달로 이동합니다.
- 회원 상세의 `예치금` 은 그 회원의 회원 예치금 잔액입니다 (`ledger_balances`, 모달을 열 때 `GET /api/v1/ledger/accounts/members/{id}` 로 불러옴). 누르면 계정 모달로 가고, 계정이 아직 없으면 `0원 (예치금 계정 없음)` 으로 보여줍니다.
- 회원 상세의 `예치금 충전` 은 ledger-api 에 `DEPOSIT_CHARGED` 를 기록합니다 (`1100 보통예금` 차변 / 회원 예치금 대변). 성공하면 예치금 잔액과 원장 칸을 다시 불러옵니다.
- 주문 추가 모달은 구매자의 예치금 잔액을 보여주고, 잔액보다 큰 예치금 사용은 막습니다. 주문 생성 때 예치금이 예약되며, 잔액 부족(`409`) 메시지는 그대로 보여줍니다.
- 제목 오른쪽 결산 버튼 4개 (모달은 열 때마다 새로 불러옴):
  - `시산표 작성`: 수정 전 합계잔액시산표. 계정별 차변·대변 합계와 잔액(결산 정리 분개 제외), 합계와 균형 여부, 회계 등식(자산 + 비용 = 부채 + 자본 + 수익).
  - `결산 정리 분개`: 종류(미수수익·미지급비용·선급비용·선수수익·대손충당금)·금액·메모로 `ADJUSTING_ENTRY` 를 기록하고, 기록한 정리 분개 목록과 미수금·대손충당금 잔액을 보여줍니다.
  - `수정 후 시산표 작성`: 정리 분개까지 반영한 시산표. 정리 분개로 잔액이 바뀐 계정에 차이를 표시합니다.
  - `재무제표 작성`: 수정 후 시산표로 손익계산서(당기순이익)와 재무상태표(자산 = 부채 + 자본)를 작성합니다. 회원 예치금은 한 줄로 합칩니다.
- 분개 표·분개 상세의 계정 이름을 누르면 계정 모달이 열립니다: 종류, 정상 잔액 방향, 차변·대변 합계, 잔액, 마지막 전기 시각과 계정별 원장(최근 50건, 분개 직후 잔액 포함). 잔액은 모달을 열 때 ledger-api 에서 불러옵니다.
- 넓은 화면(2xl, 1536px 이상)에서는 5칸이 한 줄, 그보다 좁으면 3칸 + 2칸입니다.

| 경로 | 내용 |
|---|---|
| `app/page.tsx` | 보드 페이지 (Suspense + `connection()` 으로 요청마다 조회) |
| `app/actions.ts` | Server Actions: `addMember`, `addOrder`, `addHistory` |
| `lib/gateway.ts` | gateway 호출 (server-only) |
| `components/KanbanBoard.tsx` | 칸·모달·토스트 |
| `components/forms.tsx` | 추가 폼 3종 |
