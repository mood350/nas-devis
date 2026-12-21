"use client";

import { useMemo } from "react";
import { allRows, api } from "./api";
import { COMMON_ARTICLES } from "./articles";
import { useLoad } from "./use-load";

/** Une suggestion de designation : article du catalogue (materialId) ou article courant (sans id). */
export type Suggestion = { name: string; unit: string; materialId?: number; price?: number };

/** Tous les articles actifs (filtrables). */
export const allActiveMaterials = (filter: { q?: string; categoryId?: string } = {}) => allRows("/materials", { active: "true", ...filter });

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
