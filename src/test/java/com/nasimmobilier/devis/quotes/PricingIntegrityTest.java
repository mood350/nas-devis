package com.nasimmobilier.devis.quotes;

import com.jayway.jsonpath.JsonPath;
import com.nasimmobilier.devis.pricing.application.PriceResolutionService;
import com.nasimmobilier.devis.pricing.domain.PriceObservation;
import com.nasimmobilier.devis.pricing.domain.PriceObservationRepository;
import com.nasimmobilier.devis.pricing.domain.PriceResolution;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Integrite des prix : resolution filtree en base, localites, fraicheur a l'emission, versions concurrentes. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PricingIntegrityTest {

    @Autowired MockMvc mvc;
    @Autowired PriceObservationRepository observations;
    @Autowired PriceResolutionService resolution;
    @Autowired JdbcTemplate jdbc;

    private static String uid() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static long id(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private String send(String url, String body, int expected) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }

    private long unitId(String code) throws Exception {
        String units = mvc.perform(get("/api/units?size=100")).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.<List<Object>>read(units, "$.content[?(@.code=='" + code + "')].id").get(0)).longValue();
    }

    private long material(String characteristics, boolean required) throws Exception {
        long cat = id(send("/api/categories", "{\"name\":\"cat-" + uid() + "\"}", 201));
        String chars = characteristics == null ? "" : ",\"characteristics\":\"" + characteristics + "\"";
        return id(send("/api/materials", "{\"reference\":\"R-" + uid() + "\",\"name\":\"Sable test\",\"categoryId\":" + cat
                + ",\"unitId\":" + unitId("m3") + chars + ",\"characteristicsRequired\":" + required + "}", 201));
    }

    private long supplier() throws Exception {
        return id(send("/api/suppliers", "{\"name\":\"S-" + uid() + "\"}", 201));
    }

    /** Observation validee inseree directement (rapide pour les gros volumes). */
    private PriceObservation observation(long mat, long supplier, String locality, String characteristics, String price, int daysAgo) throws Exception {
        PriceObservation o = new PriceObservation(mat, supplier, locality, unitId("m3"), new BigDecimal(price), LocalDate.now().minusDays(daysAgo),
                PriceObservation.SourceType.COMMERCIAL, characteristics, "test");
        o.validate();
        return o;
    }

    private PriceResolution resolve(long mat, String locality) {
        return resolution.resolve(mat, locality, LocalDate.now(), PriceObservation.SourceType.COMMERCIAL);
    }

    private String quote(long mat, String site) throws Exception {
        return send("/api/quotes", "{\"clientName\":\"Client\",\"projectTitle\":\"Mur\",\"siteLocation\":\"" + site + "\",\"lines\":[{\"materialId\":"
                + mat + ",\"quantity\":10},{\"designation\":\"Main d'oeuvre\",\"unit\":\"f\",\"quantity\":1,\"unitPrice\":5000}]}", 201);
    }

    /** Materiau "C1" avec deux observations validees a Lome (4800 / 5200) et, en plus, `others` observations plus recentes a Kara. */
    private long materialWithManyOtherCities(int others) throws Exception {
        long mat = material("C1", false);
        long a = supplier(), b = supplier();
        List<PriceObservation> all = new ArrayList<>();
        all.add(observation(mat, a, "Lomé", "C1", "4800", 30));
        all.add(observation(mat, b, "Lomé", "C1", "5200", 30));
        for (int i = 0; i < others; i++) all.add(observation(mat, i % 2 == 0 ? a : b, "Kara", "C1", "9000", 1));
        observations.saveAll(all);
        return mat;
    }

    // ---------- resolution : filtres avant la limite ----------

    @Test
    void moreThan200RecentObservationsFromOtherCitiesDoNotHideTheSiteOnes() throws Exception {
        long mat = materialWithManyOtherCities(250);
        PriceResolution r = resolve(mat, "Lomé");
        assertEquals(PriceResolution.Status.OK, r.status(), r.explanation());
        assertEquals(new BigDecimal("5000.00"), r.price());
        assertEquals(2, r.observationsUsed());
        // les observations de Kara n'ont rien perdu : elles restent disponibles pour leur propre ville
        assertEquals(new BigDecimal("9000.00"), resolve(mat, "kara").price());
        // et les devis suivent
        mvcQuoteOk(mat);
    }

    private void mvcQuoteOk(long mat) throws Exception {
        mvc.perform(get("/api/materials/" + mat + "/price-resolution?locality=LOME")).andExpect(jsonPath("$.status").value("OK"));
        assertEquals(5000.0, JsonPath.<Number>read(quote(mat, "lomé"), "$.lines[0].unitPrice").doubleValue());
    }

    @Test
    void genuinelyMissingPricesStillGiveUnavailableWithReasons() throws Exception {
        long mat = materialWithManyOtherCities(5);
        PriceResolution r = resolve(mat, "Sokodé");
        assertEquals(PriceResolution.Status.PRICE_UNAVAILABLE, r.status());
        assertNull(r.price());
        assertTrue(r.excluded().stream().anyMatch(e -> e.reason().equals("LOCALITY_MISMATCH")), "les exclusions restent expliquees");
        // observation en attente de validation : visible dans l'explication
        long pendingMat = material("C1", false);
        observations.save(new PriceObservation(pendingMat, supplier(), "Lomé", unitId("m3"), new BigDecimal("1"), LocalDate.now(),
                PriceObservation.SourceType.COMMERCIAL, "C1", "test"));
        assertTrue(resolve(pendingMat, "Lomé").excluded().stream().anyMatch(e -> e.reason().equals("NOT_VALIDATED")));
        // trop ancienne : exclue par la requete mais expliquee
        long oldMat = material("C1", false);
        observations.saveAll(List.of(observation(oldMat, supplier(), "Lomé", "C1", "5000", 400), observation(oldMat, supplier(), "Lomé", "C1", "5100", 400)));
        PriceResolution old = resolve(oldMat, "Lomé");
        assertEquals(PriceResolution.Status.PRICE_UNAVAILABLE, old.status());
        assertTrue(old.excluded().stream().anyMatch(e -> e.reason().equals("STALE")));
    }

    @Test
    void variantsAreNeverMixedAndUnderspecifiedMaterialsGetNoPrice() throws Exception {
        long mat = material("CPJ 42,5", false);
        long a = supplier(), b = supplier();
        observations.saveAll(List.of(observation(mat, a, "Lomé", "CPJ 42.5", "5000", 3), observation(mat, b, "Lomé", "cpj 42,5", "5200", 3),
                observation(mat, a, "Lomé", "CPJ 35", "1000", 2), observation(mat, b, "Lomé", "CPJ 42,5 ; sac 50 kg", "1", 2),
                observation(mat, b, "Lomé", null, "2", 2)));
        PriceResolution r = resolve(mat, "Lomé");
        assertEquals(new BigDecimal("5100.00"), r.price());
        assertEquals(2, r.observationsUsed());

        long bare = material(null, false); // pas de caracteristiques : seules les observations sans variante comptent
        observations.saveAll(List.of(observation(bare, a, "Lomé", null, "3000", 3), observation(bare, b, "Lomé", null, "3200", 3),
                observation(bare, b, "Lomé", "gros grain", "9", 3)));
        assertEquals(new BigDecimal("3100.00"), resolve(bare, "Lomé").price());

        long strict = material(null, true); // caracteristiques obligatoires manquantes
        observations.saveAll(List.of(observation(strict, a, "Lomé", null, "3000", 3), observation(strict, b, "Lomé", null, "3200", 3)));
        assertEquals(PriceResolution.Status.MATERIAL_UNDERSPECIFIED, resolve(strict, "Lomé").status());
        send("/api/quotes", "{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":[{\"materialId\":" + strict + ",\"quantity\":1}]}", 422);
    }

    // ---------- localites et modification de l'en-tete ----------

    @Test
    void equivalentLocalityDoesNotReprice_realChangeIsAllOrNothing() throws Exception {
        long mat = materialWithManyOtherCities(0);
        String q = quote(mat, "Lomé");
        long quoteId = id(q);
        // une observation plus recente changerait le prix si un repricing avait lieu
        observations.save(observation(mat, supplier(), "Lomé", "C1", "9999", 0));
        String same = mvc.perform(put("/api/quotes/" + quoteId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientName\":\"Client\",\"projectTitle\":\"Mur\",\"siteLocation\":\"  LOME \"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(5000.0, JsonPath.<Number>read(same, "$.lines[0].unitPrice").doubleValue());
        assertEquals("LOME", ((String) JsonPath.read(same, "$.siteLocation")).trim(), "la saisie est conservee pour l'affichage");

        // vraie nouvelle ville sans prix : refus complet, devis intact, message nominatif
        long other = id(send("/api/materials", "{\"reference\":\"R-" + uid() + "\",\"name\":\"Gravier test\",\"categoryId\":"
                + JsonPath.<Number>read(mvc.perform(get("/api/materials/" + mat)).andReturn().getResponse().getContentAsString(), "$.categoryId")
                + ",\"unitId\":" + unitId("m3") + ",\"characteristics\":\"C1\"}", 201));
        String before = mvc.perform(get("/api/quotes/" + quoteId)).andReturn().getResponse().getContentAsString();
        mvc.perform(put("/api/quotes/" + quoteId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientName\":\"Autre client\",\"projectTitle\":\"Mur\",\"siteLocation\":\"Sokodé\"}"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("PRICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.detail", containsString("Sokodé"))).andExpect(jsonPath("$.detail", containsString("Sable test")));
        assertEquals(before, mvc.perform(get("/api/quotes/" + quoteId)).andReturn().getResponse().getContentAsString(), "aucune modification partielle");
        assertNotNull(other);
    }

    // ---------- fraicheur a l'emission ----------

    @Test
    void anOldDraftCannotBeIssuedUntilItsCatalogPricesAreRefreshed() throws Exception {
        long mat = materialWithManyOtherCities(0);
        observations.save(observation(mat, supplier(), "Lomé", "C1", "5000", 0)); // prix actuels disponibles pour le repricing
        String q = quote(mat, "Lomé");
        long quoteId = id(q);
        long catalogLine = ((Number) JsonPath.read(q, "$.lines[0].id")).longValue();
        jdbc.update("update quote_lines set price_observed_on = ? where quote_id = ?", LocalDate.now().minusYears(1), quoteId); // brouillon d'il y a un an

        mvc.perform(post("/api/quotes/" + quoteId + "/issue")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("QUOTE_PRICES_STALE"))
                .andExpect(jsonPath("$.lines.length()").value(1)) // le prix MANUAL n'est pas traite comme un prix catalogue perime
                .andExpect(jsonPath("$.lines[0].lineId").value(catalogLine))
                .andExpect(jsonPath("$.lines[0].designation").value("Sable test"))
                .andExpect(jsonPath("$.lines[0].priceDate").value(LocalDate.now().minusYears(1).toString()));
        mvc.perform(get("/api/quotes/" + quoteId)).andExpect(jsonPath("$.status").value("DRAFT"));

        mvc.perform(post("/api/quotes/" + quoteId + "/reprice")).andExpect(status().isOk());
        mvc.perform(post("/api/quotes/" + quoteId + "/issue")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ISSUED"));
        mvc.perform(post("/api/quotes/" + quoteId + "/reprice")).andExpect(status().isOk()); // emis : reste modifiable
    }

    @Test
    void aFreshQuoteIsIssuedWithoutRepricing() throws Exception {
        long mat = materialWithManyOtherCities(0);
        mvc.perform(post("/api/quotes/" + id(quote(mat, "Lomé")) + "/issue")).andExpect(status().isOk());
    }

    // ---------- versions concurrentes ----------

    @Test
    void everyDraftOperationRejectsAStaleVersionWith409AndKeepsTheStoredState() throws Exception {
        long mat = materialWithManyOtherCities(0);
        String q = quote(mat, "Lomé");
        long quoteId = id(q);
        long version = ((Number) JsonPath.read(q, "$.version")).longValue();
        long line = ((Number) JsonPath.read(q, "$.lines[1].id")).longValue();
        // premiere operation : reussit et fait avancer la version
        String after = mvc.perform(put("/api/quotes/" + quoteId + "/lines/" + line + "?version=" + version).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":3}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String stored = mvc.perform(get("/api/quotes/" + quoteId)).andReturn().getResponse().getContentAsString();
        assertTrue(((Number) JsonPath.read(after, "$.version")).longValue() > version);
        // la seconde, partie de la meme version, est refusee partout
        mvc.perform(post("/api/quotes/" + quoteId + "/reprice?version=" + version)).andExpect(status().isConflict());
        mvc.perform(post("/api/quotes/" + quoteId + "/issue?version=" + version)).andExpect(status().isConflict());
        mvc.perform(delete("/api/quotes/" + quoteId + "?version=" + version)).andExpect(status().isConflict());
        mvc.perform(put("/api/quotes/" + quoteId + "?version=" + version).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientName\":\"Ecrase\",\"projectTitle\":\"Mur\",\"siteLocation\":\"Lomé\"}")).andExpect(status().isConflict());
        mvc.perform(delete("/api/quotes/" + quoteId + "/lines/" + line + "?version=" + version)).andExpect(status().isConflict());
        assertEquals(stored, mvc.perform(get("/api/quotes/" + quoteId)).andReturn().getResponse().getContentAsString());
        // avec la bonne version, la suppression reussit
        long current = ((Number) JsonPath.read(stored, "$.version")).longValue();
        mvc.perform(delete("/api/quotes/" + quoteId + "?version=" + current)).andExpect(status().isNoContent());
    }
}
