"use client";

import { api, type Page, type Row } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { input } from "./ui";

/** Liste deroulante alimentee par une ressource de l'API (100 premiers elements). */
export function RefSelect({
  path,
  label,
  value,
  onChange,
  empty,
  required,
}: {
  path: string;
  label: (r: Row) => string;
  value: string;
  onChange: (v: string) => void;
  /** Texte de l'option vide (si absent : aucun choix vide). */
  empty?: string;
  required?: boolean;
}) {
  const { data } = useLoad(() => api<Page<Row>>(`${path}${path.includes("?") ? "&" : "?"}size=100`), [path]);
  return (
    <select className={input} value={value} required={required} onChange={(e) => onChange(e.target.value)}>
      {empty !== undefined && <option value="">{empty}</option>}
      {data?.content.map((r) => (
        <option key={String(r.id)} value={String(r.id)}>
          {label(r)}
        </option>
      ))}
    </select>
  );
}
