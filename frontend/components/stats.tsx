"use client";

import Link from "next/link";
import { api, type Page } from "@/lib/api";
import { useLoad } from "@/lib/use-load";

const count = (path: string) => api<Page<unknown>>(`${path}${path.includes("?") ? "&" : "?"}size=1`).then((p) => p.totalElements);

const cards = [
  { label: "Matériaux", path: "/materials", href: "/materiaux" },
  { label: "Relevés à valider", path: "/price-observations?status=PENDING", href: "/prix" },
  { label: "Brouillons", path: "/quotes?status=DRAFT", href: "/devis" },
  { label: "Émises", path: "/quotes?status=ISSUED", href: "/devis" },
];

function Stat({ label, path, href }: (typeof cards)[number]) {
  const { data } = useLoad(() => count(path), [path]);
  return (
    <Link href={href} className="rounded-xl border border-stone-200 bg-white p-5 shadow-sm transition-colors hover:border-brand-300">
      <div className="text-sm text-stone-500">{label}</div>
      <div className="mt-1 text-3xl font-medium tabular-nums text-stone-900">{data ?? "–"}</div>
    </Link>
  );
}

export function Stats() {
  return (
    <div className="mb-6 grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
      {cards.map((c) => (
        <Stat key={c.label} {...c} />
      ))}
    </div>
  );
}
