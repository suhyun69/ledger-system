import type { Direction, LedgerTransaction } from "./types";

export const EVENT_TYPE_LABEL: Record<string, string> = {
  CREDIT_CARD_PAYMENT_COMPLETED: "카드 결제완료",
  BANK_TRANSFER_PAYMENT_COMPLETED: "계좌이체 결제완료",
  MOBILE_PAYMENT_COMPLETED: "휴대폰 결제완료",
  CREDIT_CARD_PAYMENT_CANCELLED: "카드 결제취소",
  BANK_TRANSFER_PAYMENT_CANCELLED: "계좌이체 결제취소",
  MOBILE_PAYMENT_CANCELLED: "휴대폰 결제취소",
  PURCHASE_CONFIRMED: "구매확정",
  DEPOSIT_CHARGED: "예치금 충전",
  DEPOSIT_RESERVED: "예치금 예약",
  DEPOSIT_PAYMENT_COMPLETED: "예치금 결제",
  DEPOSIT_RESERVATION_RELEASED: "예치금 예약 해제",
  DEPOSIT_PAYMENT_CANCELLED: "예치금 환불",
};

export const ACCOUNT_TYPE_LABEL: Record<string, string> = {
  ASSET: "자산",
  LIABILITY: "부채",
  EQUITY: "자본",
  REVENUE: "수익",
  EXPENSE: "비용",
};

export const DIRECTION_LABEL: Record<Direction, string> = { DEBIT: "차변", CREDIT: "대변" };

export function eventLabel(eventType: string): string {
  return EVENT_TYPE_LABEL[eventType] ?? eventType;
}

/** 거래 금액 = 차변 합 (= 대변 합) */
export function amountOf(tx: LedgerTransaction): number {
  return tx.entries.filter((e) => e.direction === "DEBIT").reduce((sum, e) => sum + e.amount, 0);
}

/** "order:8" → 8, "order_history:19" → 19 (형식이 다르면 null) */
export function idOf(value: string, prefix: "order" | "order_history"): number | null {
  const m = new RegExp(`^${prefix}:(\\d+)$`).exec(value);
  return m ? Number(m[1]) : null;
}
