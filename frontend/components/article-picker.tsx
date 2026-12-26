"use client";

import { Search, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { money } from "@/lib/api";
import { COMMON_ARTICLES } from "@/lib/articles";
import { useLoad } from "@/lib/use-load";
import { allActiveMaterials, type Suggestion } from "@/lib/use-articles";
import { CategoryChips } from "./category-chips";
import { Badge, input } from "./ui";

/** Fenetre de recherche manuelle : catalogue (recherche cote serveur) puis articles courants. */
export function ArticlePicker({ onPick, onClose }: { onPick: (s: Suggestion) => void; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [text, setText] = useState("");
  const [q, setQ] = useState("");
  const [categoryId, setCategoryId] = useState("");
  const catalogue = useLoad(() => allActiveMaterials({ q, categoryId }), [q, categoryId]);

  useEffect(() => {
    dialog.current?.showModal();
  }, []);

  // petite attente apres la frappe pour ne pas interroger le serveur a chaque lettre
  useEffect(() => {
    const t = setTimeout(() => setQ(text.trim()), 250);
    return () => clearTimeout(t);
  }, [text]);

  const fromCatalogue = (catalogue.data ?? []).map((m) => ({
    s: { name: String(m.name), unit: String(m.unitCode), materialId: Number(m.id), price: m.unitPrice == null ? undefined : Number(m.unitPrice) } as Suggestion,
    category: String(m.categoryName),
    detail: m.unitPrice == null ? "" : `${money(Number(m.unitPrice))} FCFA`,
    image: m.hasImage ? `/api/materials/${m.id}/image` : undefined,
  }));
  const known = new Set(fromCatalogue.map((x) => x.s.name.toLowerCase()));
  // les articles courants n'ont pas de catégorie en base : masqués quand une catégorie est choisie
  const common = COMMON_ARTICLES.filter((a) => categoryId === "" && !known.has(a.name.toLowerCase()) && a.name.toLowerCase().includes(q.toLowerCase())).map((a) => ({
    s: { name: a.name, unit: a.unit } as Suggestion,
    category: a.category,
    detail: "",
    image: undefined as string | undefined,
  }));
  const results = [...fromCatalogue, ...common];
  // regroupement par catégorie (ordre alphabétique, articles triés par nom dans chaque groupe)
  const byCategory = new Map<string, typeof results>();
  for (const r of results) byCategory.set(r.category, [...(byCategory.get(r.category) ?? []), r]);
  const groups = [...byCategory].sort(([a], [b]) => a.localeCompare(b, "fr"));

  return (
    <dialog
      ref={dialog}
      onClose={onClose}
      onClick={(e) => e.target === dialog.current && dialog.current?.close()}
      className="m-auto w-[min(92vw,34rem)] rounded-xl border border-stone-200 p-0 shadow-2xl backdrop:bg-stone-900/40"
    >
      <div className="flex items-center gap-2 border-b border-stone-200 p-3">
        <Search className="ml-1 size-4 shrink-0 text-stone-400" />
        <input
          autoFocus
          className={`${input} border-transparent shadow-none focus:ring-0`}
          placeholder="Rechercher un matériau : sable, ciment, fer, parpaing…"
          value={text}
          onChange={(e) => setText(e.target.value)}
          onKeyDown={(e) => e.key === "Enter" && e.preventDefault()} // le champ est dans le formulaire du devis : pas d'envoi
        />
        <button type="button" className="rounded-lg p-1.5 text-stone-400 hover:bg-stone-100 hover:text-stone-700" aria-label="Fermer" onClick={() => dialog.current?.close()}>
          <X className="size-4" />
        </button>
      </div>
      <div className="border-b border-stone-200 px-3 pt-3">
        <CategoryChips value={categoryId} onChange={setCategoryId} />
      </div>
      <ul className="max-h-[55vh] overflow-y-auto">
        {groups.map(([category, items]) => (
          <li key={category}>
            <div className="sticky top-0 z-10 flex items-center justify-between bg-brand-50 px-4 py-1.5 text-xs font-medium text-brand-800">
              {category} <span className="font-normal tabular-nums text-brand-600">{items.length}</span>
            </div>
            <ul className="divide-y divide-stone-100">
        {items.map(({ s, detail, image }) => (
          <li key={`${s.materialId ?? "c"}-${s.name}`}>
            <button
              type="button"
              className="flex w-full items-center justify-between gap-3 px-4 py-2.5 text-left transition-colors hover:bg-brand-50"
              onClick={() => {
                onPick(s);
                dialog.current?.close();
              }}
            >
              <span className="flex items-center gap-3">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                {image && <img src={image} alt="" loading="lazy" className="size-12 shrink-0 rounded-md border border-stone-200 object-cover" />}
                <span>
                <span className="block text-sm font-medium text-stone-900">{s.name}</span>
                {detail && <span className="block text-xs text-stone-500">{detail}</span>}
                </span>
              </span>
              <span className="flex shrink-0 items-center gap-2">
                <Badge>{s.unit}</Badge>
                {s.materialId !== undefined && <Badge tone="green">Catalogue</Badge>}
              </span>
            </button>
          </li>
        ))}
            </ul>
          </li>
        ))}
        {results.length === 0 && !catalogue.loading && <li className="px-4 py-8 text-center text-sm text-stone-400">Aucun matériau trouvé pour « {q} ». Saisissez la désignation à la main dans la ligne.</li>}
      </ul>
    </dialog>
  );
}
