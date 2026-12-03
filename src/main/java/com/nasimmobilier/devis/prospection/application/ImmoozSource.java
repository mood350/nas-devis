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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * immooz Togo (immooz.com/tg). Seules les pages /tg/louer/ et /tg/acheter/ sont lues (son robots.txt ferme /admin/, /espace/, /auth/...).
 * Pas de position exacte, mais le quartier est un champ de l'annonce (schema.org streetAddress).
 */
@Component
@ConditionalOnProperty(name = "app.prospection.immooz", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class ImmoozSource implements ListingSource {

    private static final String BASE = "https://immooz.com/tg/";
    private static final Pattern AD = Pattern.compile("^" + Pattern.quote(BASE) + "(louer|acheter)/[^?#]+-\\d+/$");
    private static final Pattern PERIOD = Pattern.compile("XOF/(jour|an)");

    /** Categorie proposee -> pages du site (« louer/... » ou « acheter/... »). */
    private static final Map<String, List<String>> PAGES = new LinkedHashMap<>();
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        PAGES.put("appartements", List.of("louer/appartement-a-louer", "louer/appartement-meuble-a-louer", "acheter/appartement-a-vendre"));
        PAGES.put("villas", List.of("louer/villa-a-louer", "louer/villa-meublee-a-louer", "acheter/villa-a-vendre"));
        PAGES.put("bureaux-et-commerces", List.of("louer/bureau-a-louer"));
        PAGES.put("terrains", List.of("acheter/terrain-a-vendre"));
        LABELS.put("appartements", "Appartements");
        LABELS.put("villas", "Villas");
        LABELS.put("bureaux-et-commerces", "Bureaux et commerces");
        LABELS.put("terrains", "Terrains");
    }

    private final PoliteHttp http;

    @Override
    public String name() {
        return "immooz";
    }

    @Override
    public Map<String, String> categories() {
        return LABELS;
    }

    @Override
    public String siteOffer(Card card, Detail detail) {
        return card.url().contains("/tg/louer/") ? "LOCATION" : "VENTE";
    }

    @Override
    public Set<String> imageHosts() {
        return Set.of("immooz.com");
    }

    /** Une seule page par rubrique : la pagination du site passe par du JavaScript (Livewire), inaccessible sans lui. */
    @Override
    public List<Card> cards(String category, int pages) throws IOException {
        return Pages.crawl(http, PAGES.get(category).stream().map(p -> BASE + p + "/").toList(), 1, 1, html -> parseCards(html, category));
    }

    @Override
    public Optional<Detail> detail(Card card) throws IOException {
        return Optional.of(parseDetail(http.get(card.url()), card.url()));
    }

    static List<Card> parseCards(String html, String category) {
        Map<String, Card> cards = new LinkedHashMap<>();
        for (Element a : Jsoup.parse(html, BASE).select("a[href^=\"https://immooz.com/tg/\"]")) {
            String url = a.absUrl("href");
            if (!AD.matcher(url).matches() || cards.containsKey(url)) continue; // jamais un lien vers un autre hote (SSRF)
            Element img = a.selectFirst("img");
            String title = img != null && !img.attr("alt").isBlank() ? img.attr("alt") : url.replaceAll("^.*/([^/]+)-\\d+/$", "$1").replace('-', ' ');
            cards.put(url, new Card(url, title, null, "", img == null ? null : img.absUrl("src"), category));
        }
        return new ArrayList<>(cards.values());
    }

    /** schema.org RealEstateListing : titre, prix, quartier (streetAddress) ; location ou vente d'apres l'adresse de la page. */
    static Detail parseDetail(String html, String url) {
        Document page = Jsoup.parse(html);
        JsonNode l = JsonLd.find(page, "RealEstateListing").orElse(null);
        if (l == null) return new Detail("");
        Element og = page.selectFirst("meta[property=og:description]");
        Matcher period = PERIOD.matcher(og == null ? "" : og.attr("content"));
        String text = Stream.of(url.contains("/tg/louer/") ? "À louer" : "À vendre", JsonLd.text(l.path("address").path("streetAddress")),
                        JsonLd.text(l.path("description"))).filter(s -> !s.isBlank()).collect(Collectors.joining(" - "));
        String title = JsonLd.text(l.path("name"));
        return new Detail(text, JsonLd.number(l.path("price")), title.isEmpty() ? null : title, JsonLd.image(l), null, null,
                period.find() ? period.group(1) : null);
    }
}
