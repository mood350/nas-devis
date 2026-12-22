"use client";

import { ChevronLeft, ChevronRight, Inbox, X } from "lucide-react";
import { useState, type ReactNode } from "react";
import type { Page } from "@/lib/api";

export const input =
  "w-full rounded-lg border border-stone-300 bg-white px-3 py-2 text-base text-stone-900 transition-colors sm:text-sm placeholder:text-stone-400 focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-500/25 disabled:bg-stone-100";
export const btn =
  "inline-flex items-center justify-center gap-1.5 rounded-lg bg-brand-600 px-4 py-2 text-sm font-medium text-white transition-colors pointer-coarse:min-h-11 hover:bg-brand-700 focus:outline-none focus:ring-2 focus:ring-brand-500/40 disabled:cursor-not-allowed disabled:opacity-50";
export const btnGhost =
  "inline-flex items-center justify-center gap-1.5 rounded-lg border border-stone-300 bg-white px-3 py-2 text-sm font-medium text-stone-700 transition-colors pointer-coarse:min-h-11 hover:bg-stone-50 hover:border-stone-400 focus:outline-none focus:ring-2 focus:ring-stone-400/30 disabled:cursor-not-allowed disabled:opacity-50";
export const btnDanger =
  "inline-flex items-center justify-center gap-1 rounded-lg border border-red-200 bg-white px-2.5 py-1.5 text-xs font-medium text-red-700 transition-colors pointer-coarse:min-h-10 pointer-coarse:min-w-10 hover:bg-red-50 hover:border-red-300 disabled:opacity-50";

export function Title({ children, sub, actions }: { children: ReactNode; sub?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-start justify-between gap-3">
      <div>
        <h1 className="flex flex-wrap items-center gap-2 text-2xl font-semibold tracking-tight text-stone-900">{children}</h1>
        {sub && <p className="mt-1 max-w-3xl text-sm text-stone-500">{sub}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}

export function Card({ title, children, className = "" }: { title?: ReactNode; children: ReactNode; className?: string }) {
  return (
    <section className={`mb-6 rounded-xl border border-stone-200 bg-white p-5 shadow-sm ${className}`}>
      {title && <h2 className="mb-4 text-base font-semibold text-stone-900">{title}</h2>}
      {children}
    </section>
  );
}

/** Barre de recherche / filtres au-dessus d'un tableau : même espacement partout. */
export function Toolbar({ children }: { children: ReactNode }) {
  return <div className="mb-4 flex flex-wrap items-center gap-3">{children}</div>;
}

/** Grille des formulaires de création : 1 colonne sur mobile, `cols` colonnes ensuite. */
export function FormGrid({ children, onSubmit, cols = 3 }: { children: ReactNode; onSubmit: (e: React.FormEvent) => void; cols?: 2 | 3 | 4 }) {
  const sm = { 2: "sm:grid-cols-2", 3: "sm:grid-cols-3", 4: "sm:grid-cols-4" }[cols];
  return (
    <form onSubmit={onSubmit} className={`grid grid-cols-1 gap-3 ${sm}`}>
      {children}
    </form>
  );
}

export function ErrorBox({ error }: { error: ReactNode }) {
  if (!error) return null;
  return (
    <div role="alert" className="my-3 rounded-lg border border-red-200 bg-red-50 px-4 py-2.5 text-sm text-red-800">
      {error}
    </div>
  );
}

export function Ok({ message }: { message: ReactNode }) {
  if (!message) return null;
  return <div className="my-3 rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-2.5 text-sm text-emerald-800">{message}</div>;
}

/**
 * Resultat d'une action : toujours visible a l'ecran et sans decaler la page (un clic ne doit pas tomber a cote).
 * La reussite s'efface seule, l'erreur reste jusqu'a sa fermeture ou la prochaine action.
 */
export function Messages({ error, ok, id }: { error: ReactNode; ok?: ReactNode; id?: string }) {
  if (!error && !ok) return null;
  return (
    <div className="pointer-events-none fixed inset-x-0 bottom-0 z-50 mx-auto max-w-xl px-4 pb-[max(0.5rem,env(safe-area-inset-bottom))] lg:pl-4">
      {error ? <Closable key={id ?? String(error)}>{<ErrorBox error={error} />}</Closable> : null}
      {ok ? (
        <div key={id ?? String(ok)} className="pointer-events-auto animate-[toast_8s_forwards] shadow-lg">
          <Ok message={ok} />
        </div>
      ) : null}
    </div>
  );
}

function Closable({ children }: { children: ReactNode }) {
  const [closed, setClosed] = useState(false);
  if (closed) return null;
  return (
    <div className="pointer-events-auto relative shadow-lg [&>div]:pr-10">
      {children}
      <button type="button" className="absolute right-1 top-1 rounded p-2 text-red-800" aria-label="Fermer le message" onClick={() => setClosed(true)}>
        <X className="size-4" />
      </button>
    </div>
  );
}

export function Field({ label, children, hint }: { label: string; children: ReactNode; hint?: string }) {
  return (
    <label className="block text-sm">
      <span className="mb-1.5 block text-sm font-medium text-stone-600">{label}</span>
      {children}
      {hint && <span className="mt-1 block text-xs text-stone-500">{hint}</span>}
    </label>
  );
}

const tones = {
  gray: "bg-stone-100 text-stone-700 ring-stone-200",
  green: "bg-emerald-50 text-emerald-700 ring-emerald-200",
  amber: "bg-amber-50 text-amber-800 ring-amber-200",
  red: "bg-red-50 text-red-700 ring-red-200",
};

export function Badge({ children, tone = "gray" }: { children: ReactNode; tone?: keyof typeof tones }) {
  return <span className={`inline-flex items-center rounded-full px-2 py-0.5 text-xs font-medium ring-1 ring-inset ${tones[tone]}`}>{children}</span>;
}

export function Table({ head, children }: { head: ReactNode[]; children: ReactNode }) {
  return (
    <div className="overflow-x-auto rounded-lg border border-stone-200">
      <table className="w-full text-left text-sm">
        <thead className="bg-stone-50">
          <tr className="text-xs font-medium text-stone-500">
            {head.map((h, i) => (
              <th key={i} className="whitespace-nowrap px-3 py-2.5">
                {h}
              </th>
            ))}
          </tr>
        </thead>
        <tbody className="divide-y divide-stone-100">{children}</tbody>
      </table>
    </div>
  );
}

export const Td = ({ children, right }: { children?: ReactNode; right?: boolean }) => (
  <td className={`px-3 py-2.5 align-top ${right ? "text-right tabular-nums" : ""}`}>{children}</td>
);

export function Empty({ children = "Aucun élément." }: { children?: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-2 py-8 text-sm text-stone-400">
      <Inbox className="size-8" strokeWidth={1.5} />
      {children}
    </div>
  );
}

export function Pager<T>({ page, onPage }: { page: Page<T> | null; onPage: (p: number) => void }) {
  if (!page) return null;
  if (page.totalPages <= 1) return <p className="mt-3 text-xs text-stone-500">{page.totalElements} élément(s)</p>;
  return (
    <div className="mt-3 flex items-center gap-3 text-sm text-stone-600">
      <button className={btnGhost} disabled={page.page === 0} onClick={() => onPage(page.page - 1)} aria-label="Page précédente">
        <ChevronLeft className="size-4" />
      </button>
      <span>
        Page {page.page + 1} / {page.totalPages} <span className="text-stone-400">({page.totalElements})</span>
      </span>
      <button className={btnGhost} disabled={page.page + 1 >= page.totalPages} onClick={() => onPage(page.page + 1)} aria-label="Page suivante">
        <ChevronRight className="size-4" />
      </button>
    </div>
  );
}
