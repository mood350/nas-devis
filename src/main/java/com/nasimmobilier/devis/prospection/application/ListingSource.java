package com.nasimmobilier.devis.prospection.application;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Un site d'annonces. Ajouter un site = une classe qui l'implemente (aucun autre fichier a toucher). */
public interface ListingSource {
    /** Vignette d'une annonce dans une page de categorie. */
    record Card(String url, String title, BigDecimal price, String location, String imageUrl, String category) {}

    /**
     * Ce que seule la page de l'annonce donne : son texte (il cite le quartier) et, si la liste ne les donnait pas, titre, prix et photo.
     * latitude/longitude : seulement si le site donne la position exacte de l'annonce (pas celle de la ville) ; pricePeriod : « jour »
     * ou « mois » quand le prix n'est pas le loyer mensuel habituel.
     */
    record Detail(String description, BigDecimal price, String title, String imageUrl, Double latitude, Double longitude, String pricePeriod) {
        public Detail(String description) {
            this(description, null, null, null, null, null, null);
        }

        public Detail(String description, BigDecimal price, String title) {
            this(description, price, title, null, null, null, null);
        }
    }

    String name();

    /** Serveurs de photos du site : une photo hebergee ailleurs (choisie par l'auteur de l'annonce) n'est pas gardee. */
    default Set<String> imageHosts() {
        return Set.of();
    }

    /** LOCATION ou VENTE quand le site le declare lui-meme ; nul = a deviner d'apres les mots du texte. */
    default String siteOffer(Card card, Detail detail) {
        return null;
    }

    /** slug -> libelle des categories proposees (appartements, villas...). */
    Map<String, String> categories();

    List<Card> cards(String category, int pages) throws IOException;

    Optional<Detail> detail(Card card) throws IOException;
}
