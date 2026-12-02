package com.nasimmobilier.devis.prospection.application;

import com.nasimmobilier.devis.prospection.application.ListingSource.Card;
import com.nasimmobilier.devis.prospection.application.ListingSource.Detail;
import com.nasimmobilier.devis.prospection.domain.ProspectListing;
import com.nasimmobilier.devis.prospection.domain.ProspectListingRepository;
import com.nasimmobilier.devis.shared.BusinessRuleException;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Prospection : choisit un centre (la localite saisie), un perimetre en km, puis rassemble les annonces des sites branches.
 * Volontairement sans @Transactional : les lectures reseau (lentes) ne doivent pas garder une connexion SQL ouverte.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProspectionService {

    private static final java.util.regex.Pattern RENT = java.util.regex.Pattern.compile("(?i)\\b(locat\\w*|louer|loue|loyer)\\b");
    private static final java.util.regex.Pattern SALE = java.util.regex.Pattern.compile("(?i)\\b(vend\\w*|vente)\\b");
    private static final int PAGES_PER_CATEGORY = 2, MAX_HITS = 200, FRESH_DAYS = 30;

    public record SearchRequest(
            @Schema(description = "Localite ou quartier du centre", example = "Kegué") @NotBlank @Size(max = 150) String locality,
            @Schema(description = "Perimetre autour du centre, en km ; defaut 5", example = "5") @DecimalMin("0.5") @DecimalMax("100") Double radiusKm,
            @Schema(description = "Categories (appartements, villas...) ; defaut : logements") List<@Size(max = 60) String> categories,
            @Schema(description = "LOCATION ou VENTE ; absent = toutes") @Pattern(regexp = "LOCATION|VENTE") String offer,
            @Schema(description = "Vrai : relit d'abord les sites ; faux : cherche seulement dans les annonces deja gardees") Boolean refresh,
            @Schema(description = "Nombre maximum de nouvelles annonces lues par site ; defaut 20") @Min(1) @Max(100) Integer maxNew) {}

    /** matchedPlace : quartier retrouve dans le texte de l'annonce. */
    public record Hit(Long id, String source, String url, String title, BigDecimal price, String offer, String category, String location,
                      String matchedPlace, double distanceKm, String imageUrl, LocalDateTime scrapedAt) {}

    /** unlocated : annonces gardees dont aucun quartier du perimetre n'est cite (donc ni retenues ni ecartees avec certitude). */
    public record SearchResponse(double centerLat, double centerLng, String centerLabel, int scanned, int added, int unlocated,
                                 List<String> errors, List<Hit> hits) {}

    public record Category(String slug, String label) {}

    private static final List<String> HOUSING = List.of("appartements", "appartements-meubles", "villas", "chambres");

    private final List<ListingSource> sources;
    private final Geocoder geocoder;
    private final PlaceFinder placeFinder;
    private final ProspectListingRepository repository;

    public List<Category> categories() {
        Map<String, String> all = new LinkedHashMap<>();
        sources.forEach(s -> s.categories().forEach(all::putIfAbsent));
        return all.entrySet().stream().map(e -> new Category(e.getKey(), e.getValue())).toList();
    }

    public SearchResponse search(SearchRequest r) {
        Geocoder.Place center;
        try {
            center = geocoder.locate(r.locality()).orElseThrow(() -> new BusinessRuleException("Localité introuvable : " + r.locality()));
        } catch (IOException e) {
            throw new BusinessRuleException("Géolocalisation indisponible pour le moment, réessayez : " + e.getMessage());
        }
        double radius = r.radiusKm() != null ? r.radiusKm() : 5;
        List<String> categories = r.categories() == null || r.categories().isEmpty() ? HOUSING : r.categories();
        Run run = new Run();
        if (Boolean.TRUE.equals(r.refresh()))
            for (ListingSource s : sources) refresh(s, categories, r.maxNew() != null ? r.maxNew() : 20, run);

        Geo.Point c = center.point();
        List<Hit> hits = new ArrayList<>();
        List<PlaceFinder.Place> places = new ArrayList<>(List.of(new PlaceFinder.Place(r.locality(), c))); // la localite saisie compte comme quartier du centre
        try {
            places.addAll(placeFinder.around(c, radius));
        } catch (IOException e) {
            run.error("Quartiers voisins indisponibles : " + e.getMessage());
        }
        int unlocated = byText(places, c, radius, categories, r.offer(), hits);
        hits.sort(Comparator.comparingDouble(Hit::distanceKm));
        return new SearchResponse(c.lat(), c.lng(), center.label(), run.scanned, run.added, unlocated, run.errors, hits.stream().limit(MAX_HITS).toList());
    }

    /** Une annonce vue il y a plus de FRESH_DAYS jours est peut-etre deja louee ou retiree : on ne la propose plus. */
    private static boolean wanted(ProspectListing l, List<String> categories, String offer) {
        return categories.contains(l.getCategory()) && (offer == null || offer.equals(l.getOffer()))
                && l.getScrapedAt().isAfter(LocalDateTime.now().minusDays(FRESH_DAYS));
    }

    /**
     * Les sites donnent la ville, pas le quartier : on cherche, dans le texte de chaque annonce, le nom d'un quartier du perimetre.
     * Plusieurs quartiers cites : le plus proche du centre. Renvoie le nombre d'annonces ou aucun quartier du perimetre n'est cite.
     */
    // shortcut: charge toutes les annonces a chaque recherche ; a passer en requete SQL si elles depassent quelques milliers
    private int byText(List<PlaceFinder.Place> places, Geo.Point c, double radius, List<String> categories, String offer, List<Hit> out) {
        List<Map.Entry<String, PlaceFinder.Place>> named = places.stream().map(p -> Map.entry(normalize(p.name()), p)).filter(e -> e.getKey().length() >= 3).toList();
        int unlocated = 0;
        for (ProspectListing l : repository.findAll()) {
            if (!wanted(l, categories, offer)) continue;
            String text = " " + normalize(l.getTitle() + " " + (l.getDescription() == null ? "" : l.getDescription())) + " ";
            PlaceFinder.Place best = null;
            double bestKm = Double.MAX_VALUE;
            for (var e : named) {
                double km = Geo.distanceKm(c, e.getValue().point());
                if (km < bestKm && km <= radius && text.contains(" " + e.getKey() + " ")) {
                    best = e.getValue();
                    bestKm = km;
                }
            }
            if (best == null) unlocated++;
            else out.add(hit(l, best.name(), bestKm));
        }
        return unlocated;
    }

    private static Hit hit(ProspectListing l, String place, double km) {
        return new Hit(l.getId(), l.getSource(), l.getUrl(), l.getTitle(), l.getPrice(), l.getOffer(), l.getCategory(), l.getLocation(), place,
                Math.round(km * 10) / 10.0, l.getImageUrl(), l.getScrapedAt());
    }

    /** Minuscules, sans accents, mots separes par un seul espace : « Hédzranawoé » et « hedzranawoe » se valent. */
    static String normalize(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase().replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static final class Run {
        int scanned, added;
        final List<String> errors = new ArrayList<>();

        void error(String message) {
            log.warn("Prospection : {}", message);
            if (errors.size() < 10) errors.add(message);
        }
    }

    /** Lit les nouvelles annonces d'un site (celles deja connues ne sont jamais relues) ; une panne d'un site n'arrete pas les autres. */
    private void refresh(ListingSource source, List<String> categories, int maxNew, Run run) {
        int budget = maxNew;
        for (String category : categories) {
            if (!source.categories().containsKey(category) || budget <= 0) continue;
            List<Card> cards;
            try {
                cards = source.cards(category, PAGES_PER_CATEGORY);
            } catch (IOException e) {
                run.error(source.name() + " / " + category + " : " + e.getMessage());
                continue;
            }
            run.scanned += cards.size();
            Set<String> known = Set.copyOf(repository.existingUrls(cards.stream().map(Card::url).toList()));
            for (Card card : cards) {
                if (known.contains(card.url())) continue;
                if (budget-- <= 0) break;
                try {
                    Detail d = source.detail(card).orElse(new Detail(""));
                    if (d.description().isBlank()) continue; // page incomplete : non gardee, relue a la prochaine actualisation
                    repository.save(listing(source.name(), card, d));
                    run.added++;
                } catch (IOException e) {
                    run.error(source.name() + " : " + e.getMessage());
                } catch (org.springframework.dao.DataIntegrityViolationException e) {
                    // meme annonce enregistree en parallele par une autre prospection : rien a faire
                }
            }
        }
    }

    private static ProspectListing listing(String source, Card card, Detail d) {
        ProspectListing l = new ProspectListing();
        l.setSource(source);
        l.setUrl(cut(card.url(), 500));
        l.setTitle(cut(card.title(), 300));
        l.setPrice(card.price());
        l.setCategory(card.category());
        l.setLocation(cut(card.location(), 200));
        l.setImageUrl(cut(card.imageUrl(), 500));
        l.setDescription(cut(d.description(), 1000));
        l.setOffer(offer(card.title() + " " + d.description()));
        return l;
    }

    /** « Location », « à louer » -> LOCATION ; « à vendre », « vente » -> VENTE ; le premier mot rencontre l'emporte ; sinon l'annonce ne le dit pas. */
    static String offer(String text) {
        var rent = RENT.matcher(text);
        var sale = SALE.matcher(text);
        boolean r = rent.find(), s = sale.find();
        if (r && s) return rent.start() <= sale.start() ? "LOCATION" : "VENTE";
        return r ? "LOCATION" : s ? "VENTE" : null;
    }

    private static String cut(String s, int max) {
        return s == null ? null : s.length() <= max ? s : s.substring(0, max);
    }
}
