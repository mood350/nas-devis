package com.nasimmobilier.devis.prospection.application;

import com.nasimmobilier.devis.prospection.application.ListingSource.Card;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Ce que les sources ont en commun : lire les pages de liste d'un site, texte d'un element HTML. */
@Slf4j
final class Pages {

    private Pages() {}

    /**
     * Lit `pages` pages de chaque adresse de rubrique (la 1re sans parametre, les suivantes en « ?page=N », la numerotation
     * commencant a `firstPage`), s'arrete a la premiere page vide, et renvoie les annonces sans doublon.
     */
    static List<Card> crawl(PoliteHttp http, List<String> bases, int pages, int firstPage, Function<String, List<Card>> parse) throws IOException {
        Map<String, Card> all = new LinkedHashMap<>();
        IOException failure = null;
        for (String base : bases) {
            try {
                for (int p = firstPage; p < firstPage + pages; p++) {
                    List<Card> page = parse.apply(http.get(base + (p > firstPage ? "?page=" + p : "")));
                    page.forEach(c -> all.putIfAbsent(c.url(), c));
                    if (page.isEmpty()) break;
                }
            } catch (IOException e) { // une rubrique renommee ou en panne n'emporte pas les autres
                log.warn("Rubrique illisible {} : {}", base, e.getMessage());
                failure = e;
            }
        }
        if (all.isEmpty() && failure != null) throw failure;
        return new ArrayList<>(all.values());
    }

    static String text(Element e) {
        return e == null ? "" : e.text().trim();
    }
}
