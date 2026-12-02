package com.nasimmobilier.devis.pricing.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Resultat explique d'une selection de prix. Si status = PRICE_UNAVAILABLE, price et confidence sont nuls ;
 * oldestObservation = date de la plus ancienne observation retenue (base de controle de fraicheur). */
public record PriceResolution(Status status, BigDecimal price, Confidence confidence, int observationsUsed,
                              int distinctSuppliers, boolean demo, List<Long> usedObservationIds,
                              List<Exclusion> excluded, String explanation, LocalDate oldestObservation) {

    public enum Status { OK, PRICE_UNAVAILABLE, MATERIAL_UNDERSPECIFIED }

    public enum Confidence { HIGH, MEDIUM, LOW }

    public record Exclusion(Long observationId, String reason) {}
}
