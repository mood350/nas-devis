package com.nasimmobilier.devis.catalog.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.Set;

public interface MaterialImageRepository extends JpaRepository<MaterialImage, Long> {
    @Query("select i.materialId from MaterialImage i where i.materialId in :ids")
    Set<Long> idsWithImage(Collection<Long> ids);
}
