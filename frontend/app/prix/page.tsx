"use client";

import { useState } from "react";
import { api, errorMessage, fmtDate, money, qs, type Page, type Row } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { RefSelect } from "@/components/ref-select";
import { Badge, btn, btnGhost, Card, ErrorBox, Field, FormGrid, input, Ok, Pager, Table, Td, Title, Toolbar } from "@/components/ui";

type Resolution = {
  status: "OK" | "PRICE_UNAVAILABLE";
  price: number | null;
  confidence: string | null;
  observationsUsed: number;
  distinctSuppliers: number;
  demo: boolean;
  usedObservationIds: number[];
  excluded: { observationId: number; reason: string }[];
  explanation: string;
};

const materialLabel = (r: Row) => `${r.reference} — ${r.name}`;

function ResolutionTool() {
  const [materialId, setMaterialId] = useState("");
  const [locality, setLocality] = useState("");
  const [sourceType, setSourceType] = useState("COMMERCIAL");
  const [result, setResult] = useState<Resolution | null>(null);
  const [error, setError] = useState<string | null>(null);

  function go(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setResult(null);
    api<Resolution>(`/materials/${materialId}/price-resolution${qs({ locality, sourceType })}`)
      .then(setResult)
      .catch((err) => setError(errorMessage(err)));
  }

  return (
    <Card title="Tester la résolution d'un prix">
      <form onSubmit={go} className="grid grid-cols-1 gap-3 sm:grid-cols-4">
        <Field label="Matériau *">
          <RefSelect path="/materials" label={materialLabel} value={materialId} onChange={setMaterialId} empty="— choisir —" required />
        </Field>
        <Field label="Localité (chantier) *">
          <input className={input} required value={locality} placeholder="Lomé" onChange={(e) => setLocality(e.target.value)} />
        </Field>
        <Field label="Type de source">
          <select className={input} value={sourceType} onChange={(e) => setSourceType(e.target.value)}>
            <option>COMMERCIAL</option>
            <option>ADMINISTRATIVE_REFERENCE</option>
          </select>
        </Field>
        <div className="flex items-end">
          <button className={btn}>Résoudre</button>
        </div>
      </form>
      <ErrorBox error={error} />
      {result && (
        <div className="mt-3 text-sm">
          <p>
            {result.status === "OK" ? <Badge tone="green">OK</Badge> : <Badge tone="red">PRICE_UNAVAILABLE</Badge>}{" "}
            {result.price != null && <strong className="text-lg">{money(result.price)}</strong>}{" "}
            {result.confidence && <Badge tone={result.confidence === "HIGH" ? "green" : result.confidence === "MEDIUM" ? "amber" : "gray"}>{result.confidence}</Badge>}{" "}
            {result.demo && <Badge tone="amber">DÉMO</Badge>}
          </p>
          <p className="mt-1">{result.explanation}</p>
          <p className="mt-1 text-stone-500">
            Relevés retenus : {result.usedObservationIds.join(", ") || "aucun"} · fournisseurs distincts : {result.distinctSuppliers}
          </p>
          {result.excluded.length > 0 && (
            <ul className="mt-1 list-disc pl-5 text-stone-600">
              {result.excluded.map((x) => (
                <li key={x.observationId}>
                  relevé {x.observationId} exclu : <code>{x.reason}</code>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </Card>
  );
}

const emptyForm = {
  materialId: "",
  supplierId: "",
  locality: "",
  saleUnitId: "",
  unitPrice: "",
  observedOn: "",
  sourceType: "COMMERCIAL",
  characteristics: "",
  sourceReference: "",
};

export default function Prix() {
  const [form, setForm] = useState(emptyForm);
  const [autoValidate, setAutoValidate] = useState(true);
  const [page, setPage] = useState(0);
  const [filterMaterial, setFilterMaterial] = useState("");
  const [filterStatus, setFilterStatus] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [ok, setOk] = useState<string | null>(null);
  const list = useLoad(
    () => api<Page<Row>>(`/price-observations${qs({ page, size: 10, materialId: filterMaterial, status: filterStatus })}`),
    [page, filterMaterial, filterStatus],
  );
  const materials = useLoad(() => api<Page<Row>>("/materials?size=100"), []);
  const suppliers = useLoad(() => api<Page<Row>>("/suppliers?size=100"), []);
  const nameOf = (l: typeof materials.data, id: unknown, key: string) => String(l?.content.find((r) => r.id === id)?.[key] ?? id ?? "");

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
      const created = await api<Row>("/price-observations", {
        body: {
          materialId: Number(form.materialId),
          supplierId: form.supplierId ? Number(form.supplierId) : undefined,
          locality: form.locality,
          saleUnitId: form.saleUnitId ? Number(form.saleUnitId) : undefined,
          unitPrice: Number(form.unitPrice),
          observedOn: form.observedOn || undefined,
          sourceType: form.sourceType,
          characteristics: form.characteristics || undefined,
          sourceReference: form.sourceReference || undefined,
        },
      });
      if (autoValidate) await api(`/price-observations/${created.id}/validate`, { method: "POST" });
    }, autoValidate ? "Relevé créé et validé." : "Relevé créé (en attente de validation).");
  }

  const set = (k: keyof typeof emptyForm) => (v: string) => setForm({ ...form, [k]: v });

  return (
    <>
      <Title sub="Un prix est la médiane des relevés validés de la même ville, aux mêmes caractéristiques, de moins de 90 jours (2 relevés minimum).">Prix</Title>
      <ResolutionTool />
      <Card title="Nouveau relevé de prix">
        <FormGrid onSubmit={create}>
          <Field label="Matériau *">
            <RefSelect path="/materials" label={materialLabel} value={form.materialId} onChange={set("materialId")} empty="— choisir —" required />
          </Field>
          <Field label="Fournisseur" hint="Obligatoire pour COMMERCIAL">
            <RefSelect path="/suppliers" label={(r) => String(r.name)} value={form.supplierId} onChange={set("supplierId")} empty="— aucun —" />
          </Field>
          <Field label="Localité *">
            <input className={input} required value={form.locality} placeholder="Lomé" onChange={(e) => set("locality")(e.target.value)} />
          </Field>
          <Field label="Prix unitaire *">
            <input className={input} type="number" step="any" min="0" required value={form.unitPrice} onChange={(e) => set("unitPrice")(e.target.value)} />
          </Field>
          <Field label="Unité de vente" hint="Par défaut : unité du matériau">
            <RefSelect path="/units" label={(r) => `${r.code} — ${r.name}`} value={form.saleUnitId} onChange={set("saleUnitId")} empty="— unité du matériau —" />
          </Field>
          <Field label="Date d'observation" hint="Par défaut : aujourd'hui">
            <input className={input} type="date" value={form.observedOn} onChange={(e) => set("observedOn")(e.target.value)} />
          </Field>
          <Field label="Type de source">
            <select className={input} value={form.sourceType} onChange={(e) => set("sourceType")(e.target.value)}>
              <option>COMMERCIAL</option>
              <option>ADMINISTRATIVE_REFERENCE</option>
            </select>
          </Field>
          <Field label="Caractéristiques" hint="Doivent être identiques à celles du matériau">
            <input className={input} value={form.characteristics} onChange={(e) => set("characteristics")(e.target.value)} />
          </Field>
          <Field label="Référence de la source">
            <input className={input} value={form.sourceReference} placeholder="devis fournisseur n° …" onChange={(e) => set("sourceReference")(e.target.value)} />
          </Field>
          <label className="flex items-center gap-2 text-sm">
            <input type="checkbox" checked={autoValidate} onChange={(e) => setAutoValidate(e.target.checked)} /> Valider tout de suite
          </label>
          <div>
            <button className={btn}>Enregistrer</button>
          </div>
        </FormGrid>
      </Card>
      <Card title="Relevés">
        <ErrorBox error={error ?? list.error} />
        <Ok message={ok} />
        <Toolbar>
          <div className="w-64">
            <RefSelect path="/materials" label={materialLabel} value={filterMaterial} onChange={(v) => { setFilterMaterial(v); setPage(0); }} empty="Tous les matériaux" />
          </div>
          <select className={`${input} max-w-40`} value={filterStatus} onChange={(e) => { setFilterStatus(e.target.value); setPage(0); }}>
            <option value="">Tous statuts</option>
            <option value="PENDING">En attente</option>
            <option value="VALIDATED">Validés</option>
            <option value="REJECTED">Rejetés</option>
          </select>
        </Toolbar>
        <Table head={["ID", "Matériau", "Fourn.", "Localité", "Prix", "Date", "Source", "Statut", ""]}>
          {list.data?.content.map((o) => (
            <tr key={String(o.id)}>
              <Td>
                <span className="text-stone-400">#{String(o.id)}</span>
              </Td>
              <Td>{nameOf(materials.data, o.materialId, "reference")}</Td>
              <Td>{o.supplierId ? nameOf(suppliers.data, o.supplierId, "name") : ""}</Td>
              <Td>{String(o.locality)}</Td>
              <Td right>{money(o.unitPrice as number)}</Td>
              <Td>{fmtDate(String(o.observedOn))}</Td>
              <Td>
                {o.sourceType === "COMMERCIAL" ? "Commercial" : "Référence admin."} {o.demo ? <Badge tone="amber">démo</Badge> : null}
              </Td>
              <Td>
                <Badge tone={o.status === "VALIDATED" ? "green" : o.status === "REJECTED" ? "red" : "amber"}>{o.status === "VALIDATED" ? "Validé" : o.status === "REJECTED" ? "Rejeté" : "En attente"}</Badge>
              </Td>
              <Td>
                {o.status === "PENDING" && (
                  <div className="flex gap-2">
                    <button className={btnGhost} onClick={() => run(() => api(`/price-observations/${o.id}/validate`, { method: "POST" }), "Relevé validé.")}>
                      Valider
                    </button>
                    <button className={btnGhost} onClick={() => run(() => api(`/price-observations/${o.id}/reject`, { method: "POST" }), "Relevé rejeté.")}>
                      Rejeter
                    </button>
                  </div>
                )}
              </Td>
            </tr>
          ))}
        </Table>
        <Pager page={list.data} onPage={setPage} />
      </Card>
    </>
  );
}
