package com.nasimmobilier.devis.prospection.application;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Optional;

/** Donnees structurees (schema.org, balise JSON-LD) d'une page d'annonce : plus stables que le HTML visible. */
final class JsonLd {

    static final JsonMapper MAPPER = JsonMapper.builder().build();

    private JsonLd() {}

    /** Premier objet du type donne (« RealEstateListing »...), directement ou dans un « @graph ». */
    static Optional<JsonNode> find(Document page, String type) {
        for (Element script : page.select("script[type=application/ld+json]")) {
            JsonNode root;
            try {
                root = MAPPER.readTree(script.data());
            } catch (RuntimeException e) {
                continue; // JSON-LD invalide sur cette balise : on passe a la suivante
            }
            if (type.equals(root.path("@type").asString(""))) return Optional.of(root);
            for (JsonNode n : root.path("@graph")) if (type.equals(n.path("@type").asString(""))) return Optional.of(n);
        }
        return Optional.empty();
    }

    static String text(JsonNode n) {
        return n.isMissingNode() || n.isNull() ? "" : n.asString("").trim();
    }

    /** Premiere photo (« image » est une liste ou une adresse) ; nul s'il n'y en a pas. */
    static String image(JsonNode listing) {
        JsonNode image = listing.path("image");
        String s = image.isArray() ? text(image.path(0)) : text(image);
        return s.isEmpty() ? null : s;
    }

    static BigDecimal number(JsonNode n) {
        if (n.isNumber()) return new BigDecimal(n.decimalValue().toPlainString()); // en texte, un grand nombre s'ecrit « 4.5E7 »
        String s = text(n).replaceAll("[^0-9.]", "");
        return s.isEmpty() ? null : new BigDecimal(s);
    }
}
