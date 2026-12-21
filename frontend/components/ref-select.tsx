"use client";

import { allRows, type Row } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { input } from "./ui";

/** Liste deroulante alimentee par une ressource de l'API. */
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
  const { data } = useLoad(() => allRows(path), [path]);
  return (
    <select className={input} value={value} required={required} onChange={(e) => onChange(e.target.value)}>
      {empty !== undefined && <option value="">{empty}</option>}
      {data?.map((r) => (
        <option key={String(r.id)} value={String(r.id)}>
          {label(r)}
        </option>
      ))}
    </select>
  );
}
