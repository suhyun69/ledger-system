"use client";

import { useState } from "react";
import { amountOf, eventLabel, idOf } from "@/lib/ledger-labels";
import { PAY_METHOD_LABEL } from "@/lib/order-rules";
import type { LedgerEntry, LedgerTransaction, Member, Order, OrderHistory } from "@/lib/types";
import { DirectionBadge } from "./DirectionBadge";
import { won } from "./format";
import { HistoryForm } from "./forms";
import { StatusBadge } from "./StatusBadge";

// 카드 클릭 시 상세 모달 본문. 보드가 이미 받은 데이터만으로 그린다 (추가 호출 없음).

/** "2026-12-11T01:18:22.123456" 또는 "...Z" → "2026-12-11 01:18:22" (서버 시각 그대로, 모두 UTC) */
function fullTime(value: string): string {
  const m = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2}:\d{2})/.exec(value);
  return m ? `${m[1]} ${m[2]}` : value;
}

function Rows({ children }: { children: React.ReactNode }) {
  return <dl className="grid grid-cols-[7.5rem_1fr] border-[3px] border-nb-ink text-sm">{children}</dl>;
}

function Row({ label, children, mono }: { label: string; children: React.ReactNode; mono?: boolean }) {
  return (
    <>
      <dt className="border-b-2 border-nb-ink bg-nb-bg px-3 py-2 font-bold [&:nth-last-child(2)]:border-b-0">
        {label}
      </dt>
      <dd
        className={`min-w-0 border-b-2 border-l-[3px] border-nb-ink px-3 py-2 font-semibold break-all last:border-b-0 ${mono ? "font-mono" : ""}`}
      >
        {children}
      </dd>
    </>
  );
}

function SectionTitle({ children }: { children: React.ReactNode }) {
  return <h3 className="mt-5 mb-2 text-sm font-bold">{children}</h3>;
}

function Empty({ children }: { children: React.ReactNode }) {
  return (
    <p className="border-[3px] border-dashed border-nb-ink/50 p-3 text-sm font-semibold text-nb-ink/60">{children}</p>
  );
}

function OrderLine({ order, onOpen }: { order: Order; onOpen: () => void }) {
  return (
    <li>
      <button
        type="button"
        onClick={onOpen}
        className="nb-press flex w-full items-center gap-2 bg-nb-paper px-3 py-2 text-left text-sm"
      >
        <span className="font-mono font-bold">#{order.no}</span>
        <StatusBadge status={order.status} />
        <span className="ml-auto font-bold">{won(order.totalAmount)}</span>
      </button>
    </li>
  );
}

function Timeline({
  histories,
  emailOf,
  onOpenHistory,
}: {
  histories: OrderHistory[];
  emailOf: (id: number) => string;
  onOpenHistory: (id: number) => void;
}) {
  return (
    <ol className="flex flex-col gap-2">
      {histories.map((h) => (
        <li key={h.id}>
          <button
            type="button"
            onClick={() => onOpenHistory(h.id)}
            aria-haspopup="dialog"
            aria-label={`이력 #${h.id} 상세 보기`}
            className="nb-press block w-full cursor-pointer bg-nb-paper px-3 py-2 text-left text-sm"
          >
            <div className="flex flex-wrap items-center gap-1.5">
              {h.fromStatus ? <StatusBadge status={h.fromStatus} /> : <span className="text-xs font-bold">NEW</span>}
              <span aria-label="에서">→</span>
              <StatusBadge status={h.toStatus} />
              <span className="ml-auto font-mono text-xs text-nb-ink/60">{fullTime(h.createdAt)}</span>
            </div>
            <p className="mt-1 font-semibold">
              by {emailOf(h.changedBy)}
              {h.reason && <span className="font-normal text-nb-ink/70"> · “{h.reason}”</span>}
            </p>
          </button>
        </li>
      ))}
    </ol>
  );
}

export function MemberDetail({
  member,
  orders,
  onOpenOrder,
}: {
  member: Member;
  orders: Order[];
  onOpenOrder: (no: number) => void;
}) {
  const bought = orders.filter((o) => o.buyerId === member.id);
  const sold = orders.filter((o) => o.sellerId === member.id);
  return (
    <div>
      <Rows>
        <Row label="id" mono>
          {member.id}
        </Row>
        <Row label="email">{member.email}</Row>
        <Row label="created_at" mono>
          {fullTime(member.createdAt)}
        </Row>
        <Row label="updated_at" mono>
          {fullTime(member.updatedAt)}
        </Row>
      </Rows>
      <SectionTitle>구매한 주문 ({bought.length})</SectionTitle>
      {bought.length ? (
        <ul className="flex flex-col gap-2">
          {bought.map((o) => (
            <OrderLine key={o.no} order={o} onOpen={() => onOpenOrder(o.no)} />
          ))}
        </ul>
      ) : (
        <Empty>구매한 주문이 없어요.</Empty>
      )}
      <SectionTitle>판매한 주문 ({sold.length})</SectionTitle>
      {sold.length ? (
        <ul className="flex flex-col gap-2">
          {sold.map((o) => (
            <OrderLine key={o.no} order={o} onOpen={() => onOpenOrder(o.no)} />
          ))}
        </ul>
      ) : (
        <Empty>판매한 주문이 없어요.</Empty>
      )}
    </div>
  );
}

export function OrderDetail({
  order,
  histories,
  emailOf,
  onStatusChanged,
  onOpenHistory,
  transactions,
  onOpenTransaction,
  onOpenEntry,
}: {
  order: Order;
  histories: OrderHistory[];
  emailOf: (id: number) => string;
  onStatusChanged: (message: string) => void;
  onOpenHistory: (id: number) => void;
  transactions: LedgerTransaction[];
  onOpenTransaction: (id: number) => void;
  onOpenEntry: (id: number) => void;
}) {
  // reference_id 가 order:{이 주문 번호} 인 원장 거래들의 분개 전부
  const entries = transactions
    .filter((t) => idOf(t.referenceId, "order") === order.no)
    .flatMap((t) => t.entries)
    .sort((a, b) => a.entryId - b.entryId);
  const timeline = histories.filter((h) => h.orderNo === order.no).sort((a, b) => a.id - b.id);
  // 토스트는 모달 배경 아래에 깔리므로 모달 안에도 결과를 보여준다
  const [notice, setNotice] = useState<string | null>(null);
  return (
    <div>
      <Rows>
        <Row label="no" mono>
          {order.no}
        </Row>
        <Row label="status">
          <StatusBadge status={order.status} /> <span className="font-mono text-xs">{order.status}</span>
        </Row>
        <Row label="buyer_id">
          <span className="font-mono">#{order.buyerId}</span> {emailOf(order.buyerId)}
        </Row>
        <Row label="seller_id">
          <span className="font-mono">#{order.sellerId}</span> {emailOf(order.sellerId)}
        </Row>
        <Row label="pay_method">
          {PAY_METHOD_LABEL[order.payMethod]} <span className="font-mono text-xs">{order.payMethod}</span>
        </Row>
        <Row label="결제 총액" mono>
          {won(order.totalAmount)}
        </Row>
        <Row label="amount" mono>
          {won(order.amount)}
        </Row>
        <Row label="fee (10%)" mono>
          {won(order.fee)}
        </Row>
        <Row label="created_at" mono>
          {fullTime(order.createdAt)}
        </Row>
        <Row label="updated_at" mono>
          {fullTime(order.updatedAt)}
        </Row>
      </Rows>
      <section aria-labelledby="order-status-change" className="mt-5 border-[3px] border-nb-ink bg-nb-bg p-4">
        <h3 id="order-status-change" className="mb-3 text-sm font-bold">
          상태 변경
        </h3>
        {notice && (
          <p role="status" className="mb-3 border-[3px] border-nb-ink bg-nb-lime px-3 py-2 text-sm font-bold">
            {notice}
          </p>
        )}
        {/* 상태가 바뀌면 선택지는 새 상태 기준으로 다시 계산된다 (폼은 유지해서 결과 메시지를 받는다) */}
        <HistoryForm
          orders={[order]}
          fixedOrderNo={order.no}
          emailOf={emailOf}
          onDone={(message) => {
            setNotice(message);
            onStatusChanged(message);
          }}
        />
      </section>
      <SectionTitle>변경 이력 ({timeline.length})</SectionTitle>
      {timeline.length ? (
        <Timeline histories={timeline} emailOf={emailOf} onOpenHistory={onOpenHistory} />
      ) : (
        <Empty>보드에 불러온 이력이 없어요.</Empty>
      )}
      <SectionTitle>분개 ({entries.length})</SectionTitle>
      {entries.length ? (
        <EntriesTable entries={entries} onOpenEntry={onOpenEntry} onOpenTransaction={onOpenTransaction} />
      ) : (
        <Empty>분개가 없어요. 카드 결제완료 시 기록돼요.</Empty>
      )}
    </div>
  );
}

/** 분개 표 (차변·대변 열 + 합계). onOpenTransaction 을 주면 원장 거래 열을 붙인다. */
function EntriesTable({
  entries,
  onOpenEntry,
  onOpenTransaction,
}: {
  entries: LedgerEntry[];
  onOpenEntry: (id: number) => void;
  onOpenTransaction?: (id: number) => void;
}) {
  const sum = (d: LedgerEntry["direction"]) =>
    entries.filter((e) => e.direction === d).reduce((total, e) => total + e.amount, 0);
  const debit = sum("DEBIT");
  const credit = sum("CREDIT");
  const link = "cursor-pointer text-left font-semibold underline decoration-2 underline-offset-2";
  return (
    <table className="w-full border-[3px] border-nb-ink text-sm [&_td]:px-2 [&_th]:px-2 [&_th]:whitespace-nowrap">
      <thead className="bg-nb-bg">
        <tr className="border-b-[3px] border-nb-ink text-left">
          <th scope="col" className="py-2">
            분개
          </th>
          {onOpenTransaction && (
            <th scope="col" className="py-2">
              원장 거래
            </th>
          )}
          <th scope="col" className="py-2">
            계정
          </th>
          <th scope="col" className="py-2 text-right">
            차변
          </th>
          <th scope="col" className="py-2 text-right">
            대변
          </th>
        </tr>
      </thead>
      <tbody>
        {entries.map((e) => (
          <tr key={e.entryId} className="border-b-2 border-nb-ink">
            <td className="py-1.5">
              <button
                type="button"
                onClick={() => onOpenEntry(e.entryId)}
                aria-label={`분개 #${e.entryId} 상세 보기`}
                className={`${link} font-mono`}
              >
                #{e.entryId}
              </button>
            </td>
            {onOpenTransaction && (
              <td className="py-1.5">
                <button
                  type="button"
                  onClick={() => onOpenTransaction(e.transactionId)}
                  aria-label={`원장 거래 #${e.transactionId} 상세 보기`}
                  className={`${link} font-mono`}
                >
                  #{e.transactionId}
                </button>
              </td>
            )}
            <td className="py-1.5 font-semibold">{e.accountName}</td>
            <td className="py-1.5 text-right font-mono whitespace-nowrap">
              {e.direction === "DEBIT" ? won(e.amount) : ""}
            </td>
            <td className="py-1.5 text-right font-mono whitespace-nowrap">
              {e.direction === "CREDIT" ? won(e.amount) : ""}
            </td>
          </tr>
        ))}
      </tbody>
      <tfoot className="bg-nb-bg font-bold">
        <tr>
          <th scope="row" colSpan={onOpenTransaction ? 3 : 2} className="py-2 text-left">
            합계 {debit === credit ? "(균형)" : "(불균형)"}
          </th>
          <td className="py-2 text-right font-mono whitespace-nowrap">{won(debit)}</td>
          <td className="py-2 text-right font-mono whitespace-nowrap">{won(credit)}</td>
        </tr>
      </tfoot>
    </table>
  );
}

function TransactionLine({ tx, onOpen }: { tx: LedgerTransaction; onOpen: () => void }) {
  return (
    <li>
      <button
        type="button"
        onClick={onOpen}
        className="nb-press flex w-full items-center gap-2 bg-nb-paper px-3 py-2 text-left text-sm"
      >
        <span className="font-mono font-bold">#{tx.transactionId}</span>
        <span className="font-bold">{eventLabel(tx.eventType)}</span>
        <span className="ml-auto font-bold">{won(amountOf(tx))}</span>
      </button>
    </li>
  );
}

export function TransactionDetail({
  tx,
  order,
  history,
  onOpenOrder,
  onOpenHistory,
  onOpenEntry,
}: {
  tx: LedgerTransaction;
  order: Order | undefined;
  history: OrderHistory | undefined;
  onOpenOrder: (no: number) => void;
  onOpenHistory: (id: number) => void;
  onOpenEntry: (id: number) => void;
}) {
  return (
    <div>
      <Rows>
        <Row label="transaction_id" mono>
          {tx.transactionId}
        </Row>
        <Row label="event_type">
          {eventLabel(tx.eventType)} <span className="font-mono text-xs">{tx.eventType}</span>
        </Row>
        <Row label="event_id" mono>
          {tx.eventId}
        </Row>
        <Row label="reference_id" mono>
          {tx.referenceId}
        </Row>
        <Row label="effective_at" mono>
          {fullTime(tx.effectiveAt)}
        </Row>
        <Row label="recorded_at" mono>
          {fullTime(tx.recordedAt)}
        </Row>
      </Rows>

      <SectionTitle>분개 ({tx.entries.length})</SectionTitle>
      <EntriesTable entries={tx.entries} onOpenEntry={onOpenEntry} />

      <SectionTitle>근거</SectionTitle>
      <ul className="flex flex-col gap-2">
        {order ? (
          <OrderLine order={order} onOpen={() => onOpenOrder(order.no)} />
        ) : (
          <li>
            <Empty>{tx.referenceId} 는 보드에 불러온 주문이 아니에요.</Empty>
          </li>
        )}
        {history && (
          <li>
            <button
              type="button"
              onClick={() => onOpenHistory(history.id)}
              className="nb-press flex w-full items-center gap-2 bg-nb-paper px-3 py-2 text-left text-sm"
            >
              <span className="font-mono font-bold">이력 #{history.id}</span>
              {history.fromStatus && <StatusBadge status={history.fromStatus} />}
              <span aria-label="에서">→</span>
              <StatusBadge status={history.toStatus} />
              <span className="ml-auto font-mono text-xs text-nb-ink/60">{fullTime(history.createdAt)}</span>
            </button>
          </li>
        )}
      </ul>
    </div>
  );
}

export function EntryDetail({
  entry,
  tx,
  onOpenTransaction,
}: {
  entry: LedgerEntry;
  tx: LedgerTransaction | undefined;
  onOpenTransaction: (id: number) => void;
}) {
  return (
    <div>
      <Rows>
        <Row label="entry_id" mono>
          {entry.entryId}
        </Row>
        <Row label="transaction_id" mono>
          #{entry.transactionId}
        </Row>
        <Row label="account">{entry.accountName}</Row>
        <Row label="direction">
          <DirectionBadge direction={entry.direction} />
        </Row>
        <Row label="amount" mono>
          {won(entry.amount)}
        </Row>
        <Row label="created_at" mono>
          {fullTime(entry.createdAt)}
        </Row>
      </Rows>
      <SectionTitle>원장 거래</SectionTitle>
      {tx ? (
        <ul>
          <TransactionLine tx={tx} onOpen={() => onOpenTransaction(tx.transactionId)} />
        </ul>
      ) : (
        <Empty>원장 거래 #{entry.transactionId} 를 찾을 수 없어요.</Empty>
      )}
    </div>
  );
}

export function HistoryDetail({
  history,
  order,
  emailOf,
  onOpenOrder,
  transactions,
  onOpenTransaction,
}: {
  history: OrderHistory;
  order: Order | undefined;
  emailOf: (id: number) => string;
  onOpenOrder: (no: number) => void;
  transactions: LedgerTransaction[];
  onOpenTransaction: (id: number) => void;
}) {
  // event_id 가 order_history:{이 이력 id} 인 거래 (지금은 카드 결제완료만 기록된다)
  const ledger = transactions.filter((t) => idOf(t.eventId, "order_history") === history.id);
  return (
    <div>
      <Rows>
        <Row label="id" mono>
          {history.id}
        </Row>
        <Row label="order_no" mono>
          #{history.orderNo}
        </Row>
        <Row label="from_status">
          {history.fromStatus ? (
            <>
              <StatusBadge status={history.fromStatus} />{" "}
              <span className="font-mono text-xs">{history.fromStatus}</span>
            </>
          ) : (
            <span className="font-mono text-nb-ink/60">null (주문 생성)</span>
          )}
        </Row>
        <Row label="to_status">
          <StatusBadge status={history.toStatus} /> <span className="font-mono text-xs">{history.toStatus}</span>
        </Row>
        <Row label="changed_by">
          <span className="font-mono">#{history.changedBy}</span> {emailOf(history.changedBy)}
        </Row>
        <Row label="reason">{history.reason ?? <span className="text-nb-ink/60">없음</span>}</Row>
        <Row label="created_at" mono>
          {fullTime(history.createdAt)}
        </Row>
      </Rows>
      <SectionTitle>주문</SectionTitle>
      {order ? (
        <ul>
          <OrderLine order={order} onOpen={() => onOpenOrder(order.no)} />
        </ul>
      ) : (
        <Empty>주문 #{history.orderNo} 은 보드에 불러온 범위 밖이에요.</Empty>
      )}
      {ledger.length > 0 && (
        <>
          <SectionTitle>원장 ({ledger.length})</SectionTitle>
          <ul className="flex flex-col gap-2">
            {ledger.map((t) => (
              <TransactionLine key={t.transactionId} tx={t} onOpen={() => onOpenTransaction(t.transactionId)} />
            ))}
          </ul>
        </>
      )}
    </div>
  );
}
