package com.nasimmobilier.devis.shared;

import java.time.LocalDate;
import java.util.List;

/** Des prix du brouillon sont perimes : actualiser (reprice) avant d'emettre (HTTP 422, code QUOTE_PRICES_STALE). */
public class QuotePricesStaleException extends RuntimeException {

    public record StaleLine(Long lineId, String designation, LocalDate priceDate) {}

    private final List<StaleLine> lines;

    public QuotePricesStaleException(List<StaleLine> lines) {
        super("QUOTE_PRICES_STALE : %d ligne(s) au prix perime, actualiser les prix (reprice) avant l'emission".formatted(lines.size()));
        this.lines = lines;
    }

    public List<StaleLine> lines() {
        return lines;
    }
}
