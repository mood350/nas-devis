/** Entree de l'application de bureau (dossier desktop/ a la racine) : memes ecrans que le site, sans Next.js. */
import { useEffect, type ComponentType } from "react";
import { createRoot } from "react-dom/client";
import Home from "@/app/page";
import Devis from "@/app/devis/page";
import NouveauDevis from "@/app/devis/nouveau/page";
import Materiaux from "@/app/materiaux/page";
import Modeles from "@/app/modeles/page";
import Prix from "@/app/prix/page";
import Referentiels from "@/app/referentiels/page";
import Taxes from "@/app/taxes/page";
import { Sidebar } from "@/components/nav";
import { Notice } from "@/components/notice";
import { QuoteDetail } from "@/components/quote-detail";
import { notify, type Notice as Message } from "@/lib/notify";
import { usePathname } from "./next-shim";
import "./app.css";

const pages: Record<string, ComponentType> = {
  "/": Home,
  "/devis": Devis,
  "/devis/nouveau": NouveauDevis,
  "/materiaux": Materiaux,
  "/modeles": Modeles,
  "/prix": Prix,
  "/referentiels": Referentiels,
  "/taxes": Taxes,
};

function App() {
  const path = usePathname();
  const Page = pages[path] ?? (/^\/devis\/\d+$/.test(path) ? QuoteDetail : Home);
  useEffect(() => {
    // pose par la fenetre Rust (resultat d'un import, par exemple)
    const message = (window as { startupNotice?: Message | null }).startupNotice;
    if (message) notify(message);
  }, []);
  return (
    <>
      <Sidebar />
      <main className="lg:pl-64">
        <div className="mx-auto max-w-6xl px-4 py-6 sm:px-8 sm:py-8">
          <Page key={path} />
        </div>
      </main>
      <Notice />
    </>
  );
}

createRoot(document.getElementById("root")!).render(<App />);
