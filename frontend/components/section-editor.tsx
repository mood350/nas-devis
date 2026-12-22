"use client";

import { LibraryBig, Plus, Trash2 } from "lucide-react";
import { useState } from "react";
import { money } from "@/lib/api";
import type { Suggestion } from "@/lib/use-articles";
import { ArticlePicker } from "./article-picker";
import { applyPatch, applySuggestion, emptyLine, LineRow, lineTotal, round2, type Line, type Patch } from "./line-editor";
import { th } from "./paper";
import { btnDanger, btnGhost, Field, input } from "./ui";

/** Un corps de métier du devis (modèle Excel) : articles, puis transport et main d'œuvre forfaitaires du bloc. */
export type Section = { trade: string; block: string; lines: Line[]; transport: string; labour: string };

export const emptySection = (): Section => ({ trade: "", block: "", lines: [emptyLine(), emptyLine()], transport: "", labour: "" });

const filled = (s: Section) => s.lines.filter((l) => l.designation.trim());
export const forfaits = (s: Section) => (Number(s.transport) || 0) + (Number(s.labour) || 0);
export const sectionTotal = (s: Section) => round2(filled(s).reduce((a, l) => a + lineTotal(l), 0) + forfaits(s));

export function SectionCard({
  index,
  section,
  onChange,
  onRemove,
  suggestions,
  site,
}: {
  index: number;
  section: Section;
  /** Fonction : appliquee a la section actuelle (un prix peut arriver apres d'autres saisies). */
  onChange: (s: Section | ((s: Section) => Section)) => void;
  onRemove?: () => void;
  suggestions: Suggestion[];
  site: string;
}) {
  const [browsing, setBrowsing] = useState(false);
  const patchLine = (i: number, p: Patch) => onChange((s) => ({ ...s, lines: s.lines.map((l, j) => (j === i ? applyPatch(l, p) : l)) }));

  /** Place l'article dans la première ligne vide du bloc (sinon en crée une). */
  function addSuggestion(s: Suggestion) {
    const empty = section.lines.findIndex((l) => !l.designation.trim());
    const target = empty === -1 ? section.lines.length : empty;
    if (empty === -1) onChange({ ...section, lines: [...section.lines, emptyLine()] });
    applySuggestion(s, site, (p) => patchLine(target, p));
  }

  return (
    <section className="mb-6 overflow-hidden rounded-lg border border-stone-200">
      <div className="grid gap-3 border-b border-stone-200 bg-[#f6efe7] p-3 sm:grid-cols-[auto_1fr_1fr_auto] sm:items-end">
        <div className="flex size-9 items-center justify-center rounded-lg bg-brand-800 text-sm font-semibold text-white">{index + 1}</div>
        <Field label="Corps de métier">
          <input className={input} placeholder="Menuiserie aluminium, Électricité, Peinture…" value={section.trade} onChange={(e) => onChange({ ...section, trade: e.target.value })} />
        </Field>
        <Field label="Sous-titre du bloc (facultatif)">
          <input className={input} placeholder="Rez-de-chaussée + R+1" value={section.block} onChange={(e) => onChange({ ...section, block: e.target.value })} />
        </Field>
        {onRemove && (
          <button type="button" className={btnDanger} aria-label="Retirer ce corps de métier" onClick={onRemove}>
            <Trash2 className="size-3.5" />
          </button>
        )}
      </div>

      <div className="@container overflow-x-auto p-2">
        <table className="w-full @max-2xl:block">
          <thead className="border-b border-stone-200 @max-2xl:hidden">
            <tr>
              <th className={th}>#</th>
              <th className={th}>Désignation</th>
              <th className={`${th} text-right`}>Qté</th>
              <th className={th}>Unité</th>
              <th className={`${th} text-right`}>Prix unitaire</th>
              <th className={`${th} text-right`}>Total</th>
              <th />
            </tr>
          </thead>
          <tbody className="divide-y divide-stone-100 @max-2xl:block">
            {section.lines.map((l, i) => (
              <LineRow
                key={i}
                index={i}
                line={l}
                site={site}
                suggestions={suggestions}
                onPatch={(p) => patchLine(i, p)}
                action={
                  section.lines.length > 1 && (
                    <button type="button" className={btnDanger} aria-label="Retirer la ligne" onClick={() => onChange({ ...section, lines: section.lines.filter((_, j) => j !== i) })}>
                      <Trash2 className="size-3.5" />
                    </button>
                  )
                }
              />
            ))}
          </tbody>
        </table>
        <div className="mt-2 flex flex-wrap items-center gap-2">
          <button type="button" className={btnGhost} onClick={() => onChange({ ...section, lines: [...section.lines, emptyLine()] })}>
            <Plus className="size-4" /> Ajouter une ligne
          </button>
          <button type="button" className={btnGhost} onClick={() => setBrowsing(true)}>
            <LibraryBig className="size-4" /> Parcourir le catalogue par catégorie
          </button>
          {browsing && <ArticlePicker onPick={addSuggestion} onClose={() => setBrowsing(false)} />}
        </div>
      </div>

      <div className="grid gap-3 border-t border-stone-200 bg-stone-50 p-3 sm:grid-cols-3 sm:items-end">
        <Field label="Transport du bloc (FCFA)">
          <input className={`${input} text-right`} type="number" min="0" step="any" value={section.transport} onChange={(e) => onChange({ ...section, transport: e.target.value })} />
        </Field>
        <Field label="Main d'œuvre du bloc (FCFA)">
          <input className={`${input} text-right`} type="number" min="0" step="any" value={section.labour} onChange={(e) => onChange({ ...section, labour: e.target.value })} />
        </Field>
        <div className="text-right text-sm text-stone-500">
          Sous-total {section.trade.trim() || "du bloc"}
          <div className="text-lg font-semibold tabular-nums text-brand-800">{money(sectionTotal(section))}</div>
        </div>
      </div>
    </section>
  );
}
