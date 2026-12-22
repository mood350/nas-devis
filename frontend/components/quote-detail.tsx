"use client";

import { ArrowLeft, CheckCircle2, FileDown, FileSpreadsheet, FileText, Mail, Pencil, Plus, RefreshCw, Trash2 } from "lucide-react";
import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { Fragment, useEffect, useRef, useState } from "react";
import { api, ApiError, errorMessage, fmtDate, money, type Page, type Quote, type Row } from "@/lib/api";
import { lineTaxCode } from "@/lib/quote-tax";
import { useLoad } from "@/lib/use-load";
import { useSuggestions } from "@/lib/use-articles";
import { applyPatch, ArticleList, cell, emptyLine, LineRow, saveArticles, toLineRequest, type Line, type Patch } from "./line-editor";
import { Block, Paper, Totals, th } from "./paper";
import { Badge, btn, btnDanger, btnGhost, ErrorBox, Field, input, Messages } from "./ui";

const confidence: Record<string, string> = { HIGH: "élevée", MEDIUM: "moyenne", LOW: "faible" };

/** Champs numeriques de l'en-tete, avec leur pas de saisie. */
const numberStep: Record<string, string> = { discountPercent: "any", transportCost: "any", feesPercent: "any", validityDays: "1" };

function headerFields(q: Quote): Record<string, string> {
  return {
    clientName: q.clientName,
    clientAddress: q.clientAddress ?? "",
    projectTitle: q.projectTitle,
    siteLocation: q.siteLocation,
    validityDays: String(q.validityDays),
    discountPercent: String(q.discountPercent),
    transportCost: String(q.transportCost),
    feesPercent: String(q.feesPercent),
    taxCode: "",
    showTaxes: q.showTaxes ? "1" : "",
  };
}

export function QuoteDetail() {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const suggestions = useSuggestions();
  const [quote, setQuote] = useState<Quote | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [ok, setOk] = useState<string | null>(null);
  const [edits, setEdits] = useState<Record<string, string>>({}); // saisies pas encore enregistrees : « idLigne.champ »
  // chaque modification part apres la precedente, avec la version qu'elle a laissee : sinon 409 (quitter un champ puis « Recalculer »)
  const latest = useRef<Quote | null>(null);
  const queue = useRef<Promise<void>>(Promise.resolve());
  const adding = useRef(false); // un double clic ne doit pas ajouter deux lignes
  const [newLine, setNewLine] = useState<Line>(emptyLine());
  const [place, setPlace] = useState({ section: "", block: "" }); // corps de métier et bloc des lignes ajoutées
  const [forfait, setForfait] = useState({ kind: "LABOUR", amount: "" });
  const [header, setHeader] = useState<Record<string, string>>({});
  const [editHeader, setEditHeader] = useState(false);
  // envoi par e-mail : facultatif, le bouton n'existe que si le serveur a un SMTP configure
  const mailStatus = useLoad(() => api<{ enabled: boolean }>("/email-status"), []);
  const [mailOpen, setMailOpen] = useState(false);
  const [mailBusy, setMailBusy] = useState(false);
  const [mail, setMail] = useState({ to: "", docx: false, xlsx: false });
  const taxes = useLoad(() => api<Page<Row>>("/tax-rates?size=100"), []);
  const validTaxes = (taxes.data?.content ?? []).filter((t) => t.validated);

  function show(next: Quote) {
    // une lecture partie avant une modification ne doit pas ramener l'ancienne version
    if (latest.current?.id === next.id && next.version < latest.current.version) return;
    latest.current = next;
    setQuote(next);
  }

  function load() {
    return api<Quote>(`/quotes/${id}`)
      .then((q) => {
        show(q);
        setError(null);
      })
      .catch((e) => setError(errorMessage(e)));
  }
  useEffect(() => {
    load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id]);

  function enqueue(job: (current: Quote) => Promise<void>) {
    setError(null);
    setOk(null);
    queue.current = queue.current.then(async () => {
      try {
        await job(latest.current!);
      } catch (e) {
        setEdits({});
        if (e instanceof ApiError && e.status === 409) {
          await load();
          setError("Cette facture proforma a été modifiée ailleurs (autre onglet ou appareil). Elle vient d'être rechargée : refaites votre modification.");
        } else setError(errorMessage(e));
      }
    });
    return queue.current;
  }

  /** Execute une action qui renvoie le devis mis a jour. */
  function act(fn: (current: Quote, version: string) => Promise<Quote>, message: string | ((next: Quote, before: Quote) => string), after?: () => void) {
    return enqueue(async (before) => {
      const next = await fn(before, `?version=${before.version}`);
      show(next);
      setOk(typeof message === "function" ? message(next, before) : message);
      after?.();
    });
  }

  if (!quote) return <ErrorBox error={error} />;
  const q = quote;
  const draft = q.status === "DRAFT";
  const num = (s: string) => (s === "" ? undefined : Number(s));

  const placement = { section: place.section.trim() || undefined, block: place.block.trim() || undefined };
  const lineById = new Map(q.lines.map((l) => [l.id, l]));
  const trades = [...new Set(q.lines.map((l) => l.section).filter(Boolean))] as string[];
  const blocks = [...new Set(q.lines.map((l) => l.block).filter(Boolean))] as string[];

  function addLine() {
    if (!newLine.designation.trim()) return setError("Indiquez la désignation de la ligne.");
    if (newLine.unitPrice === "" || !(Number(newLine.quantity) > 0) || (newLine.materialId === undefined && !newLine.unit.trim()))
      return setError("Indiquez la quantité, l'unité et le prix unitaire de la nouvelle ligne.");
    if (adding.current) return;
    adding.current = true;
    act(
      async (cur, v) => api<Quote>(`/quotes/${q.id}/lines${v}`, { body: { ...toLineRequest((await saveArticles([newLine]))[0], lineTaxCode(cur)), ...placement } }),
      "Ligne ajoutée.",
      () => setNewLine(emptyLine()),
    ).finally(() => (adding.current = false));
  }

  function addForfait() {
    if (!(Number(forfait.amount) > 0)) return setError("Indiquez le montant du forfait (supérieur à 0).");
    if (adding.current) return;
    adding.current = true;
    act(
      (cur, v) => api<Quote>(`/quotes/${q.id}/lines${v}`, { body: { ...placement, kind: forfait.kind, quantity: Number(forfait.amount), taxCode: lineTaxCode(cur) } }),
      forfait.kind === "LABOUR" ? "Main d'œuvre ajoutée." : "Transport ajouté.",
      () => setForfait({ ...forfait, amount: "" }),
    ).finally(() => (adding.current = false));
  }

  /** Enregistre une quantite, un montant de forfait ou un prix unitaire quand on quitte le champ. */
  function commit(lineId: number, field: "quantity" | "unitPrice", current: number) {
    const key = `${lineId}.${field}`;
    const value = edits[key];
    if (value === undefined) return;
    const forget = () => setEdits((e) => Object.fromEntries(Object.entries(e).filter(([k, v]) => k !== key || v !== value)));
    if (value !== "" && Number(value) === current) return forget();
    if (value === "" || !(field === "quantity" ? Number(value) > 0 : Number(value) >= 0)) {
      forget();
      return setError(field === "quantity" ? "La quantité ou le montant doit être supérieur à 0." : "Indiquez un prix unitaire (0 ou plus).");
    }
    act(
      (_, v) => api<Quote>(`/quotes/${q.id}/lines/${lineId}${v}`, { method: "PUT", body: { [field]: Number(value) } }),
      field === "quantity" ? "Enregistré." : "Prix modifié sur cette facture proforma : « Recalculer les prix » le conservera.",
      forget,
    );
  }

  function editable(lineId: number, field: "quantity" | "unitPrice", current: number) {
    const key = `${lineId}.${field}`;
    return {
      type: "number",
      inputMode: "decimal" as const,
      step: "any",
      min: field === "quantity" ? "0.001" : "0",
      value: edits[key] ?? String(current),
      onChange: (e: React.ChangeEvent<HTMLInputElement>) => setEdits((all) => ({ ...all, [key]: e.target.value })),
      onBlur: () => commit(lineId, field, current),
      onKeyDown: (e: React.KeyboardEvent<HTMLInputElement>) => e.key === "Enter" && e.currentTarget.blur(),
    };
  }

  function reprice() {
    act(
      (_, v) => api<Quote>(`/quotes/${q.id}/reprice${v}`, { method: "POST" }),
      (next, before) =>
        next.totalTtc === before.totalTtc
          ? "Prix vérifiés : le total ne change pas (les prix saisis à la main sont conservés)."
          : `Prix recalculés : total ${money(before.totalTtc)} → ${money(next.totalTtc)}.`,
    );
  }

  function remove() {
    if (!confirm(draft ? "Supprimer ce brouillon ?" : "Supprimer cette facture proforma émise ? Elle sera masquée de la liste (suppression douce).")) return;
    enqueue(async (cur) => {
      await api(`/quotes/${q.id}?version=${cur.version}`, { method: "DELETE" });
      router.push("/devis");
    });
  }

  const rows: { label: string; value: number; negative?: boolean }[] = [{ label: (q.recap.length > 0 ? "SOUS-TOTAL GÉNÉRAL" : "Sous-total") + (q.showTaxes ? " HT" : ""), value: q.subtotal }];
  if (q.discountAmount > 0) rows.push({ label: `Remise (${q.discountPercent} %)`, value: q.discountAmount, negative: true });
  if (q.transportCost > 0) rows.push({ label: q.showTaxes ? "Transport HT" : "Transport", value: q.transportCost });
  if (q.feesAmount > 0) rows.push({ label: `Honoraires suivi de chantier (${q.feesPercent} %)`, value: q.feesAmount });
  if (q.showTaxes && q.taxes.length > 0) rows.push({ label: "Net HT", value: q.netHt }, ...q.taxes.map((t) => ({ label: `${t.label} (${t.rate} %)`, value: t.amount })));
  const c = q.company;

  return (
    <>
      <ArticleList suggestions={suggestions} />
      <div className="top-0 z-10 -mx-4 mb-6 md:sticky flex flex-wrap items-center justify-between gap-3 border-b border-stone-200 bg-[#f4f7fa]/95 px-4 py-3 backdrop-blur sm:-mx-8 sm:px-8">
        <div className="flex flex-wrap items-center gap-3">
          <Link href="/devis" className="inline-flex items-center gap-1 text-sm text-stone-500 hover:text-brand-700">
            <ArrowLeft className="size-4" /> Factures proforma
          </Link>
          <span className="font-semibold text-stone-900">{q.number}</span>
          <Badge tone={draft ? "amber" : "green"}>{draft ? "Brouillon" : "Émis"}</Badge>
          {q.containsDemoPrices && <Badge tone="red">Prix de démonstration — non émissible</Badge>}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <a className={btnGhost} href={`/api/quotes/${q.id}/pdf`} target="_blank">
            <FileText className="size-4" /> PDF
          </a>
          <a className={btnGhost} href={`/api/quotes/${q.id}/docx`}>
            <FileDown className="size-4" /> Word
          </a>
          <a className={btnGhost} href={`/api/quotes/${q.id}/xlsx`}>
            <FileSpreadsheet className="size-4" /> Excel
          </a>
          {mailStatus.data?.enabled && !draft && (
            <button className={btnGhost} onClick={() => setMailOpen(!mailOpen)}>
              <Mail className="size-4" /> Envoyer au client
            </button>
          )}
          <button
            className={btnGhost}
            onClick={() => {
              setHeader(headerFields(q)); // a l'ouverture seulement : les autres actions n'effacent plus ce qu'on est en train de taper
              setEditHeader(!editHeader);
            }}
          >
            <Pencil className="size-4" /> Modifier les infos
          </button>
          <button className={btnGhost} title="Recalcule les prix des articles du catalogue" onClick={reprice}>
            <RefreshCw className="size-4" /> Recalculer les prix
          </button>
          {draft && (
            <button className={btn} onClick={() => confirm("Émettre cette facture proforma ? Elle restera modifiable.") && act((_, v) => api<Quote>(`/quotes/${q.id}/issue${v}`, { method: "POST" }), "Facture proforma émise.")}>
              <CheckCircle2 className="size-4" /> Émettre
            </button>
          )}
          <button className={btnDanger} aria-label="Supprimer la facture proforma" onClick={remove}>
            <Trash2 className="size-3.5" />
          </button>
        </div>
      </div>

      <div className="mx-auto max-w-4xl">
        <Messages error={error} ok={ok} />
        {mailOpen && (
          <form
            className="mb-6 grid gap-4 rounded-xl border border-brand-200 bg-brand-50/50 p-5"
            onSubmit={(e) => {
              e.preventDefault();
              setMailBusy(true);
              setError(null);
              api<void>(`/quotes/${q.id}/email`, {
                body: { to: mail.to.trim(), formats: ["pdf", ...(mail.docx ? ["docx"] : []), ...(mail.xlsx ? ["xlsx"] : [])] },
              })
                .then(() => {
                  setOk(`Facture proforma envoyée à ${mail.to.trim()}.`);
                  setMailOpen(false);
                })
                .catch((err) => setError(errorMessage(err)))
                .finally(() => setMailBusy(false));
            }}
          >
            <Field label="E-mail du client *" hint="Un message court et fixe accompagne le document.">
              <input className={input} type="email" required placeholder="client@exemple.com" value={mail.to} onChange={(e) => setMail({ ...mail, to: e.target.value })} />
            </Field>
            <div className="flex flex-wrap items-center gap-4 text-sm">
              <span className="text-stone-500">Pièces jointes : PDF</span>
              <label className="flex items-center gap-1.5">
                <input type="checkbox" checked={mail.docx} onChange={(e) => setMail({ ...mail, docx: e.target.checked })} /> Word
              </label>
              <label className="flex items-center gap-1.5">
                <input type="checkbox" checked={mail.xlsx} onChange={(e) => setMail({ ...mail, xlsx: e.target.checked })} /> Excel
              </label>
              <button className={`${btn} ml-auto`} disabled={mailBusy}>
                {mailBusy ? "Envoi…" : "Envoyer"}
              </button>
              <button type="button" className={btnGhost} onClick={() => setMailOpen(false)}>
                Annuler
              </button>
            </div>
          </form>
        )}
        {editHeader && (
          <form
            className="mb-6 grid gap-4 rounded-xl border border-brand-200 bg-brand-50/50 p-5 sm:grid-cols-2"
            onSubmit={(e) => {
              e.preventDefault();
              act(
                (_, v) =>
                  api<Quote>(`/quotes/${q.id}${v}`, {
                    method: "PUT",
                    body: {
                      clientName: header.clientName,
                      clientAddress: header.clientAddress,
                      projectTitle: header.projectTitle,
                      siteLocation: header.siteLocation,
                      validityDays: num(header.validityDays),
                      discountPercent: num(header.discountPercent),
                      transportCost: num(header.transportCost),
                      feesPercent: num(header.feesPercent),
                      showTaxes: !!header.showTaxes,
                      taxCode: header.showTaxes && header.taxCode !== "" ? header.taxCode : undefined,
                      transportTaxCode: header.showTaxes && header.taxCode !== "" ? header.taxCode : undefined,
                    },
                  }),
                "Informations modifiées.",
                () => setEditHeader(false),
              );
            }}
          >
            <p className="text-sm text-stone-500 sm:col-span-2">Changer la ville du chantier recalcule les prix du catalogue pour cette ville.</p>
            {(
              [
                ["clientName", "Doit"],
                ["clientAddress", "Adresse du client"],
                ["projectTitle", "Objet de la facture proforma"],
                ["siteLocation", "Ville du chantier"],
                ["discountPercent", "Remise (%)"],
                ["transportCost", "Transport global"],
                ["feesPercent", "Honoraires de suivi (%)"],
                ["validityDays", "Validité (jours)"],
              ] as const
            ).map(([k, label]) => (
              <Field key={k} label={k === "transportCost" && header.showTaxes ? `${label} (HT)` : label}>
                <input className={input} type={numberStep[k] && "number"} step={numberStep[k]} min={numberStep[k] && "0"} required={!!numberStep[k]} value={header[k] ?? ""} onChange={(e) => setHeader({ ...header, [k]: e.target.value })} />
              </Field>
            ))}
            <label className="flex items-center gap-2 text-sm sm:col-span-2">
              <input type="checkbox" checked={!!header.showTaxes} onChange={(e) => setHeader({ ...header, showTaxes: e.target.checked ? "1" : "" })} />
              Afficher HT / TTC et appliquer une taxe (décoché : aucun terme HT, TTC ou taxe ; les taxes existantes sont retirées)
            </label>
            {header.showTaxes && (
              <Field label="Appliquer cette taxe à toutes les lignes" hint={validTaxes.length === 0 ? "Aucun taux validé : voir la page Taxes" : "Laisser « Inchangée » pour ne rien modifier"}>
                <select className={input} value={header.taxCode} onChange={(e) => setHeader({ ...header, taxCode: e.target.value })}>
                  <option value="">Inchangée</option>
                  {validTaxes.map((t) => (
                    <option key={String(t.code)} value={String(t.code)}>
                      {String(t.label)} ({String(t.ratePercent)} %)
                    </option>
                  ))}
                </select>
              </Field>
            )}
            <div className="flex items-end gap-2">
              <button className={btn}>Enregistrer</button>
              <button type="button" className={btnGhost} onClick={() => setEditHeader(false)}>
                Annuler
              </button>
            </div>
          </form>
        )}

        <Paper>
          <div className="mb-8 flex flex-wrap items-start justify-between gap-6">
            <img src="/logo.png" alt={c.name} className="h-12 w-auto" />
            <div className="ml-auto text-right">
              <h1 className="text-2xl font-bold tracking-tight text-stone-900 sm:text-3xl">FACTURE PROFORMA</h1>
              <div className="text-sm font-medium text-stone-700">{q.number}</div>
              <div className="mt-1 text-xs text-stone-500">Établi le {fmtDate(q.issueDate)}</div>
              <div className="text-xs text-stone-500">Valable jusqu&apos;au {fmtDate(q.validUntil)}</div>
            </div>
          </div>

          <div className="mb-8 grid gap-4 sm:grid-cols-2">
            <Block title="Doit">
              <div className="text-sm font-semibold text-stone-900">{q.clientName}</div>
              {q.clientAddress && <div className="text-sm text-stone-500">{q.clientAddress}</div>}
            </Block>
            <Block title="Chantier">
              <div className="text-sm font-semibold text-stone-900">{q.projectTitle}</div>
              <div className="text-sm text-stone-500">{q.siteLocation}</div>
            </Block>
          </div>

          <div className="mb-3 rounded-lg border border-brand-800/30 px-3 py-2 text-center text-sm font-bold text-brand-800">
            FACTURE PROFORMA QUANTITATIVE ET ESTIMATIVE - {q.projectTitle.toUpperCase()}
          </div>
          <datalist id="trades">
            {trades.map((t) => (
              <option key={t} value={t} />
            ))}
          </datalist>
          <datalist id="blocks">
            {blocks.map((t) => (
              <option key={t} value={t} />
            ))}
          </datalist>
          <p className="mb-2 text-xs text-stone-500">Touchez une quantité, un montant ou un prix pour le modifier : c&apos;est enregistré dès que vous quittez le champ.</p>
          <div className="@container overflow-x-auto">
            <table className="w-full @max-2xl:block">
              <thead className="border-b border-stone-200 @max-2xl:hidden">
                <tr>
                  <th className={th}>N°</th>
                  <th className={th}>Désignation</th>
                  <th className={`${th} text-right`}>Qté</th>
                  <th className={th}>Unité</th>
                  <th className={`${th} text-right`}>Prix unitaire</th>
                  <th className={`${th} text-right`}>Total F CFA</th>
                  <th />
                </tr>
              </thead>
              <tbody className="divide-y divide-stone-100 @max-2xl:block">
                {q.trades.map((t) => (
                  <Fragment key={`${t.numeral}-${t.title}`}>
                    {t.title && (
                      <tr className="bg-[#f6efe7] @max-2xl:flex">
                        <td className="px-2 py-2 text-sm font-bold text-stone-900">{t.numeral}.</td>
                        <td colSpan={6} className="px-2 py-2 text-sm font-bold uppercase text-stone-900">
                          {t.title}
                        </td>
                      </tr>
                    )}
                    {t.rows.map((r) => {
                      const l = r.lineId == null ? undefined : lineById.get(r.lineId);
                      const remove = r.lineId != null && (
                        <button
                          className={btnDanger}
                          aria-label="Retirer la ligne"
                          onClick={() => confirm(`Retirer la ligne « ${r.label} » ?`) && act((_, v) => api<Quote>(`/quotes/${q.id}/lines/${r.lineId}${v}`, { method: "DELETE" }), "Ligne retirée.")}
                        >
                          <Trash2 className="size-3.5" />
                        </button>
                      );
                      if (r.kind === "BLOCK_TITLE")
                        return (
                          <tr key={r.number} className="bg-brand-50 @max-2xl:flex">
                            <td className="px-2 py-2 text-sm text-stone-500">{r.number}</td>
                            <td colSpan={6} className="px-2 py-2 text-sm font-semibold text-brand-800">
                              {r.label}
                            </td>
                          </tr>
                        );
                      if (r.kind === "PURCHASES" || r.kind === "SUBTOTAL")
                        return (
                          <tr key={r.number} className={`@max-2xl:flex ${r.kind === "SUBTOTAL" ? "bg-brand-50 font-bold" : "italic text-stone-500"}`}>
                            <td className="px-2 py-2 text-sm">{r.number}</td>
                            <td colSpan={4} className="px-2 py-2 text-sm @max-2xl:flex-1">
                              {r.label}
                            </td>
                            <td className="px-2 py-2 text-right text-sm tabular-nums">{money(r.total)}</td>
                            <td className="@max-2xl:hidden" />
                          </tr>
                        );
                      if (r.kind === "TRANSPORT" || r.kind === "LABOUR")
                        return (
                          <tr key={r.number} className="align-top @max-2xl:flex">
                            <td className="px-2 py-2.5 text-sm text-stone-400">{r.number}</td>
                            <td colSpan={3} className="px-2 py-2.5 text-sm text-stone-900 @max-2xl:flex-1">
                              {r.label}
                            </td>
                            <td className="px-1 py-1.5 text-right text-xs text-stone-500 @max-2xl:hidden">montant</td>
                            <td className="w-36 px-1 py-1.5 @max-2xl:w-28 @max-2xl:shrink-0">
                              <input aria-label={`Montant : ${r.label}`} className={`${cell} @2xl:min-w-28 text-right`} {...editable(r.lineId!, "quantity", r.total ?? 0)} />
                            </td>
                            <td className="w-12 px-1 py-1.5 text-right @max-2xl:shrink-0">{remove}</td>
                          </tr>
                        );
                      return (
                        <tr key={r.number} className="align-top @max-2xl:grid @max-2xl:grid-cols-[2rem_5rem_2.5rem_1fr_3rem]">
                          <td className="px-2 py-2.5 text-sm text-stone-400">{r.number}</td>
                          <td className="px-2 py-2.5 text-sm @max-2xl:col-span-3">
                            <div className="font-medium text-stone-900">{r.label}</div>
                            {l && (l.priceSource === "CATALOG" || l.priceSource === "ARTICLE" || l.demoPrice) && (
                              <div className="text-xs text-stone-500" title={l.priceBasis ?? ""}>
                                {l.priceSource === "ARTICLE" && "Prix de l'article du catalogue"}
                                {l.priceSource === "CATALOG" && `Prix du catalogue${l.priceConfidence ? ` · confiance ${confidence[l.priceConfidence] ?? l.priceConfidence}` : ""}`}
                                {l.demoPrice && <span className="ml-1 font-semibold text-red-600">démo</span>}
                              </div>
                            )}
                          </td>
                          <td className="w-28 px-1 py-1.5 text-right text-sm tabular-nums @max-2xl:col-start-2 @max-2xl:row-start-2 @max-2xl:w-auto">
                            <input aria-label={`Quantité : ${r.label}`} className={`${cell} @2xl:min-w-16 text-right`} {...editable(r.lineId!, "quantity", r.quantity ?? 0)} />
                          </td>
                          <td className="px-2 py-2.5 text-sm text-stone-500 @max-2xl:col-start-3 @max-2xl:row-start-2 @max-2xl:px-0">{r.unit}</td>
                          <td className="w-32 px-1 py-1.5 text-sm @max-2xl:col-start-4 @max-2xl:col-span-2 @max-2xl:row-start-2 @max-2xl:flex @max-2xl:w-auto @max-2xl:items-center @max-2xl:gap-1 @max-2xl:text-stone-500 @max-2xl:before:content-['×']">
                            <input aria-label={`Prix unitaire : ${r.label}`} className={`${cell} @2xl:min-w-28 @max-2xl:max-w-40 text-right tabular-nums`} {...editable(r.lineId!, "unitPrice", r.unitPrice ?? 0)} />
                          </td>
                          <td className="px-2 py-2.5 text-right text-sm font-medium tabular-nums text-stone-900 @max-2xl:col-start-2 @max-2xl:col-span-4 @max-2xl:row-start-3 @max-2xl:whitespace-nowrap">{money(r.total)}</td>
                          <td className="w-12 px-1 py-1.5 text-right @max-2xl:col-start-5 @max-2xl:row-start-1 @max-2xl:w-auto">{remove}</td>
                        </tr>
                      );
                    })}
                  </Fragment>
                ))}
                <tr className="bg-stone-50 @max-2xl:block">
                  <td colSpan={7} className="@max-2xl:block px-2 pb-1 pt-3 text-xs font-semibold uppercase tracking-wide text-stone-500">
                    Ajouter à un corps de métier
                  </td>
                </tr>
                <tr className="bg-stone-50 @max-2xl:block">
                  <td colSpan={7} className="@max-2xl:block px-2 pb-2">
                    <div className="grid gap-3 sm:grid-cols-2">
                      <input className={input} list="trades" placeholder="Corps de métier (ex. Électricité)" value={place.section} onChange={(e) => setPlace({ ...place, section: e.target.value })} />
                      <input className={input} list="blocks" placeholder="Sous-titre du bloc (facultatif)" value={place.block} onChange={(e) => setPlace({ ...place, block: e.target.value })} />
                    </div>
                  </td>
                </tr>
                <LineRow
                  index={q.lines.length}
                  line={newLine}
                  site={q.siteLocation}
                  suggestions={suggestions}
                  onPatch={(p: Patch) => setNewLine((l) => applyPatch(l, p))}
                  onEnter={addLine}
                  action={
                    <button type="button" className={`${btn} @max-2xl:px-2`} aria-label="Ajouter la ligne" onClick={addLine}>
                      <Plus className="size-4" />
                    </button>
                  }
                />
                <tr className="bg-stone-50 @max-2xl:block">
                  <td colSpan={7} className="@max-2xl:block px-2 py-2">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-xs text-stone-500">Forfait du bloc :</span>
                      <select className={`${input} max-w-44`} value={forfait.kind} onChange={(e) => setForfait({ ...forfait, kind: e.target.value })}>
                        <option value="LABOUR">Main d&apos;œuvre</option>
                        <option value="TRANSPORT">Transport</option>
                      </select>
                      <input className={`${input} max-w-40 text-right`} type="number" min="0" step="any" placeholder="Montant (FCFA)" value={forfait.amount} onChange={(e) => setForfait({ ...forfait, amount: e.target.value })} onKeyDown={(e) => e.key === "Enter" && addForfait()} />
                      <button type="button" className={btnGhost} onClick={addForfait}>
                        <Plus className="size-4" /> Ajouter le forfait
                      </button>
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <div className="mt-8">
            <Totals rows={rows} total={q.totalTtc} label={q.showTaxes ? "Total TTC" : "TOTAL GÉNÉRAL"} />
            {q.showTaxes && q.taxes.length === 0 && <p className="mt-2 text-right text-xs text-stone-500">Aucune taxe appliquée.</p>}
            <p className="mt-4 text-sm italic text-stone-600">
              Arrêtée la présente facture proforma à la somme de : <b>{q.totalInWords}</b>.
            </p>
          </div>

          {q.recap.length > 0 && (
            <div className="mt-8 max-w-md">
              <h2 className="mb-2 text-sm font-bold uppercase tracking-wide text-stone-700">Récapitulatif</h2>
              <table className="w-full text-sm">
                <thead>
                  <tr className="bg-brand-800 text-left text-xs uppercase tracking-wide text-white">
                    <th className="px-2 py-1.5">N°</th>
                    <th className="px-2 py-1.5">Corps de métier</th>
                    <th className="px-2 py-1.5 text-right">Total F CFA</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-stone-100 border border-stone-200">
                  {q.recap.map((r) => (
                    <tr key={r.number}>
                      <td className="px-2 py-1.5 text-stone-500">{r.number}</td>
                      <td className="px-2 py-1.5">{r.title}</td>
                      <td className="px-2 py-1.5 text-right tabular-nums">{money(r.total)}</td>
                    </tr>
                  ))}
                  {q.recapTotal != null && (
                    <tr className="bg-brand-50 font-bold">
                      <td />
                      <td className="px-2 py-1.5">TOTAL</td>
                      <td className="px-2 py-1.5 text-right tabular-nums">{money(q.recapTotal)}</td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          )}
          {c.payment && (
            <div className="mt-6 whitespace-pre-line rounded-lg border border-stone-200 p-4 text-sm">
              <div className="mb-1 font-semibold text-stone-700">Conditions de règlement</div>
              {c.payment}
            </div>
          )}
          <p className="mt-6 text-xs text-stone-500">
            Facture proforma établie à titre d&apos;estimation : elle n&apos;est pas contractuelle et ne vaut pas facture définitive. Prix figés à la date d&apos;établissement. Montants en francs CFA (XOF).
          </p>
          <p className="mt-1 text-center text-[11px] text-stone-500">
            {[c.address, c.phone && `Tél : ${c.phone}`, c.email, c.website, c.nif && `NIF : ${c.nif}`, c.rccm && `RCCM : ${c.rccm}`].filter(Boolean).join(" - ")}
          </p>
        </Paper>

        <div className="mt-4 text-xs text-stone-500">
          Historique :{" "}
          {q.history.map((h, i) => (
            <span key={i}>
              {i > 0 && " · "}
              {h.from ? `${h.to === "ISSUED" ? "émis" : "brouillon"}` : "créé"} le {fmtDate(h.at)}
            </span>
          ))}
        </div>
      </div>
    </>
  );
}
