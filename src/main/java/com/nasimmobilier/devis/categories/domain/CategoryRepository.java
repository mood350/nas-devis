package com.nasimmobilier.devis.categories.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CategoryRepository extends JpaRepository<Category, Long> {
    Optional<Category> findFirstByNameIgnoreCase(String name);

    Page<Category> findByNameContainingIgnoreCase(String q, Pageable pageable);
}
