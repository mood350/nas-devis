package com.nasimmobilier.devis.prospection.application;

import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * CoinAfrique Togo. Seules les pages /categorie/ et /annonce/ sont lues : ce sont celles que son robots.txt autorise
 * (la recherche et les pages avec parametres y sont interdites).
 */
@Component
@ConditionalOnProperty(name = "app.prospection.coinafrique", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class CoinAfriqueSource implements ListingSource {

    private static final String BASE = "https://tg.coinafrique.com";

    private final PoliteHttp http;

    /** Categorie proposee -> rubriques du site (les appartements meubles sont des appartements pour l'utilisateur). */
    private static final Map<String, List<String>> SLUGS = new LinkedHashMap<>();
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        SLUGS.put("appartements", List.of("appartements", "appartements-meubles"));
        SLUGS.put("villas", List.of("villas"));
        SLUGS.put("chambres", List.of("chambres"));
        SLUGS.put("bureaux-et-commerces", List.of("bureaux-et-commerces"));
        SLUGS.put("terrains", List.of("terrains"));
        LABELS.put("appartements", "Appartements");
        LABELS.put("villas", "Villas");
        LABELS.put("chambres", "Chambres");
        LABELS.put("bureaux-et-commerces", "Bureaux et commerces");
        LABELS.put("terrains", "Terrains");
    }

    @Override
    public String name() {
        return "CoinAfrique";
    }

    @Override
    public Set<String> imageHosts() {
        return Set.of("images.coinafrique.com");
    }

    @Override
    public Map<String, String> categories() {
        return LABELS;
    }

    @Override
    public List<Card> cards(String category, int pages) throws IOException {
        return Pages.crawl(http, SLUGS.get(category).stream().map(s -> BASE + "/categorie/" + s).toList(), pages, 1, html -> parseCards(html, category));
    }

    @Override
    public Optional<Detail> detail(Card card) throws IOException {
        return Optional.of(parseDetail(http.get(card.url())));
    }

    static List<Card> parseCards(String html, String category) {
        List<Card> cards = new ArrayList<>();
        for (Element c : Jsoup.parse(html, BASE).select("div.ad__card")) {
            Element link = c.selectFirst("a.ad__card-image");
            Element title = c.selectFirst(".ad__card-description a");
            if (link == null || title == null || !link.absUrl("href").startsWith(BASE + "/annonce/")) continue; // jamais un lien vers un autre hote (SSRF)
            String digits = Pages.text(c.selectFirst(".ad__card-price")).replaceAll("[^0-9]", "");
            Element img = c.selectFirst("img.ad__card-img");
            cards.add(new Card(link.absUrl("href"), title.text().trim(), digits.isEmpty() ? null : new BigDecimal(digits),
                    Pages.text(c.selectFirst(".ad__card-location span")), img == null ? null : img.absUrl("src"), category));
        }
        return cards;
    }

    /**
     * Le texte de l'annonce (og:description) cite le quartier. La « geolocation » de la page est celle de la ville (« Lomé, Togo » :
     * le meme point pour toutes les annonces) : elle ne peut servir a aucun perimetre, on ne la lit donc pas.
     */
    static Detail parseDetail(String html) {
        Element og = Jsoup.parse(html).selectFirst("meta[property=og:description]");
        return new Detail(og == null ? "" : og.attr("content"));
    }
}
