"use client";

import { Coins, Compass, Copy, FileText, Layers, LayoutDashboard, Package, Percent, SquareArrowOutUpRight } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";

const items = [
  { href: "/", label: "Tableau de bord", icon: LayoutDashboard },
  { href: "/devis", label: "Factures proforma", icon: FileText },
  { href: "/prospection", label: "Prospection", icon: Compass },
  { href: "/materiaux", label: "Matériaux", icon: Package },
  { href: "/prix", label: "Prix", icon: Coins },
  { href: "/taxes", label: "Taxes", icon: Percent },
  { href: "/modeles", label: "Modèles", icon: Copy },
  { href: "/referentiels", label: "Référentiels", icon: Layers },
];

export function Sidebar() {
  const pathname = usePathname();
  const active = (href: string) => (href === "/" ? pathname === "/" : pathname.startsWith(href));
  return (
    <aside className="bg-brand-900 text-brand-100 lg:fixed lg:inset-y-0 lg:left-0 lg:flex lg:w-64 lg:flex-col">
      <div className="flex flex-col items-start gap-1.5 px-5 py-4 lg:py-6">
        <div className="rounded-xl bg-white px-3 py-2">
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img src="/logo.png" alt="NAS-SARRA Immobilier" className="h-9 w-auto" />
        </div>
        <div className="text-xs font-medium uppercase tracking-wide text-brand-300">Factures proforma BTP</div>
      </div>
      <nav className="flex gap-1 overflow-x-auto px-3 pb-3 lg:flex-1 lg:flex-col lg:overflow-visible lg:pb-0">
        {items.map(({ href, label, icon: Icon }) => (
          <Link
            key={href}
            href={href}
            className={`flex items-center gap-3 whitespace-nowrap rounded-lg px-3 py-2 text-sm font-medium transition ${
              active(href) ? "bg-brand-400/20 text-white" : "hover:bg-brand-800 hover:text-white"
            }`}
          >
            <Icon className="size-4.5 shrink-0" />
            {label}
          </Link>
        ))}
      </nav>
      <div className="hidden border-t border-brand-800 p-3 lg:block">
        <a href="/swagger-ui.html" target="_blank" className="flex items-center gap-3 rounded-lg px-3 py-2 text-sm text-brand-200 transition hover:bg-brand-800 hover:text-white">
          <SquareArrowOutUpRight className="size-4.5" />
          Swagger (API)
        </a>
      </div>
    </aside>
  );
}
