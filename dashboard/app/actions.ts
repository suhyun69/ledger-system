"use server";

import { refresh } from "next/cache";
import {
  changeOrderStatus,
  chargeDeposit,
  createOrder,
  GatewayError,
  getAccountLedger,
  getAccounts,
  getMemberAccount,
  joinMember,
} from "@/lib/gateway";
import { STATUS_LABEL } from "@/lib/order-rules";
import type { AccountLedger, ActionState, LedgerAccount, OrderStatus } from "@/lib/types";

// 로컬 개발용 대시보드. 인증은 없고, 구매자/판매자 규칙은 order-api 가 판단한다. 여기서는 입력만 확인한다.

function text(form: FormData, key: string): string {
  return String(form.get(key) ?? "").trim();
}

function positiveInt(form: FormData, key: string): number | null {
  const n = Number(text(form, key));
  return Number.isSafeInteger(n) && n > 0 ? n : null;
}

/** 빈 칸은 0 */
function nonNegativeInt(form: FormData, key: string): number | null {
  const raw = text(form, key);
  if (raw === "") return 0;
  const n = Number(raw);
  return Number.isSafeInteger(n) && n >= 0 ? n : null;
}

function fail(prev: ActionState, message: string): ActionState {
  return { ok: false, message, seq: prev.seq + 1 };
}

function done(prev: ActionState, message: string): ActionState {
  refresh(); // 보드 데이터를 다시 그린다
  return { ok: true, message, seq: prev.seq + 1 };
}

function errorMessage(e: unknown): string {
  if (e instanceof GatewayError) return e.message;
  return "알 수 없는 오류가 발생했습니다.";
}

export async function addMember(prev: ActionState, form: FormData): Promise<ActionState> {
  const email = text(form, "email");
  if (!email.includes("@")) return fail(prev, "이메일 형식이 올바르지 않습니다.");
  try {
    const { id } = await joinMember(email);
    return done(prev, `회원 #${id} 가입 완료`);
  } catch (e) {
    return fail(prev, errorMessage(e));
  }
}

export async function addOrder(prev: ActionState, form: FormData): Promise<ActionState> {
  const buyerId = positiveInt(form, "buyerId");
  const sellerId = positiveInt(form, "sellerId");
  const totalAmount = nonNegativeInt(form, "totalAmount");
  const payMethod = text(form, "payMethod");
  const depositAmount = nonNegativeInt(form, "depositAmount");
  if (!buyerId) return fail(prev, "구매자를 선택하세요.");
  if (!sellerId) return fail(prev, "판매자를 선택하세요.");
  if (totalAmount === null || depositAmount === null) return fail(prev, "결제 금액과 예치금은 0원 이상이어야 합니다.");
  if (totalAmount + depositAmount < 1) return fail(prev, "예치금 + 결제 금액은 1원 이상이어야 합니다.");
  try {
    const order = await createOrder(buyerId, { sellerId, payMethod, totalAmount, depositAmount });
    const deposit = order.depositAmount ? `, 예치금 ${order.depositAmount.toLocaleString()}원` : "";
    return done(prev, `주문 #${order.orderNo} 생성 (수수료 ${order.fee.toLocaleString()}원${deposit})`);
  } catch (e) {
    return fail(prev, errorMessage(e));
  }
}

/** 회원 예치금 충전: ledger-api 에 DEPOSIT_CHARGED 를 기록한다 */
export async function chargeMemberDeposit(prev: ActionState, form: FormData): Promise<ActionState> {
  const memberId = positiveInt(form, "memberId");
  const amount = positiveInt(form, "amount");
  const requestId = text(form, "requestId");
  if (!memberId) return fail(prev, "회원 id 가 올바르지 않습니다.");
  if (!amount) return fail(prev, "충전 금액은 1원 이상이어야 합니다.");
  if (!/^[0-9a-f-]{36}$/.test(requestId)) return fail(prev, "요청 id 가 올바르지 않습니다. 모달을 다시 열어 주세요.");
  try {
    await chargeDeposit(memberId, amount, requestId);
    return done(prev, `예치금 ${amount.toLocaleString()}원 충전`);
  } catch (e) {
    return fail(prev, errorMessage(e));
  }
}

export async function addHistory(prev: ActionState, form: FormData): Promise<ActionState> {
  const orderNo = positiveInt(form, "orderNo");
  const status = text(form, "status");
  const actorId = positiveInt(form, "actorId");
  const reason = text(form, "reason") || null;
  if (!orderNo) return fail(prev, "주문을 선택하세요.");
  if (!status) return fail(prev, "바꿀 상태를 선택하세요.");
  if (!actorId) return fail(prev, "상태를 바꿀 회원을 알 수 없습니다.");
  if (reason && reason.length > 255) return fail(prev, "사유는 255자 이하입니다.");
  try {
    const result = await changeOrderStatus(actorId, orderNo, status, reason);
    return done(prev, `주문 #${result.orderNo} → ${STATUS_LABEL[result.status as OrderStatus] ?? result.status}`);
  } catch (e) {
    return fail(prev, errorMessage(e));
  }
}

/** 계정 모달: 계정·잔액과 최근 분개. 읽기 전용이라 보드를 다시 그리지 않는다. */
export async function loadAccountLedger(
  accountId: number,
): Promise<{ ok: true; data: AccountLedger } | { ok: false; message: string }> {
  if (!Number.isSafeInteger(accountId) || accountId <= 0) return { ok: false, message: "계정 id 가 올바르지 않습니다." };
  try {
    return { ok: true, data: await getAccountLedger(accountId, ACCOUNT_ENTRIES_SIZE) };
  } catch (e) {
    return { ok: false, message: errorMessage(e) };
  }
}

const ACCOUNT_ENTRIES_SIZE = 50;

/** 회원 모달의 예치금: 회원 예치금 계정(없으면 null) */
export async function loadMemberDeposit(
  memberId: number,
): Promise<{ ok: true; account: LedgerAccount | null } | { ok: false; message: string }> {
  if (!Number.isSafeInteger(memberId) || memberId <= 0) return { ok: false, message: "회원 id 가 올바르지 않습니다." };
  try {
    return { ok: true, account: await getMemberAccount(memberId) };
  } catch (e) {
    return { ok: false, message: errorMessage(e) };
  }
}

/** 시산표: 모든 계정의 전기된 잔액과 조회 시각 */
export async function loadTrialBalance(): Promise<
  { ok: true; accounts: LedgerAccount[]; at: string } | { ok: false; message: string }
> {
  try {
    return { ok: true, accounts: await getAccounts(), at: new Date().toISOString() };
  } catch (e) {
    return { ok: false, message: errorMessage(e) };
  }
}
