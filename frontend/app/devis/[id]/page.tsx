import { Suspense } from "react";
import { QuoteDetail } from "@/components/quote-detail";

export default function QuotePage() {
  return (
    <Suspense fallback={<p className="text-sm text-stone-500">Chargement…</p>}>
      <QuoteDetail />
    </Suspense>
  );
}
