"use client";

import { Search } from "lucide-react";
import { useState, type ReactNode } from "react";
import { api, money } from "@/lib/api";
import { pinPrices } from "@/lib/pin-prices";
import { resolvePrice, type Suggestion } from "@/lib/use-articles";
import { ArticlePicker } from "./article-picker";

/** Une ligne en cours de saisie. materialId/suggested : article du catalogue et prix propose par le catalogue. */
export type Line = { designation: string; unit: string; quantity: string; unitPrice: string; materialId?: number; suggested?: number };
export type Patch = Partial<Line> | ((l: Line) => Partial<Line>);

export const emptyLine = (): Line => ({ designation: "", unit: "", quantity: "1", unitPrice: "" });
export const applyPatch = (l: Line, p: Patch): Line => ({ ...l, ...(typeof p === "function" ? p(l) : p) });

export const round2 = (n: number) => Math.round((n + Number.EPSILON) * 100) / 100;
export const lineTotal = (l: Pick<Line, "quantity" | "unitPrice">) => round2((Number(l.quantity) || 0) * (Number(l.unitPrice) || 0));

/** Corps JSON d'une ligne. Prix du catalogue inchange : on ne l'envoie pas, le serveur le resout et garde sa provenance. */
export function toLineRequest(l: Line, taxCode?: string) {
  const keepCatalogPrice = l.materialId !== undefined && l.suggested !== undefined && Number(l.unitPrice) === l.suggested;
  return {
    materialId: l.materialId,
    designation: l.designation.trim(),
    unit: l.materialId !== undefined ? undefined : l.unit.trim(),
    quantity: Number(l.quantity),
    unitPrice: keepCatalogPrice ? undefined : Number(l.unitPrice),
    taxCode: taxCode || undefined,
  };
}

/**
 * Garde en base les articles saisis a la main (ou dont le prix a ete change) : la prochaine fois ils sont proposes avec leur prix.
 * Renvoie les lignes reliees au catalogue ; le serveur reprend alors le prix de l'article.
 */
export async function saveArticles(lines: Line[]): Promise<Line[]> {
  const saved: Line[] = [];
  for (const l of lines) {
    if (l.materialId !== undefined && Number(l.unitPrice) === l.suggested) {
      saved.push(l);
      continue;
    }
    const m = await api<{ id: number }>("/materials/quick", { body: { materialId: l.materialId, name: l.designation.trim(), unit: l.unit.trim(), unitPrice: Number(l.unitPrice) } });
    saved.push({ ...l, materialId: m.id, suggested: Number(l.unitPrice) });
  }
  return pinPrices(saved);
}

/** Estimation affichee pendant la saisie (le serveur calcule le montant definitif). */
export function estimate(lines: Line[], discountPercent: number, transport: number, taxRate: number, feesPercent = 0, forfaits = 0) {
  const subtotal = round2(lines.reduce((s, l) => s + lineTotal(l), 0) + forfaits); // forfaits = transport + main d'oeuvre des blocs
  const discount = round2((subtotal * discountPercent) / 100);
  const fees = round2(((subtotal - discount) * feesPercent) / 100); // honoraires : non taxés, comme le serveur
  const net = round2(subtotal - discount + transport);
  const tax = round2((net * taxRate) / 100);
  return { subtotal, discount, transport, fees, net: round2(net + fees), tax, total: round2(net + fees + tax) };
}

export const cell =
  "w-full rounded-md border border-transparent bg-transparent px-2 py-1.5 text-base text-stone-900 transition-colors @max-2xl:border-stone-300 sm:text-sm hover:border-stone-300 focus:border-brand-500 focus:bg-white focus:outline-none focus:ring-2 focus:ring-brand-500/25 placeholder:text-stone-300";

/** Liste de suggestions partagee par toutes les lignes de la page. */
export function ArticleList({ suggestions }: { suggestions: Suggestion[] }) {
  return (
    <datalist id="articles">
      {suggestions.map((s) => (
        <option key={s.name} value={s.name}>
          {s.unit}
        </option>
      ))}
    </datalist>
  );
}

/** Remplit une ligne depuis une suggestion ; si c'est un article du catalogue et que le chantier est connu, propose le prix resolu. */
export function applySuggestion(s: Suggestion, site: string, onPatch: (p: Patch) => void) {
  // article deja garde avec son prix : on le propose tout de suite (modifiable)
  if (s.price !== undefined) return onPatch({ designation: s.name, unit: s.unit, materialId: s.materialId, unitPrice: String(s.price), suggested: s.price });
  onPatch({ designation: s.name, unit: s.unit, materialId: s.materialId, unitPrice: "", suggested: undefined }); // jamais le prix de l'article precedent
  if (s.materialId === undefined || !site.trim()) return;
  const id = s.materialId;
  resolvePrice(id, site.trim()).then((p) => p !== null && onPatch((l) => (l.materialId === id && l.unitPrice === "" ? { unitPrice: String(p), suggested: p } : {})));
}

/** Ligne de tableau editable : designation (avec suggestions), quantite, unite, prix, total. */
export function LineRow({
  line,
  onPatch,
  suggestions,
  site,
  action,
  index,
  onEnter,
}: {
  line: Line;
  onPatch: (p: Patch) => void;
  suggestions: Suggestion[];
  site: string;
  action?: ReactNode;
  index?: number;
  onEnter?: () => void;
}) {
  function setDesignation(value: string) {
    const s = suggestions.find((x) => x.name.toLowerCase() === value.trim().toLowerCase());
    if (s) applySuggestion(s, site, onPatch);
    else onPatch({ designation: value, materialId: undefined, suggested: undefined });
  }

  const [picking, setPicking] = useState(false);
  const fromCatalogue = line.materialId !== undefined && line.suggested !== undefined && Number(line.unitPrice) === line.suggested;
  return (
    <tr
      className="align-top @max-2xl:grid @max-2xl:grid-cols-[1.75rem_1fr_1fr_1fr_3rem] @max-2xl:py-2"
      // Entree valide la ligne ; pas depuis la fenetre de recherche, qui est rendue dans cette ligne
      onKeyDown={(e) => e.key === "Enter" && e.target instanceof HTMLInputElement && !e.target.closest("dialog") && onEnter?.()}
    >
      {index !== undefined && <td className="px-2 py-2 text-sm text-stone-400">{index + 1}</td>}
      <td className="px-1 py-1.5 @max-2xl:col-start-2 @max-2xl:col-span-3">
        <div className="flex items-center gap-1">
          <input className={cell} list="articles" placeholder="Désignation : sable, ciment, gravier…" value={line.designation} onChange={(e) => setDesignation(e.target.value)} />
          <button
            type="button"
            title="Rechercher un matériau"
            aria-label="Rechercher un matériau"
            className="shrink-0 rounded-md border border-stone-200 p-1.5 pointer-coarse:p-2.5 text-stone-500 transition-colors hover:border-brand-400 hover:bg-brand-50 hover:text-brand-700"
            onClick={() => setPicking(true)}
          >
            <Search className="size-4" />
          </button>
        </div>
        {picking && <ArticlePicker onPick={(s) => applySuggestion(s, site, onPatch)} onClose={() => setPicking(false)} />}
        {fromCatalogue && <div className="px-2 text-xs text-emerald-700">Article du catalogue : modifiez le prix si besoin, il sera mis à jour</div>}
      </td>
      <td className="w-20 px-1 py-1.5 @max-2xl:col-start-1 @max-2xl:col-span-2 @max-2xl:row-start-2 @max-2xl:w-auto">
        <span aria-hidden className="hidden px-2 text-xs text-stone-500 @max-2xl:block">Quantité</span>
        <input aria-label="Quantité" className={`${cell} @2xl:min-w-20 text-right`} type="number" inputMode="decimal" step="any" min="0.001" placeholder="Qté" value={line.quantity} onChange={(e) => onPatch({ quantity: e.target.value })} />
      </td>
      <td className="w-20 px-1 py-1.5 @max-2xl:col-start-3 @max-2xl:row-start-2 @max-2xl:w-auto">
        <span aria-hidden className="hidden px-2 text-xs text-stone-500 @max-2xl:block">Unité</span>
        <input aria-label="Unité" className={`${cell} @2xl:min-w-20`} placeholder="Unité" value={line.unit} disabled={line.materialId !== undefined} onChange={(e) => onPatch({ unit: e.target.value })} />
      </td>
      <td className="w-32 px-1 py-1.5 @max-2xl:col-start-4 @max-2xl:col-span-2 @max-2xl:row-start-2 @max-2xl:w-auto">
        <span aria-hidden className="hidden px-2 text-xs text-stone-500 @max-2xl:block">Prix unitaire</span>
        <input aria-label="Prix unitaire" className={`${cell} @2xl:min-w-24 text-right`} type="number" inputMode="decimal" step="any" min="0" placeholder="Prix" value={line.unitPrice} onChange={(e) => onPatch({ unitPrice: e.target.value })} />
      </td>
      <td className="w-32 px-2 py-2 text-right text-sm font-medium tabular-nums text-stone-900 @max-2xl:col-start-2 @max-2xl:col-span-3 @max-2xl:w-auto">{line.unitPrice ? money(lineTotal(line)) : ""}</td>
      <td className="w-12 px-1 py-1.5 text-right @max-2xl:col-start-5 @max-2xl:row-start-1 @max-2xl:w-auto">{action}</td>
    </tr>
  );
}
