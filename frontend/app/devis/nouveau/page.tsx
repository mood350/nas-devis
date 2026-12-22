"use client";

import { ArrowLeft, Plus } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { api, errorMessage, type Page, type Quote, type Row } from "@/lib/api";
import { dataChanged, notify } from "@/lib/notify";
import { useLoad } from "@/lib/use-load";
import { resolvePrice, useSuggestions } from "@/lib/use-articles";
import { ArticleList, estimate, saveArticles, toLineRequest, type Line } from "@/components/line-editor";
import { Block, Paper, Totals } from "@/components/paper";
import { emptySection, forfaits, SectionCard, sectionTotal, type Section } from "@/components/section-editor";
import { Badge, btn, btnGhost, Field, input, Messages } from "@/components/ui";

const EMPTY_CLIENT = { clientName: "", clientAddress: "", projectTitle: "", siteLocation: "" };
const EMPTY_OPTIONS = { validityDays: "", discountPercent: "", transportCost: "", taxCode: "", feesPercent: "", showTaxes: false };

type Form = { c: typeof EMPTY_CLIENT; opt: typeof EMPTY_OPTIONS; sections: Section[] };
/** La saisie en cours est aussi gardee dans le navigateur (onglet ferme, telephone verrouille, facture incomplete). */
const STORE = "nouvelle-facture"; // shortcut: une seule saisie par navigateur, deux onglets se la partagent
let saving = false; // hors du composant : « Enregistrer » et l'enregistrement en quittant ne doivent pas creer deux factures

const isEmpty = (f: Form) => JSON.stringify(f) === JSON.stringify({ c: EMPTY_CLIENT, opt: EMPTY_OPTIONS, sections: [emptySection()] });
const filledLines = (s: Section) => s.lines.filter((l) => l.designation.trim());

/** Ce qui manque pour enregistrer, ou null. */
function problem({ c, sections }: Form): string | null {
  if (!c.clientName.trim() || !c.projectTitle.trim() || !c.siteLocation.trim()) return "Indiquez le nom du client, l'objet et la ville du chantier.";
  if (sections.some((s) => s.lines.some((l) => !l.designation.trim() && l.unitPrice !== ""))) return "Une ligne a un prix mais pas de désignation.";
  const all = sections.flatMap(filledLines);
  if (all.length === 0) return "Ajoutez au moins une ligne (désignation, quantité et prix).";
  const missing = all.find((l) => l.unitPrice === "" || !(Number(l.quantity) > 0) || (l.materialId === undefined && !l.unit.trim()));
  return missing ? `Ligne « ${missing.designation} » : indiquez la quantité, l'unité et le prix unitaire.` : null;
}

/** Les articles saisis a la main sont gardes au catalogue, puis les lignes sont envoyees par corps de metier. */
async function createQuote({ c, opt, sections }: Form): Promise<Quote> {
  const saved: Line[] = await saveArticles(sections.flatMap(filledLines));
  let n = 0;
  const lines = sections.flatMap((s) => {
    const place = { section: s.trade.trim() || undefined, block: s.block.trim() || undefined };
    const items = filledLines(s).map(() => ({ ...toLineRequest(saved[n++]), ...place }));
    const forfait = (kind: "TRANSPORT" | "LABOUR", amount: string) => (Number(amount) > 0 ? [{ ...place, kind, quantity: Number(amount) }] : []);
    return [...items, ...forfait("TRANSPORT", s.transport), ...forfait("LABOUR", s.labour)];
  });
  const num = (v: string) => (v === "" ? undefined : Number(v));
  return api<Quote>("/quotes", {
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
}

/** Quitter la page enregistre un brouillon. Incomplete ou serveur injoignable : la saisie reste dans le navigateur. */
async function saveOnLeave(reset: () => void, setBusy: (busy: boolean) => void) {
  const stored = localStorage.getItem(STORE);
  if (!stored || saving) return;
  const form = JSON.parse(stored) as Form;
  const back = { href: "/devis/nouveau", label: "Reprendre la saisie" };
  const why = problem(form);
  if (why) return notify({ text: `Pas encore enregistrée. ${why} Votre saisie est gardée.`, link: back });
  saving = true;
  setBusy(true);
  try {
    const q = await createQuote(form);
    reset();
    dataChanged();
    notify({ text: `Brouillon ${q.number} enregistré.`, link: { href: `/devis/${q.id}`, label: "Ouvrir" } });
  } catch (e) {
    notify({ text: `Brouillon non enregistré : ${errorMessage(e)} Votre saisie est gardée.`, error: true, link: back });
  } finally {
    saving = false;
    setBusy(false);
  }
}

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
  const [restored, setRestored] = useState(false);
  const form: Form = { c, opt, sections };

  function reset() {
    localStorage.removeItem(STORE);
    setC(EMPTY_CLIENT);
    setOpt(EMPTY_OPTIONS);
    setSections([emptySection()]);
  }

  useEffect(() => {
    try {
      const stored = localStorage.getItem(STORE);
      if (stored) {
        const f = JSON.parse(stored) as Form;
        /* eslint-disable react-hooks/set-state-in-effect -- le navigateur n'est lisible qu'apres le rendu serveur */
        setC(f.c);
        setOpt(f.opt);
        setSections(f.sections);
      }
    } catch {
      localStorage.removeItem(STORE);
    }
    setRestored(true);
    /* eslint-enable react-hooks/set-state-in-effect */
  }, []);

  useEffect(() => {
    if (!restored) return;
    const current = { c, opt, sections };
    if (isEmpty(current)) localStorage.removeItem(STORE);
    else localStorage.setItem(STORE, JSON.stringify(current));
  }, [restored, c, opt, sections]);

  // Next.js garde la page quittee et arrete ses effets : c'est le signal que l'utilisateur est parti
  useEffect(
    () => () => {
      setTimeout(() => {
        // differe, car l'adresse n'a pas forcement deja change
        if (location.pathname !== "/devis/nouveau") saveOnLeave(reset, setBusy);
      });
    },
    [],
  );

  const setSection = (i: number, s: Section | ((s: Section) => Section)) => setSections((ss) => ss.map((x, j) => (j !== i ? x : typeof s === "function" ? s(x) : s)));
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
    const why = problem(form);
    if (why) return setError(why);
    if (saving) return;
    saving = true;
    setBusy(true);
    setError(null);
    try {
      const q = await createQuote(form);
      reset(); // Next.js garde l'etat de la page quittee : le formulaire doit etre neuf au prochain devis
      dataChanged();
      router.push(`/devis/${q.id}`);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      saving = false;
      setBusy(false);
    }
  }

  const rows = [{ label: (named ? "SOUS-TOTAL GÉNÉRAL" : "Sous-total") + (opt.showTaxes ? " HT" : ""), value: est.subtotal }];
  if (est.discount > 0) rows.push({ label: `Remise (${opt.discountPercent} %)`, value: est.discount, negative: true } as (typeof rows)[number]);
  if (est.transport > 0) rows.push({ label: opt.showTaxes ? "Transport HT" : "Transport", value: est.transport });
  if (est.fees > 0) rows.push({ label: `Honoraires suivi de chantier (${opt.feesPercent} %)`, value: est.fees });
  if (taxRate > 0) rows.push({ label: `Taxe (${taxRate} %)`, value: est.tax });

  return (
    // Entree dans un champ ne doit pas enregistrer une facture a moitie saisie
    <form onSubmit={submit} onKeyDown={(e) => e.key === "Enter" && e.target instanceof HTMLInputElement && e.preventDefault()}>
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
          <button
            type="button"
            className={btnGhost}
            disabled={busy}
            onClick={() => {
              if (!isEmpty(form) && !confirm("Abandonner cette saisie ? Rien ne sera enregistré.")) return;
              reset();
              router.push("/devis");
            }}
          >
            Abandonner
          </button>
          <button className={btn} disabled={busy || !restored}>
            {busy ? "Enregistrement…" : "Enregistrer la facture proforma"}
          </button>
        </div>
      </div>

      <fieldset disabled={busy || !restored} className="min-w-0">{/* pas de saisie avant que la page soit prete : elle serait effacee */}
      <p className="mb-3 text-center text-xs text-stone-500">Si vous quittez cette page, la facture proforma est enregistrée en brouillon dès qu&apos;elle est complète.</p>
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
      </fieldset>
      <Messages error={error} />
    </form>
  );
}
