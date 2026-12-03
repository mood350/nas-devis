package com.nasimmobilier.devis.prospection.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Annonce recueillie sur un site tiers : on garde le lien, le titre, le prix et la position, pas le texte complet. */
@Entity
@Table(name = "prospect_listings")
@Getter
@Setter
@NoArgsConstructor
public class ProspectListing {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 30)
    private String source;
    @Column(nullable = false, length = 500, unique = true)
    private String url;
    @Column(nullable = false, length = 300)
    private String title;
    private BigDecimal price;
    /** LOCATION, VENTE ou nul si l'annonce ne le dit pas. */
    @Column(length = 10)
    private String offer;
    @Column(nullable = false, length = 60)
    private String category;
    @Column(length = 200)
    private String location;
    /** Debut du texte de l'annonce : le quartier y est cite (« Quartier : Kegué »). */
    @Column(length = 1000)
    private String description;
    /** Position exacte donnee par le site ; nulle pour les sites qui ne donnent que la ville. */
    private Double latitude;
    private Double longitude;
    /** « jour » ou « mois » quand le prix n'est pas un prix mensuel ; nul sinon. */
    @Column(length = 10)
    private String pricePeriod;
    @Column(length = 500)
    private String imageUrl;
    @Column(nullable = false)
    private LocalDateTime scrapedAt = LocalDateTime.now(); // derniere fois vue dans les listes du site
}
