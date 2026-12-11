"use client";

import { useCallback, useEffect, useState } from "react";
import type { BoardData } from "@/lib/types";
import { HistoryCard, MemberCard, OrderCard } from "./cards";
import { HistoryDetail, MemberDetail, OrderDetail } from "./details";
import { HistoryForm, MemberForm, OrderForm } from "./forms";
import { LedgerColumn } from "./LedgerColumn";
import { Modal } from "./Modal";

type ColumnKey = "member" | "orders" | "order_histories";

/** 상세 모달에 띄울 카드 */
type Detail = { kind: "member"; id: number } | { kind: "order"; no: number } | { kind: "history"; id: number };

const COLUMNS: { key: ColumnKey; color: string; modalTitle: string; addLabel: string }[] = [
  { key: "member", color: "bg-nb-yellow", modalTitle: "회원 추가", addLabel: "회원 추가" },
  { key: "orders", color: "bg-nb-pink", modalTitle: "주문 추가", addLabel: "주문 추가" },
  { key: "order_histories", color: "bg-nb-blue", modalTitle: "주문 상태 변경", addLabel: "주문 이력 추가" },
];

export function KanbanBoard({ data }: { data: BoardData }) {
  const [modal, setModal] = useState<ColumnKey | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [detail, setDetail] = useState<Detail | null>(null);
  const closeDetail = useCallback(() => setDetail(null), []);
  const openOrder = (no: number) => setDetail({ kind: "order", no });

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
  };

  const current = COLUMNS.find((c) => c.key === modal);

  return (
    <>
      <div className="grid items-start gap-6 md:grid-cols-3 2xl:grid-cols-[repeat(3,minmax(0,1fr))_minmax(0,2fr)]">
        {COLUMNS.map((c) => {
          const shown = (body[c.key] as React.ReactNode[]).length;
          return (
            <section
              key={c.key}
              aria-labelledby={`col-${c.key}`}
              className="nb-box flex max-h-[calc(100vh-14rem)] min-h-64 flex-col bg-nb-paper"
            >
              <header className={`flex items-center gap-2 border-b-[3px] border-nb-ink px-4 py-3 ${c.color}`}>
                <h2 id={`col-${c.key}`} className="font-display text-lg">
                  {c.key}
                </h2>
                <button
                  type="button"
                  onClick={() => setModal(c.key)}
                  aria-label={c.addLabel}
                  title={c.addLabel}
                  className="nb-press grid h-7 w-7 place-items-center bg-nb-paper text-xl leading-none font-bold"
                >
                  +
                </button>
                <span
                  className="ml-auto border-2 border-nb-ink bg-nb-paper px-2 font-mono text-sm font-bold"
                  aria-label={`${total[c.key]}건`}
                >
                  {total[c.key]}
                </span>
              </header>
              <div className="flex-1 overflow-y-auto p-4">
                {shown === 0 ? (
                  <p className="border-[3px] border-dashed border-nb-ink/50 p-6 text-center text-sm font-bold text-nb-ink/60">
                    아직 없어요. + 로 추가하세요.
                  </p>
                ) : (
                  <ul className="flex flex-col gap-3">{body[c.key]}</ul>
                )}
                {total[c.key] > shown && (
                  <p className="mt-3 text-center font-mono text-xs text-nb-ink/60">최근 {shown}건만 표시</p>
                )}
              </div>
            </section>
          );
        })}
        <LedgerColumn orders={data.orders} emailOf={emailOf} />
      </div>

      <Modal open={modal !== null} onClose={close} title={current?.modalTitle ?? ""} color={current?.color ?? ""}>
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
  onToast,
}: {
  detail: Detail | null;
  data: BoardData;
  emailOf: (id: number) => string;
  onClose: () => void;
  onOpenOrder: (no: number) => void;
  onOpenHistory: (id: number) => void;
  onToast: (message: string) => void;
}) {
  const orders = data.orders.content;
  let title = "";
  let color = "";
  let content: React.ReactNode = null;

  if (detail?.kind === "member") {
    const member = data.members.content.find((m) => m.id === detail.id);
    if (member) {
      title = `회원 #${member.id}`;
      color = "bg-nb-yellow";
      content = <MemberDetail member={member} orders={orders} onOpenOrder={onOpenOrder} />;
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
        />
      );
    }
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
