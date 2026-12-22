"use client";

import { ArrowLeft, Plus } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { api, errorMessage, type Page, type Quote, type Row } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { resolvePrice, useSuggestions } from "@/lib/use-articles";
import { ArticleList, estimate, saveArticles, toLineRequest, type Line } from "@/components/line-editor";
import { Block, Paper, Totals } from "@/components/paper";
import { emptySection, forfaits, SectionCard, sectionTotal, type Section } from "@/components/section-editor";
import { Badge, btn, btnGhost, ErrorBox, Field, input } from "@/components/ui";

const EMPTY_CLIENT = { clientName: "", clientAddress: "", projectTitle: "", siteLocation: "" };
const EMPTY_OPTIONS = { validityDays: "", discountPercent: "", transportCost: "", taxCode: "", feesPercent: "", showTaxes: false };

export default function NouveauDevis() {
  const router = useRouter();
  const suggestions = useSuggestions();
  const taxes = useLoad(() => api<Page<Row>>("/tax-rates?size=100"), []);
  const validTaxes = (taxes.data?.content ?? []).filter((t) => t.validated);

  const [c, setC] = useState(EMPTY_CLIENT);
  const [opt, setOpt] = useState(EMPTY_OPTIONS);
  const [sections, setSections] = useState<Section[]>([emptySection()]);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const setSection = (i: number, s: Section | ((s: Section) => Section)) => setSections((ss) => ss.map((x, j) => (j !== i ? x : typeof s === "function" ? s(x) : s)));
  const filledLines = (s: Section) => s.lines.filter((l) => l.designation.trim());
  const taxRate = opt.showTaxes ? Number(validTaxes.find((t) => t.code === opt.taxCode)?.ratePercent ?? 0) : 0;
  const est = estimate(
    sections.flatMap(filledLines),
    Number(opt.discountPercent) || 0,
    Number(opt.transportCost) || 0,
    taxRate,
    Number(opt.feesPercent) || 0,
    sections.reduce((a, s) => a + forfaits(s), 0),
  );
  const named = sections.some((s) => s.trade.trim());

  /** Quand le chantier est connu, propose les prix du catalogue des lignes deja choisies. */
  function resolveCatalogueLines() {
    sections.forEach((s, si) =>
      s.lines.forEach((l, i) => {
        if (l.materialId === undefined || l.unitPrice !== "" || !c.siteLocation.trim()) return;
        const id = l.materialId;
        resolvePrice(id, c.siteLocation.trim()).then(
          (p) =>
            p !== null &&
            setSections((ss) =>
              ss.map((x, j) =>
                j !== si ? x : { ...x, lines: x.lines.map((y, k) => (k === i && y.materialId === id && y.unitPrice === "" ? { ...y, unitPrice: String(p), suggested: p } : y)) },
              ),
            ),
        );
      }),
    );
  }

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    const all = sections.flatMap((s) => filledLines(s).map((l) => ({ l, s })));
    if (all.length === 0) return setError("Ajoutez au moins une ligne (désignation, quantité et prix).");
    const missing = all.find(({ l }) => l.unitPrice === "" || !(Number(l.quantity) > 0) || (l.materialId === undefined && !l.unit.trim()));
    if (missing) return setError(`Ligne « ${missing.l.designation} » : indiquez la quantité, l'unité et le prix unitaire.`);
    setBusy(true);
    setError(null);
    try {
      // les articles saisis à la main sont gardés au catalogue, puis les lignes sont envoyées par corps de métier
      const saved: Line[] = await saveArticles(all.map(({ l }) => l));
      let n = 0;
      const lines = sections.flatMap((s) => {
        const place = { section: s.trade.trim() || undefined, block: s.block.trim() || undefined };
        const items = filledLines(s).map(() => ({ ...toLineRequest(saved[n++]), ...place }));
        const forfait = (kind: "TRANSPORT" | "LABOUR", amount: string) => (Number(amount) > 0 ? [{ ...place, kind, quantity: Number(amount) }] : []);
        return [...items, ...forfait("TRANSPORT", s.transport), ...forfait("LABOUR", s.labour)];
      });
      const num = (v: string) => (v === "" ? undefined : Number(v));
      const q = await api<Quote>("/quotes", {
        body: {
          clientName: c.clientName,
          clientAddress: c.clientAddress || undefined,
          projectTitle: c.projectTitle,
          siteLocation: c.siteLocation,
          validityDays: num(opt.validityDays),
          discountPercent: num(opt.discountPercent),
          transportCost: num(opt.transportCost),
          feesPercent: num(opt.feesPercent),
          showTaxes: opt.showTaxes,
          taxCode: (opt.showTaxes && opt.taxCode) || undefined,
          transportTaxCode: (opt.showTaxes && opt.taxCode) || undefined,
          lines,
        },
      });
      // Next.js garde l'etat de la page quittee : on vide le formulaire pour qu'il soit neuf au prochain devis
      setC(EMPTY_CLIENT);
      setOpt(EMPTY_OPTIONS);
      setSections([emptySection()]);
      router.push(`/devis/${q.id}`);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  const rows = [{ label: (named ? "SOUS-TOTAL GÉNÉRAL" : "Sous-total") + (opt.showTaxes ? " HT" : ""), value: est.subtotal }];
  if (est.discount > 0) rows.push({ label: `Remise (${opt.discountPercent} %)`, value: est.discount, negative: true } as (typeof rows)[number]);
  if (est.transport > 0) rows.push({ label: opt.showTaxes ? "Transport HT" : "Transport", value: est.transport });
  if (est.fees > 0) rows.push({ label: `Honoraires suivi de chantier (${opt.feesPercent} %)`, value: est.fees });
  if (taxRate > 0) rows.push({ label: `Taxe (${taxRate} %)`, value: est.tax });

  return (
    <form onSubmit={submit}>
      <ArticleList suggestions={suggestions} />
      <div className="sticky top-0 z-10 -mx-4 mb-6 flex flex-wrap items-center justify-between gap-3 border-b border-stone-200 bg-[#f4f7fa]/95 px-4 py-3 backdrop-blur sm:-mx-8 sm:px-8">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
          <Link href="/devis" className="inline-flex items-center gap-1 text-sm text-stone-500 hover:text-brand-700">
            <ArrowLeft className="size-4" /> Factures proforma
          </Link>
          <span className="font-semibold text-stone-900">Nouvelle facture proforma</span>
          <Badge tone="amber">Brouillon</Badge>
        </div>
        <div className="flex gap-2">
          <Link href="/devis" className={btnGhost}>
            Annuler
          </Link>
          <button className={btn} disabled={busy}>
            {busy ? "Enregistrement…" : "Enregistrer la facture proforma"}
          </button>
        </div>
      </div>

      <Paper>
        <h1 className="mb-6 text-xl font-bold sm:text-3xl tracking-tight text-stone-900">FACTURE PROFORMA QUANTITATIVE ET ESTIMATIVE</h1>

        <div className="mb-8 grid gap-4 sm:grid-cols-2">
          <Block title="Doit">
            <div className="space-y-3">
              <Field label="Nom *">
                <input className={input} required placeholder="M. Koffi Agbodjan" value={c.clientName} onChange={(e) => setC({ ...c, clientName: e.target.value })} />
              </Field>
              <Field label="Adresse">
                <input className={input} placeholder="Quartier, ville" value={c.clientAddress} onChange={(e) => setC({ ...c, clientAddress: e.target.value })} />
              </Field>
            </div>
          </Block>
          <Block title="Chantier">
            <div className="space-y-3">
              <Field label="Objet de la facture proforma *">
                <input className={input} required placeholder="Réparation villa à Kodjoviakopé" value={c.projectTitle} onChange={(e) => setC({ ...c, projectTitle: e.target.value })} />
              </Field>
              <Field label="Ville du chantier *">
                <input className={input} required placeholder="Lomé" value={c.siteLocation} onChange={(e) => setC({ ...c, siteLocation: e.target.value })} onBlur={resolveCatalogueLines} />
              </Field>
            </div>
          </Block>
        </div>

        {sections.map((s, i) => (
          <SectionCard
            key={i}
            index={i}
            section={s}
            site={c.siteLocation}
            suggestions={suggestions}
            onChange={(x) => setSection(i, x)}
            onRemove={sections.length > 1 ? () => setSections((ss) => ss.filter((_, j) => j !== i)) : undefined}
          />
        ))}
        <button type="button" className={btnGhost} onClick={() => setSections((ss) => [...ss, emptySection()])}>
          <Plus className="size-4" /> Ajouter un corps de métier
        </button>
        {sections.length > 1 && (
          <p className="mt-2 text-xs text-stone-500">
            {sections.map((s, i) => `${s.trade.trim() || `Corps ${i + 1}`} : ${sectionTotal(s).toLocaleString("fr-FR")}`).join(" · ")}
          </p>
        )}

        <div className="mt-8 grid gap-6 sm:grid-cols-2">
          <div className="space-y-4 self-start">
            <Field label="Honoraires de suivi de chantier (%)" hint="Ex. 15 : ajoutés au sous-total général, non taxés">
              <input className={input} type="number" step="any" min="0" max="100" value={opt.feesPercent} onChange={(e) => setOpt({ ...opt, feesPercent: e.target.value })} />
            </Field>
            <label className="flex items-start gap-2 text-sm">
              <input type="checkbox" className="mt-1" checked={opt.showTaxes} onChange={(e) => setOpt({ ...opt, showTaxes: e.target.checked, taxCode: e.target.checked ? opt.taxCode : "" })} />
              <span>
                <span className="font-medium text-stone-700">Afficher HT / TTC et appliquer une taxe (TVA…)</span>
                <span className="block text-xs text-stone-500">Décoché : aucun terme HT, TTC ou taxe sur la facture proforma.</span>
              </span>
            </label>
            {opt.showTaxes && (
              <Field label="Taxe" hint={validTaxes.length === 0 ? "Aucun taux validé : voir la page Taxes" : undefined}>
                <select className={input} value={opt.taxCode} onChange={(e) => setOpt({ ...opt, taxCode: e.target.value })}>
                  <option value="">Aucune taxe</option>
                  {validTaxes.map((t) => (
                    <option key={String(t.code)} value={String(t.code)}>
                      {String(t.label)} ({String(t.ratePercent)} %)
                    </option>
                  ))}
                </select>
              </Field>
            )}
            <details className="rounded-lg border border-stone-200 p-4 text-sm">
              <summary className="cursor-pointer font-medium text-stone-700">Options : remise, transport global, validité</summary>
              <div className="mt-4 grid gap-3 sm:grid-cols-2">
                <Field label="Remise (%)">
                  <input className={input} type="number" step="any" min="0" max="100" value={opt.discountPercent} onChange={(e) => setOpt({ ...opt, discountPercent: e.target.value })} />
                </Field>
                <Field label={opt.showTaxes ? "Transport global (HT)" : "Transport global"}>
                  <input className={input} type="number" step="any" min="0" value={opt.transportCost} onChange={(e) => setOpt({ ...opt, transportCost: e.target.value })} />
                </Field>
                <Field label="Validité (jours)" hint="30 par défaut">
                  <input className={input} type="number" min="1" max="365" value={opt.validityDays} onChange={(e) => setOpt({ ...opt, validityDays: e.target.value })} />
                </Field>
              </div>
            </details>
          </div>
          <div>
            <Totals rows={rows} total={est.total} label={opt.showTaxes ? "Total TTC (estimé)" : "TOTAL GÉNÉRAL (estimé)"} />
          </div>
        </div>
      </Paper>
      <div className="mx-auto mt-4 max-w-4xl">
        <ErrorBox error={error} />
      </div>
    </form>
  );
}
