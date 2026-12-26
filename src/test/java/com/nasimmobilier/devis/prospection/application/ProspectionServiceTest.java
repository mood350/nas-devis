package com.nasimmobilier.devis.prospection.application;

import com.nasimmobilier.devis.prospection.application.ListingSource.Card;
import com.nasimmobilier.devis.prospection.application.ListingSource.Detail;
import com.nasimmobilier.devis.prospection.application.ProspectionService.SearchRequest;
import com.nasimmobilier.devis.prospection.domain.ProspectListing;
import com.nasimmobilier.devis.prospection.domain.ProspectListingRepository;
import com.nasimmobilier.devis.shared.BusinessRuleException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProspectionServiceTest {

    private static final Geocoder CENTER = l -> Optional.of(new Geocoder.Place(new Geo.Point(6.17, 1.23), "Lomé"));
    private static final PlaceFinder NO_PLACES = (c, r) -> List.of();

    private static ProspectListingRepository repo() {
        ProspectListingRepository repo = mock(ProspectListingRepository.class);
        when(repo.existingUrls(any())).thenReturn(List.of());
        when(repo.findAll()).thenReturn(List.of());
        return repo;
    }

    /** Source de test : trois annonces a, b, c ; `detail` decide de ce que chacune donne. */
    private abstract static class Fake implements ListingSource {
        final List<String> read = new ArrayList<>();

        public String name() { return "Ok"; }
        public Map<String, String> categories() { return Map.of("appartements", "Appartements"); }
        public List<Card> cards(String category, int pages) throws IOException { return List.of(card("a", null), card("b", null), card("c", null)); }
        Card card(String url, String image) { return new Card(url, "Appartement " + url, null, "Lomé", image, "appartements"); }
        public Optional<Detail> detail(Card c) throws IOException {
            read.add(c.url());
            return Optional.of(read(c));
        }
        abstract Detail read(Card c) throws IOException;
    }

    /** Un site en panne ne doit pas arreter les autres ; maxNew borne le nombre de pages d'annonces lues. */
    @Test
    void refreshSurvivesAFailingSiteAndRespectsTheBudget() {
        ProspectListingRepository repo = repo();
        ListingSource down = new Fake() {
            public String name() { return "En panne"; }
            public List<Card> cards(String category, int pages) throws IOException { throw new IOException("HTTP 503"); }
            Detail read(Card c) { return new Detail(""); }
        };
        Fake ok = new Fake() {
            Detail read(Card c) throws IOException {
                if (c.url().equals("b")) throw new IOException("HTTP 500");
                return new Detail("Quartier Kégué");
            }
        };
        var service = new ProspectionService(List.of(down, ok), CENTER, NO_PLACES, repo);

        var res = service.search(new SearchRequest("Kégué", 5.0, List.of("appartements"), null, true, 2));

        assertEquals(List.of("a", "b"), ok.read, "maxNew=2 : la 3e annonce n'est jamais lue");
        assertEquals(1, res.added(), "a est gardée, b a échoué");
        assertEquals(2, res.errors().size(), "les deux pannes sont signalées, sans arrêter la recherche");
        verify(repo).deleteOlderThan(any()); // les annonces trop anciennes sont purgées à chaque actualisation
    }

    /** La premiere categorie ne doit pas consommer toute la limite ; ce qu'une categorie n'utilise pas sert aux suivantes. */
    @Test
    void everyChosenCategoryGetsAShareOfTheLimit() {
        Fake two = new Fake() {
            public Map<String, String> categories() { return Map.of("appartements", "Appartements", "villas", "Villas"); }
            public List<Card> cards(String category, int pages) { return List.of(card(category + "1", null), card(category + "2", null), card(category + "3", null)); }
            Detail read(Card c) { return new Detail("Quartier Kégué"); }
        };
        var service = new ProspectionService(List.of(two), CENTER, NO_PLACES, repo());

        service.search(new SearchRequest("Kégué", 5.0, List.of("appartements", "villas"), null, true, 4));

        assertEquals(List.of("appartements1", "appartements2", "villas1", "villas2"), two.read);
    }

    /** Une seconde actualisation pendant la premiere est refusee, puis de nouveau possible ensuite. */
    @Test
    void onlyOneRefreshRunsAtATime() {
        var holder = new ProspectionService[1];
        var request = new SearchRequest("Kégué", 5.0, List.of("appartements"), null, true, 1);
        var refusals = new ArrayList<String>();
        Fake slow = new Fake() {
            public List<Card> cards(String category, int pages) {
                refusals.add(assertThrows(BusinessRuleException.class, () -> holder[0].search(request)).getMessage());
                return List.of();
            }
            Detail read(Card c) { return new Detail(""); }
        };
        holder[0] = new ProspectionService(List.of(slow), CENTER, NO_PLACES, repo());

        holder[0].search(request);
        holder[0].search(request);

        assertEquals(2, refusals.size(), "la 2e actualisation a bien eu lieu, et chaque appel imbriqué a été refusé");
    }

    /** L'ecran suit la lecture : etape renseignee pendant, effacee apres. */
    @Test
    void progressIsVisibleOnlyWhileSitesAreRead() {
        var holder = new ProspectionService[1];
        var seen = new ArrayList<ProspectionService.Progress>();
        Fake ok = new Fake() {
            Detail read(Card c) {
                seen.add(holder[0].progress());
                return new Detail("Quartier Kégué");
            }
        };
        holder[0] = new ProspectionService(List.of(ok), CENTER, NO_PLACES, repo());

        holder[0].search(new SearchRequest("Kégué", 5.0, List.of("appartements"), null, true, 10));

        assertEquals(new ProspectionService.Progress("Ok / Appartements : lecture de la nouvelle annonce 3", 0, 1), seen.get(2));
        assertNull(holder[0].progress());
    }

    /** Un prix « 1.500.000 » ou une adresse inattendue dans UNE annonce ne doit pas faire perdre toute la lecture. */
    @Test
    void oneMalformedAdDoesNotStopTheRefresh() {
        Fake ok = new Fake() {
            Detail read(Card c) { return new Detail("Quartier Kégué"); } // inutilisé : detail() est redéfini

            @Override
            public Optional<Detail> detail(Card c) {
                read.add(c.url());
                if (c.url().equals("b")) throw new NumberFormatException("prix 1.500.000");
                return Optional.of(new Detail("Quartier Kégué"));
            }
        };
        var service = new ProspectionService(List.of(ok), CENTER, NO_PLACES, repo());

        var res = service.search(new SearchRequest("Kégué", 5.0, List.of("appartements"), null, true, 10));

        assertEquals(List.of("a", "b", "c"), ok.read, "c est lue malgré l'erreur sur b");
        assertEquals(2, res.added());
        assertEquals(1, res.errors().size());
    }

    @Test
    void refreshStopsWhenTheTimeBudgetIsSpent() {
        Fake ok = new Fake() { Detail read(Card c) { return new Detail("Quartier Kégué"); } };
        var service = new ProspectionService(List.of(ok), CENTER, NO_PLACES, repo());
        service.budgetMs = 0;

        var res = service.search(new SearchRequest("Kégué", 5.0, List.of("appartements"), null, true, 10));

        assertEquals(List.of(), ok.read);
        assertEquals(1, res.errors().size());
        assertEquals(true, res.errors().get(0).startsWith("Lecture interrompue"));
    }

    /** L'auteur d'une annonce ne choisit pas les photos que notre navigateur charge : seules celles du site sont gardées. */
    @Test
    void photosFromOtherHostsAreNotStored() {
        ProspectListingRepository repo = repo();
        Fake ok = new Fake() {
            public Set<String> imageHosts() { return Set.of("img.test"); }
            public List<Card> cards(String category, int pages) { return List.of(card("a", "https://img.test/a.jpg"), card("b", "https://evil.test/pixel.gif"), card("c", "http://img.test/c.jpg")); }
            Detail read(Card c) { return new Detail("Quartier Kégué"); }
        };
        new ProspectionService(List.of(ok), CENTER, NO_PLACES, repo).search(new SearchRequest("Kégué", 5.0, List.of("appartements"), null, true, 10));

        ArgumentCaptor<ProspectListing> saved = ArgumentCaptor.forClass(ProspectListing.class);
        verify(repo, atLeastOnce()).save(saved.capture());
        assertEquals("https://img.test/a.jpg", saved.getAllValues().get(0).getImageUrl());
        assertNull(saved.getAllValues().get(1).getImageUrl(), "autre serveur");
        assertNull(saved.getAllValues().get(2).getImageUrl(), "pas en https");
    }

    /** La meme annonce publiee sur deux sites (meme titre, meme prix) ne sort qu'une fois. */
    @Test
    void sameAdOnTwoSitesAppearsOnce() {
        ProspectListingRepository repo = repo();
        when(repo.findAll()).thenReturn(List.of(listing("CoinAfrique", "https://a.test/1"), listing("LogerTogo", "https://b.test/2")));
        var res = new ProspectionService(List.of(), CENTER, NO_PLACES, repo).search(new SearchRequest("Kégué", 5.0, List.of("appartements"), null, false, null));

        assertEquals(1, res.hits().size());
    }

    /** Sur un meme site, deux titres identiques sont deux annonces differentes. */
    @Test
    void identicalTitlesOnTheSameSiteAreBothShown() {
        ProspectListingRepository repo = repo();
        when(repo.findAll()).thenReturn(List.of(listing("CoinAfrique", "https://a.test/1"), listing("CoinAfrique", "https://a.test/2")));
        var res = new ProspectionService(List.of(), CENTER, NO_PLACES, repo).search(new SearchRequest("Kégué", 5.0, List.of("appartements"), null, false, null));

        assertEquals(2, res.hits().size());
    }

    /** Une annonce encore listee est marquee « vue » AVANT la purge, sinon elle serait effacee puis relue comme neuve. */
    @Test
    void stillListedAdsAreMarkedSeenBeforeOldOnesArePurged() {
        ProspectListingRepository repo = repo();
        when(repo.existingUrls(any())).thenReturn(List.of("a"));
        Fake ok = new Fake() { Detail read(Card c) { return new Detail("Quartier Kégué"); } };
        new ProspectionService(List.of(ok), CENTER, NO_PLACES, repo).search(new SearchRequest("Kégué", 5.0, List.of("appartements"), null, true, 10));

        InOrder order = inOrder(repo);
        order.verify(repo).markSeen(eq(Set.of("a")), any());
        order.verify(repo).deleteOlderThan(any());
        assertEquals(List.of("b", "c"), ok.read, "a est connue : pas relue");
    }

    /** La valeur « location / vente » du site prime sur les mots du titre ; une page sans texte est signalee une fois. */
    @Test
    void siteDeclaredOfferWinsAndEmptyPagesAreReported() {
        ProspectListingRepository repo = repo();
        Fake ok = new Fake() {
            public String siteOffer(Card card, Detail detail) { return "VENTE"; }
            Detail read(Card c) { return new Detail(c.url().equals("a") ? "Maison de location à vendre" : ""); }
        };
        var res = new ProspectionService(List.of(ok), CENTER, NO_PLACES, repo).search(new SearchRequest("Kégué", 5.0, List.of("appartements"), null, true, 10));

        ArgumentCaptor<ProspectListing> saved = ArgumentCaptor.forClass(ProspectListing.class);
        verify(repo).save(saved.capture());
        assertEquals("VENTE", saved.getValue().getOffer());
        assertEquals(1, res.errors().size(), "b et c sont vides : un seul message");
    }

    private static ProspectListing listing(String source, String url) {
        ProspectListing l = new ProspectListing();
        l.setSource(source);
        l.setUrl(url);
        l.setTitle("Location appartement 2 chambres - Kégué");
        l.setPrice(new BigDecimal("100000"));
        l.setCategory("appartements");
        l.setDescription("Quartier Kégué");
        return l;
    }

    @Test
    void offerIsTheFirstWordFound() {
        assertEquals("LOCATION", ProspectionService.offer("Location appartement 2 chambres"));
        assertEquals("VENTE", ProspectionService.offer("Villa à vendre, ancien loyer 100000"));
        assertEquals("LOCATION", ProspectionService.offer("À louer, vente possible plus tard"));
        assertEquals(null, ProspectionService.offer("Appartement"));
        assertEquals(null, ProspectionService.offer("Visite chaque vendredi"));
    }
}
