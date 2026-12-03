package com.nasimmobilier.devis.shared;

/** Aucune donnee de prix fiable : le systeme n'invente jamais de prix (HTTP 422, code PRICE_UNAVAILABLE). */
public class PriceUnavailableException extends RuntimeException {
    public PriceUnavailableException(String material, String explanation) {
        super("PRICE_UNAVAILABLE pour " + material + " : " + explanation);
    }

    /** Plusieurs materiaux a la fois (changement de localite) : un message par materiau, rien n'est modifie. */
    public PriceUnavailableException(String context, java.util.List<String> perMaterial) {
        super("PRICE_UNAVAILABLE " + context + " : " + String.join(" | ", perMaterial));
    }
}
