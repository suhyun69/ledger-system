# dashboard

`member`, `orders`, `order_histories` 칸과 `ledger` 집계 열을 칸반 보드로 보여주는 로컬 개발용 Next.js 대시보드입니다. 스타일은 네오브루탈리즘입니다.

```bash
# 루트에서 백엔드 스택 먼저
make up
npm install
npm run dev   # http://localhost:3001
```

- 데이터는 Next.js 서버(Server Component, Server Action)가 gateway(`GATEWAY_URL`, 기본 `http://localhost:8080`)를 호출해서 가져옵니다. 브라우저는 gateway 를 직접 부르지 않습니다.
- 인증이 없습니다. 조회는 `/api/v1/admin/members`, `/api/v1/admin/orders`, `/api/v1/admin/orders/histories` 를 그대로 읽고, 쓰기는 회원 id 를 `X-Member-Id` 헤더로 보냅니다.
- 추가 (칸 이름 옆 `+`)
  - member: 이메일만으로 `POST /api/v1/members/join`
  - orders: 고른 구매자 id 를 `X-Member-Id` 로 `POST /api/v1/orders`. 수수료(10%)와 저장 금액을 미리 보여줍니다.
  - order_histories: 주문 상태 변경 `POST /api/v1/orders/{no}/status`. 고른 전이에 맞는 주체(구매자/판매자) id 를 `X-Member-Id` 로 보냅니다.
- 구매자/판매자 규칙은 order-api 가 판단합니다. 화면의 전이 규칙(`lib/order-rules.ts`)은 선택지를 거르고 주체를 고르는 용도입니다.
- 각 칸은 최근 100건까지 표시합니다.
- `ledger` 열은 카드 대신 집계 표 4개(2x2)입니다: 상태별 주문, 결제수단별, 판매자 정산, 일자별 수수료 수익.
  불러온 주문으로 화면에서 계산하며(`lib/ledger.ts`), 취소·반품완료 주문은 정산·수수료에서 뺍니다.
  넓은 화면(2xl, 1536px 이상)에서는 order_histories 오른쪽, 그보다 좁으면 보드 아래에 놓입니다.

| 경로 | 내용 |
|---|---|
| `app/page.tsx` | 보드 페이지 (Suspense + `connection()` 으로 요청마다 조회) |
| `app/actions.ts` | Server Actions: `addMember`, `addOrder`, `addHistory` |
| `lib/gateway.ts` | gateway 호출 (server-only) |
| `components/KanbanBoard.tsx` | 칸·모달·토스트 |
| `components/forms.tsx` | 추가 폼 3종 |
