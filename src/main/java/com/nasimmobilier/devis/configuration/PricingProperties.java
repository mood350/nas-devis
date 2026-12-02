package com.nasimmobilier.devis.configuration;

import com.nasimmobilier.devis.pricing.domain.LocalityPolicy;
import com.nasimmobilier.devis.pricing.domain.PriceSelector;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Politique de selection des prix (app.pricing.*). Voir README pour la signification de chaque reglage. */
@ConfigurationProperties(prefix = "app.pricing")
public record PricingProperties(
        @DefaultValue("90") int maxObservationAgeDays,
        @DefaultValue("2") int minObservations,
        @DefaultValue("true") boolean requireSameLocality,
        @DefaultValue("false") boolean includeDemo,
        @DefaultValue("3") int highConfidenceMinObservations,
        @DefaultValue("25") BigDecimal highConfidenceMaxSpreadPercent,
        Map<String, List<String>> localityAliases) {

    public PricingProperties {
        if (localityAliases == null) localityAliases = Map.of();
    }

    @Bean
    LocalityPolicy localityPolicy() {
        return new LocalityPolicy(localityAliases);
    }

    public PriceSelector.Policy policy() {
        return new PriceSelector.Policy(maxObservationAgeDays, minObservations, requireSameLocality, includeDemo,
                highConfidenceMinObservations, highConfidenceMaxSpreadPercent);
    }
}
