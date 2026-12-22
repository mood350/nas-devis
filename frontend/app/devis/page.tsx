"use client";

import Link from "next/link";
import { useState } from "react";
import { api, fmtDate, money, qs, type Page, type Row } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { Plus } from "lucide-react";
import { Toolbar, Badge, btn, Card, Empty, ErrorBox, input, Pager, Table, Td, Title } from "@/components/ui";

export default function Devis() {
  const [page, setPage] = useState(0);
  const [q, setQ] = useState("");
  const [status, setStatus] = useState("");
  const list = useLoad(() => api<Page<Row>>(`/quotes${qs({ page, size: 10, q, status })}`), [page, q, status]);

  return (
    <>
      <Title
        sub="Brouillons et factures proforma émises : toutes restent modifiables."
        actions={
          <Link href="/devis/nouveau" className={btn}>
            <Plus className="size-4" /> Nouvelle facture proforma
          </Link>
        }
      >
        Factures proforma
      </Title>
      <Card>
        <Toolbar>
          <input className={`${input} max-w-xs`} placeholder="Numéro, client, projet…" value={q} onChange={(e) => { setQ(e.target.value); setPage(0); }} />
          <select className={`${input} max-w-40`} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }}>
            <option value="">Tous statuts</option>
            <option value="DRAFT">Brouillons</option>
            <option value="ISSUED">Émis</option>
          </select>
        </Toolbar>
        <ErrorBox error={list.error} />
        <Table head={["Numéro", "Doit", "Projet", "Statut", "Date", "Total TTC"]}>
          {list.data?.content.map((d) => (
            <tr key={String(d.id)}>
              <Td>
                <Link href={`/devis/${d.id}`} className="whitespace-nowrap font-semibold text-brand-700 hover:underline">
                  {String(d.number)}
                </Link>
              </Td>
              <Td>{String(d.clientName)}</Td>
              <Td>{String(d.projectTitle)}</Td>
              <Td>
                <Badge tone={d.status === "ISSUED" ? "green" : "amber"}>{d.status === "ISSUED" ? "Émis" : "Brouillon"}</Badge>
              </Td>
              <Td>{fmtDate(String(d.issueDate))}</Td>
              <Td right>{money(d.totalTtc as number)}</Td>
            </tr>
          ))}
        </Table>
        {list.data?.content.length === 0 && <Empty>Aucune facture proforma pour le moment.</Empty>}
        <Pager page={list.data} onPage={setPage} />
      </Card>
    </>
  );
}
