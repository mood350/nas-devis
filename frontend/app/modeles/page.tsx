"use client";

import { useRouter } from "next/navigation";
import { useState } from "react";
import { api, errorMessage, qs, type Page, type Quote } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { RefSelect } from "@/components/ref-select";
import { btn, btnDanger, btnGhost, Card, ErrorBox, Field, input, Ok, Pager, Table, Td, Title } from "@/components/ui";

type Template = { id: number; name: string; description: string | null; items: { materialId: number; quantity: number }[] };
type Item = { materialId: string; quantity: string };

export default function Modeles() {
  const router = useRouter();
  const [page, setPage] = useState(0);
  const [form, setForm] = useState({ name: "", description: "" });
  const [items, setItems] = useState<Item[]>([{ materialId: "", quantity: "1" }]);
  const [use, setUse] = useState<number | null>(null);
  const [client, setClient] = useState({ clientName: "", projectTitle: "", siteLocation: "" });
  const [error, setError] = useState<string | null>(null);
  const [ok, setOk] = useState<string | null>(null);
  const list = useLoad(() => api<Page<Template>>(`/quote-templates${qs({ page, size: 10 })}`), [page]);

  function run(fn: () => Promise<unknown>, message: string) {
    setError(null);
    setOk(null);
    fn()
      .then(() => {
        setOk(message);
        list.reload();
      })
      .catch((e) => setError(errorMessage(e)));
  }

  function create(e: React.FormEvent) {
    e.preventDefault();
    run(async () => {
      await api("/quote-templates", {
        body: { name: form.name, description: form.description || undefined, items: items.map((i) => ({ materialId: Number(i.materialId), quantity: Number(i.quantity) })) },
      });
      setForm({ name: "", description: "" });
      setItems([{ materialId: "", quantity: "1" }]);
    }, "Modèle créé.");
  }

  function instantiate(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    api<Quote>(`/quote-templates/${use}/quotes`, { body: client })
      .then((q) => router.push(`/devis/${q.id}`))
      .catch((err) => setError(errorMessage(err)));
  }

  return (
    <>
      <Title sub="Un modèle est une liste (matériau, quantité) transformée en facture proforma aux prix du jour.">Modèles de facture proforma</Title>
      <Card title="Nouveau modèle">
        <form onSubmit={create}>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <Field label="Nom *">
              <input className={input} required value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} />
            </Field>
            <Field label="Description">
              <input className={input} value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} />
            </Field>
          </div>
          {items.map((it, i) => (
            <div key={i} className="mt-3 grid grid-cols-1 gap-3 sm:grid-cols-4">
              <Field label="Matériau *">
                <RefSelect path="/materials" label={(r) => `${r.reference} — ${r.name}`} value={it.materialId} onChange={(v) => setItems(items.map((x, j) => (j === i ? { ...x, materialId: v } : x)))} empty="— choisir —" required />
              </Field>
              <Field label="Quantité *">
                <input className={input} type="number" step="any" min="0.001" required value={it.quantity} onChange={(e) => setItems(items.map((x, j) => (j === i ? { ...x, quantity: e.target.value } : x)))} />
              </Field>
              {items.length > 1 && (
                <div className="flex items-end">
                  <button type="button" className={btnDanger} onClick={() => setItems(items.filter((_, j) => j !== i))}>
                    Retirer
                  </button>
                </div>
              )}
            </div>
          ))}
          <div className="mt-3 flex gap-2">
            <button type="button" className={btnGhost} onClick={() => setItems([...items, { materialId: "", quantity: "1" }])}>
              + Ajouter un matériau
            </button>
            <button className={btn}>Créer le modèle</button>
          </div>
        </form>
      </Card>
      <Card title="Modèles">
        <ErrorBox error={error ?? list.error} />
        <Ok message={ok} />
        <Table head={["ID", "Nom", "Description", "Matériaux", ""]}>
          {list.data?.content.map((t) => (
            <tr key={t.id}>
              <Td>{t.id}</Td>
              <Td>{t.name}</Td>
              <Td>{t.description}</Td>
              <Td>{t.items.map((i) => `#${i.materialId} × ${i.quantity}`).join(", ")}</Td>
              <Td>
                <div className="flex gap-2">
                  <button className={btnGhost} onClick={() => setUse(use === t.id ? null : t.id)}>
                    Créer une facture proforma
                  </button>
                  <button className={btnDanger} onClick={() => confirm("Supprimer ce modèle ?") && run(() => api(`/quote-templates/${t.id}`, { method: "DELETE" }), "Modèle supprimé.")}>
                    Supprimer
                  </button>
                </div>
              </Td>
            </tr>
          ))}
        </Table>
        <Pager page={list.data} onPage={setPage} />
        {use !== null && (
          <form onSubmit={instantiate} className="mt-4 grid grid-cols-1 gap-3 rounded border border-brand-300 bg-brand-50 p-3 sm:grid-cols-4">
            <p className="text-sm font-medium sm:col-span-4">Facture proforma depuis le modèle n° {use}</p>
            <Field label="Doit *">
              <input className={input} required value={client.clientName} onChange={(e) => setClient({ ...client, clientName: e.target.value })} />
            </Field>
            <Field label="Projet *">
              <input className={input} required value={client.projectTitle} onChange={(e) => setClient({ ...client, projectTitle: e.target.value })} />
            </Field>
            <Field label="Chantier (localité) *">
              <input className={input} required value={client.siteLocation} onChange={(e) => setClient({ ...client, siteLocation: e.target.value })} />
            </Field>
            <div className="flex items-end">
              <button className={btn}>Créer</button>
            </div>
          </form>
        )}
      </Card>
    </>
  );
}
