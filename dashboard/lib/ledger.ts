import type { Order, OrderStatus, PayMethod } from "./types";

// 보드가 불러온 주문으로 만드는 원장 집계. 서버 호출 없이 화면에서 계산한다.
// 취소·반품완료 주문은 돈이 오가지 않은 것으로 보고 매출·정산·수수료에서 뺀다.
const VOID_STATUSES: ReadonlySet<OrderStatus> = new Set(["CANCELLED", "RETURNED"]);

export function isSettleable(order: Order): boolean {
  return !VOID_STATUSES.has(order.status);
}

export type Sum = { count: number; total: number; amount: number; fee: number };

const zero = (): Sum => ({ count: 0, total: 0, amount: 0, fee: 0 });

function add(sum: Sum, o: Order): Sum {
  sum.count += 1;
  sum.total += o.totalAmount;
  sum.amount += o.amount;
  sum.fee += o.fee;
  return sum;
}

function groupBy<K>(orders: Order[], keyOf: (o: Order) => K): Map<K, Sum> {
  const map = new Map<K, Sum>();
  for (const o of orders) {
    const key = keyOf(o);
    map.set(key, add(map.get(key) ?? zero(), o));
  }
  return map;
}

export function totalOf(orders: Order[]): Sum {
  return orders.reduce(add, zero());
}

/** 상태별 (모든 주문). 상태 진행 순서대로. */
export function byStatus(orders: Order[], order: OrderStatus[]): { status: OrderStatus; sum: Sum }[] {
  const map = groupBy(orders, (o) => o.status);
  return order.filter((s) => map.has(s)).map((status) => ({ status, sum: map.get(status)! }));
}

/** 결제수단별 (유효 주문). 결제 총액 큰 순. */
export function byPayMethod(orders: Order[]): { payMethod: PayMethod; sum: Sum }[] {
  const map = groupBy(orders.filter(isSettleable), (o) => o.payMethod);
  return [...map].map(([payMethod, sum]) => ({ payMethod, sum })).sort((a, b) => b.sum.total - a.sum.total);
}

/** 판매자별 정산 (유효 주문). 정산 금액 큰 순. */
export function bySeller(orders: Order[]): { sellerId: number; sum: Sum }[] {
  const map = groupBy(orders.filter(isSettleable), (o) => o.sellerId);
  return [...map].map(([sellerId, sum]) => ({ sellerId, sum })).sort((a, b) => b.sum.amount - a.sum.amount);
}

/** 일자별 수수료 수익 (유효 주문, 주문 생성일 기준). 최신 날짜 먼저. */
export function byDate(orders: Order[]): { date: string; sum: Sum }[] {
  const map = groupBy(orders.filter(isSettleable), (o) => o.createdAt.slice(0, 10));
  return [...map].map(([date, sum]) => ({ date, sum })).sort((a, b) => b.date.localeCompare(a.date));
}
