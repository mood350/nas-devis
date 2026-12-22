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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Prospection : choisit un centre (la localite saisie), un perimetre en km, puis rassemble les annonces des sites branches.
 * Volontairement sans @Transactional : les lectures reseau (lentes) ne doivent pas garder une connexion SQL ouverte.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProspectionService {

    private static final java.util.regex.Pattern RENT = java.util.regex.Pattern.compile("(?i)\\b(locat\\w*|louer|loue|loyer)\\b");
    private static final java.util.regex.Pattern SALE = java.util.regex.Pattern.compile("(?i)\\b(vendre|vends?|vendu\\w*|vente\\w*)\\b");
    private static final int PAGES_PER_CATEGORY = 2, MAX_HITS = 200, FRESH_DAYS = 30;

    public record SearchRequest(
            @Schema(description = "Localite ou quartier du centre", example = "Kegué") @NotBlank @Size(max = 150) String locality,
            @Schema(description = "Perimetre autour du centre, en km ; defaut 5", example = "5") @DecimalMin("0.5") @DecimalMax("100") Double radiusKm,
            @Schema(description = "Categories (appartements, villas...) ; defaut : logements") @Size(max = 20) List<@Size(max = 60) String> categories,
            @Schema(description = "LOCATION ou VENTE ; absent = toutes") @Pattern(regexp = "LOCATION|VENTE") String offer,
            @Schema(description = "Vrai : relit d'abord les sites ; faux : cherche seulement dans les annonces deja gardees") Boolean refresh,
            @Schema(description = "Nombre maximum de nouvelles annonces lues par site ; defaut 20") @Min(1) @Max(100) Integer maxNew) {}

    /** matchedPlace : quartier retrouve dans le texte de l'annonce (nul si la position vient du site). */
    public record Hit(Long id, String source, String url, String title, BigDecimal price, String offer, String category, String location,
                      String matchedPlace, double distanceKm, String pricePeriod, String imageUrl, LocalDateTime scrapedAt) {}

    /** unlocated : annonces gardees dont aucun quartier du perimetre n'est cite (donc ni retenues ni ecartees avec certitude). */
    public record SearchResponse(double centerLat, double centerLng, String centerLabel, int scanned, int added, int unlocated,
                                 List<String> errors, List<Hit> hits) {}

    public record Category(String slug, String label) {}

    /** Avancement de l'actualisation en cours : done sur total couples (site, categorie) deja lus. */
    public record Progress(String step, int done, int total) {}

    private static final List<String> HOUSING = List.of("appartements", "villas", "chambres");

    /** Duree maximale d'une actualisation (l'ecran abandonne apres 3 minutes) ; modifiable par les tests. */
    long budgetMs = 120_000;
    /** Une seule actualisation a la fois : en lancer en boucle occuperait tous les threads et surchargerait les sites. */
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private volatile Progress progress;

    private final List<ListingSource> sources;
    private final Geocoder geocoder;
    private final PlaceFinder placeFinder;
    private final ProspectListingRepository repository;

    public List<Category> categories() {
        Map<String, String> all = new LinkedHashMap<>();
        sources.forEach(s -> s.categories().forEach(all::putIfAbsent));
        return all.entrySet().stream().map(e -> new Category(e.getKey(), e.getValue())).toList();
    }

    /** Nul hors lecture des sites. */
    public Progress progress() {
        return progress;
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
        Run run = new Run(System.currentTimeMillis() + budgetMs);
        if (Boolean.TRUE.equals(r.refresh())) {
            if (!refreshing.compareAndSet(false, true))
                throw new BusinessRuleException("Une actualisation est déjà en cours : réessayez dans quelques minutes");
            run.total = (int) sources.stream().mapToLong(s -> categories.stream().filter(s.categories()::containsKey).count()).sum();
            try {
                readAll(categories, r.maxNew() != null ? r.maxNew() : 20, run);
                repository.deleteOlderThan(LocalDateTime.now().minusDays(FRESH_DAYS)); // apres la lecture : seules les annonces disparues des listes vieillissent
            } finally {
                progress = null;
                refreshing.set(false);
            }
        }

        Geo.Point c = center.point();
        List<Hit> hits = new ArrayList<>(byPosition(c, radius, categories, r.offer()));
        List<PlaceFinder.Place> places = new ArrayList<>(List.of(new PlaceFinder.Place(r.locality(), c))); // la localite saisie compte comme quartier du centre
        try {
            places.addAll(placeFinder.around(c, radius));
        } catch (IOException e) {
            run.error("Quartiers voisins indisponibles : " + e.getMessage());
        }
        int unlocated = byText(places, c, radius, categories, r.offer(), hits);
        hits.sort(Comparator.comparingDouble(Hit::distanceKm));
        // la meme annonce publiee sur plusieurs sites (meme titre, meme prix) : on garde le site de la plus proche. Sur un meme
        // site, deux titres identiques sont deux annonces (« Chambre salon » a 10 000 existe chez plusieurs vendeurs)
        Map<String, String> firstSite = new java.util.HashMap<>();
        List<Hit> unique = hits.stream().filter(h -> h.source().equals(firstSite.computeIfAbsent(normalize(h.title()) + "|" + h.price(), k -> h.source())))
                .limit(MAX_HITS).toList();
        return new SearchResponse(c.lat(), c.lng(), center.label(), run.scanned, run.added, unlocated, run.errors, unique);
    }

    /** Une annonce disparue des listes depuis plus de FRESH_DAYS jours est sans doute louee ou retiree : on ne la propose plus. */
    private static boolean wanted(ProspectListing l, List<String> categories, String offer) {
        return categories.contains(l.getCategory()) && (offer == null || offer.equals(l.getOffer()))
                && l.getScrapedAt().isAfter(LocalDateTime.now().minusDays(FRESH_DAYS));
    }

    /** Annonces dont le site donne la position exacte : boite englobante (carre) puis disque. */
    private List<Hit> byPosition(Geo.Point c, double radius, List<String> categories, String offer) {
        double dLat = radius / 111.0, dLng = radius / (111.0 * Math.max(0.01, Math.cos(Math.toRadians(c.lat()))));
        return repository.findByLatitudeBetweenAndLongitudeBetween(c.lat() - dLat, c.lat() + dLat, c.lng() - dLng, c.lng() + dLng).stream()
                .filter(l -> wanted(l, categories, offer))
                .map(l -> hit(l, null, Geo.distanceKm(c, new Geo.Point(l.getLatitude(), l.getLongitude()))))
                .filter(h -> h.distanceKm() <= radius).toList();
    }

    /**
     * Annonces sans position exacte : les sites donnent la ville, pas le quartier : on cherche, dans le texte de chaque annonce, le nom d'un quartier du perimetre.
     * Plusieurs quartiers cites : le plus proche du centre. Renvoie le nombre d'annonces ou aucun quartier du perimetre n'est cite.
     */
    // shortcut: charge toutes les annonces a chaque recherche ; a passer en requete SQL si elles depassent quelques milliers
    private int byText(List<PlaceFinder.Place> places, Geo.Point c, double radius, List<String> categories, String offer, List<Hit> out) {
        List<Map.Entry<String, PlaceFinder.Place>> named = places.stream().map(p -> Map.entry(normalize(p.name()), p)).filter(e -> e.getKey().length() >= 3).toList();
        int unlocated = 0;
        for (ProspectListing l : repository.findAll()) {
            if (l.getLatitude() != null || !wanted(l, categories, offer)) continue; // celles qui ont une position sont traitees par byPosition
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
                Math.round(km * 10) / 10.0, l.getPricePeriod(), l.getImageUrl(), l.getScrapedAt());
    }

    /** Minuscules, sans accents, mots separes par un seul espace : « Hédzranawoé » et « hedzranawoe » se valent. */
    static String normalize(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase().replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** Partage par les sites lus en parallele : ses compteurs ne changent que par ses methodes synchronisees. */
    private static final class Run {
        int scanned, added, done, total;
        final long deadline;
        private boolean interrupted;
        final List<String> errors = new ArrayList<>();

        Run(long deadline) {
            this.deadline = deadline;
        }

        /** Delai depasse : on rend ce qui est lu (signale une seule fois) ; la prochaine actualisation reprend la suite. */
        synchronized boolean late() {
            if (System.currentTimeMillis() < deadline) return false;
            if (!interrupted) { // ajoute meme si la liste des erreurs est pleine
                interrupted = true;
                errors.add("Lecture interrompue (delai atteint) : relancez l'actualisation pour lire la suite");
            }
            return true;
        }

        synchronized void scanned(int n) {
            scanned += n;
        }

        synchronized void added() {
            added++;
        }

        /** Une categorie d'un site vient d'etre lue (ou abandonnee). */
        synchronized void done() {
            done++;
        }

        synchronized int progressed() {
            return done;
        }

        synchronized void error(String message) {
            log.warn("Prospection : {}", message);
            if (errors.size() < 10 && !errors.contains(message)) errors.add(message);
        }
    }

    /** Les sites sont lus en meme temps (chacun a son rythme, voir PoliteHttp) : a la suite, les derniers ne tiendraient pas dans le delai. */
    private void readAll(List<String> categories, int maxNew, Run run) {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture.allOf(sources.stream().map(s -> CompletableFuture.runAsync(() -> refresh(s, categories, maxNew, run), pool))
                    .toArray(CompletableFuture[]::new)).join();
        }
    }

    /** Lit les nouvelles annonces d'un site (celles deja connues ne sont jamais relues) ; une panne d'un site n'arrete pas les autres. */
    private void refresh(ListingSource source, List<String> categories, int maxNew, Run run) {
        List<String> mine = categories.stream().filter(source.categories()::containsKey).toList();
        int left = maxNew;
        for (int i = 0; i < mine.size(); i++) {
            String category = mine.get(i);
            // chaque categorie a sa part : sinon la premiere prend tout ; ce qu'elle n'utilise pas passe aux suivantes
            int budget = (int) Math.ceil((double) left / (mine.size() - i));
            if (i > 0) run.done();
            if (run.late()) return;
            String step = source.name() + " / " + source.categories().get(category);
            progress = new Progress(step + " : liste des annonces", run.progressed(), run.total);
            List<Card> cards;
            try {
                cards = source.cards(category, PAGES_PER_CATEGORY);
            } catch (IOException | RuntimeException e) { // une page illisible ne doit pas arreter les autres
                run.error(source.name() + " / " + category + " : " + e.getMessage());
                continue;
            }
            run.scanned(cards.size());
            Set<String> known = Set.copyOf(repository.existingUrls(cards.stream().map(Card::url).toList()));
            if (!known.isEmpty()) repository.markSeen(known, LocalDateTime.now());
            for (Card card : cards) {
                if (known.contains(card.url())) continue;
                if (budget-- <= 0 || run.late()) break;
                left--;
                progress = new Progress(step + " : lecture de la nouvelle annonce " + (maxNew - left), run.progressed(), run.total);
                try {
                    Detail d = source.detail(card).orElse(new Detail(""));
                    if (d.description().isBlank()) { // page incomplete : non gardee, relue a la prochaine actualisation
                        run.error(source.name() + " : des pages d'annonces sont sans texte exploitable (le site a peut-être changé)");
                        continue;
                    }
                    repository.save(listing(source, card, d));
                    run.added();
                } catch (org.springframework.dao.DataIntegrityViolationException e) {
                    // meme annonce enregistree en parallele par une autre prospection : rien a faire
                } catch (IOException | RuntimeException e) { // un prix ou une adresse inattendus dans UNE annonce : on la saute, pas toute la lecture
                    run.error(source.name() + " : " + e);
                }
            }
        }
        if (!mine.isEmpty()) run.done();
    }

    private static ProspectListing listing(ListingSource source, Card card, Detail d) {
        ProspectListing l = new ProspectListing();
        l.setSource(source.name());
        l.setUrl(cut(card.url(), 500));
        l.setTitle(cut(d.title() != null ? d.title() : card.title(), 300));
        l.setPrice(card.price() != null ? card.price() : d.price());
        l.setCategory(card.category());
        l.setLocation(cut(card.location(), 200));
        l.setImageUrl(cut(safeImage(card.imageUrl() != null ? card.imageUrl() : d.imageUrl(), source.imageHosts()), 500));
        l.setLatitude(d.latitude());
        l.setLongitude(d.longitude());
        l.setPricePeriod(d.pricePeriod());
        l.setDescription(cut(d.description(), 1000));
        String declared = source.siteOffer(card, d);
        l.setOffer(declared != null ? declared : offer(card.title() + " " + d.description()));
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

    /** Une photo n'est gardee que si elle est en https chez le site lui-meme : l'auteur d'une annonce ne choisit pas ce que notre navigateur charge. */
    static String safeImage(String url, Set<String> hosts) {
        if (url == null) return null;
        try {
            java.net.URI u = java.net.URI.create(url);
            if ("https".equals(u.getScheme()) && hosts.contains(u.getHost())) return url;
            if (!url.isBlank()) log.warn("Photo ecartee (serveur non reconnu, le site a peut-etre change d'hebergeur) : {}", u.getHost());
            return null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String cut(String s, int max) {
        return s == null ? null : s.length() <= max ? s : s.substring(0, max);
    }
}
