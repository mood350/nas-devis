package com.nasimmobilier.devis.quotes.application;

import com.nasimmobilier.devis.quotes.application.QuoteService.RecapLine;
import com.nasimmobilier.devis.quotes.application.QuoteService.RowResponse;
import com.nasimmobilier.devis.quotes.application.QuoteService.TradeResponse;
import com.nasimmobilier.devis.quotes.domain.QuoteLine;
import com.nasimmobilier.devis.quotes.domain.QuoteLine.Kind;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mise en page « par corps de metier » du devis (modele Excel de l'entreprise), calculee une seule fois et partagee par
 * l'API, le PDF et le Word. Par bloc : articles, transport, « Total Achats » (articles + transport), main d'oeuvre,
 * sous-total ; par corps de metier a plusieurs blocs : sous-total du corps de metier. Les lignes sont regroupees par
 * section puis par bloc dans l'ordre de leur premiere apparition, quel que soit l'ordre de saisie.
 */
final class QuoteLayout {

    private QuoteLayout() {}

    static List<TradeResponse> trades(List<QuoteLine> lines) {
        Map<String, Map<String, List<QuoteLine>>> tree = new LinkedHashMap<>();
        // des qu'un corps de metier est nomme, les lignes sans section en forment un aussi : sinon elles sortiraient du recapitulatif
        boolean anyNamed = lines.stream().anyMatch(l -> !nz(l.getSection()).isEmpty());
        for (QuoteLine l : lines)
            tree.computeIfAbsent(nz(l.getSection()).isEmpty() && anyNamed ? "Divers" : nz(l.getSection()), k -> new LinkedHashMap<>()).computeIfAbsent(nz(l.getBlockTitle()), k -> new ArrayList<>()).add(l);

        List<TradeResponse> trades = new ArrayList<>();
        int n = 0;
        for (var tradeEntry : tree.entrySet()) {
            n++;
            String trade = tradeEntry.getKey();
            boolean named = !trade.isEmpty();
            String prefix = named ? n + "." : "";
            List<RowResponse> rows = new ArrayList<>();
            BigDecimal tradeTotal = BigDecimal.ZERO;
            int k = 0;
            for (var blockEntry : tradeEntry.getValue().entrySet()) {
                String block = blockEntry.getKey();
                List<QuoteLine> ls = blockEntry.getValue();
                if (!block.isEmpty()) rows.add(row(null, prefix + (++k), "BLOCK_TITLE", block, null, null, null, null));
                BigDecimal purchases = BigDecimal.ZERO, blockTotal = BigDecimal.ZERO;
                boolean hasExtras = ls.stream().anyMatch(l -> l.getKind() != Kind.ITEM);
                for (Kind kind : List.of(Kind.ITEM, Kind.TRANSPORT, Kind.LABOUR)) {
                    // « Total Achats » (articles + transport) s'intercale avant la main d'oeuvre des qu'un bloc a un forfait
                    if (kind == Kind.LABOUR && hasExtras) rows.add(row(null, prefix + (++k), "PURCHASES", "Total Achats", null, null, null, purchases));
                    for (QuoteLine l : ls) {
                        if (l.getKind() != kind) continue;
                        blockTotal = blockTotal.add(l.getLineTotal());
                        if (kind != Kind.LABOUR) purchases = purchases.add(l.getLineTotal());
                        rows.add(kind == Kind.ITEM
                                ? row(l.getId(), prefix + (++k), "ITEM", l.getDesignation(), l.getUnitLabel(), l.getQuantity(), l.getUnitPrice(), l.getLineTotal())
                                : row(l.getId(), prefix + (++k), kind.name(), l.getDesignation(), null, null, null, l.getLineTotal()));
                    }
                }
                if (named) rows.add(row(null, prefix + (++k), "SUBTOTAL", "Sous-total " + (block.isEmpty() || tradeEntry.getValue().size() == 1 ? trade : block), null, null, null, blockTotal));
                tradeTotal = tradeTotal.add(blockTotal);
            }
            if (named && tradeEntry.getValue().size() > 1)
                rows.add(row(null, prefix + (++k), "SUBTOTAL", "Sous-total " + trade, null, null, null, tradeTotal));
            trades.add(new TradeResponse(named ? roman(n) : "", trade, rows, tradeTotal));
        }
        return trades;
    }

    /** Recapitulatif par corps de metier (vide pour un devis sans decoupage), honoraires en derniere ligne. */
    static List<RecapLine> recap(List<TradeResponse> trades, BigDecimal feesPercent, BigDecimal feesAmount) {
        List<RecapLine> recap = new ArrayList<>();
        for (TradeResponse t : trades) if (!t.title().isEmpty()) recap.add(new RecapLine(recap.size() + 1, t.title(), t.subtotal()));
        if (!recap.isEmpty() && feesAmount.signum() > 0)
            recap.add(new RecapLine(recap.size() + 1, "Honoraires suivi de chantier (" + feesPercent.stripTrailingZeros().toPlainString() + " %)", feesAmount));
        return recap;
    }

    /** Un second « TOTAL » different du total general ferait douter du montant a payer : on ne l'imprime alors pas. */
    static BigDecimal recapTotal(List<RecapLine> recap, BigDecimal grandTotal) {
        BigDecimal sum = recap.stream().map(RecapLine::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        return !recap.isEmpty() && sum.compareTo(grandTotal) == 0 ? sum : null;
    }

    private static RowResponse row(Long lineId, String number, String kind, String label, String unit, BigDecimal quantity, BigDecimal unitPrice, BigDecimal total) {
        return new RowResponse(lineId, number, kind, label, unit, quantity, unitPrice, total);
    }

    private static String nz(String s) {
        return s == null ? "" : s.trim();
    }

    private static String roman(int n) {
        int[] v = {10, 9, 5, 4, 1};
        String[] s = {"X", "IX", "V", "IV", "I"};
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length; i++) while (n >= v[i]) { b.append(s[i]); n -= v[i]; }
        return b.toString();
    }
}
