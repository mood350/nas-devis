import type { ReactNode } from "react";
import { money } from "@/lib/api";

/** Feuille blanche : l'ecran ressemble au document final. */
export function Paper({ children }: { children: ReactNode }) {
  return <div className="mx-auto max-w-4xl rounded-xl border border-stone-200 bg-white p-5 shadow-lg shadow-stone-200/60 sm:p-10">{children}</div>;
}

export function Block({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="rounded-lg border border-stone-200 p-4">
      <div className="mb-2 text-xs font-semibold uppercase tracking-wide text-stone-400">{title}</div>
      {children}
    </div>
  );
}

/** Bloc de totaux : lignes secondaires puis total sur fond fonce. */
export function Totals({ rows, total, label = "Total TTC" }: { rows: { label: string; value: number; negative?: boolean }[]; total: number; label?: string }) {
  return (
    <div className="ml-auto w-full max-w-xs overflow-hidden rounded-lg border border-stone-200 text-sm">
      <dl className="space-y-1.5 p-4">
        {rows.map((r) => (
          <div key={r.label} className="flex justify-between">
            <dt className="text-stone-500">{r.label}</dt>
            <dd className="tabular-nums">
              {r.negative ? "-" : ""}
              {money(r.value)}
            </dd>
          </div>
        ))}
      </dl>
      <div className="flex items-baseline justify-between bg-brand-800 px-4 py-3 text-white">
        <span className="text-sm text-stone-300">{label}</span>
        <span className="text-xl font-bold tabular-nums">{money(total)}</span>
      </div>
    </div>
  );
}

export const th = "px-2 py-2 text-left text-xs font-semibold uppercase tracking-wide text-stone-400";
