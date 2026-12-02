package com.nasimmobilier.devis.prospection.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface ProspectListingRepository extends JpaRepository<ProspectListing, Long> {
    @Query("select l.url from ProspectListing l where l.url in :urls")
    List<String> existingUrls(Collection<String> urls);

}
