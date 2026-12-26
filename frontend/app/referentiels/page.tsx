"use client";

import { api, type Row } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { Crud } from "@/components/crud";
import { Title } from "@/components/ui";
import type { Page } from "@/lib/api";

export default function Referentiels() {
  const units = useLoad(() => api<Page<Row>>("/units?size=100"), []);
  const unitCode = (id: unknown) => String(units.data?.content.find((u) => u.id === id)?.code ?? id);

  return (
    <>
      <Title sub="Catégories, fournisseurs, unités et conversions entre unités.">Référentiels</Title>
      <Crud
        title="Catégories"
        path="/categories"
        canDelete
        fields={[{ name: "name", label: "Nom", required: true, placeholder: "Gros oeuvre" }]}
        columns={[
          { key: "name", label: "Nom" },
        ]}
      />
      <Crud
        title="Fournisseurs"
        path="/suppliers"
        canDelete
        fields={[
          { name: "name", label: "Nom", required: true },
          { name: "phone", label: "Téléphone" },
          { name: "email", label: "E-mail", type: "email" },
          { name: "address", label: "Adresse" },
        ]}
        columns={[
          { key: "name", label: "Nom" },
          { key: "phone", label: "Téléphone" },
          { key: "email", label: "E-mail" },
        ]}
      />
      <Crud
        title="Unités"
        path="/units"
        canDelete
        fields={[
          { name: "code", label: "Code", required: true, placeholder: "m3" },
          { name: "name", label: "Nom", required: true, placeholder: "Mètre cube" },
        ]}
        columns={[
          { key: "code", label: "Code" },
          { key: "name", label: "Nom" },
        ]}
      />
      <Crud
        title="Conversions d'unités"
        path="/unit-conversions"
        canDelete
        fields={[
          { name: "fromUnitId", label: "Unité source", ref: { path: "/units", label: (r) => String(r.code) }, required: true },
          { name: "toUnitId", label: "Unité cible", ref: { path: "/units", label: (r) => String(r.code) }, required: true },
          { name: "factor", label: "Facteur", type: "number", required: true, hint: "1 unité source = facteur unités cible. Le sens inverse est déduit." },
        ]}
        columns={[
          { key: "fromUnitId", label: "De", render: (r) => unitCode(r.fromUnitId) },
          { key: "toUnitId", label: "Vers", render: (r) => unitCode(r.toUnitId) },
          { key: "factor", label: "Facteur" },
        ]}
      />
    </>
  );
}
