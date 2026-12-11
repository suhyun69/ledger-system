// gateway 응답 모델 (member-api MemberView, order-api OrderView / OrderHistoryView)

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

export type BoardData = {
  members: Page<Member>;
  orders: Page<Order>;
  histories: Page<OrderHistory>;
};

/** Server Action 결과 (useActionState 상태) */
export type ActionState = { ok: boolean; message: string | null; seq: number };
