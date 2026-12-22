import type { Metadata } from "next";
import { Suspense } from "react";
import { Inter } from "next/font/google";
import { Sidebar } from "@/components/nav";
import { Notice } from "@/components/notice";
import "./globals.css";

const inter = Inter({ variable: "--font-inter", subsets: ["latin"] });

export const metadata: Metadata = {
  title: "NAS-SARRA Immobilier — factures proforma BTP",
  description: "Interface de test du microservice de factures proforma BTP",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="fr" className={`${inter.variable} h-full`}>
      <body className="min-h-full">
        <Suspense fallback={null}>
          <Sidebar />
        </Suspense>
        <main className="lg:pl-64">
          <div className="mx-auto max-w-6xl px-4 py-6 sm:px-8 sm:py-8">{children}</div>
        </main>
        <Notice />
      </body>
    </html>
  );
}
