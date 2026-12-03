"use client";

import { api } from "@/lib/api";
import { Crud } from "@/components/crud";
import { Badge, btnGhost, Title } from "@/components/ui";

export default function Taxes() {
  return (
    <>
      <Title sub="Aucun taux n'existe par défaut. Un taux doit être créé, puis validé, avant d'être utilisable dans une facture proforma.">Taxes</Title>
      <Crud
        title="Taux fiscaux"
        path="/tax-rates"
        fields={[
          { name: "code", label: "Code", required: true, placeholder: "TVA" },
          { name: "label", label: "Libellé", required: true, placeholder: "Taux à confirmer avec le comptable" },
          { name: "ratePercent", label: "Taux (%)", type: "number", required: true },
        ]}
        columns={[
          { key: "code", label: "Code" },
          { key: "label", label: "Libellé" },
          { key: "ratePercent", label: "Taux (%)" },
          { key: "validated", label: "Statut", render: (r) => (r.validated ? <Badge tone="green">validé</Badge> : <Badge tone="amber">à valider</Badge>) },
        ]}
        actions={(r, run) =>
          r.validated ? null : (
            <button className={btnGhost} onClick={() => run(() => api(`/tax-rates/${r.code}/validate`, { method: "POST" }), "Taux validé.")}>
              Valider
            </button>
          )
        }
      />
    </>
  );
}
