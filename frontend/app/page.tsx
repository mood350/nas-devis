import { Download, FilePlus2, ListChecks } from "lucide-react";
import Link from "next/link";
import { ApiStatus } from "@/components/api-status";
import { RecentQuotes } from "@/components/recent-quotes";
import { Stats } from "@/components/stats";
import { btn, Card, Title } from "@/components/ui";

const steps = [
  [FilePlus2, "Créez la facture proforma", "Doit (le client facturé), chantier, puis vos lignes : sable, ciment, gravier… avec quantité et prix."],
  [ListChecks, "Vérifiez", "Le total se calcule seul. Modifiez les quantités ou ajoutez des lignes à tout moment."],
  [Download, "Émettez et envoyez", "Marquez la facture proforma comme émise, puis téléchargez-la en PDF, Word ou Excel."],
] as const;

export default function Home() {
  return (
    <>
      <Title
        sub="Créez une facture proforma en quelques minutes."
        actions={
          <Link href="/devis/nouveau" className={btn}>
            <FilePlus2 className="size-4" /> Nouvelle facture proforma
          </Link>
        }
      >
        Tableau de bord
      </Title>
      <Stats />
      <div className="grid gap-6 lg:grid-cols-3">
        <div className="lg:col-span-2">
          <Card title="Factures proforma récentes">
            <RecentQuotes />
            <Link href="/devis" className="mt-3 inline-block text-sm font-medium text-brand-700 hover:underline">
              Voir toutes les factures proforma →
            </Link>
          </Card>
        </div>
        <div>
          <Card title="Comment ça marche">
            <ol className="space-y-4">
              {steps.map(([Icon, label, text], i) => (
                <li key={label} className="flex gap-3">
                  <span className="flex size-8 shrink-0 items-center justify-center rounded-full bg-brand-100 text-brand-800">
                    <Icon className="size-4" />
                  </span>
                  <span>
                    <span className="block text-sm font-semibold text-stone-900">
                      {i + 1}. {label}
                    </span>
                    <span className="block text-sm text-stone-500">{text}</span>
                  </span>
                </li>
              ))}
            </ol>
          </Card>
          <Card title="Backend">
            <ApiStatus />
            <p className="mt-3 text-xs text-stone-400">
              Catalogue, relevés de prix et taxes sont facultatifs : une facture proforma peut être faite uniquement avec des lignes saisies à la main.
            </p>
          </Card>
        </div>
      </div>
    </>
  );
}
