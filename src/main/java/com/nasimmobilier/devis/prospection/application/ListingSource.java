package com.nasimmobilier.devis.prospection.application;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Un site d'annonces. Ajouter un site = une classe qui l'implemente (aucun autre fichier a toucher). */
public interface ListingSource {
    /** Vignette d'une annonce dans une page de categorie. */
    record Card(String url, String title, BigDecimal price, String location, String imageUrl, String category) {}

    /** Ce que seule la page de l'annonce donne : son texte (il cite le quartier). */
    record Detail(String description) {}

    String name();

    /** slug -> libelle des categories proposees (appartements, villas...). */
    Map<String, String> categories();

    List<Card> cards(String category, int pages) throws IOException;

    Optional<Detail> detail(Card card) throws IOException;
}
