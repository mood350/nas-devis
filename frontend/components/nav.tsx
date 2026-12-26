"use client";

import { Coins, Compass, Copy, FileText, Layers, LayoutDashboard, Package, Percent, SquareArrowOutUpRight } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";

// l'application de bureau (dossier desktop/) n'a ni prospection ni Swagger
const desktop = process.env.NEXT_PUBLIC_DESKTOP === "1";

const items = [
  { href: "/", label: "Tableau de bord", icon: LayoutDashboard },
  { href: "/devis", label: "Factures proforma", icon: FileText },
  { href: "/prospection", label: "Prospection", icon: Compass },
  { href: "/materiaux", label: "Matériaux", icon: Package },
  { href: "/prix", label: "Prix", icon: Coins },
  { href: "/taxes", label: "Taxes", icon: Percent },
  { href: "/modeles", label: "Modèles", icon: Copy },
  { href: "/referentiels", label: "Référentiels", icon: Layers },
].filter((i) => !desktop || i.href !== "/prospection");

export function Sidebar() {
  const pathname = usePathname();
  const active = (href: string) => (href === "/" ? pathname === "/" : pathname.startsWith(href));
  return (
    <aside className="bg-brand-900 text-brand-100 lg:fixed lg:inset-y-0 lg:left-0 lg:flex lg:w-64 lg:flex-col">
      <div className="flex items-center gap-3 px-4 py-3 lg:flex-col lg:items-start lg:gap-1.5 lg:px-5 lg:py-6">
        <div className="rounded-xl bg-white px-3 py-2">
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img src="/logo.png" alt="NAS-SARRA Immobilier" className="h-9 w-auto" />
        </div>
        <div className="text-xs text-brand-300">Factures proforma BTP</div>
      </div>
      <nav className="grid grid-cols-4 gap-1 px-2 pb-2 md:flex md:flex-wrap md:px-3 md:pb-3 lg:flex-1 lg:flex-col lg:flex-nowrap lg:pb-0">
        {items.map(({ href, label, icon: Icon }) => (
          <Link
            key={href}
            href={href}
            className={`flex flex-col items-center gap-1 rounded-lg px-1 py-2 text-center text-xs font-medium transition-colors md:flex-row md:gap-3 md:whitespace-nowrap md:px-3 md:text-left md:text-sm ${
              active(href) ? "bg-brand-400/20 text-white" : "hover:bg-brand-800 hover:text-white"
            }`}
          >
            <Icon className="size-4.5 shrink-0" />
            {label}
          </Link>
        ))}
      </nav>
      {!desktop && (
        <div className="hidden border-t border-brand-800 p-3 lg:block">
          <a href="/swagger-ui.html" target="_blank" className="flex items-center gap-3 rounded-lg px-3 py-2 text-sm text-brand-200 transition-colors hover:bg-brand-800 hover:text-white">
            <SquareArrowOutUpRight className="size-4.5" />
            Swagger (API)
          </a>
        </div>
      )}
    </aside>
  );
}
