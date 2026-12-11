import "server-only";
import type {
  AccountEntry,
  AccountLedger,
  BoardData,
  LedgerAccount,
  LedgerTransaction,
  Member,
  Order,
  OrderHistory,
  Page,
} from "./types";

// 모든 호출은 gateway(유일한 외부 진입점)를 거친다. 인증이 없으므로 회원은 X-Member-Id 헤더로 알린다.
const GATEWAY_URL = process.env.GATEWAY_URL ?? "http://localhost:8080";
const MEMBER_ID_HEADER = "X-Member-Id";

export class GatewayError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message);
  }
}

async function call<T>(path: string, init: RequestInit & { memberId?: number } = {}): Promise<T> {
  const { memberId, headers, ...rest } = init;
  let res: Response;
  try {
    res = await fetch(`${GATEWAY_URL}${path}`, {
      ...rest,
      cache: "no-store",
      headers: {
        "Content-Type": "application/json",
        ...(memberId ? { [MEMBER_ID_HEADER]: String(memberId) } : {}),
        ...headers,
      },
    });
  } catch {
    throw new GatewayError(0, `gateway(${GATEWAY_URL})에 연결할 수 없습니다. make up 으로 스택을 띄웠는지 확인하세요.`);
  }
  if (!res.ok) {
    const body = (await res.json().catch(() => null)) as { message?: string; error?: string } | null;
    throw new GatewayError(res.status, body?.message ?? body?.error ?? `${res.status} ${res.statusText}`);
  }
  return (await res.json()) as T;
}

export async function getBoardData(): Promise<BoardData> {
  const [members, orders, histories, ledger] = await Promise.all([
    call<Page<Member>>("/api/v1/admin/members?page=0&size=100"),
    call<Page<Order>>("/api/v1/admin/orders?page=0&size=100"),
    call<Page<OrderHistory>>("/api/v1/admin/orders/histories?page=0&size=100"),
    // 분개는 거래 응답에 들어 있다. ledger-api 장애는 원장 칸만 비운다.
    call<Page<LedgerTransaction>>("/api/v1/ledger/transactions?page=0&size=100").catch(() => null),
  ]);
  return { members, orders, histories, ledger };
}

/** 시산표: 수정 후(adjusted)는 지금 잔액, 수정 전은 결산 정리 분개를 뺀 잔액 */
export function getTrialBalance(adjusted: boolean) {
  return call<LedgerAccount[]>(`/api/v1/ledger/trial-balance?adjusted=${adjusted}`);
}

/** 기록한 결산 정리 분개 (최신순, 최대 100건) */
export function getAdjustingEntries() {
  return call<Page<LedgerTransaction>>("/api/v1/ledger/transactions?eventType=ADJUSTING_ENTRY&page=0&size=100");
}

/** 결산 정리 분개 기록. requestId 가 같으면 ledger 가 한 번만 기록한다 */
export function postAdjustingEntry(adjustmentType: string, amount: number, memo: string, requestId: string) {
  return call<LedgerTransaction>("/api/v1/ledger/transactions", {
    method: "POST",
    body: JSON.stringify({
      eventType: "ADJUSTING_ENTRY",
      eventId: `adjustment:${requestId}`,
      referenceId: `adjustment:${adjustmentType}`,
      effectiveAt: new Date().toISOString(),
      amount,
      adjustmentType,
      memo: memo || null,
    }),
  });
}

/** 회원 예치금 계정과 잔액 (ledger_balances). 계정이 아직 없으면 null */
export function getMemberAccount(memberId: number): Promise<LedgerAccount | null> {
  return call<LedgerAccount>(`/api/v1/ledger/accounts/members/${memberId}`).catch((e: unknown) => {
    if (e instanceof GatewayError && e.status === 404) return null;
    throw e;
  });
}

/** 계정과 잔액, 계정별 원장(최신 분개부터 size 건) */
export async function getAccountLedger(accountId: number, size: number): Promise<AccountLedger> {
  const [account, entries] = await Promise.all([
    call<LedgerAccount>(`/api/v1/ledger/accounts/${accountId}`),
    call<Page<AccountEntry>>(`/api/v1/ledger/accounts/${accountId}/entries?page=0&size=${size}`),
  ]);
  return { account, entries };
}

export function joinMember(email: string) {
  return call<{ id: number }>("/api/v1/members/join", {
    method: "POST",
    body: JSON.stringify({ email }),
  });
}

/**
 * 예치금 충전을 원장에 기록한다 (보통예금 차변 / 회원 예치금 대변).
 * requestId 가 같으면 ledger 가 한 번만 기록하므로 재시도해도 안전하다.
 */
export function chargeDeposit(memberId: number, amount: number, requestId: string) {
  return call<LedgerTransaction>("/api/v1/ledger/transactions", {
    method: "POST",
    body: JSON.stringify({
      eventType: "DEPOSIT_CHARGED",
      eventId: `deposit_charge:${requestId}`,
      referenceId: `member:${memberId}`,
      effectiveAt: new Date().toISOString(),
      amount,
      memberId,
    }),
  });
}

/** buyerId 가 구매자로 주문한다 */
export function createOrder(
  buyerId: number,
  body: { sellerId: number; payMethod: string; totalAmount: number; depositAmount: number },
) {
  return call<{
    orderNo: number;
    totalAmount: number;
    amount: number;
    fee: number;
    depositAmount: number;
    paymentAmount: number;
  }>("/api/v1/orders", {
    method: "POST",
    memberId: buyerId,
    body: JSON.stringify(body),
  });
}

/** actorId(구매자 또는 판매자)가 상태를 바꾼다. 누가 바꿀 수 있는지는 order-api 가 판단한다. */
export function changeOrderStatus(actorId: number, orderNo: number, status: string, reason: string | null) {
  return call<{ orderNo: number; status: string }>(`/api/v1/orders/${orderNo}/status`, {
    method: "POST",
    memberId: actorId,
    body: JSON.stringify({ status, reason }),
  });
}
