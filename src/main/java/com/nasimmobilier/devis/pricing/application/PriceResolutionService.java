package com.nasimmobilier.devis.pricing.application;

import com.nasimmobilier.devis.catalog.application.MaterialService;
import com.nasimmobilier.devis.catalog.domain.Material;
import com.nasimmobilier.devis.configuration.PricingProperties;
import com.nasimmobilier.devis.pricing.domain.LocalityPolicy;
import com.nasimmobilier.devis.pricing.domain.PriceObservation;
import com.nasimmobilier.devis.shared.TextKey;
import com.nasimmobilier.devis.pricing.domain.PriceObservationRepository;
import com.nasimmobilier.devis.pricing.domain.PriceResolution;
import com.nasimmobilier.devis.pricing.domain.PriceSelector;
import com.nasimmobilier.devis.pricing.domain.PriceSelector.Candidate;
import com.nasimmobilier.devis.units.application.UnitConversionService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Charge les observations, convertit les unites de vente, puis delegue a PriceSelector (logique pure). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PriceResolutionService {

    /** Plafond de securite sur les candidats DEJA pertinents (meme ville, meme variante, non perimes), les plus recents d'abord. */
    private static final int MAX_CANDIDATES = 200;
    private static final int MAX_EXPLAINED = 20;

    private final PriceObservationRepository observations;
    private final MaterialService materials;
    private final UnitConversionService conversions;
    private final PricingProperties properties;
    private final LocalityPolicy localities;

    public PriceResolution resolve(Long materialId, String locality, LocalDate asOf, PriceObservation.SourceType type) {
        Material m = materials.find(materialId);
        Map<Long, Optional<BigDecimal>> factors = new HashMap<>(); // une requete par unite de vente, pas par observation
        Sort recent = Sort.by(Sort.Direction.DESC, "observedOn", "id");
        PricingProperties p = properties;
        Set<String> keys = localities.equivalentKeys(locality);
        // filtres (matiere, source, statut, fraicheur, variante, localite) dans la requete : la limite ne coupe que des candidats pertinents
        Map<Long, PriceObservation> rows = new LinkedHashMap<>();
        observations.findCandidates(materialId, type, PriceObservation.Status.VALIDATED, asOf.minusDays(p.maxObservationAgeDays()), asOf,
                TextKey.of(m.getCharacteristics()), !p.requireSameLocality(), keys, PageRequest.of(0, MAX_CANDIDATES, recent))
                .forEach(o -> rows.put(o.getId(), o));
        observations.findByMaterialIdAndSourceType(materialId, type, PageRequest.of(0, MAX_EXPLAINED, recent))
                .forEach(o -> rows.putIfAbsent(o.getId(), o));
        List<Candidate> candidates = rows.values().stream().map(o -> toCandidate(o, m.getUnit().getId(), factors)).toList();
        return PriceSelector.select(m.getCharacteristics(), m.isCharacteristicsRequired(), keys, asOf, candidates, p.policy());
    }

    /** Prix par unite du materiau = prix de vente / (nombre d'unites materiau par unite de vente). */
    private Candidate toCandidate(PriceObservation o, Long materialUnitId, Map<Long, Optional<BigDecimal>> factors) {
        BigDecimal price = factors.computeIfAbsent(o.getSaleUnitId(), u -> conversions.factor(u, materialUnitId))
                .map(f -> o.getUnitPrice().divide(f, 4, RoundingMode.HALF_UP)).orElse(null);
        return new Candidate(o.getId(), o.getSupplierId(), o.getLocalityKey(), o.getCharacteristics(), o.getObservedOn(),
                o.getStatus(), o.isDemo(), price);
    }
}
