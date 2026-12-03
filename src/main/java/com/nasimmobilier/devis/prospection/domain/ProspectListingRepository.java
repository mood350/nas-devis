package com.nasimmobilier.devis.prospection.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface ProspectListingRepository extends JpaRepository<ProspectListing, Long> {
    List<ProspectListing> findByLatitudeBetweenAndLongitudeBetween(double minLat, double maxLat, double minLng, double maxLng);

    /** Annonces plus vieilles que la limite de fraicheur : jamais proposees, donc inutiles ; evite que la table grossisse sans fin. */
    @Modifying
    @Transactional
    @Query("delete from ProspectListing l where l.scrapedAt < :limit")
    int deleteOlderThan(LocalDateTime limit);

    /** `scrapedAt` = derniere fois que l'annonce a ete vue dans les listes du site. */
    @Modifying
    @Transactional
    @Query("update ProspectListing l set l.scrapedAt = :now where l.url in :urls")
    int markSeen(Collection<String> urls, LocalDateTime now);

    @Query("select l.url from ProspectListing l where l.url in :urls")
    List<String> existingUrls(Collection<String> urls);

}
