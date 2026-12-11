// gateway 응답 모델 (member-api MemberView, order-api OrderView / OrderHistoryView, ledger-api TransactionView / EntryView)

export type Member = {
  id: number;
  email: string;
  createdAt: string;
  updatedAt: string;
};

export type PayMethod = "CARD" | "BANK_TRANSFER" | "VIRTUAL_ACCOUNT" | "MOBILE" | "POINT";

export type OrderStatus =
  | "CREATED"
  | "PAID"
  | "PREPARING"
  | "SHIPPING"
  | "DELIVERED"
  | "CONFIRMED"
  | "CANCELLED"
  | "RETURN_REQUESTED"
  | "RETURNED";

export type Order = {
  no: number;
  buyerId: number;
  sellerId: number;
  payMethod: PayMethod;
  /** 수수료를 뺀 금액 */
  amount: number;
  fee: number;
  /** 결제 총액 = amount + fee */
  totalAmount: number;
  status: OrderStatus;
  createdAt: string;
  updatedAt: string;
};

export type OrderHistory = {
  id: number;
  orderNo: number;
  fromStatus: OrderStatus | null;
  toStatus: OrderStatus;
  changedBy: number;
  reason: string | null;
  createdAt: string;
};

export type Page<T> = {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
};

export type Direction = "DEBIT" | "CREDIT";

/** 분개 한 줄 (ledger_entries + 계정 이름) */
export type LedgerEntry = {
  entryId: number;
  transactionId: number;
  accountId: number;
  accountCode: string;
  accountName: string;
  direction: Direction;
  amount: number;
  createdAt: string;
};

/** 원장 거래 (ledger_transactions + 분개) */
export type LedgerTransaction = {
  transactionId: number;
  eventType: string;
  /** 예: order_history:19 */
  eventId: string;
  /** 예: order:8 */
  referenceId: string;
  effectiveAt: string;
  recordedAt: string;
  entries: LedgerEntry[];
};

export type BoardData = {
  members: Page<Member>;
  orders: Page<Order>;
  histories: Page<OrderHistory>;
  /** ledger-api 를 부를 수 없으면 null (나머지 칸은 그대로 보여준다) */
  ledger: Page<LedgerTransaction> | null;
};

/** Server Action 결과 (useActionState 상태) */
export type ActionState = { ok: boolean; message: string | null; seq: number };
