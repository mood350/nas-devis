"use client";

import Link from "next/link";
import { api, fmtDate, money, type Page, type Row } from "@/lib/api";
import { useLoad } from "@/lib/use-load";
import { Badge, Empty, ErrorBox, Table, Td } from "./ui";

export function RecentQuotes() {
  const { data, error } = useLoad(() => api<Page<Row>>("/quotes?size=5"), []);
  return (
    <>
      <ErrorBox error={error} />
      {data && data.content.length === 0 && <Empty>Aucune facture proforma pour le moment : créez la première.</Empty>}
      {data && data.content.length > 0 && (
        <Table head={["Numéro", "Doit", "Date", "Statut", "Total (FCFA)"]}>
          {data.content.map((d) => (
            <tr key={String(d.id)}>
              <Td>
                <Link href={`/devis/${d.id}`} className="whitespace-nowrap font-semibold text-brand-700 hover:underline">
                  {String(d.number)}
                </Link>
              </Td>
              <Td>{String(d.clientName)}</Td>
              <Td>{fmtDate(String(d.issueDate))}</Td>
              <Td>
                <Badge tone={d.status === "ISSUED" ? "green" : "amber"}>{d.status === "ISSUED" ? "Émis" : "Brouillon"}</Badge>
              </Td>
              <Td right>{money(d.totalTtc as number)}</Td>
            </tr>
          ))}
        </Table>
      )}
    </>
  );
}
