package com.nasimmobilier.devis.prospection;

import com.nasimmobilier.devis.prospection.application.Geo;
import com.nasimmobilier.devis.prospection.application.Geocoder;
import com.nasimmobilier.devis.prospection.application.ListingSource;
import com.nasimmobilier.devis.prospection.application.PlaceFinder;
import com.nasimmobilier.devis.prospection.domain.ProspectListing;
import com.nasimmobilier.devis.prospection.domain.ProspectListingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProspectionTest {

    /** Centre fixe (Lomé) et un faux site : aucun appel reseau dans les tests. */
    @TestConfiguration
    static class Fakes {
        @Bean
        @Primary
        Geocoder geocoder() {
            return l -> l.equals("Nulle part") ? Optional.empty() : Optional.of(new Geocoder.Place(new Geo.Point(6.17, 1.23), "Lomé, Togo"));
        }

        /** Quartiers connus autour du centre : Hédzranawoé à ~1,1 km, Baguida à ~25 km. */
        @Bean
        @Primary
        PlaceFinder places() {
            return (center, radiusKm) -> List.of(new PlaceFinder.Place("Hédzranawoé", new Geo.Point(6.18, 1.23)), new PlaceFinder.Place("Baguida", new Geo.Point(6.40, 1.23)));
        }

        @Bean
        ListingSource fakeSource() {
            return new ListingSource() {
                public String name() { return "Faux site"; }
                public Map<String, String> categories() { return Map.of("appartements", "Appartements", "villas", "Villas"); }
                public List<Card> cards(String category, int pages) {
                    if (!category.equals("appartements")) return List.of();
                    return List.of(card("kegue", "Location appartement"), card("exact", "Appartement avec position"), card("quartier", "Appartement"), card("baguida", "Appartement à vendre"), card("inconnu", "Appartement"));
                }
                public Optional<Detail> detail(Card c) {
                    return Optional.of(switch (c.url()) {
                        case "https://faux.test/exact" -> new Detail("Appartement bien placé", null, null, null, 6.175, 1.23, null); // position exacte, ~0,6 km
                        case "https://faux.test/kegue" -> new Detail("Bel appartement à Kégué");                    // le centre saisi
                        case "https://faux.test/quartier" -> new Detail("À louer, quartier HEDZRANAWOE route");     // accents et casse ignorés
                        case "https://faux.test/baguida" -> new Detail("Villa à vendre à Baguida");
                        default -> new Detail("Quartier calme");                                                    // aucun quartier connu
                    });
                }
                private Card card(String slug, String title) {
                    return new Card("https://faux.test/" + slug, title, new BigDecimal("150000"), "Lomé, Togo", null, "appartements");
                }
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ProspectListingRepository listings;

    private String search(String body) throws Exception {
        return mvc.perform(post("/api/prospection/search").contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getContentAsString();
    }

    @Test
    void distanceIsInKilometres() {
        assertEquals(111.19, Geo.distanceKm(new Geo.Point(0, 0), new Geo.Point(0, 1)), 0.05);
    }

    @Test
    void searchKeepsOnlyListingsInsideTheRadiusAndNeverRereadsKnownOnes() throws Exception {
        // une annonce vue il y a 40 jours cite le centre : elle est peut-être déjà louée, jamais proposée
        ProspectListing old = new ProspectListing();
        old.setSource("Faux site");
        old.setUrl("https://faux.test/vieux");
        old.setTitle("Location ancienne");
        old.setCategory("appartements");
        old.setOffer("LOCATION");
        old.setDescription("Kégué");
        old.setScrapedAt(LocalDateTime.now().minusDays(40));
        listings.save(old);
        // 1re lecture : 4 annonces ; 5 km autour de Kégué : le centre cité (0 km) + Hédzranawoé (1,1 km) ; Baguida (25 km) et « inconnu » hors périmètre
        mvc.perform(post("/api/prospection/search").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locality\":\"Kegué\",\"radiusKm\":5,\"refresh\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scanned").value(5)).andExpect(jsonPath("$.added").value(5))
                .andExpect(jsonPath("$.hits.length()").value(3)).andExpect(jsonPath("$.unlocated").value(2)) // « baguida » et « inconnu » : aucun quartier du périmètre
                .andExpect(jsonPath("$.hits[0].url").value("https://faux.test/kegue")).andExpect(jsonPath("$.hits[0].offer").value("LOCATION"))
                .andExpect(jsonPath("$.hits[0].matchedPlace").value("Kegué")).andExpect(jsonPath("$.hits[0].distanceKm").value(0.0))
                .andExpect(jsonPath("$.hits[1].url").value("https://faux.test/exact")).andExpect(jsonPath("$.hits[1].matchedPlace").doesNotExist())
                .andExpect(jsonPath("$.hits[2].url").value("https://faux.test/quartier")).andExpect(jsonPath("$.hits[2].matchedPlace").value("Hédzranawoé"))
                .andExpect(jsonPath("$.hits[2].distanceKm").value(org.hamcrest.Matchers.closeTo(1.1, 0.2)));
        // l'actualisation a purgé l'annonce de 40 jours
        org.junit.jupiter.api.Assertions.assertTrue(listings.findAll().stream().noneMatch(l -> l.getUrl().equals("https://faux.test/vieux")));
        // 2e lecture : rien de nouveau ; 50 km ramène Baguida (VENTE), triée en dernier
        mvc.perform(post("/api/prospection/search").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locality\":\"Kegué\",\"radiusKm\":50,\"refresh\":true}"))
                .andExpect(jsonPath("$.added").value(0)).andExpect(jsonPath("$.hits.length()").value(4))
                .andExpect(jsonPath("$.hits[3].matchedPlace").value("Baguida")).andExpect(jsonPath("$.hits[3].offer").value("VENTE"));
        // filtre d'offre, sans relire les sites
        mvc.perform(post("/api/prospection/search").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locality\":\"Kegué\",\"radiusKm\":50,\"offer\":\"VENTE\"}"))
                .andExpect(jsonPath("$.scanned").value(0)).andExpect(jsonPath("$.hits.length()").value(1));
    }

    @Test
    void badRequestsAreRefused() throws Exception {
        mvc.perform(post("/api/prospection/search").contentType(MediaType.APPLICATION_JSON).content("{\"locality\":\"Nulle part\"}")).andExpect(status().isUnprocessableContent());
        mvc.perform(post("/api/prospection/search").contentType(MediaType.APPLICATION_JSON).content("{\"locality\":\"Kegué\",\"radiusKm\":500}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/prospection/search").contentType(MediaType.APPLICATION_JSON).content("{\"radiusKm\":5}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/prospection/categories")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    }
}
