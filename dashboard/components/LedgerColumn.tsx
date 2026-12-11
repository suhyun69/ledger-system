import { byDate, byPayMethod, bySeller, byStatus, isSettleable, totalOf, type Sum } from "@/lib/ledger";
import { PAY_METHOD_LABEL, STATUS_LABEL } from "@/lib/order-rules";
import type { Order, OrderStatus, Page } from "@/lib/types";
import { StatusBadge } from "./StatusBadge";

// ledger 열: 카드 대신 집계 표 4개를 2x2 로 배치한다. 금액 단위는 원.

const STATUS_ORDER = Object.keys(STATUS_LABEL) as OrderStatus[];

const n = (v: number) => v.toLocaleString("ko-KR");

type Col = { label: string; num?: boolean };

function LedgerTable({
  title,
  caption,
  color,
  cols,
  rows,
  foot,
  empty,
}: {
  title: string;
  caption: string;
  color: string;
  cols: Col[];
  rows: { key: string | number; cells: React.ReactNode[] }[];
  foot?: React.ReactNode[];
  empty: string;
}) {
  const cell = (c: Col) => `px-2 py-1.5 ${c.num ? "text-right font-mono tabular-nums" : "text-left"}`;
  return (
    <div className="flex min-w-0 flex-col border-[3px] border-nb-ink bg-nb-paper shadow-nb-sm">
      <div className={`border-b-[3px] border-nb-ink px-3 py-2 ${color}`}>
        <h3 className="text-sm font-bold">{title}</h3>
        <p className="text-[11px] font-semibold text-nb-ink/70">{caption}</p>
      </div>
      <div className="overflow-x-auto">
        <table className="w-full border-collapse text-xs">
          <thead>
            <tr className="border-b-2 border-nb-ink bg-nb-bg">
              {cols.map((c) => (
                <th key={c.label} scope="col" className={`${cell(c)} font-bold whitespace-nowrap`}>
                  {c.label}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.length === 0 ? (
              <tr>
                <td colSpan={cols.length} className="px-2 py-4 text-center font-semibold text-nb-ink/60">
                  {empty}
                </td>
              </tr>
            ) : (
              rows.map((r) => (
                <tr key={r.key} className="border-b border-nb-ink/20 last:border-b-0">
                  {r.cells.map((v, i) => (
                    <td key={i} className={`${cell(cols[i])} font-semibold`}>
                      {v}
                    </td>
                  ))}
                </tr>
              ))
            )}
          </tbody>
          {foot && rows.length > 0 && (
            <tfoot>
              <tr className="border-t-2 border-nb-ink bg-nb-bg">
                {foot.map((v, i) => (
                  <td key={i} className={`${cell(cols[i])} font-bold`}>
                    {v}
                  </td>
                ))}
              </tr>
            </tfoot>
          )}
        </table>
      </div>
    </div>
  );
}

const totalCells = (s: Sum, ...pick: (keyof Sum)[]) => ["합계", ...pick.map((k) => n(s[k]))];

export function LedgerColumn({ orders, emailOf }: { orders: Page<Order>; emailOf: (id: number) => string }) {
  const list = orders.content;
  const valid = list.filter(isSettleable);
  const validTotal = totalOf(valid);
  const allTotal = totalOf(list);

  return (
    <section
      aria-labelledby="col-ledger"
      className="nb-box flex max-h-[calc(100vh-14rem)] min-h-64 flex-col bg-nb-paper md:col-span-3 2xl:col-span-1"
    >
      <header className="flex items-center gap-2 border-b-[3px] border-nb-ink bg-nb-violet px-4 py-3">
        <h2 id="col-ledger" className="font-display text-lg">
          ledger
        </h2>
        <span className="border-2 border-nb-ink bg-nb-paper px-1.5 text-[11px] font-bold">집계</span>
        <span className="ml-auto border-2 border-nb-ink bg-nb-paper px-2 font-mono text-sm font-bold" title="수수료 수익 합계">
          {n(validTotal.fee)}원
        </span>
      </header>
      <div className="flex-1 overflow-y-auto p-4">
        <div className="grid gap-4 sm:grid-cols-2">
          <LedgerTable
            title="상태별 주문"
            caption="모든 주문"
            color="bg-nb-pink"
            cols={[{ label: "상태" }, { label: "건", num: true }, { label: "결제 총액", num: true }]}
            rows={byStatus(list, STATUS_ORDER).map(({ status, sum }) => ({
              key: status,
              cells: [<StatusBadge key="s" status={status} />, n(sum.count), n(sum.total)],
            }))}
            foot={totalCells(allTotal, "count", "total")}
            empty="주문이 없어요."
          />
          <LedgerTable
            title="결제수단별"
            caption="취소·반품완료 제외"
            color="bg-nb-yellow"
            cols={[{ label: "수단" }, { label: "건", num: true }, { label: "결제 총액", num: true }, { label: "수수료", num: true }]}
            rows={byPayMethod(list).map(({ payMethod, sum }) => ({
              key: payMethod,
              cells: [PAY_METHOD_LABEL[payMethod], n(sum.count), n(sum.total), n(sum.fee)],
            }))}
            foot={totalCells(validTotal, "count", "total", "fee")}
            empty="유효한 주문이 없어요."
          />
          <LedgerTable
            title="판매자 정산"
            caption="정산 금액 = 결제 총액 − 수수료"
            color="bg-nb-blue"
            cols={[{ label: "판매자" }, { label: "건", num: true }, { label: "정산 금액", num: true }]}
            rows={bySeller(list).map(({ sellerId, sum }) => ({
              key: sellerId,
              cells: [
                <span key="s" className="block max-w-[9rem] truncate" title={emailOf(sellerId)}>
                  {emailOf(sellerId)}
                </span>,
                n(sum.count),
                n(sum.amount),
              ],
            }))}
            foot={totalCells(validTotal, "count", "amount")}
            empty="정산할 주문이 없어요."
          />
          <LedgerTable
            title="일자별 수수료 수익"
            caption="주문 생성일 기준"
            color="bg-nb-lime"
            cols={[{ label: "날짜" }, { label: "건", num: true }, { label: "수수료", num: true }]}
            rows={byDate(list).map(({ date, sum }) => ({
              key: date,
              cells: [<span key="d" className="font-mono">{date}</span>, n(sum.count), n(sum.fee)],
            }))}
            foot={totalCells(validTotal, "count", "fee")}
            empty="수수료 수익이 없어요."
          />
        </div>
        <p className="mt-4 font-mono text-xs text-nb-ink/60">
          단위: 원 · 취소·반품완료 주문은 정산·수수료에서 제외
          {orders.totalElements > list.length && ` · 최근 주문 ${list.length}건 기준`}
        </p>
      </div>
    </section>
  );
}
