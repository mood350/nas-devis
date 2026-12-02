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

    @Override
    public String name() {
        return "CoinAfrique";
    }

    @Override
    public Map<String, String> categories() {
        Map<String, String> c = new LinkedHashMap<>();
        c.put("appartements", "Appartements");
        c.put("appartements-meubles", "Appartements meublés");
        c.put("villas", "Villas");
        c.put("chambres", "Chambres");
        c.put("bureaux-et-commerces", "Bureaux et commerces");
        c.put("terrains", "Terrains");
        return c;
    }

    @Override
    public List<Card> cards(String category, int pages) throws IOException {
        List<Card> all = new ArrayList<>();
        for (int p = 1; p <= pages; p++) {
            List<Card> page = parseCards(http.get(BASE + "/categorie/" + category + (p > 1 ? "?page=" + p : "")), category);
            all.addAll(page);
            if (page.isEmpty()) break;
        }
        return all;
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
            String digits = text(c.selectFirst(".ad__card-price")).replaceAll("[^0-9]", "");
            Element img = c.selectFirst("img.ad__card-img");
            cards.add(new Card(link.absUrl("href"), title.text().trim(), digits.isEmpty() ? null : new BigDecimal(digits),
                    text(c.selectFirst(".ad__card-location span")), img == null ? null : img.absUrl("src"), category));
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

    private static String text(Element e) {
        return e == null ? "" : e.text().trim();
    }
}
