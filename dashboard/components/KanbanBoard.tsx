"use client";

import { useCallback, useEffect, useState } from "react";
import type { BoardData } from "@/lib/types";
import { idOf } from "@/lib/ledger-labels";
import { EntryCard, HistoryCard, MemberCard, OrderCard, TransactionCard } from "./cards";
import { AccountDetail, EntryDetail, HistoryDetail, MemberDetail, OrderDetail, TransactionDetail } from "./details";
import { HistoryForm, MemberForm, OrderForm } from "./forms";
import { Modal } from "./Modal";

type ColumnKey = "member" | "orders" | "order_histories" | "ledger_transactions" | "ledger_entries";
type AddableKey = "member" | "orders" | "order_histories";

/** 상세 모달에 띄울 카드 */
type Detail =
  | { kind: "member"; id: number }
  | { kind: "order"; no: number }
  | { kind: "history"; id: number }
  | { kind: "transaction"; id: number }
  | { kind: "entry"; id: number }
  | { kind: "account"; id: number };

/** add 가 없는 칸(원장)은 읽기 전용: ledger-api 가 카드 결제완료 이벤트로만 기록한다 */
const COLUMNS: { key: ColumnKey; color: string; add?: { modalTitle: string; label: string } }[] = [
  { key: "member", color: "bg-nb-yellow", add: { modalTitle: "회원 추가", label: "회원 추가" } },
  { key: "orders", color: "bg-nb-pink", add: { modalTitle: "주문 추가", label: "주문 추가" } },
  { key: "order_histories", color: "bg-nb-blue", add: { modalTitle: "주문 상태 변경", label: "주문 이력 추가" } },
  { key: "ledger_transactions", color: "bg-nb-violet" },
  { key: "ledger_entries", color: "bg-nb-orange" },
];

export function KanbanBoard({ data }: { data: BoardData }) {
  const [modal, setModal] = useState<AddableKey | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [detail, setDetail] = useState<Detail | null>(null);
  const closeDetail = useCallback(() => setDetail(null), []);
  const openOrder = (no: number) => setDetail({ kind: "order", no });
  const openTransaction = (id: number) => setDetail({ kind: "transaction", id });

  const transactions = data.ledger?.content ?? [];
  // 분개는 거래 응답에 들어 있다. 최신 분개가 위로 오게 펼친다.
  const entries = transactions.flatMap((t) => t.entries).sort((a, b) => b.entryId - a.entryId);

  const emailById = new Map(data.members.content.map((m) => [m.id, m.email]));
  const emailOf = (id: number) => emailById.get(id) ?? `#${id}`;

  const close = useCallback(() => setModal(null), []);
  const onDone = useCallback((message: string) => {
    setModal(null);
    setToast(message);
  }, []);

  useEffect(() => {
    if (!toast) return;
    const t = setTimeout(() => setToast(null), 3000);
    return () => clearTimeout(t);
  }, [toast]);

  const total: Record<ColumnKey, number> = {
    member: data.members.totalElements,
    orders: data.orders.totalElements,
    order_histories: data.histories.totalElements,
    ledger_transactions: data.ledger?.totalElements ?? 0,
    ledger_entries: entries.length,
  };

  const body: Record<ColumnKey, React.ReactNode> = {
    member: data.members.content.map((m) => (
      <MemberCard key={m.id} member={m} onOpen={() => setDetail({ kind: "member", id: m.id })} />
    )),
    orders: data.orders.content.map((o) => (
      <OrderCard key={o.no} order={o} emailOf={emailOf} onOpen={() => openOrder(o.no)} />
    )),
    order_histories: data.histories.content.map((h) => (
      <HistoryCard key={h.id} history={h} emailOf={emailOf} onOpen={() => setDetail({ kind: "history", id: h.id })} />
    )),
    ledger_transactions: transactions.map((t) => (
      <TransactionCard key={t.transactionId} tx={t} onOpen={() => openTransaction(t.transactionId)} />
    )),
    ledger_entries: entries.map((e) => (
      <EntryCard key={e.entryId} entry={e} onOpen={() => setDetail({ kind: "entry", id: e.entryId })} />
    )),
  };

  const current = COLUMNS.find((c) => c.key === modal);

  return (
    <>
      <div className="grid items-start gap-6 md:grid-cols-[repeat(5,minmax(14rem,1fr))] md:overflow-x-auto md:pr-2 md:pb-2">
        {COLUMNS.map((c) => {
          const shown = (body[c.key] as React.ReactNode[]).length;
          const isLedger = !c.add;
          const ledgerDown = isLedger && data.ledger === null;
          return (
            <section
              key={c.key}
              aria-labelledby={`col-${c.key}`}
              className="nb-box flex max-h-[calc(100vh-14rem)] min-h-64 flex-col bg-nb-paper"
            >
              <header className={`flex items-center gap-2 border-b-[3px] border-nb-ink px-4 py-3 ${c.color}`}>
                <h2 id={`col-${c.key}`} title={c.key} className="min-w-0 truncate font-display text-lg">
                  {c.key}
                </h2>
                {c.add ? (
                  <button
                    type="button"
                    onClick={() => setModal(c.key as AddableKey)}
                    aria-label={c.add.label}
                    title={c.add.label}
                    className="nb-press grid h-7 w-7 place-items-center bg-nb-paper text-xl leading-none font-bold"
                  >
                    +
                  </button>
                ) : (
                  <span
                    title="카드 결제완료 시 ledger-api 가 기록합니다"
                    className="border-2 border-nb-ink bg-nb-paper px-1.5 text-[11px] font-bold whitespace-nowrap"
                  >
                    자동
                  </span>
                )}
                <span
                  className="ml-auto border-2 border-nb-ink bg-nb-paper px-2 font-mono text-sm font-bold"
                  aria-label={`${total[c.key]}건`}
                >
                  {total[c.key]}
                </span>
              </header>
              <div className="flex-1 overflow-y-auto p-4">
                {ledgerDown ? (
                  <p role="alert" className="border-[3px] border-nb-ink bg-nb-red p-4 text-sm font-bold">
                    ledger-api 를 부를 수 없어요.
                  </p>
                ) : shown === 0 ? (
                  <p className="border-[3px] border-dashed border-nb-ink/50 p-6 text-center text-sm font-bold text-nb-ink/60">
                    {isLedger ? "아직 없어요. 카드 주문을 결제완료하면 기록돼요." : "아직 없어요. + 로 추가하세요."}
                  </p>
                ) : (
                  <ul className="flex flex-col gap-3">{body[c.key]}</ul>
                )}
                {total[c.key] > shown && (
                  <p className="mt-3 text-center font-mono text-xs text-nb-ink/60">최근 {shown}건만 표시</p>
                )}
                {c.key === "ledger_entries" && (data.ledger?.totalElements ?? 0) > transactions.length && (
                  <p className="mt-3 text-center font-mono text-xs text-nb-ink/60">
                    최근 거래 {transactions.length}건의 분개만 표시
                  </p>
                )}
              </div>
            </section>
          );
        })}
      </div>

      <Modal open={modal !== null} onClose={close} title={current?.add?.modalTitle ?? ""} color={current?.color ?? ""}>
        {modal === "member" && <MemberForm onDone={onDone} />}
        {modal === "orders" && <OrderForm members={data.members.content} onDone={onDone} />}
        {modal === "order_histories" && <HistoryForm orders={data.orders.content} emailOf={emailOf} onDone={onDone} />}
      </Modal>

      <DetailModal
        detail={detail}
        data={data}
        emailOf={emailOf}
        onClose={closeDetail}
        onOpenOrder={openOrder}
        onOpenHistory={(id) => setDetail({ kind: "history", id })}
        onOpenTransaction={openTransaction}
        onOpenEntry={(id) => setDetail({ kind: "entry", id })}
        onOpenAccount={(id) => setDetail({ kind: "account", id })}
        onToast={setToast}
      />

      <div aria-live="polite" className="pointer-events-none fixed right-4 bottom-4 z-50">
        {toast && <p className="nb-box bg-nb-lime px-4 py-3 font-bold">{toast}</p>}
      </div>
    </>
  );
}

function DetailModal({
  detail,
  data,
  emailOf,
  onClose,
  onOpenOrder,
  onOpenHistory,
  onOpenTransaction,
  onOpenEntry,
  onOpenAccount,
  onToast,
}: {
  detail: Detail | null;
  data: BoardData;
  emailOf: (id: number) => string;
  onClose: () => void;
  onOpenOrder: (no: number) => void;
  onOpenHistory: (id: number) => void;
  onOpenTransaction: (id: number) => void;
  onOpenEntry: (id: number) => void;
  onOpenAccount: (id: number) => void;
  onToast: (message: string) => void;
}) {
  const orders = data.orders.content;
  const transactions = data.ledger?.content ?? [];
  let title = "";
  let color = "";
  let content: React.ReactNode = null;

  if (detail?.kind === "member") {
    const member = data.members.content.find((m) => m.id === detail.id);
    if (member) {
      title = `회원 #${member.id}`;
      color = "bg-nb-yellow";
      content = (
        <MemberDetail member={member} orders={orders} onOpenOrder={onOpenOrder} onOpenAccount={onOpenAccount} />
      );
    }
  } else if (detail?.kind === "order") {
    const order = orders.find((o) => o.no === detail.no);
    if (order) {
      title = `주문 #${order.no}`;
      color = "bg-nb-pink";
      content = (
        <OrderDetail
          order={order}
          histories={data.histories.content}
          emailOf={emailOf}
          onStatusChanged={onToast}
          onOpenHistory={onOpenHistory}
          transactions={transactions}
          onOpenTransaction={onOpenTransaction}
          onOpenEntry={onOpenEntry}
          onOpenAccount={onOpenAccount}
        />
      );
    }
  } else if (detail?.kind === "history") {
    const history = data.histories.content.find((h) => h.id === detail.id);
    if (history) {
      title = `주문 이력 #${history.id}`;
      color = "bg-nb-blue";
      content = (
        <HistoryDetail
          history={history}
          order={orders.find((o) => o.no === history.orderNo)}
          emailOf={emailOf}
          onOpenOrder={onOpenOrder}
          transactions={transactions}
          onOpenTransaction={onOpenTransaction}
        />
      );
    }
  } else if (detail?.kind === "transaction") {
    const tx = transactions.find((t) => t.transactionId === detail.id);
    if (tx) {
      const orderNo = idOf(tx.referenceId, "order");
      const historyId = idOf(tx.eventId, "order_history");
      title = `원장 거래 #${tx.transactionId}`;
      color = "bg-nb-violet";
      content = (
        <TransactionDetail
          tx={tx}
          order={orders.find((o) => o.no === orderNo)}
          history={data.histories.content.find((h) => h.id === historyId)}
          onOpenOrder={onOpenOrder}
          onOpenHistory={onOpenHistory}
          onOpenEntry={onOpenEntry}
          onOpenAccount={onOpenAccount}
        />
      );
    }
  } else if (detail?.kind === "entry") {
    const entry = transactions.flatMap((t) => t.entries).find((e) => e.entryId === detail.id);
    if (entry) {
      title = `분개 #${entry.entryId}`;
      color = "bg-nb-orange";
      content = (
        <EntryDetail
          entry={entry}
          tx={transactions.find((t) => t.transactionId === entry.transactionId)}
          onOpenTransaction={onOpenTransaction}
          onOpenAccount={onOpenAccount}
        />
      );
    }
  } else if (detail?.kind === "account") {
    // 이름은 보드의 분개에서 찾는다 (잔액·계정별 원장은 모달이 불러온다)
    const name = transactions.flatMap((t) => t.entries).find((e) => e.accountId === detail.id)?.accountName;
    title = name ?? "계정";
    color = "bg-nb-lime";
    content = (
      <AccountDetail
        accountId={detail.id}
        isKnownTransaction={(id) => transactions.some((t) => t.transactionId === id)}
        isKnownOrder={(no) => orders.some((o) => o.no === no)}
        onOpenTransaction={onOpenTransaction}
        onOpenOrder={onOpenOrder}
      />
    );
  }

  return (
    // 대상이 바뀌면 key 로 모달을 새로 만든다: 이전 모달은 닫히고 새 모달이 맨 위에서 열린다
    <Modal
      key={detail ? `${detail.kind}-${"id" in detail ? detail.id : detail.no}` : "none"}
      open={content !== null}
      onClose={onClose}
      title={title}
      color={color}
    >
      {content}
    </Modal>
  );
}
