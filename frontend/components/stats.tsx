"use client";

import { Coins, FileCheck2, FilePen, Package, type LucideIcon } from "lucide-react";
import Link from "next/link";
import { api, type Page } from "@/lib/api";
import { useLoad } from "@/lib/use-load";

const count = (path: string) => api<Page<unknown>>(`${path}${path.includes("?") ? "&" : "?"}size=1`).then((p) => p.totalElements);

const cards: { label: string; path: string; href: string; icon: LucideIcon; color: string }[] = [
  { label: "Matériaux", path: "/materials", href: "/materiaux", icon: Package, color: "bg-brand-50 text-brand-600" },
  { label: "Relevés à valider", path: "/price-observations?status=PENDING", href: "/prix", icon: Coins, color: "bg-[#f6efe7] text-gold" },
  { label: "Factures proforma brouillons", path: "/quotes?status=DRAFT", href: "/devis", icon: FilePen, color: "bg-amber-50 text-amber-600" },
  { label: "Factures proforma émises", path: "/quotes?status=ISSUED", href: "/devis", icon: FileCheck2, color: "bg-emerald-50 text-emerald-600" },
];

function Stat({ label, path, href, icon: Icon, color }: (typeof cards)[number]) {
  const { data } = useLoad(() => count(path), [path]);
  return (
    <Link href={href} className="flex items-center gap-4 rounded-xl border border-stone-200 bg-white p-5 shadow-sm transition hover:border-brand-300 hover:shadow">
      <div className={`flex size-12 items-center justify-center rounded-xl ${color}`}>
        <Icon className="size-6" />
      </div>
      <div>
        <div className="text-3xl font-bold tabular-nums text-stone-900">{data ?? "–"}</div>
        <div className="text-sm text-stone-500">{label}</div>
      </div>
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
