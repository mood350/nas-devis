"use client";

import { useMemo } from "react";
import { api, qs, type Page, type Row } from "./api";
import { COMMON_ARTICLES } from "./articles";
import { useLoad } from "./use-load";

/** Une suggestion de designation : article du catalogue (materialId) ou article courant (sans id). */
export type Suggestion = { name: string; unit: string; materialId?: number; price?: number };

/** Tous les articles actifs (filtrables) : l'API plafonne une page à 100, on lit les pages suivantes (borne : 20 pages). */
export async function allActiveMaterials(filter: { q?: string; categoryId?: string } = {}): Promise<Row[]> {
  const rows: Row[] = [];
  for (let page = 0; page < 20; page++) {
    const p = await api<Page<Row>>(`/materials${qs({ active: "true", size: 100, page, ...filter })}`);
    rows.push(...p.content);
    if (page + 1 >= p.totalPages) break;
  }
  return rows;
}

/** Articles du catalogue (actifs) + articles courants, sans doublon de nom (le catalogue prime). */
export function useSuggestions(): Suggestion[] {
  const { data } = useLoad(() => allActiveMaterials(), []);
  return useMemo(() => {
    const fromCatalogue: Suggestion[] = (data ?? []).map((m) => ({ name: String(m.name), unit: String(m.unitCode), materialId: Number(m.id), price: m.unitPrice == null ? undefined : Number(m.unitPrice) }));
    const known = new Set(fromCatalogue.map((s) => s.name.toLowerCase()));
    return [...fromCatalogue, ...COMMON_ARTICLES.filter((a) => !known.has(a.name.toLowerCase())).map((a) => ({ name: a.name, unit: a.unit }))];
  }, [data]);
}

/** Prix resolu du catalogue pour un chantier, ou null si aucun prix fiable n'existe. */
export async function resolvePrice(materialId: number, locality: string): Promise<number | null> {
  try {
    const r = await api<{ status: string; price: number | null }>(`/materials/${materialId}/price-resolution?locality=${encodeURIComponent(locality)}`);
    return r.status === "OK" ? r.price : null;
  } catch {
    return null;
  }
}
