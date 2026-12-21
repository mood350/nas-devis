import type { Metadata } from "next";
import { Suspense } from "react";
import { Raleway } from "next/font/google";
import { Sidebar } from "@/components/nav";
import "./globals.css";

const raleway = Raleway({ variable: "--font-raleway", subsets: ["latin"] });

export const metadata: Metadata = {
  title: "NAS-SARRA Immobilier — factures proforma BTP",
  description: "Interface de test du microservice de factures proforma BTP",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="fr" className={`${raleway.variable} h-full`}>
      <body className="min-h-full">
        <Suspense fallback={null}>
          <Sidebar />
        </Suspense>
        <main className="lg:pl-64">
          <div className="mx-auto max-w-6xl px-4 py-8 sm:px-8">{children}</div>
        </main>
      </body>
    </html>
  );
}
