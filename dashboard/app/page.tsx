import { Suspense } from "react";
import { connection } from "next/server";
import { KanbanBoard } from "@/components/KanbanBoard";
import { BoardSkeleton, ErrorPanel } from "@/components/BoardStates";
import { TrialBalanceButton } from "@/components/TrialBalance";
import { getBoardData, GatewayError } from "@/lib/gateway";

export default function Page() {
  return (
    <main className="mx-auto flex w-full max-w-[1800px] flex-col gap-6 px-4 py-6 md:px-8 md:py-10">
      <header className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <p className="inline-block -rotate-1 border-[3px] border-nb-ink bg-nb-lime px-2 py-0.5 font-mono text-xs font-bold uppercase shadow-nb-sm">
            kotlin-msa · local
          </p>
          <h1 className="mt-3 font-display text-4xl leading-none tracking-tight md:text-6xl">LEDGER BOARD</h1>
          <p className="mt-2 font-semibold">회원 · 주문 · 주문 이력 · 원장을 한눈에. 칸 이름 옆 + 로 데이터를 추가하세요.</p>
        </div>
        <TrialBalanceButton />
      </header>

      <Suspense fallback={<BoardSkeleton />}>
        <Board />
      </Suspense>
    </main>
  );
}

async function Board() {
  await connection(); // 요청마다 gateway 에서 새로 읽는다
  const result = await getBoardData().then(
    (data) => ({ data, error: null }),
    (e: unknown) => ({ data: null, error: e instanceof GatewayError ? e.message : "데이터를 불러오지 못했습니다." }),
  );
  if (result.error !== null) return <ErrorPanel message={result.error} />;
  return <KanbanBoard data={result.data} />;
}
