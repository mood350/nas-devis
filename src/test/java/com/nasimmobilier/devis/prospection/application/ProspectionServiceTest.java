package com.nasimmobilier.devis.prospection.application;

import com.nasimmobilier.devis.prospection.application.ListingSource.Card;
import com.nasimmobilier.devis.prospection.application.ListingSource.Detail;
import com.nasimmobilier.devis.prospection.application.ProspectionService.SearchRequest;
import com.nasimmobilier.devis.prospection.domain.ProspectListingRepository;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProspectionServiceTest {

    /** Un site en panne ne doit pas arreter les autres ; maxNew borne le nombre de pages d'annonces lues. */
    @Test
    void refreshSurvivesAFailingSiteAndRespectsTheBudget() {
        ProspectListingRepository repo = mock(ProspectListingRepository.class);
        when(repo.existingUrls(any())).thenReturn(List.of());
        when(repo.findAll()).thenReturn(List.of());
        List<String> read = new ArrayList<>();
        ListingSource down = new ListingSource() {
            public String name() { return "En panne"; }
            public Map<String, String> categories() { return Map.of("appartements", "Appartements"); }
            public List<Card> cards(String category, int pages) throws IOException { throw new IOException("HTTP 503"); }
            public Optional<Detail> detail(Card c) { return Optional.empty(); }
        };
        ListingSource ok = new ListingSource() {
            public String name() { return "Ok"; }
            public Map<String, String> categories() { return Map.of("appartements", "Appartements"); }
            public List<Card> cards(String category, int pages) {
                return List.of(card("a"), card("b"), card("c"));
            }
            public Optional<Detail> detail(Card c) throws IOException {
                read.add(c.url());
                if (c.url().equals("b")) throw new IOException("HTTP 500");
                return Optional.of(new Detail("Quartier Kégué"));
            }
            private Card card(String url) { return new Card(url, "Appartement", null, "Lomé", null, "appartements"); }
        };
        var service = new ProspectionService(List.of(down, ok), l -> Optional.of(new Geocoder.Place(new Geo.Point(6.17, 1.23), "Lomé")), (c, r) -> List.of(), repo);

        var res = service.search(new SearchRequest("Kégué", 5.0, List.of("appartements"), null, true, 2));

        assertEquals(List.of("a", "b"), read, "maxNew=2 : la 3e annonce n'est jamais lue");
        assertEquals(1, res.added(), "a est gardée, b a échoué");
        assertEquals(2, res.errors().size(), "les deux pannes sont signalées, sans arrêter la recherche");
    }

    @Test
    void offerIsTheFirstWordFound() {
        assertEquals("LOCATION", ProspectionService.offer("Location appartement 2 chambres"));
        assertEquals("VENTE", ProspectionService.offer("Villa à vendre, ancien loyer 100000"));
        assertEquals("LOCATION", ProspectionService.offer("À louer, vente possible plus tard"));
        assertEquals(null, ProspectionService.offer("Appartement"));
    }
}
