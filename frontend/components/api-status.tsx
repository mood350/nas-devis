"use client";

import { api } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { Badge } from "./ui";

/** Verifie que le backend repond (via le proxy /api) en lisant une liste. */
export function ApiStatus() {
  const { error, loading } = useLoad(() => api("/units?size=1"), []);
  if (loading) return <Badge>test en cours…</Badge>;
  return error ? (
    <span>
      <Badge tone="red">API injoignable</Badge> <span className="text-sm text-red-700">{error}</span>
    </span>
  ) : (
    <Badge tone="green">API connectée</Badge>
  );
}
