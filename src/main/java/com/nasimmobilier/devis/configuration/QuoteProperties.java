package com.nasimmobilier.devis.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/** Regles de devis (app.quote.*). */
@ConfigurationProperties(prefix = "app.quote")
public record QuoteProperties(@DefaultValue("100") BigDecimal maxDiscountPercent,
                              @Schema(description = "Age maximal (jours) d'un prix MANUAL a l'emission ; 0 = pas de controle") @DefaultValue("0") int manualPriceMaxAgeDays) {
}
