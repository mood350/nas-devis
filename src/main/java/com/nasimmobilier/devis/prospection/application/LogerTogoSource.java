package com.nasimmobilier.devis.prospection.application;

import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Loger Togo (logertogo.com), annonces de Lome. Seules les pages /recherche/ et /annonces/ sont lues (son robots.txt ferme
 * /admin/, /api/, /mon-compte/...). Chaque annonce donne sa position exacte (schema.org GeoCoordinates) : c'est le seul site branche
 * qui permet un perimetre precis.
 */
@Component
@ConditionalOnProperty(name = "app.prospection.logertogo", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class LogerTogoSource implements ListingSource {

    private static final String BASE = "https://logertogo.com";
    private static final Pattern AD = Pattern.compile("^" + Pattern.quote(BASE) + "/annonces/[^/]+-[0-9a-f]{8}/$");

    /** Categorie proposee -> recherches du site. */
    private static final Map<String, List<String>> SEARCHES = new LinkedHashMap<>();
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        SEARCHES.put("appartements", List.of("appartement-louer", "appartement-vendre"));
        SEARCHES.put("villas", List.of("villa-louer", "maison-louer", "villa-vendre"));
        SEARCHES.put("chambres", List.of("studio-louer", "chambre-salon-louer"));
        SEARCHES.put("bureaux-et-commerces", List.of("bureau-louer"));
        SEARCHES.put("terrains", List.of("terrain-vendre"));
        SEARCHES.keySet().forEach(k -> LABELS.put(k, switch (k) {
            case "appartements" -> "Appartements";
            case "villas" -> "Villas";
            case "chambres" -> "Chambres";
            case "bureaux-et-commerces" -> "Bureaux et commerces";
            default -> "Terrains";
        }));
    }

    private final PoliteHttp http;

    @Override
    public String name() {
        return "LogerTogo";
    }

    @Override
    public Map<String, String> categories() {
        return LABELS;
    }

    /** parseDetail place la nature de l'offre (schema.org businessFunction) en tete du texte. */
    @Override
    public String siteOffer(Card card, Detail detail) {
        return detail.description().startsWith("À louer") ? "LOCATION" : detail.description().startsWith("À vendre") ? "VENTE" : null;
    }

    @Override
    public Set<String> imageHosts() {
        return Set.of("logertogo.com", "pub-f9d52c30082e4353b8f73a2003ee1198.r2.dev"); // photos hebergees chez Cloudflare R2
    }

    @Override
    public List<Card> cards(String category, int pages) throws IOException {
        return Pages.crawl(http, SEARCHES.get(category).stream().map(s -> BASE + "/recherche/" + s + "/lome/").toList(), pages, 1, html -> parseCards(html, category));
    }

    @Override
    public Optional<Detail> detail(Card card) throws IOException {
        return Optional.of(parseDetail(http.get(card.url())));
    }

    /** Titre provisoire tire de l'adresse ; la page de l'annonce donne le vrai titre, le prix et la photo. */
    static List<Card> parseCards(String html, String category) {
        Map<String, Card> cards = new LinkedHashMap<>();
        for (Element a : Jsoup.parse(html, BASE).select("a[href^=\"/annonces/\"]")) {
            String url = a.absUrl("href");
            if (!AD.matcher(url).matches() || cards.containsKey(url)) continue; // jamais un lien vers un autre hote (SSRF)
            String slug = url.substring(url.indexOf("/annonces/") + 10, url.length() - 10);
            cards.put(url, new Card(url, slug.replace('-', ' '), null, "", null, category));
        }
        return new ArrayList<>(cards.values());
    }

    /** schema.org RealEstateListing : titre, prix (et sa periode), position exacte, quartier, location ou vente. */
    static Detail parseDetail(String html) {
        Document page = Jsoup.parse(html);
        JsonNode l = JsonLd.find(page, "RealEstateListing").orElse(null);
        if (l == null) return new Detail("");
        JsonNode offer = l.path("offers"), geo = l.path("mainEntity").path("geo");
        String business = JsonLd.text(offer.path("businessFunction"));
        String period = switch (JsonLd.text(offer.path("priceSpecification").path("unitCode"))) {
            case "DAY" -> "jour";
            case "MON", "MONTH" -> null; // loyer mensuel : le cas habituel
            case "ANN", "YEAR" -> "an";
            default -> null;
        };
        String text = Stream.of(business.endsWith("LeaseOut") ? "À louer" : business.endsWith("Sell") ? "À vendre" : "",
                        JsonLd.text(l.path("mainEntity").path("address").path("streetAddress")), JsonLd.text(l.path("description")))
                .filter(s -> !s.isBlank()).collect(Collectors.joining(" - "));
        String title = JsonLd.text(l.path("name"));
        return new Detail(text, JsonLd.number(offer.path("price")), title.isEmpty() ? null : title, JsonLd.image(l),
                geo.path("latitude").isNumber() ? geo.path("latitude").asDouble() : null,
                geo.path("longitude").isNumber() ? geo.path("longitude").asDouble() : null, period);
    }
}
