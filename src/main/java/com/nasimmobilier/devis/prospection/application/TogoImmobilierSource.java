package com.nasimmobilier.devis.prospection.application;

import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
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
 * Togo Immobilier (togoimmobilier.tg). Seules les pages /fr/categorie-togo-immo/ et /fr/publier_une_annonce/ sont lues :
 * son robots.txt ne les interdit pas (il ferme /admin/, /search/, /user/...).
 */
@Component
@ConditionalOnProperty(name = "app.prospection.togoimmobilier", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class TogoImmobilierSource implements ListingSource {

    private static final String BASE = "https://togoimmobilier.tg";
    private static final String ADS = BASE + "/fr/publier_une_annonce/";
    private static final Pattern MAP_QUERY = Pattern.compile("!1s([^!]+)!");

    /** Categorie proposee -> pages du site (sa taxonomie est dupliquee : « -0 », « -1 »... listent d'autres annonces). */
    private static final Map<String, List<String>> PAGES = new LinkedHashMap<>();
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        PAGES.put("appartements", List.of("appartements", "appartements-0"));
        PAGES.put("villas", List.of("maisons-villas", "maisons-villas-0", "maisons-villas-1", "maisons-villas-2"));
        PAGES.put("chambres", List.of("studios-chambres", "studios-chambres-0"));
        LABELS.put("appartements", "Appartements");
        LABELS.put("villas", "Villas");
        LABELS.put("chambres", "Chambres");
    }

    private final PoliteHttp http;

    @Override
    public String name() {
        return "TogoImmobilier";
    }

    @Override
    public Map<String, String> categories() {
        return LABELS;
    }

    /** parseDetail place la categorie du site (« LOCATIONS » ou « VENTES ») en tete du texte. */
    @Override
    public String siteOffer(Card card, Detail detail) {
        return detail.description().startsWith("LOCATIONS") ? "LOCATION" : detail.description().startsWith("VENTES") ? "VENTE" : null;
    }

    @Override
    public Set<String> imageHosts() {
        return Set.of("togoimmobilier.tg");
    }

    /** Pagination de Drupal : la 1re page n'a pas de parametre, la 2e est « ?page=1 ». */
    @Override
    public List<Card> cards(String category, int pages) throws IOException {
        return Pages.crawl(http, PAGES.get(category).stream().map(s -> BASE + "/fr/categorie-togo-immo/" + s).toList(), pages, 0, html -> parseCards(html, category));
    }

    @Override
    public Optional<Detail> detail(Card card) throws IOException {
        return Optional.of(parseDetail(http.get(card.url())));
    }

    /** Titre, prix et vignette si la page de liste les donne ; sinon le titre vient du lien et la page de l'annonce complete le reste. */
    static List<Card> parseCards(String html, String category) {
        Map<String, Card> cards = new LinkedHashMap<>();
        for (Element a : Jsoup.parse(html, BASE).select("a[href^=\"/fr/publier_une_annonce/\"]")) {
            String url = a.absUrl("href");
            String slug = url.substring(url.lastIndexOf('/') + 1);
            if (!url.startsWith(ADS) || cards.containsKey(url) || slug.startsWith("recherche")) continue; // lien d'un autre hote (SSRF) ; demandes de particuliers
            Element box = a.closest(".views-col, .views-row, article, li");
            String title = box == null ? "" : Pages.text(box.selectFirst(".views-field-title"));
            String digits = box == null ? "" : Pages.text(box.selectFirst(".views-field-field-prix")).replaceAll("[^0-9]", "");
            Element img = box == null ? a.selectFirst("img") : box.selectFirst("img");
            cards.put(url, new Card(url, title.isEmpty() ? slug.replace('-', ' ') : title, digits.isEmpty() ? null : new BigDecimal(digits), "",
                    img == null ? null : img.absUrl("src"), category));
        }
        return new ArrayList<>(cards.values());
    }

    /**
     * Titre, prix, et un texte qui reunit categorie (« LOCATIONS » ou « VENTES »), description et adresse de la carte : le quartier
     * s'y trouve. Cette page ne donne aucune position.
     */
    static Detail parseDetail(String html) {
        Document d = Jsoup.parse(html);
        String description = "";
        for (Element f : d.select("div.field")) {
            Element label = f.selectFirst(".field__label");
            if (label != null && label.text().startsWith("Description")) description = Pages.text(f.selectFirst(".field__item"));
        }
        Element price = d.selectFirst("div.field--name-field-prix .field__item");
        String digits = price == null ? "" : price.attr("content").replaceAll("[^0-9]", "");
        Element map = d.selectFirst("iframe[src*=\"google.com/maps/embed\"]");
        Matcher q = map == null ? null : MAP_QUERY.matcher(map.attr("src"));
        String address = q != null && q.find() ? URLDecoder.decode(q.group(1), StandardCharsets.UTF_8) : "";
        String text = Stream.of(Pages.text(d.selectFirst("div[class*=field--name-field-choisissez-une-categorie]")), description, address)
                .filter(s -> !s.isBlank()).collect(Collectors.joining(" - "));
        String title = Pages.text(d.selectFirst("h1.page-title"));
        return new Detail(text, digits.isEmpty() ? null : new BigDecimal(digits), title.isEmpty() ? null : title);
    }
}
