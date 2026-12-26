"use client";

import { useState, type ReactNode } from "react";
import { api, errorMessage, qs, type Page, type Row } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { RefSelect } from "./ref-select";
import { btn, btnDanger, Card, Empty, Field, FormGrid, input, Messages, Pager, Table, Td } from "./ui";

export type FieldDef = {
  name: string;
  label: string;
  type?: "text" | "number" | "email";
  required?: boolean;
  placeholder?: string;
  hint?: string;
  /** Liste deroulante d'une autre ressource (l'identifiant choisi est envoye comme un nombre). */
  ref?: { path: string; label: (r: Row) => string };
};
export type Col = { key: string; label: string; render?: (r: Row) => ReactNode };

/** Liste paginee + recherche + formulaire de creation pour une ressource simple de l'API. */
export function Crud({
  title,
  path,
  fields,
  columns,
  canDelete = false,
  actions,
}: {
  title: string;
  path: string;
  fields: FieldDef[];
  columns: Col[];
  canDelete?: boolean;
  /** Boutons supplementaires par ligne ; `run` execute l'appel, affiche l'erreur et recharge. */
  actions?: (row: Row, run: (fn: () => Promise<unknown>, okMessage?: string) => void) => ReactNode;
}) {
  const [page, setPage] = useState(0);
  const [q, setQ] = useState("");
  const [form, setForm] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [ok, setOk] = useState<string | null>(null);
  const list = useLoad(() => api<Page<Row>>(`${path}${qs({ page, size: 10, q })}`), [path, page, q]);

  function run(fn: () => Promise<unknown>, okMessage?: string) {
    setError(null);
    setOk(null);
    fn()
      .then(() => {
        if (okMessage) setOk(okMessage);
        list.reload();
      })
      .catch((e) => setError(errorMessage(e)));
  }

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const body: Record<string, unknown> = {};
    for (const f of fields) {
      const v = form[f.name];
      if (v !== undefined && v !== "") body[f.name] = f.type === "number" || f.ref ? Number(v) : v;
    }
    run(async () => {
      await api(path, { body });
      setForm({});
    }, "Créé.");
  }

  return (
    <Card title={title}>
      <div className="mb-4">
      <FormGrid onSubmit={submit}>
        {fields.map((f) => (
          <Field key={f.name} label={f.label + (f.required ? " *" : "")} hint={f.hint}>
            {f.ref ? (
              <RefSelect path={f.ref.path} label={f.ref.label} value={form[f.name] ?? ""} onChange={(v) => setForm({ ...form, [f.name]: v })} empty="— choisir —" required={f.required} />
            ) : (
              <input
                className={input}
                type={f.type ?? "text"}
                step={f.type === "number" ? "any" : undefined}
                required={f.required}
                placeholder={f.placeholder}
                value={form[f.name] ?? ""}
                onChange={(e) => setForm({ ...form, [f.name]: e.target.value })}
              />
            )}
          </Field>
        ))}
        <div className="flex items-end">
          <button className={btn}>Ajouter</button>
        </div>
      </FormGrid>
      </div>
      <Messages error={error ?? list.error} ok={ok} />
      <input
        className={`${input} mb-2 max-w-xs`}
        placeholder="Rechercher…"
        value={q}
        onChange={(e) => {
          setQ(e.target.value);
          setPage(0);
        }}
      />
      <Table head={[...columns.map((c) => c.label), ""]}>
        {list.data?.content.map((row) => (
          <tr key={String(row.id)}>
            {columns.map((c) => (
              <Td key={c.key}>{c.render ? c.render(row) : String(row[c.key] ?? "")}</Td>
            ))}
            <Td>
              <div className="flex gap-2">
                {actions?.(row, run)}
                {canDelete && (
                  <button className={btnDanger} onClick={() => confirm("Supprimer ?") && run(() => api(`${path}/${row.id}`, { method: "DELETE" }), "Supprimé.")}>
                    Supprimer
                  </button>
                )}
              </div>
            </Td>
          </tr>
        ))}
      </Table>
      {list.data?.content.length === 0 && <Empty />}
      <Pager page={list.data} onPage={setPage} />
    </Card>
  );
}
