"use client";

import { api, type Page, type Row } from "@/lib/api";
import { useLoad } from "@/lib/use-load";

/** Filtre par catégorie : « Toutes » + une pastille par catégorie. value = id de catégorie ("" = toutes). */
export function CategoryChips({ value, onChange }: { value: string; onChange: (id: string) => void }) {
  const cats = useLoad(() => api<Page<Row>>("/categories?size=100"), []);
  const chip = (active: boolean) =>
    `rounded-full border px-3 py-1 text-xs font-medium transition-colors ${active ? "border-brand-500 bg-brand-100 text-brand-900" : "border-stone-200 text-stone-600 hover:border-brand-400 hover:bg-brand-50"}`;
  return (
    <div className="mb-3 flex flex-wrap gap-2">
      <button type="button" className={chip(value === "")} onClick={() => onChange("")}>
        Toutes
      </button>
      {(cats.data?.content ?? []).map((c) => (
        <button key={String(c.id)} type="button" className={chip(value === String(c.id))} onClick={() => onChange(String(c.id))}>
          {String(c.name)}
        </button>
      ))}
    </div>
  );
}
