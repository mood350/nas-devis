"use client";

import { useState } from "react";
import { COMMON_ARTICLES } from "@/lib/articles";
import { api, errorMessage, money, qs, type Page, type Row } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { CategoryChips } from "@/components/category-chips";
import { PhotoField } from "@/components/photo-field";
import { RefSelect } from "@/components/ref-select";
import { Badge, btn, btnGhost, Card, Field, FormGrid, input, Messages, Pager, Table, Td, Title, Toolbar } from "@/components/ui";

export default function Materiaux() {
  const [page, setPage] = useState(0);
  const [q, setQ] = useState("");
  const [categoryId, setCategoryId] = useState("");
  const [form, setForm] = useState({ reference: "", name: "", categoryId: "", unitId: "", characteristics: "", unitPrice: "" });
  const [error, setError] = useState<string | null>(null);
  const [ok, setOk] = useState<string | null>(null);
  const [photo, setPhoto] = useState<File | null>(null);
  const [photoVersion, setPhotoVersion] = useState(0); // force le rechargement des photos remplacees
  const list = useLoad(() => api<Page<Row>>(`/materials${qs({ page, size: 12, q, categoryId })}`), [page, q, categoryId]);

  function run(fn: () => Promise<unknown>, message: string) {
    setError(null);
    setOk(null);
    fn()
      .then((result) => {
        setOk(typeof result === "string" ? result : message);
        setPhotoVersion((v) => v + 1);
        list.reload();
      })
      .catch((e) => setError(errorMessage(e)));
  }

  /** Envoie la photo d'un article (corps = octets, Content-Type = type de l'image). */
  async function uploadImage(id: unknown, file: File) {
    const res = await fetch(`/api/materials/${id}/image`, { method: "PUT", headers: { "Content-Type": file.type }, body: file });
    if (!res.ok) throw new Error((await res.json().catch(() => null))?.detail ?? `Erreur ${res.status}`);
  }

  function create(e: React.FormEvent) {
    e.preventDefault();
    run(async () => {
      const created = await api<Row>("/materials", {
        body: { ...form, categoryId: Number(form.categoryId), unitId: Number(form.unitId), characteristics: form.characteristics || undefined, unitPrice: form.unitPrice === "" ? undefined : Number(form.unitPrice) },
      });
      // l'article existe déjà : si la photo échoue, il suffit de la rajouter depuis le tableau
      if (photo) await uploadImage(created.id, photo).catch((err) => { throw new Error(`Matériau créé, mais la photo a échoué : ${err.message}`); });
      setPhoto(null);
      setForm({ reference: "", name: "", categoryId: "", unitId: "", characteristics: "", unitPrice: "" });
    }, "Matériau créé.");
  }

  /** Cree les articles courants (sable, ciment, gravier…) absents du catalogue, sans aucun prix. */
  function addCommonArticles() {
    run(async () => {
      const [cats, units, existing] = await Promise.all([
        api<Page<Row>>("/categories?size=100"),
        api<Page<Row>>("/units?size=100"),
        api<Page<Row>>("/materials?q=ESS-&size=100"),
      ]);
      const have = new Set(existing.content.map((m) => m.reference));
      let created = 0;
      for (const a of COMMON_ARTICLES) {
        const cat = cats.content.find((c) => c.name === a.category);
        const unit = units.content.find((u) => u.code === a.unit);
        if (have.has(a.ref) || !cat || !unit) continue;
        await api("/materials", { body: { reference: a.ref, name: a.name, categoryId: cat.id, unitId: unit.id } });
        created++;
      }
      return created ? `${created} article(s) ajouté(s) au catalogue.` : "Les articles courants sont déjà dans le catalogue.";
    }, "");
  }

  /** PUT complet d'un article (le serveur garde le prix si unitPrice est absent). */
  const save = (m: Row, change: Record<string, unknown>) =>
    api(`/materials/${m.id}`, {
      method: "PUT",
      body: { reference: m.reference, name: m.name, categoryId: m.categoryId, unitId: m.unitId, characteristics: m.characteristics, ...change },
    });

  const setPrice = (m: Row, value: string) => {
    if (value === "" || Number(value) === m.unitPrice) return;
    run(() => save(m, { unitPrice: Number(value) }), "Prix mis à jour.");
  };

  function setImage(m: Row, file: File | undefined) {
    if (!file) return;
    run(() => uploadImage(m.id, file), "Photo enregistrée.");
  }

  const toggle = (m: Row) => run(() => save(m, { active: !m.active }), m.active ? "Matériau désactivé." : "Matériau activé.");

  const clearPrice = (m: Row) =>
    confirm(`Retirer le prix de « ${m.name} » ? Les relevés de prix des fournisseurs seront de nouveau utilisés.`) &&
    run(() => api(`/materials/${m.id}/price`, { method: "DELETE" }), "Prix retiré.");

  return (
    <>
      <Title
        sub="Les articles saisis dans une facture proforma sont gardés ici avec leur prix : la prochaine fois, ils sont proposés tout prêts. Si un prix change, modifiez-le ici (ou directement dans la facture proforma)."
        actions={
          <button className={btnGhost} onClick={addCommonArticles}>
            Ajouter les articles courants (sable, ciment, gravier…)
          </button>
        }
      >
        Matériaux
      </Title>
      <Card title="Nouveau matériau">
        <FormGrid onSubmit={create}>
          <Field label="Référence *">
            <input className={input} required value={form.reference} placeholder="CIM-001" onChange={(e) => setForm({ ...form, reference: e.target.value })} />
          </Field>
          <Field label="Nom *">
            <input className={input} required value={form.name} placeholder="Ciment CPJ 42,5 - sac de 50 kg" onChange={(e) => setForm({ ...form, name: e.target.value })} />
          </Field>
          <Field label="Caractéristiques" hint="Ex. « CPJ 42,5 ; sac 50 kg » : comparées aux relevés de prix">
            <input className={input} value={form.characteristics} onChange={(e) => setForm({ ...form, characteristics: e.target.value })} />
          </Field>
          <Field label="Catégorie *">
            <RefSelect path="/categories" label={(r) => String(r.name)} value={form.categoryId} onChange={(v) => setForm({ ...form, categoryId: v })} empty="— choisir —" required />
          </Field>
          <Field label="Unité *">
            <RefSelect path="/units" label={(r) => `${r.code} — ${r.name}`} value={form.unitId} onChange={(v) => setForm({ ...form, unitId: v })} empty="— choisir —" required />
          </Field>
          <Field label="Prix unitaire (FCFA)">
            <input className={input} type="number" step="any" min="0" value={form.unitPrice} onChange={(e) => setForm({ ...form, unitPrice: e.target.value })} />
          </Field>
          <Field label="Photo">
            <PhotoField file={photo} onChange={setPhoto} />
          </Field>
          <div className="flex items-end sm:col-span-3">
            <button className={btn}>Créer le matériau</button>
          </div>
        </FormGrid>
      </Card>
      <Card title="Catalogue">
        <Messages error={error ?? list.error} ok={ok} />
        <Toolbar>
          <input className={`${input} max-w-xs`} placeholder="Rechercher (nom, référence)…" value={q} onChange={(e) => { setQ(e.target.value); setPage(0); }} />
        </Toolbar>
        <CategoryChips value={categoryId} onChange={(id) => { setCategoryId(id); setPage(0); }} />
        {/* sur telephone, chaque article devient une fiche : photo, nom, puis prix et actions dessous */}
        <div className="max-sm:[&_table]:block max-sm:[&_tbody]:block max-sm:[&_thead]:hidden max-sm:[&_tr]:grid max-sm:[&_tr]:grid-cols-[5rem_minmax(0,1fr)_auto] max-sm:[&_input]:min-w-0 max-sm:[&_td]:px-2 max-sm:[&_td:first-child]:row-span-2 max-sm:[&_td:nth-child(2)]:col-span-2 max-sm:[&_td:nth-child(6)]:col-span-2">
        <Table head={["Photo", "Matériau", "Prix unitaire", "Unité", "Statut", ""]}>
          {list.data?.content.map((m) => (
            <tr key={String(m.id)}>
              <Td>
                <label className="block size-14 cursor-pointer overflow-hidden rounded-md border border-stone-200 bg-stone-50 text-center text-[10px] leading-[3.5rem] text-stone-400 hover:border-brand-400" title="Changer la photo">
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  {m.hasImage ? <img src={`/api/materials/${m.id}/image?v=${photoVersion}`} alt={String(m.name)} loading="lazy" className="size-full object-cover" /> : "+ photo"}
                  <input type="file" accept="image/jpeg,image/png,image/webp" className="hidden" onChange={(e) => setImage(m, e.target.files?.[0])} />
                </label>
              </Td>
              <Td>
                <div className="min-w-32 font-medium text-stone-900">{String(m.name)}</div>
                <div className="text-xs text-stone-500">
                  {String(m.reference)} · {String(m.categoryName)}
                </div>
              </Td>
              <Td>
                <input
                  key={`${m.id}-${m.unitPrice}`}
                  className={`${input} min-w-28 text-right`}
                  type="number"
                  step="any"
                  min="0"
                  placeholder="—"
                  defaultValue={m.unitPrice == null ? "" : String(m.unitPrice)}
                  title={m.unitPrice == null ? "Pas de prix : modifiez pour en saisir un" : `${money(Number(m.unitPrice))} FCFA, mis à jour le ${String(m.priceUpdatedOn)}`}
                  onBlur={(e) => setPrice(m, e.target.value)}
                  onKeyDown={(e) => e.key === "Enter" && e.currentTarget.blur()}
                />
                {m.unitPrice != null && (
                  <button type="button" className="mt-1 text-xs text-stone-500 underline hover:text-red-700 pointer-coarse:py-2" onClick={() => clearPrice(m)}>
                    Retirer le prix
                  </button>
                )}
              </Td>
              <Td>{String(m.unitCode)}</Td>
              <Td>{m.active ? <Badge tone="green">actif</Badge> : <Badge tone="red">inactif</Badge>}</Td>
              <Td>
                <button className={btnGhost} onClick={() => toggle(m)}>
                  {m.active ? "Désactiver" : "Activer"}
                </button>
              </Td>
            </tr>
          ))}
        </Table>
        </div>
        <Pager page={list.data} onPage={setPage} />
      </Card>
    </>
  );
}
