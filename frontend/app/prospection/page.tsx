"use client";

import { ExternalLink, MapPin, RefreshCw, Search } from "lucide-react";
import { useEffect, useState } from "react";
import { api, errorMessage, fmtDate, money, type ProspectResult } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { Badge, btn, btnGhost, Card, Empty, ErrorBox, Field, input, Title } from "@/components/ui";

const DEFAULT_CATEGORIES = ["appartements", "villas", "chambres"];
const RADIUS = [1, 2, 5, 10, 20, 50];

type Progress = { step: string; done: number; total: number };

/** Montre que la recherche tourne : temps ecoule, etape en cours, et alerte si le serveur ne repond plus. */
function Running({ sites }: { sites: boolean }) {
  const [seconds, setSeconds] = useState(0);
  const [progress, setProgress] = useState<Progress | null>(null);
  const [silent, setSilent] = useState(false);

  useEffect(() => {
    let now = 0;
    let answeredAt = 0;
    const timer = setInterval(() => {
      setSeconds(++now);
      if (!sites) return;
      setSilent(now - answeredAt > 5);
      api<Progress | null>("/prospection/progress")
        .then((p) => {
          answeredAt = now;
          setProgress(p);
        })
        .catch(() => {}); // sans reponse, `silent` passe a vrai au bout de 5 s
    }, 1000);
    return () => clearInterval(timer);
  }, [sites]);

  const step = progress?.step ?? "Localisation et classement des annonces autour du centre…";
  const percent = progress && Math.max(5, Math.round((100 * progress.done) / progress.total));

  return (
    <div className="sm:col-span-3">
      <div
        role="progressbar"
        aria-label="Recherche en cours"
        aria-valuenow={percent ?? undefined}
        className="h-2 overflow-hidden rounded-full bg-stone-100"
      >
        <div
          className={`h-full rounded-full bg-brand-600 transition-all ${percent ? "" : "animate-pulse motion-reduce:animate-none"}`}
          style={{ width: `${percent ?? 100}%` }}
        />
      </div>
      <p className="mt-1.5 flex justify-between gap-3 text-xs text-stone-500">
        <span aria-live="polite" className={silent ? "text-red-700" : ""}>
          {silent ? "Le serveur ne répond plus : vérifiez qu'il tourne toujours." : step}
        </span>
        <span className="shrink-0 tabular-nums">{seconds} s</span>
      </p>
    </div>
  );
}

export default function Prospection() {
  const categories = useLoad(() => api<{ slug: string; label: string }[]>("/prospection/categories"), []);
  const [form, setForm] = useState({ locality: "", radiusKm: "5", offer: "LOCATION" });
  const [chosen, setChosen] = useState<string[]>(DEFAULT_CATEGORIES);
  const [result, setResult] = useState<ProspectResult | null>(null);
  const [busy, setBusy] = useState<"" | "base" | "sites">("");
  const [error, setError] = useState<string | null>(null);

  function run(refresh: boolean) {
    if (!form.locality.trim()) return setError("Indiquez la localité ou le quartier du centre.");
    setBusy(refresh ? "sites" : "base");
    setError(null);
    api<ProspectResult>("/prospection/search", {
      body: { locality: form.locality.trim(), radiusKm: Number(form.radiusKm), categories: chosen, offer: form.offer || undefined, refresh },
    })
      .then(setResult)
      .catch((e) => setError(errorMessage(e)))
      .finally(() => setBusy(""));
  }

  const toggle = (slug: string) => setChosen((c) => (c.includes(slug) ? c.filter((x) => x !== slug) : [...c, slug]));

  return (
    <>
      <Title sub="Recueille les annonces de maisons, appartements… sur des sites tiers, autour d'une localité.">Prospection</Title>
      <Card>
        <form
          className="grid gap-4 sm:grid-cols-3"
          onSubmit={(e) => {
            e.preventDefault();
            run(false);
          }}
        >
          <Field label="Localité ou quartier du centre *">
            <input className={input} placeholder="Kégué, Adidogomé, Agoè…" value={form.locality} onChange={(e) => setForm({ ...form, locality: e.target.value })} />
          </Field>
          <Field label="Périmètre autour du centre">
            <select className={input} value={form.radiusKm} onChange={(e) => setForm({ ...form, radiusKm: e.target.value })}>
              {RADIUS.map((r) => (
                <option key={r} value={r}>
                  {r} km
                </option>
              ))}
            </select>
          </Field>
          <Field label="Offre">
            <select className={input} value={form.offer} onChange={(e) => setForm({ ...form, offer: e.target.value })}>
              <option value="LOCATION">À louer</option>
              <option value="VENTE">À vendre</option>
              <option value="">Toutes</option>
            </select>
          </Field>
          <div className="flex flex-wrap gap-2 sm:col-span-3">
            {categories.data?.map((c) => (
              <button
                type="button"
                key={c.slug}
                onClick={() => toggle(c.slug)}
                className={`rounded-full border px-3 py-1 text-sm ${chosen.includes(c.slug) ? "border-brand-700 bg-brand-700 text-white" : "border-stone-300 text-stone-600"}`}
              >
                {c.label}
              </button>
            ))}
          </div>
          {busy !== "" && <Running sites={busy === "sites"} />}
          <div className="flex flex-wrap items-center gap-2 sm:col-span-3">
            <button className={btn} disabled={busy !== ""}>
              <Search className="size-4" /> {busy === "base" ? "Recherche…" : "Chercher dans les annonces gardées"}
            </button>
            <button type="button" className={btnGhost} disabled={busy !== ""} onClick={() => run(true)}>
              <RefreshCw className={`size-4 ${busy === "sites" ? "animate-spin motion-reduce:animate-none" : ""}`} /> {busy === "sites" ? "Lecture des sites en cours (jusqu'à 1-2 min)…" : "Actualiser depuis les sites"}
            </button>
            <span className="text-xs text-stone-400">Le quartier est lu dans le texte de chaque annonce (les sites ne donnent que la ville) : le périmètre est donc approximatif.</span>
          </div>
        </form>
      </Card>
      <div className="mt-4">
        <ErrorBox error={error} />
      </div>

      {result && (
        <div className="mt-6">
          <p className="mb-3 text-sm text-stone-500">
            Centre : <b className="text-stone-700">{result.centerLabel}</b> — {result.hits.length} annonce(s) dans le périmètre
            {(result.scanned > 0 || result.added > 0) && ` · lecture : ${result.scanned} annonces vues, ${result.added} nouvelles gardées`}
            {result.unlocated > 0 && ` · ${result.unlocated} annonces gardées ne citent aucun quartier de ce périmètre`}
          </p>
          {result.errors.length > 0 && <ErrorBox error={`Certains sites n'ont pas répondu : ${result.errors.join(" | ")}`} />}
          {result.hits.length === 0 ? (
            <Empty>Aucune annonce gardée dans ce périmètre. Essayez « Actualiser depuis les sites » ou élargissez le périmètre.</Empty>
          ) : (
            <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {result.hits.map((h) => (
                <a key={h.id} href={h.url} target="_blank" rel="noopener noreferrer" className="overflow-hidden rounded-lg border border-stone-200 bg-white transition-colors hover:border-stone-300">
                  {h.imageUrl ? (
                    // eslint-disable-next-line @next/next/no-img-element
                    <img src={h.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" className="h-40 w-full object-cover" />
                  ) : (
                    <div className="h-40 bg-stone-100" />
                  )}
                  <div className="space-y-1 p-3">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <Badge>{h.source}</Badge>
                      {h.offer && <Badge tone={h.offer === "LOCATION" ? "green" : "amber"}>{h.offer === "LOCATION" ? "À louer" : "À vendre"}</Badge>}
                    </div>
                    <div className="line-clamp-2 text-sm font-semibold text-stone-900">{h.title}</div>
                    <div className="text-sm font-semibold text-brand-800">{h.price != null ? `${money(h.price)} FCFA${h.pricePeriod ? ` / ${h.pricePeriod}` : ""}` : "Prix non indiqué"}</div>
                    <div className="flex items-center justify-between text-xs text-stone-500">
                      <span className="inline-flex items-center gap-1">
                        <MapPin className="size-3.5" /> {h.matchedPlace ? `Quartier cité : ${h.matchedPlace}` : (h.location || "position du site")} · {h.distanceKm} km
                      </span>
                      <span className="inline-flex items-center gap-1">
                        vu le {fmtDate(h.scrapedAt)} <ExternalLink className="size-3.5" />
                      </span>
                    </div>
                  </div>
                </a>
              ))}
            </div>
          )}
        </div>
      )}
    </>
  );
}
