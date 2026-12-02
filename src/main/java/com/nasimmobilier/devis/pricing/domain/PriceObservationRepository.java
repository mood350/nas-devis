package com.nasimmobilier.devis.pricing.domain;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface PriceObservationRepository extends JpaRepository<PriceObservation, Long>, JpaSpecificationExecutor<PriceObservation> {

    /**
     * Candidats a une resolution : TOUS les filtres sont appliques avant la limite (page), pour que des observations
     * recentes d'autres villes ou variantes ne masquent jamais les observations pertinentes. Un seul type de source.
     */
    @Query("""
            select o from PriceObservation o
            where o.materialId = :materialId and o.sourceType = :type and o.status = :status
              and o.observedOn between :from and :to
              and o.characteristicsKey = :characteristicsKey
              and (:anyLocality = true or o.localityKey in :localityKeys)
            order by o.observedOn desc, o.id desc""")
    List<PriceObservation> findCandidates(@Param("materialId") Long materialId, @Param("type") PriceObservation.SourceType type,
                                          @Param("status") PriceObservation.Status status, @Param("from") LocalDate from,
                                          @Param("to") LocalDate to, @Param("characteristicsKey") String characteristicsKey,
                                          @Param("anyLocality") boolean anyLocality,
                                          @Param("localityKeys") Collection<String> localityKeys, Pageable pageable);

    /** Echantillon recent, tous statuts : uniquement pour expliquer pourquoi des observations sont exclues. */
    List<PriceObservation> findByMaterialIdAndSourceType(Long materialId, PriceObservation.SourceType type, Pageable pageable);
}
