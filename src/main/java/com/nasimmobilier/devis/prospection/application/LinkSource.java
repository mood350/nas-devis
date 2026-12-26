package com.nasimmobilier.devis.prospection.application;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Un site lu de maniere generique : pages de rubrique, liens d'annonces reconnus a leur adresse, puis page d'annonce
 * (schema.org, balises og:, sinon selecteurs CSS). Les sites concernes sont declares dans {@link ListingSites}.
 */
final class LinkSource implements ListingSource {

    /**
     * ad : chemin d'une annonce apres `base` (les seules adresses suivies). pages : categorie -> rubriques du site.
     * slugFilters : pour une rubrique qui melange les types de biens, mots que l'adresse de l'annonce doit contenir.
     * links : selecteur des liens d'annonces (la liste principale, sans les encarts « a la une » d'autres rubriques).
     * price, text, image : selecteurs CSS (price et text facultatifs). text : plusieurs selecteurs separes par « , », dans l'ordre
     * voulu (le debut du texte est seul garde : mettre le quartier en premier).
     */
    record Site(String name, String base, String ad, Map<String, List<String>> pages, Map<String, String> slugFilters,
                String links, String title, String price, String text, String image, Set<String> imageHosts) {}

    private static final Map<String, String> LABELS = Map.of("appartements", "Appartements", "villas", "Villas", "chambres", "Chambres",
            "bureaux-et-commerces", "Bureaux et commerces", "terrains", "Terrains");
    private static final Pattern PRICE = Pattern.compile(
            "(?i)(\\d[\\d .,\\u00a0\\u202f]*)\\s*(?:F\\s?CFA|FCFA|XOF|CFA)(?:\\s*(?:/|par)\\s*(jour|nuit|an|mois)\\b)?");
    private static final Pattern DIGITS = Pattern.compile("\\d[\\d .,\\u00a0\\u202f]*");

    private final Site site;
    private final PoliteHttp http;
    private final Pattern ad, embedded;

    LinkSource(Site site, PoliteHttp http) {
        this.site = site;
        this.http = http;
        this.ad = Pattern.compile(Pattern.quote(site.base()) + site.ad());
        this.embedded = Pattern.compile("\"link\":\"(" + Pattern.quote(site.base()) + "[^\"\\\\]+)\""); // annonces rangees en JSON, sans lien HTML
    }

    @Override
    public String name() {
        return site.name();
    }

    @Override
    public Map<String, String> categories() {
        return site.pages().keySet().stream().collect(Collectors.toMap(k -> k, LABELS::get));
    }

    @Override
    public Set<String> imageHosts() {
        return site.imageHosts();
    }

    /** Premiere page de chaque rubrique (les annonces les plus recentes) : la pagination differe d'un site a l'autre. */
    @Override
    public List<Card> cards(String category, int pages) throws IOException {
        return Pages.crawl(http, site.pages().get(category).stream().map(p -> site.base() + p).toList(), 1, 1, html -> parseCards(html, category));
    }

    @Override
    public Optional<Detail> detail(Card card) throws IOException {
        return Optional.of(parseDetail(http.get(card.url())));
    }

    List<Card> parseCards(String html, String category) {
        Set<String> urls = new LinkedHashSet<>();
        Jsoup.parse(html, site.base()).select(site.links()).forEach(a -> urls.add(a.absUrl("href")));
        Matcher m = embedded.matcher(html.replace("\\/", "/"));
        while (m.find()) urls.add(m.group(1));
        String filter = site.slugFilters().get(category);
        List<Card> cards = new ArrayList<>();
        for (String url : urls) {
            // jamais un lien vers un autre hote (SSRF) ; au-dela de 500 caracteres l'adresse ne tient pas en base
            if (url.length() > 500 || !ad.matcher(url).matches()) continue;
            String slug = url.replaceAll("/$", "").replaceAll("^.*/", "").replaceAll("\\.html$", "");
            if (filter != null && !Pattern.compile(filter).matcher(slug).find()) continue;
            cards.add(new Card(url, words(slug), null, "", null, category));
        }
        return cards;
    }

    private static String words(String slug) {
        try {
            slug = URLDecoder.decode(slug, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            // « % » isole dans une adresse : on garde le texte tel quel
        }
        return slug.replace('-', ' ').trim();
    }

    Detail parseDetail(String html) {
        Document page = Jsoup.parse(html, site.base());
        JsonNode ld = JsonLd.find(page, "RealEstateListing").or(() -> JsonLd.find(page, "House")).orElseGet(JsonLd.MAPPER::createObjectNode);
        String title = text(page, site.title());
        JsonNode address = ld.path("address");
        String place = address.isString() ? JsonLd.text(address)
                : (JsonLd.text(address.path("streetAddress")) + " " + JsonLd.text(address.path("addressLocality"))).trim();
        String summary = text(page, "meta[property=og:description]");
        String description = Stream.of(title, text(page, "meta[property=og:title]"), place, Jsoup.parse(JsonLd.text(ld.path("description"))).text(),
                        site.text() == null ? "" : Stream.of(site.text().split(",")).map(s -> text(page, s)).collect(Collectors.joining(" - ")),
                        summary.isEmpty() ? text(page, "meta[name=description]") : summary)
                .filter(s -> !s.isBlank()).distinct().collect(Collectors.joining(" - "));

        String shown = site.price() == null ? "" : text(page, site.price());
        Matcher priced = PRICE.matcher(shown + " - " + description);
        boolean found = priced.find();
        BigDecimal price = amount(shown);
        if (price == null) price = JsonLd.number(ld.path("offers").path("price"));
        if (price == null && found) price = amount(priced.group(1));
        String unit = found && priced.group(2) != null ? priced.group(2).toLowerCase() : "mois";
        // « 600 000 FCFA/mois » sans le mot « louer » : c'est une location
        if (found && priced.group(2) != null && !unit.equals("an") && ProspectionService.offer(description) == null) description = "À louer - " + description;
        String period = switch (unit) {
            case "jour", "nuit" -> "jour";
            case "an" -> "an";
            default -> null;
        };
        return new Detail(description, price, title.isEmpty() ? null : title, image(page, ld), null, null, period);
    }

    /** « 300.000 FCFA » -> 300000 ; nul s'il n'y a pas de montant plausible. */
    private static BigDecimal amount(String s) {
        Matcher m = DIGITS.matcher(s);
        if (!m.find()) return null;
        String digits = m.group().trim().replaceAll("[.,]\\d{1,2}$", "").replaceAll("\\D", "");
        return digits.isEmpty() || digits.length() > 12 || digits.equals("0") ? null : new BigDecimal(digits);
    }

    private String image(Document page, JsonNode ld) {
        String url = JsonLd.image(ld);
        if (url == null) url = text(page, "meta[property=og:image]");
        if (url.isEmpty()) {
            Element img = page.selectFirst(site.image());
            url = img == null ? "" : img.absUrl(img.hasAttr("data-src") ? "data-src" : img.hasAttr("src") ? "src" : "href");
        }
        return url.startsWith("https://") ? url : null;
    }

    /** Texte d'un element, ou attribut « content » d'une balise meta. */
    private static String text(Document page, String selector) {
        Element e = page.selectFirst(selector);
        return e == null ? "" : e.hasAttr("content") ? e.attr("content").trim() : e.text().trim();
    }
}
