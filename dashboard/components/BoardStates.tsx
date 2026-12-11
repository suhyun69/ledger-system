const COLUMNS = [
  { title: "member", color: "bg-nb-yellow" },
  { title: "orders", color: "bg-nb-pink" },
  { title: "order_histories", color: "bg-nb-blue" },
];

export function BoardSkeleton() {
  return (
    <div className="grid gap-6 md:grid-cols-3 2xl:grid-cols-[repeat(3,minmax(0,1fr))_minmax(0,2fr)]" aria-busy="true" aria-label="불러오는 중">
      {COLUMNS.map((c) => (
        <section key={c.title} className="nb-box flex flex-col bg-nb-paper">
          <div className={`border-b-[3px] border-nb-ink px-4 py-3 font-display text-lg ${c.color}`}>{c.title}</div>
          <div className="flex flex-col gap-3 p-4">
            {[0, 1, 2].map((i) => (
              <div key={i} className="h-20 animate-pulse border-[3px] border-dashed border-nb-ink/40 bg-nb-bg" />
            ))}
          </div>
        </section>
      ))}
      <section className="nb-box flex flex-col bg-nb-paper md:col-span-3 2xl:col-span-1">
        <div className="border-b-[3px] border-nb-ink bg-nb-violet px-4 py-3 font-display text-lg">ledger</div>
        <div className="grid gap-4 p-4 sm:grid-cols-2">
          {[0, 1, 2, 3].map((i) => (
            <div key={i} className="h-32 animate-pulse border-[3px] border-dashed border-nb-ink/40 bg-nb-bg" />
          ))}
        </div>
      </section>
    </div>
  );
}

export function ErrorPanel({ message }: { message: string }) {
  return (
    <div role="alert" className="nb-box bg-nb-red p-6">
      <p className="font-display text-2xl">GATEWAY OFFLINE</p>
      <p className="mt-2 font-semibold">{message}</p>
      <pre className="mt-4 inline-block border-[3px] border-nb-ink bg-nb-paper px-3 py-2 font-mono text-sm">make up</pre>
    </div>
  );
}
