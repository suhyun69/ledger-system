"use client";

import { useEffect, useState } from "react";
import { loadTrialBalance } from "@/app/actions";
import { ACCOUNT_TYPE_LABEL } from "@/lib/ledger-labels";
import type { LedgerAccount } from "@/lib/types";
import { won } from "./format";
import { Modal } from "./Modal";

/** 보드 제목 오른쪽 버튼: 누르면 지금 잔액으로 시산표를 작성해 모달로 띄운다 */
export function TrialBalanceButton() {
  const [open, setOpen] = useState(false);
  return (
    <>
      <button type="button" onClick={() => setOpen(true)} className="nb-press bg-nb-lime px-4 py-2 font-bold">
        시산표 작성
      </button>
      <Modal open={open} onClose={() => setOpen(false)} title="합계잔액시산표" color="bg-nb-lime" wide>
        {/* 모달은 열 때마다 본문을 새로 그리므로 매번 최신 잔액을 불러온다 */}
        <TrialBalance />
      </Modal>
    </>
  );
}

type Load =
  | { state: "loading" }
  | { state: "error"; message: string }
  | { state: "done"; accounts: LedgerAccount[]; at: string };

/** "2026-12-11T07:56:44.639Z" → "2026-12-11 07:56:44 UTC" (다른 화면처럼 서버 시각 그대로) */
function utc(value: string): string {
  const m = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2}:\d{2})/.exec(value);
  return m ? `${m[1]} ${m[2]} UTC` : value;
}

/**
 * 합계잔액시산표: 계정별 차변·대변 합계(ledger_balances)와 잔액.
 * 잔액은 합계가 큰 쪽에 적는다. 차변 합계 = 대변 합계, 차변 잔액 = 대변 잔액이면 균형.
 */
function TrialBalance() {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  useEffect(() => {
    let alive = true;
    loadTrialBalance().then((r) => {
      if (alive) setLoad(r.ok ? { state: "done", accounts: r.accounts, at: r.at } : { state: "error", message: r.message });
    });
    return () => {
      alive = false;
    };
  }, []);

  if (load.state === "loading") return <p className="text-sm font-semibold">시산표를 작성하는 중…</p>;
  if (load.state === "error") {
    return (
      <p className="border-[3px] border-dashed border-nb-ink/50 p-3 text-sm font-semibold text-nb-ink/60">
        잔액을 불러오지 못했어요. {load.message}
      </p>
    );
  }

  const rows = load.accounts.map((a) => ({
    ...a,
    debitBalance: Math.max(a.debitTotal - a.creditTotal, 0),
    creditBalance: Math.max(a.creditTotal - a.debitTotal, 0),
  }));
  const total = (pick: (r: (typeof rows)[number]) => number) => rows.reduce((sum, r) => sum + pick(r), 0);
  const debitTotal = total((r) => r.debitTotal);
  const creditTotal = total((r) => r.creditTotal);
  const debitBalance = total((r) => r.debitBalance);
  const creditBalance = total((r) => r.creditBalance);
  const balanced = debitTotal === creditTotal && debitBalance === creditBalance;

  // 회계 등식: 자산 + 비용 = 부채 + 자본 + 수익 (정상 잔액 방향 기준 잔액)
  const byType = (type: string) => rows.filter((r) => r.accountType === type).reduce((sum, r) => sum + r.balance, 0);
  const equation = [
    { type: "ASSET", side: "DEBIT" },
    { type: "EXPENSE", side: "DEBIT" },
    { type: "LIABILITY", side: "CREDIT" },
    { type: "EQUITY", side: "CREDIT" },
    { type: "REVENUE", side: "CREDIT" },
  ].map((t) => ({ ...t, amount: byType(t.type) }));
  const cell = (n: number, strong = false) => (
    <td className={`py-1.5 text-right font-mono whitespace-nowrap ${strong ? "font-bold" : ""}`}>{n ? won(n) : ""}</td>
  );

  return (
    <div>
      <div className="mb-3 flex flex-wrap items-center gap-2 text-sm">
        <span
          className={`border-2 border-nb-ink px-2 py-0.5 font-bold ${balanced ? "bg-nb-lime" : "bg-nb-orange"}`}
          role="status"
        >
          {balanced ? "균형" : "불균형"}
        </span>
        <span className="font-semibold">계정 {rows.length}개</span>
        <span className="ml-auto font-mono text-xs text-nb-ink/60">기준 {utc(load.at)}</span>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full border-[3px] border-nb-ink text-sm [&_td]:px-2 [&_th]:px-2 [&_th]:whitespace-nowrap">
          <thead className="bg-nb-bg">
            <tr className="border-b-[3px] border-nb-ink">
              <th scope="col" className="py-2 text-right">
                차변 잔액
              </th>
              <th scope="col" className="py-2 text-right">
                차변 합계
              </th>
              <th scope="col" className="py-2 text-center">
                계정
              </th>
              <th scope="col" className="py-2 text-right">
                대변 합계
              </th>
              <th scope="col" className="py-2 text-right">
                대변 잔액
              </th>
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.accountId} className="border-b-2 border-nb-ink">
                {cell(r.debitBalance, true)}
                {cell(r.debitTotal)}
                <th scope="row" className="py-1.5 text-left font-semibold">
                  {r.accountName}{" "}
                  <span className="text-xs font-semibold text-nb-ink/60">
                    {ACCOUNT_TYPE_LABEL[r.accountType] ?? r.accountType}
                  </span>
                </th>
                {cell(r.creditTotal)}
                {cell(r.creditBalance, true)}
              </tr>
            ))}
          </tbody>
          <tfoot className="bg-nb-bg font-bold">
            <tr>
              <td className="py-2 text-right font-mono whitespace-nowrap">{won(debitBalance)}</td>
              <td className="py-2 text-right font-mono whitespace-nowrap">{won(debitTotal)}</td>
              <th scope="row" className="py-2 text-center">
                합계
              </th>
              <td className="py-2 text-right font-mono whitespace-nowrap">{won(creditTotal)}</td>
              <td className="py-2 text-right font-mono whitespace-nowrap">{won(creditBalance)}</td>
            </tr>
          </tfoot>
        </table>
      </div>

      <p className="mt-3 text-sm font-semibold">
        {equation
          .filter((t) => t.side === "DEBIT")
          .map((t) => `${ACCOUNT_TYPE_LABEL[t.type]} ${won(t.amount)}`)
          .join(" + ")}
        {" = "}
        {equation
          .filter((t) => t.side === "CREDIT")
          .map((t) => `${ACCOUNT_TYPE_LABEL[t.type]} ${won(t.amount)}`)
          .join(" + ")}
      </p>
    </div>
  );
}
