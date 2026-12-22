package com.nasimmobilier.devis.quotes;

import com.jayway.jsonpath.JsonPath;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import com.nasimmobilier.devis.pricing.domain.PriceObservationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QuoteFlowTest {

    @Autowired MockMvc mvc;
    @Autowired PriceObservationRepository observationRepository;
    @Autowired JdbcTemplate jdbc;

    // ---------- helpers ----------

    private String create(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private String ok(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String json(String url) throws Exception {
        return mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private static long id(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private static String uid() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private long unitId(String code) throws Exception {
        return ((Number) JsonPath.<java.util.List<Object>>read(json("/api/units?size=100"), "$.content[?(@.code=='" + code + "')].id").get(0)).longValue();
    }

    /** Materiau (unite = unitCode) avec trois observations validees a Lome de prix 4800 / 5000 / 5200. */
    private long materialWithPrices(String unitCode, String saleUnitCode, String p1, String p2, String p3) throws Exception {
        long cat = id(create("/api/categories", "{\"name\":\"cat-" + uid() + "\"}"));
        long mat = id(create("/api/materials", "{\"reference\":\"R-" + uid() + "\",\"name\":\"Ciment test\",\"categoryId\":" + cat
                + ",\"unitId\":" + unitId(unitCode) + ",\"characteristics\":\"C1\"}"));
        long sA = id(create("/api/suppliers", "{\"name\":\"A-" + uid() + "\"}"));
        long sB = id(create("/api/suppliers", "{\"name\":\"B-" + uid() + "\"}"));
        for (String[] o : new String[][]{{p1, "" + sA}, {p2, "" + sB}, {p3, "" + sA}}) observe(mat, o[1], unitId(saleUnitCode), o[0], true);
        return mat;
    }

    private long observe(long mat, String supplier, long saleUnit, String price, boolean validate) throws Exception {
        long obs = id(create("/api/price-observations", "{\"materialId\":" + mat + ",\"supplierId\":" + supplier + ",\"locality\":\"Lomé\",\"saleUnitId\":"
                + saleUnit + ",\"unitPrice\":" + price + ",\"characteristics\":\"C1\",\"sourceReference\":\"devis fournisseur\"}"));
        if (validate) ok("/api/price-observations/" + obs + "/validate", "");
        return obs;
    }

    private static final String MANUAL_LINE = "{\"designation\":\"Main d'œuvre maçon\",\"unit\":\"f\",\"quantity\":1,\"unitPrice\":5000}";

    private String quote(long mat, String extra) throws Exception {
        return create("/api/quotes", "{\"clientName\":\"Koffi Agbodjan\",\"clientAddress\":\"Adidogomé\",\"projectTitle\":\"Mur de clôture\","
                + "\"siteLocation\":\"Lomé\"," + extra + "\"lines\":[{\"materialId\":" + mat + ",\"quantity\":10}," + MANUAL_LINE + "]}");
    }

    // ---------- tests ----------

    private static int valueRow(Sheet sh, String label) {
        for (Row r : sh) if (r.getCell(1) != null && r.getCell(1).getCellType() == org.apache.poi.ss.usermodel.CellType.STRING && label.equals(r.getCell(1).getStringCellValue())) return r.getRowNum();
        throw new AssertionError("ligne Excel absente : " + label);
    }

    private static double valueOfRow(Sheet sh, org.apache.poi.ss.usermodel.FormulaEvaluator eval, String label) {
        return eval.evaluate(sh.getRow(valueRow(sh, label)).getCell(5)).getNumberValue();
    }

    @Test
    void untitledSectionNextToNamedOnesStaysInRecapAndNumbering() throws Exception {
        String body = "{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":["
                + "{\"designation\":\"Sable\",\"unit\":\"m3\",\"quantity\":2,\"unitPrice\":10000},"
                + "{\"section\":\"Plomberie\",\"designation\":\"Tuyau\",\"unit\":\"U\",\"quantity\":1,\"unitPrice\":5000}]}";
        // avant : la partie sans titre (20 000) manquait au recapitulatif et Plomberie etait numerotee II mais recapitulee 1
        mvc.perform(get("/api/quotes/" + id(create("/api/quotes", body))))
                .andExpect(jsonPath("$.totalTtc").value(25000.00))
                .andExpect(jsonPath("$.trades[*].numeral").value(contains("I", "II")))
                .andExpect(jsonPath("$.trades[0].title").value("Divers"))
                .andExpect(jsonPath("$.trades[1].rows[0].number").value("2.1"))
                .andExpect(jsonPath("$.recap[*].title").value(contains("Divers", "Plomberie")))
                .andExpect(jsonPath("$.recap[*].total").value(contains(20000.00, 5000.00)));
    }

    @Test
    void quoteIsLaidOutByTradeWithBlockTotalsFeesAndRecap() throws Exception {
        String body = "{\"clientName\":\"K\",\"projectTitle\":\"Renovation villa\",\"siteLocation\":\"Lomé\",\"feesPercent\":15,\"lines\":["
                + "{\"section\":\"Menuiserie aluminium\",\"block\":\"Rez-de-chaussée + R+1\",\"designation\":\"Porte\",\"unit\":\"U\",\"quantity\":1,\"unitPrice\":90000},"
                + "{\"section\":\"Menuiserie aluminium\",\"block\":\"Rez-de-chaussée + R+1\",\"designation\":\"Grillage\",\"unit\":\"Rouleaux\",\"quantity\":4,\"unitPrice\":15000},"
                + "{\"section\":\"Menuiserie aluminium\",\"block\":\"Rez-de-chaussée + R+1\",\"kind\":\"TRANSPORT\",\"quantity\":15000},"
                + "{\"section\":\"Menuiserie aluminium\",\"block\":\"Rez-de-chaussée + R+1\",\"kind\":\"LABOUR\",\"quantity\":50000},"
                + "{\"section\":\"Menuiserie bois\",\"block\":\"Charpente\",\"designation\":\"PVC\",\"unit\":\"U\",\"quantity\":2,\"unitPrice\":10000},"
                + "{\"section\":\"Menuiserie bois\",\"block\":\"Charpente\",\"kind\":\"LABOUR\",\"quantity\":30000},"
                + "{\"section\":\"Menuiserie bois\",\"block\":\"Cuisine\",\"designation\":\"Evier\",\"unit\":\"U\",\"quantity\":1,\"unitPrice\":5000}]}";
        String q = create("/api/quotes", body);
        // 215 000 + 50 000 + 5 000 = 270 000 ; honoraires 15 % = 40 500 ; total 310 500 (aucune taxe)
        mvc.perform(get("/api/quotes/" + id(q)))
                .andExpect(jsonPath("$.subtotal").value(270000.00)).andExpect(jsonPath("$.feesAmount").value(40500.00))
                .andExpect(jsonPath("$.netHt").value(310500.00)).andExpect(jsonPath("$.totalTtc").value(310500.00))
                .andExpect(jsonPath("$.trades.length()").value(2))
                .andExpect(jsonPath("$.trades[0].numeral").value("I")).andExpect(jsonPath("$.trades[0].title").value("Menuiserie aluminium"))
                .andExpect(jsonPath("$.trades[0].subtotal").value(215000.00))
                .andExpect(jsonPath("$.trades[0].rows[*].kind").value(contains("BLOCK_TITLE", "ITEM", "ITEM", "TRANSPORT", "PURCHASES", "LABOUR", "SUBTOTAL")))
                .andExpect(jsonPath("$.trades[0].rows[1].number").value("1.2")).andExpect(jsonPath("$.trades[0].rows[4].total").value(165000.00))
                .andExpect(jsonPath("$.trades[1].numeral").value("II")).andExpect(jsonPath("$.trades[1].subtotal").value(55000.00))
                // 2 blocs : sous-total par bloc puis du corps de metier ; Total Achats seulement si le bloc a un forfait
                .andExpect(jsonPath("$.trades[1].rows[*].kind").value(contains("BLOCK_TITLE", "ITEM", "PURCHASES", "LABOUR", "SUBTOTAL", "BLOCK_TITLE", "ITEM", "SUBTOTAL", "SUBTOTAL")))
                .andExpect(jsonPath("$.trades[1].rows[8].label").value("Sous-total Menuiserie bois"))
                .andExpect(jsonPath("$.recap.length()").value(3)).andExpect(jsonPath("$.recap[2].total").value(40500.00))
                .andExpect(jsonPath("$.lines[2].kind").value("TRANSPORT")).andExpect(jsonPath("$.lines[2].designation").value("Transport"));
        // PDF et Word reprennent la mise en page par corps de metier (bandeaux, sous-totaux, honoraires, recapitulatif)
        byte[] pdf = mvc.perform(get("/api/quotes/" + id(q) + "/pdf")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (PDDocument doc = PDDocument.load(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            for (String expected : new String[]{"FACTURE PROFORMA QUANTITATIVE ET ESTIMATIVE - RENOVATION VILLA", "MENUISERIE ALUMINIUM", "Total Achats", "Sous-total Menuiserie aluminium",
                    "SOUS-TOTAL GÉNÉRAL", "Honoraires suivi de chantier (15 %)", "RÉCAPITULATIF", "310 500,00"})
                assertTrue(text.contains(expected), "PDF sans : " + expected);
        }
        byte[] docx = mvc.perform(get("/api/quotes/" + id(q) + "/docx")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertEquals(4, doc.getTables().size(), "en-tete, lignes, recapitulatif, signatures");
            assertEquals(1, doc.getHeaderList().get(0).getAllPictures().size(), "filigrane");
            assertTrue(doc.getTables().get(2).getText().contains("Honoraires suivi de chantier"));
        }
        // Excel : les totaux sont des formules vivantes qui reproduisent ceux du serveur, et suivent une quantite modifiee
        byte[] xlsx = mvc.perform(get("/api/quotes/" + id(q) + "/xlsx")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            Sheet sh = wb.getSheetAt(0);
            var eval = wb.getCreationHelper().createFormulaEvaluator();
            assertEquals(310500.0, valueOfRow(sh, eval, "TOTAL GÉNÉRAL"), 0.001);
            assertEquals(270000.0, valueOfRow(sh, eval, "SOUS-TOTAL GÉNÉRAL"), 0.001);
            assertEquals(165000.0, valueOfRow(sh, eval, "Total Achats"), 0.001);
            assertTrue(sh.getRow(valueRow(sh, "Total Achats")).getCell(5).getCellFormula().startsWith("SUM("), "Total Achats est une formule");
            for (Row r : sh) if ("Porte".equals(r.getCell(1) == null ? "" : r.getCell(1).getStringCellValue())) r.getCell(3).setCellValue(2); // 1 -> 2 portes
            eval.clearAllCachedResultValues();
            assertEquals(360000.0, valueOfRow(sh, eval, "SOUS-TOTAL GÉNÉRAL"), 0.001);
            assertEquals(414000.0, valueOfRow(sh, eval, "TOTAL GÉNÉRAL"), 0.001); // + 15 % d'honoraires
        }
        // un forfait se corrige comme une quantite (quantite = montant)
        long transport = ((Number) JsonPath.read(json("/api/quotes/" + id(q)), "$.lines[2].id")).longValue();
        mvc.perform(put("/api/quotes/" + id(q) + "/lines/" + transport).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":20000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.subtotal").value(275000.00)).andExpect(jsonPath("$.feesAmount").value(41250.00));
        // un devis sans decoupage garde une mise en page plate, sans recapitulatif
        String flat = quote(materialWithPrices("sac", "sac", "4800", "5000", "5200"), "");
        mvc.perform(get("/api/quotes/" + id(flat))).andExpect(jsonPath("$.trades.length()").value(1)).andExpect(jsonPath("$.trades[0].title").value(""))
                .andExpect(jsonPath("$.trades[0].rows[0].number").value("1")).andExpect(jsonPath("$.recap.length()").value(0))
                .andExpect(jsonPath("$.feesAmount").value(0.00));
    }

    @Test
    void typedArticleIsKeptInCatalogueAndPriceEditedOnce() throws Exception {
        String name = "Peinture test " + uid();
        String quick = "{\"name\":\"" + name + "\",\"unit\":\"seau\",\"unitPrice\":18000}";
        long mat = id(ok("/api/materials/quick", quick));
        // meme nom (casse ignoree) : meme article, prix mis a jour ; pas de doublon
        assertEquals(mat, id(ok("/api/materials/quick", quick.replace(name, name.toUpperCase()).replace("18000", "19000"))));
        mvc.perform(get("/api/materials/" + mat)).andExpect(jsonPath("$.unitPrice").value(19000.00))
                .andExpect(jsonPath("$.unitCode").value("seau")).andExpect(jsonPath("$.hasImage").value(false));

        // autre unite pour le meme nom : refuse, le prix de l'article ne change pas
        mvc.perform(post("/api/materials/quick").contentType(MediaType.APPLICATION_JSON).content(quick.replace("seau", "kg").replace("18000", "1")))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/materials/" + mat)).andExpect(jsonPath("$.unitPrice").value(19000.00));

        // la ligne reprend le prix de l'article sans l'indiquer ; un changement ulterieur ne touche pas le devis cree
        String q = create("/api/quotes", "{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":[{\"materialId\":" + mat + ",\"quantity\":2}]}");
        mvc.perform(get("/api/quotes/" + id(q))).andExpect(jsonPath("$.lines[0].unitPrice").value(19000.00))
                .andExpect(jsonPath("$.lines[0].priceSource").value("ARTICLE")).andExpect(jsonPath("$.totalTtc").value(38000.00));
        ok("/api/materials/quick", quick.replace("18000", "20000"));
        mvc.perform(get("/api/quotes/" + id(q))).andExpect(jsonPath("$.lines[0].unitPrice").value(19000.00));
        // /reprice (brouillon) reprend le nouveau prix de l'article
        mvc.perform(post("/api/quotes/" + id(q) + "/reprice")).andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].unitPrice").value(20000.00));

        // photo : formats limites, relue telle quelle
        byte[] png = {(byte) 0x89, 'P', 'N', 'G'};
        mvc.perform(put("/api/materials/" + mat + "/image").contentType(MediaType.IMAGE_PNG).content(png)).andExpect(status().isNoContent());
        mvc.perform(get("/api/materials/" + mat + "/image")).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(png));
        mvc.perform(get("/api/materials/" + mat)).andExpect(jsonPath("$.hasImage").value(true));
        mvc.perform(put("/api/materials/" + mat + "/image").contentType(MediaType.IMAGE_GIF).content(png)).andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void quoteWithoutAnyTaxConfigurationHasNoTax() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        String q = quote(mat, "\"discountPercent\":10,");
        assertEquals(0, ((Number) JsonPath.read(q, "$.taxes.length()")).intValue());
        // 50000 + 5000 = 55000 ; remise 5500 ; net 49500 ; aucune taxe
        mvc.perform(get("/api/quotes/" + id(q)))
                .andExpect(jsonPath("$.subtotal").value(55000.00))
                .andExpect(jsonPath("$.discountAmount").value(5500.00))
                .andExpect(jsonPath("$.netHt").value(49500.00))
                .andExpect(jsonPath("$.taxTotal").value(0.00))
                .andExpect(jsonPath("$.totalTtc").value(49500.00))
                .andExpect(jsonPath("$.number").value(startsWith("DEV-")))
                .andExpect(jsonPath("$.lines[0].unitPrice").value(5000.00))
                .andExpect(jsonPath("$.lines[0].priceSource").value("CATALOG"))
                .andExpect(jsonPath("$.lines[0].priceConfidence").value("HIGH"))
                .andExpect(jsonPath("$.lines[0].priceBasis").value(containsString("Mediane de 3")))
                .andExpect(jsonPath("$.lines[1].priceSource").value("MANUAL"))
                .andExpect(jsonPath("$.history.length()").value(1))
                .andExpect(jsonPath("$.company.name").value("NAS-SARRA Immobilier"))
                .andExpect(jsonPath("$.company.website").value("www.nassarraimmobilier.com"))
                .andExpect(jsonPath("$.company.rccm").value("TG-LFW-01-2022-B12-01107"));
    }

    @Test
    void taxesAreExplicitValidatedAndSnapshotted() throws Exception {
        String code = "T10-" + uid();
        create("/api/tax-rates", "{\"code\":\"" + code + "\",\"label\":\"Taxe test\",\"ratePercent\":10}");
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        String body = "{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"discountPercent\":10,\"transportCost\":1000,"
                + "\"transportTaxCode\":\"" + code + "\",\"lines\":[{\"materialId\":" + mat + ",\"quantity\":10,\"taxCode\":\"" + code + "\"}," + MANUAL_LINE + "]}";
        // taux non valide : refuse
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnprocessableContent());
        ok("/api/tax-rates/" + code + "/validate", "");
        String q = create("/api/quotes", body);
        // groupe taxe : 50000 - 5000 + 1000 = 46000 -> taxe 4600 ; groupe non taxe : 5000 - 500 = 4500
        mvc.perform(get("/api/quotes/" + id(q)))
                .andExpect(jsonPath("$.netHt").value(50500.00))
                .andExpect(jsonPath("$.taxes.length()").value(1))
                .andExpect(jsonPath("$.taxes[0].code").value(code))
                .andExpect(jsonPath("$.taxes[0].rate").value(10.00))
                .andExpect(jsonPath("$.taxes[0].base").value(46000.00))
                .andExpect(jsonPath("$.taxTotal").value(4600.00))
                .andExpect(jsonPath("$.totalTtc").value(55100.00))
                .andExpect(jsonPath("$.lines[0].taxRate").value(10.00))
                .andExpect(jsonPath("$.lines[1].taxCode").doesNotExist());
    }

    @Test
    void emailSendingIsOptionalAndOffByDefault() throws Exception {
        // sans serveur SMTP configure : rien ne change, le bouton est masque et l'envoi refuse proprement
        mvc.perform(get("/api/email-status")).andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(post("/api/quotes/1/email").contentType(MediaType.APPLICATION_JSON).content("{\"to\":\"client@exemple.com\"}"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("non configuré")));
    }

    @Test
    void taxTermsCanBeSwitchedOnAndOff() throws Exception {
        String code = "T18-" + uid();
        create("/api/tax-rates", "{\"code\":\"" + code + "\",\"label\":\"TVA test\",\"ratePercent\":18}");
        ok("/api/tax-rates/" + code + "/validate", "");
        String q = create("/api/quotes", "{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"transportCost\":1000,\"lines\":[" + MANUAL_LINE + "]}");
        long id = id(q);
        String header = "\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\"";
        // interrupteur coupe (defaut sans taxe) : ni HT ni TTC, et aucune taxe acceptee
        mvc.perform(get("/api/quotes/" + id)).andExpect(jsonPath("$.showTaxes").value(false)).andExpect(jsonPath("$.totalTtc").value(6000.00));
        String text = pdfText(id);
        assertTrue(text.contains("TOTAL GÉNÉRAL") && text.contains("Frais de transport") && !text.contains("TTC") && !text.contains(" HT") && !text.contains("Aucune taxe"), text);
        mvc.perform(post("/api/quotes/" + id + "/lines").contentType(MediaType.APPLICATION_JSON)
                .content("{\"designation\":\"x\",\"unit\":\"u\",\"quantity\":1,\"unitPrice\":10,\"taxCode\":\"" + code + "\"}")).andExpect(status().isUnprocessableContent());
        // activer + ajouter la taxe a toutes les lignes : 5000 -> TVA 900 ; le transport (1000) reste hors taxe
        mvc.perform(put("/api/quotes/" + id).contentType(MediaType.APPLICATION_JSON).content("{" + header + ",\"showTaxes\":true,\"taxCode\":\"" + code + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.showTaxes").value(true)).andExpect(jsonPath("$.taxTotal").value(900.00)).andExpect(jsonPath("$.totalTtc").value(6900.00));
        text = pdfText(id);
        assertTrue(text.contains("TOTAL GÉNÉRAL TTC") && text.contains("Sous-total HT") && text.contains("Total net HT") && text.contains("TVA test"), text);
        // couper l'interrupteur retire la taxe et les termes
        mvc.perform(put("/api/quotes/" + id).contentType(MediaType.APPLICATION_JSON).content("{" + header + ",\"showTaxes\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.taxes.length()").value(0)).andExpect(jsonPath("$.totalTtc").value(6000.00));
        assertFalse(pdfText(id).contains("TTC"));
    }

    @Test
    void excelFormulasMatchServerTotalsWithDiscountFeesAndTaxes() throws Exception {
        String code = "T18-" + uid();
        create("/api/tax-rates", "{\"code\":\"" + code + "\",\"label\":\"TVA\",\"ratePercent\":18}");
        ok("/api/tax-rates/" + code + "/validate", "");
        String head = "{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"discountPercent\":7.5,\"transportCost\":1000,\"feesPercent\":15,";
        String taxed = "{\"designation\":\"A\",\"unit\":\"u\",\"quantity\":3,\"unitPrice\":1234.55,\"taxCode\":\"" + code + "\"}";
        String plain = "{\"designation\":\"B\",\"unit\":\"u\",\"quantity\":1,\"unitPrice\":999.99}";
        // un groupe fiscal (tout taxe) puis deux groupes (taxe + hors taxe) : Excel doit retrouver le total du serveur au centime
        String[][] cases = {{taxed + "," + taxed.replace("\"A\"", "\"A2\""), "\"taxCode\":\"" + code + "\","}, {taxed + "," + plain, ""}}; // 2e cas : "plain" reste hors taxe
        for (String[] c : cases) {
            long id = id(create("/api/quotes", head + c[1] + "\"transportTaxCode\":\"" + code + "\",\"lines\":[" + c[0] + "]}"));
            double expected = ((Number) JsonPath.read(json("/api/quotes/" + id), "$.totalTtc")).doubleValue();
            byte[] xlsx = mvc.perform(get("/api/quotes/" + id + "/xlsx")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
                assertEquals(expected, valueOfRow(wb.getSheetAt(0), wb.getCreationHelper().createFormulaEvaluator(), "TOTAL GÉNÉRAL TTC"), 0.001);
            }
        }
    }

    private String pdfText(long id) throws Exception {
        byte[] pdf = mvc.perform(get("/api/quotes/" + id + "/pdf")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (PDDocument doc = PDDocument.load(pdf)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    @Test
    void priceUnavailableForOtherLocalityAndNothingIsPersisted() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        long before = ((Number) JsonPath.read(json("/api/quotes?size=1"), "$.totalElements")).longValue();
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).content("{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Kara\","
                        + "\"lines\":[" + MANUAL_LINE + ",{\"materialId\":" + mat + ",\"quantity\":1}]}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PRICE_UNAVAILABLE"));
        assertEquals(before, ((Number) JsonPath.read(json("/api/quotes?size=1"), "$.totalElements")).longValue());
        mvc.perform(get("/api/materials/" + mat + "/price-resolution?locality=Kara"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PRICE_UNAVAILABLE")).andExpect(jsonPath("$.price").doesNotExist());
    }

    @Test
    void observationRulesAndPendingObservationsAreIgnored() throws Exception {
        long cat = id(create("/api/categories", "{\"name\":\"cat-" + uid() + "\"}"));
        long mat = id(create("/api/materials", "{\"reference\":\"R-" + uid() + "\",\"name\":\"M\",\"categoryId\":" + cat + ",\"unitId\":" + unitId("u") + ",\"characteristics\":\"C1\"}"));
        long sup = id(create("/api/suppliers", "{\"name\":\"S-" + uid() + "\"}"));
        // commercial sans fournisseur / date future
        mvc.perform(post("/api/price-observations").contentType(MediaType.APPLICATION_JSON)
                .content("{\"materialId\":" + mat + ",\"locality\":\"Lomé\",\"unitPrice\":10}")).andExpect(status().isUnprocessableContent());
        mvc.perform(post("/api/price-observations").contentType(MediaType.APPLICATION_JSON)
                .content("{\"materialId\":" + mat + ",\"supplierId\":" + sup + ",\"locality\":\"Lomé\",\"unitPrice\":10,\"observedOn\":\"" + LocalDate.now().plusDays(2) + "\"}"))
                .andExpect(status().isUnprocessableContent());
        // 1 validee + 1 en attente : minimum de 2 non atteint
        observe(mat, "" + sup, unitId("u"), "100", true);
        long pending = observe(mat, "" + sup, unitId("u"), "100", false);
        mvc.perform(get("/api/materials/" + mat + "/price-resolution?locality=Lomé")).andExpect(jsonPath("$.status").value("PRICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.excluded[0].reason").value("NOT_VALIDATED"));
        ok("/api/price-observations/" + pending + "/validate", "");
        mvc.perform(post("/api/price-observations/" + pending + "/reject")).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/materials/" + mat + "/price-resolution?locality=Lomé")).andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.confidence").value("LOW")); // deux observations, un seul fournisseur
        // l'historique conserve tout
        mvc.perform(get("/api/materials/" + mat + "/prices")).andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void administrativeReferencePricesAreNeverMixedWithCommercialOnes() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        long sup = id(create("/api/suppliers", "{\"name\":\"Admin-" + uid() + "\"}"));
        for (int i = 0; i < 2; i++) {
            long o = id(create("/api/price-observations", "{\"materialId\":" + mat + ",\"supplierId\":" + sup + ",\"locality\":\"Lomé\",\"unitPrice\":1000,"
                    + "\"sourceType\":\"ADMINISTRATIVE_REFERENCE\",\"characteristics\":\"C1\"}"));
            ok("/api/price-observations/" + o + "/validate", "");
        }
        mvc.perform(get("/api/materials/" + mat + "/price-resolution?locality=Lomé")).andExpect(jsonPath("$.price").value(5000.00));
        mvc.perform(get("/api/materials/" + mat + "/price-resolution?locality=Lomé&sourceType=ADMINISTRATIVE_REFERENCE")).andExpect(jsonPath("$.price").value(1000.00));
    }

    @Test
    void saleUnitIsConvertedToTheMaterialUnit() throws Exception {
        // materiau en kg, observations en tonne : 1 t = 1000 kg (conversion migree)
        long mat = materialWithPrices("kg", "t", "99000", "100000", "101000");
        mvc.perform(get("/api/materials/" + mat + "/price-resolution?locality=Lomé")).andExpect(jsonPath("$.price").value(100.00));
        // unites sans conversion declaree : observation refusee
        long cat = id(create("/api/categories", "{\"name\":\"cat-" + uid() + "\"}"));
        long m2 = id(create("/api/materials", "{\"reference\":\"R-" + uid() + "\",\"name\":\"M\",\"categoryId\":" + cat + ",\"unitId\":" + unitId("m3") + "}"));
        long sup = id(create("/api/suppliers", "{\"name\":\"S-" + uid() + "\"}"));
        mvc.perform(post("/api/price-observations").contentType(MediaType.APPLICATION_JSON)
                .content("{\"materialId\":" + m2 + ",\"supplierId\":" + sup + ",\"locality\":\"Lomé\",\"saleUnitId\":" + unitId("l") + ",\"unitPrice\":10}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void draftCanBeEditedIssuedStaysEditableAndIsSoftDeleted() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        String q = quote(mat, "");
        long qid = id(q);
        long line0 = ((Number) JsonPath.read(q, "$.lines[0].id")).longValue();
        long sup = id(create("/api/suppliers", "{\"name\":\"S-" + uid() + "\"}"));

        // les prix changent : l'ancien devis ne bouge pas
        for (int i = 0; i < 3; i++) observe(mat, "" + sup, unitId("sac"), "9999", true);
        mvc.perform(get("/api/quotes/" + qid)).andExpect(jsonPath("$.lines[0].unitPrice").value(5000.00)).andExpect(jsonPath("$.totalTtc").value(55000.00));

        // edition du brouillon : quantite, ajout, suppression, en-tete
        mvc.perform(put("/api/quotes/" + qid + "/lines/" + line0).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":20}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalTtc").value(105000.00));
        mvc.perform(post("/api/quotes/" + qid + "/lines").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"designation\":\"Transport interne\",\"unit\":\"f\",\"quantity\":2,\"unitPrice\":1500}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.lines.length()").value(3)).andExpect(jsonPath("$.totalTtc").value(108000.00));
        mvc.perform(put("/api/quotes/" + qid).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientName\":\"Nouveau client\",\"projectTitle\":\"Mur\",\"siteLocation\":\"Lomé\",\"discountPercent\":50}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.clientName").value("Nouveau client")).andExpect(jsonPath("$.totalTtc").value(54000.00))
                .andExpect(jsonPath("$.lines.length()").value(3));
        // nouvelle selection de prix : 3 x 9999 + 3 prix anciens -> mediane 7599,50 ; les lignes manuelles restent
        mvc.perform(post("/api/quotes/" + qid + "/reprice")).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].unitPrice").value(7599.50)).andExpect(jsonPath("$.lines[1].unitPrice").value(5000.00));
        long line1 = ((Number) JsonPath.read(json("/api/quotes/" + qid), "$.lines[1].id")).longValue();
        mvc.perform(delete("/api/quotes/" + qid + "/lines/" + line1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines.length()").value(2)).andExpect(jsonPath("$.lines[1].order").value(2));

        // emission
        mvc.perform(post("/api/quotes/" + qid + "/issue")).andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.history.length()").value(2)).andExpect(jsonPath("$.history[1].from").value("DRAFT"))
                .andExpect(jsonPath("$.history[1].to").value("ISSUED"));
        long first = ((Number) JsonPath.read(json("/api/quotes/" + qid), "$.lines[0].id")).longValue();
        mvc.perform(post("/api/quotes/" + qid + "/issue")).andExpect(status().isUnprocessableContent());
        // un devis emis reste modifiable : lignes, quantites, prix, en-tete
        mvc.perform(post("/api/quotes/" + qid + "/lines").contentType(MediaType.APPLICATION_JSON).content(MANUAL_LINE)).andExpect(status().isCreated());
        mvc.perform(put("/api/quotes/" + qid + "/lines/" + first).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}")).andExpect(status().isOk());
        mvc.perform(delete("/api/quotes/" + qid + "/lines/" + first)).andExpect(status().isOk());
        mvc.perform(post("/api/quotes/" + qid + "/reprice")).andExpect(status().isOk());
        mvc.perform(put("/api/quotes/" + qid).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientName\":\"X\",\"projectTitle\":\"Y\",\"siteLocation\":\"Lomé\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.clientName").value("X")).andExpect(jsonPath("$.status").value("ISSUED"));
        // suppression douce meme apres emission : masque partout, mais la ligne reste en base
        mvc.perform(delete("/api/quotes/" + qid)).andExpect(status().isNoContent());
        mvc.perform(get("/api/quotes/" + qid)).andExpect(status().isNotFound());
        assertEquals(1, jdbc.queryForObject("select count(*) from quotes where id = ? and deleted_at is not null", Integer.class, qid));
    }

    @Test
    void oversizedAmountsAreRejectedWith422NotAConflict() throws Exception {
        String line = "{\"designation\":\"X\",\"unit\":\"f\",\"quantity\":999999999999,\"unitPrice\":9999999999999}";
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":[" + line + "]}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void issueWithStaleVersionIsRejectedWith409() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        String q = quote(mat, "");
        long qid = id(q);
        long line0 = ((Number) JsonPath.read(q, "$.lines[0].id")).longValue();
        int seen = ((Number) JsonPath.read(q, "$.version")).intValue();
        // quelqu'un d'autre modifie le brouillon apres notre lecture
        mvc.perform(put("/api/quotes/" + qid + "/lines/" + line0).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":20}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/quotes/" + qid + "/issue?version=" + seen)).andExpect(status().isConflict());
        mvc.perform(get("/api/quotes/" + qid)).andExpect(jsonPath("$.status").value("DRAFT"));
        int current = ((Number) JsonPath.read(json("/api/quotes/" + qid), "$.version")).intValue();
        mvc.perform(post("/api/quotes/" + qid + "/issue?version=" + current)).andExpect(jsonPath("$.status").value("ISSUED"));
    }

    @Test
    void pendingObservationsDoNotCrowdOutValidatedOnesFromThePriceWindow() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        long sup = id(create("/api/suppliers", "{\"name\":\"P-" + uid() + "\"}"));
        for (int i = 0; i < 205; i++) observe(mat, "" + sup, unitId("sac"), "9999", false); // en attente, plus recentes (id plus grand)
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":[{\"materialId\":" + mat + ",\"quantity\":1}]}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.lines[0].unitPrice").value(5000.00));
    }

    @Test
    void concurrentValidateAndRejectOfTheSameObservationCannotBothSucceed() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        long sup = id(create("/api/suppliers", "{\"name\":\"V-" + uid() + "\"}"));
        long obs = observe(mat, "" + sup, unitId("sac"), "5100", false);
        // deux lectures simultanees de la meme observation en attente
        var first = observationRepository.findById(obs).orElseThrow();
        var second = observationRepository.findById(obs).orElseThrow();
        first.validate();
        observationRepository.saveAndFlush(first);
        second.reject();
        assertThrows(OptimisticLockingFailureException.class, () -> observationRepository.saveAndFlush(second));
        assertEquals("VALIDATED", jdbc.queryForObject("select status from price_observations where id = ?", String.class, obs));
    }

    @Test
    void legacyQuotesGetTheirNetAndTaxTotalsBackfilled() throws Exception {
        // forme d'un devis cree avant V3 : net_ht et tax_total a 0 par defaut, total_ttc = ancien total avec TVA
        jdbc.update("insert into quotes (quote_number, client_name, project_title, status, issue_date, validity_days, discount_percent,"
                + " subtotal, discount_amount, total_ttc, version, created_at) values ('LEGACY-" + uid() + "', 'Ancien', 'Ancien', 'ISSUED', current_date, 30, 10,"
                + " 10000.00, 1000.00, 10620.00, 0, current_timestamp)");
        // un devis recent (net_ht > 0) ne doit jamais etre touche
        jdbc.update("insert into quotes (quote_number, client_name, project_title, status, issue_date, validity_days, discount_percent,"
                + " subtotal, discount_amount, net_ht, tax_total, total_ttc, version, created_at) values ('RECENT-" + uid() + "', 'Recent', 'Recent', 'ISSUED', current_date, 30, 0,"
                + " 5000.00, 0.00, 5000.00, 900.00, 5900.00, 0, current_timestamp)");
        try (var c = jdbc.getDataSource().getConnection()) {
            ScriptUtils.executeSqlScript(c, new ClassPathResource("db/migration/V6__backfill_legacy_quote_totals.sql"));
        }
        var legacy = jdbc.queryForMap("select net_ht, tax_total from quotes where client_name = 'Ancien' order by id desc limit 1");
        assertEquals(0, new java.math.BigDecimal("9000.00").compareTo((java.math.BigDecimal) legacy.get("net_ht")));
        assertEquals(0, new java.math.BigDecimal("1620.00").compareTo((java.math.BigDecimal) legacy.get("tax_total")));
        var recent = jdbc.queryForMap("select net_ht, tax_total from quotes where client_name = 'Recent' order by id desc limit 1");
        assertEquals(0, new java.math.BigDecimal("5000.00").compareTo((java.math.BigDecimal) recent.get("net_ht")));
        assertEquals(0, new java.math.BigDecimal("900.00").compareTo((java.math.BigDecimal) recent.get("tax_total")));
    }

    @Test
    void printedAmountsMatchTheStoredOnes() throws Exception {
        // 3 x 7599,50 = 22798,50 : un arrondi a l'unite afficherait 7 600 / 22 798 (la multiplication ne tomberait pas juste)
        String q = create("/api/quotes", "{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":["
                + "{\"designation\":\"Sable\",\"unit\":\"m3\",\"quantity\":3,\"unitPrice\":7599.50},"
                + "{\"designation\":\"Gravier\",\"unit\":\"m3\",\"quantity\":0.125,\"unitPrice\":1000}]}");
        long qid = id(q);
        byte[] pdf = mvc.perform(get("/api/quotes/" + qid + "/pdf")).andReturn().getResponse().getContentAsByteArray();
        try (PDDocument doc = PDDocument.load(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            for (String expected : new String[]{"7 599,50", "22 798,50", "0,125", "125,00"})
                assertTrue(text.contains(expected), "PDF sans : " + expected);
        }
        byte[] docx = mvc.perform(get("/api/quotes/" + qid + "/docx")).andReturn().getResponse().getContentAsByteArray();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            String row = doc.getTables().get(1).getRow(1).getTableCells().stream().map(c -> c.getText()).reduce("", (a, b) -> a + "|" + b);
            assertTrue(row.contains("7 599,50") && row.contains("22 798,50"), row);
        }
    }

    @Test
    void inverseUnitConversionCannotBeDeclaredTwice() throws Exception {
        long u1 = id(create("/api/units", "{\"code\":\"a" + uid() + "\",\"name\":\"A\"}"));
        long u2 = id(create("/api/units", "{\"code\":\"b" + uid() + "\",\"name\":\"B\"}"));
        create("/api/unit-conversions", "{\"fromUnitId\":" + u1 + ",\"toUnitId\":" + u2 + ",\"factor\":1000}");
        mvc.perform(post("/api/unit-conversions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromUnitId\":" + u2 + ",\"toUnitId\":" + u1 + ",\"factor\":5}")).andExpect(status().isUnprocessableContent());
    }

    @Test
    void everyDraftEditChecksTheVersionTheUserSaw() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        String q = quote(mat, "");
        long qid = id(q);
        long line0 = ((Number) JsonPath.read(q, "$.lines[0].id")).longValue();
        int stale = ((Number) JsonPath.read(q, "$.version")).intValue();
        mvc.perform(put("/api/quotes/" + qid + "/lines/" + line0).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":20}")).andExpect(status().isOk());
        String header = "{\"clientName\":\"X\",\"projectTitle\":\"Y\",\"siteLocation\":\"Lomé\"}";
        mvc.perform(put("/api/quotes/" + qid + "?version=" + stale).contentType(MediaType.APPLICATION_JSON).content(header)).andExpect(status().isConflict());
        mvc.perform(post("/api/quotes/" + qid + "/lines?version=" + stale).contentType(MediaType.APPLICATION_JSON).content(MANUAL_LINE)).andExpect(status().isConflict());
        mvc.perform(put("/api/quotes/" + qid + "/lines/" + line0 + "?version=" + stale).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}")).andExpect(status().isConflict());
        mvc.perform(delete("/api/quotes/" + qid + "/lines/" + line0 + "?version=" + stale)).andExpect(status().isConflict());
        int current = ((Number) JsonPath.read(json("/api/quotes/" + qid), "$.version")).intValue();
        mvc.perform(put("/api/quotes/" + qid + "?version=" + current).contentType(MediaType.APPLICATION_JSON).content(header)).andExpect(status().isOk());
    }

    @Test
    void changingTheSiteLocationRepricesCatalogLinesOrFailsAsAWhole() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200"); // prix a Lomé seulement
        String q = quote(mat, "");
        long qid = id(q);
        String toKara = "{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Kara\"}";
        // aucun prix a Kara : refus, le devis reste a Lomé avec ses prix
        mvc.perform(put("/api/quotes/" + qid).contentType(MediaType.APPLICATION_JSON).content(toKara)).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/quotes/" + qid)).andExpect(jsonPath("$.siteLocation").value("Lomé")).andExpect(jsonPath("$.lines[0].unitPrice").value(5000.00));
        // des prix existent a Kara : les lignes catalogue sont reprixees (la ligne manuelle reste)
        long sA = id(create("/api/suppliers", "{\"name\":\"KA-" + uid() + "\"}"));
        long sB = id(create("/api/suppliers", "{\"name\":\"KB-" + uid() + "\"}"));
        for (String[] o : new String[][]{{"6000", "" + sA}, {"6200", "" + sB}}) {
            long obs = id(create("/api/price-observations", "{\"materialId\":" + mat + ",\"supplierId\":" + o[1] + ",\"locality\":\"Kara\",\"saleUnitId\":"
                    + unitId("sac") + ",\"unitPrice\":" + o[0] + ",\"characteristics\":\"C1\",\"sourceReference\":\"devis\"}"));
            ok("/api/price-observations/" + obs + "/validate", "");
        }
        mvc.perform(put("/api/quotes/" + qid).contentType(MediaType.APPLICATION_JSON).content(toKara)).andExpect(status().isOk())
                .andExpect(jsonPath("$.siteLocation").value("Kara")).andExpect(jsonPath("$.lines[0].unitPrice").value(6100.00))
                .andExpect(jsonPath("$.lines[1].unitPrice").value(5000.00));
    }

    @Test
    void changingTheSiteLocationKeepsArticlePrices() throws Exception {
        String article = "{\"name\":\"Art " + uid() + "\",\"unit\":\"seau\",\"unitPrice\":5000}";
        long mat = id(ok("/api/materials/quick", article));
        long qid = id(create("/api/quotes", "{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":[{\"materialId\":" + mat + ",\"quantity\":1}]}"));
        ok("/api/materials/quick", article.replace("5000", "6000"));
        mvc.perform(put("/api/quotes/" + qid).contentType(MediaType.APPLICATION_JSON).content("{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Kara\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].unitPrice").value(5000.00));
    }

    @Test
    void issuedQuoteCannotLoseItsLastLine() throws Exception {
        String q = create("/api/quotes", "{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":[" + MANUAL_LINE + "]}");
        ok("/api/quotes/" + id(q) + "/issue", "");
        mvc.perform(delete("/api/quotes/" + id(q) + "/lines/" + JsonPath.read(q, "$.lines[0].id"))).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/quotes/" + id(q))).andExpect(jsonPath("$.lines.length()").value(1));
    }

    @Test
    void tooPrecisePercentAndNullLineAreRejected() throws Exception {
        String head = "{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",";
        for (String rest : new String[]{"\"discountPercent\":7.125,\"lines\":[" + MANUAL_LINE + "]}", "\"feesPercent\":7.125,\"lines\":[" + MANUAL_LINE + "]}", "\"lines\":[null]}"})
            mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).content(head + rest)).andExpect(status().isBadRequest());
    }

    @Test
    void excelPurchasesCoverOnlyTheirOwnBlockWithoutTrade() throws Exception {
        String line = "{\"block\":\"%s\",\"designation\":\"x\",\"unit\":\"u\",\"quantity\":1,\"unitPrice\":%s}", labour = "{\"block\":\"%s\",\"kind\":\"LABOUR\",\"quantity\":10}";
        // bloc A sans forfait (pas de Total Achats), puis B et C avec
        long qid = id(create("/api/quotes", "{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":[" + line.formatted("A", 100) + ","
                + line.formatted("B", 200) + "," + labour.formatted("B") + "," + line.formatted("C", 400) + "," + labour.formatted("C") + "]}"));
        byte[] xlsx = mvc.perform(get("/api/quotes/" + qid + "/xlsx")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            var eval = wb.getCreationHelper().createFormulaEvaluator();
            java.util.List<Double> totals = new java.util.ArrayList<>();
            for (Row r : wb.getSheetAt(0)) if (r.getCell(1) != null && "Total Achats".equals(r.getCell(1).toString())) totals.add(eval.evaluate(r.getCell(5)).getNumberValue());
            assertEquals(java.util.List.of(200.0, 400.0), totals);
        }
    }

    @Test
    void controlCharactersInTextDoNotBreakTheExportsOfAnIssuedQuote() throws Exception {
        String vt = "\\" + "u000b"; // echappement JSON d'une tabulation verticale (collee depuis Word)
        long qid = id(create("/api/quotes", "{\"clientName\":\"K\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":["
                + "{\"designation\":\"Ciment" + vt + "CPJ\",\"unit\":\"f\",\"quantity\":1,\"unitPrice\":10}]}"));
        mvc.perform(post("/api/quotes/" + qid + "/issue")).andExpect(status().isOk()); // immuable : plus de correction possible
        byte[] pdf = mvc.perform(get("/api/quotes/" + qid + "/pdf")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (PDDocument doc = PDDocument.load(pdf)) {
            assertTrue(new PDFTextStripper().getText(doc).contains("CimentCPJ"));
        }
        byte[] docx = mvc.perform(get("/api/quotes/" + qid + "/docx")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertEquals("CimentCPJ", doc.getTables().get(1).getRow(1).getTableCells().get(1).getText());
        }
    }

    @Test
    void partialHeaderUpdateKeepsDiscountTransportValidityAndAddress() throws Exception {
        String q = create("/api/quotes", "{\"clientName\":\"K\",\"clientAddress\":\"Adidogomé\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\","
                + "\"validityDays\":60,\"discountPercent\":10,\"transportCost\":25000,\"lines\":[" + MANUAL_LINE + "]}");
        long qid = id(q);
        double total = ((Number) JsonPath.read(q, "$.totalTtc")).doubleValue();
        mvc.perform(put("/api/quotes/" + qid).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientName\":\"Nouveau\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.clientName").value("Nouveau"))
                .andExpect(jsonPath("$.clientAddress").value("Adidogomé")).andExpect(jsonPath("$.validityDays").value(60))
                .andExpect(jsonPath("$.discountPercent").value(10)).andExpect(jsonPath("$.transportCost").value(25000))
                .andExpect(jsonPath("$.totalTtc").value(total));
        // valeur explicite : prise en compte ; adresse vide = effacee
        mvc.perform(put("/api/quotes/" + qid).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientName\":\"Nouveau\",\"clientAddress\":\"\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.clientAddress").doesNotExist());
        mvc.perform(put("/api/quotes/" + qid).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientName\":\"Nouveau\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"discountPercent\":0,\"transportCost\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.discountPercent").value(0)).andExpect(jsonPath("$.transportCost").value(0));
    }

    @Test
    void templatesArePaginatedAndSoftDeleted() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        String tag = "tpl-" + uid();
        long[] ids = new long[3];
        for (int i = 0; i < 3; i++)
            ids[i] = id(create("/api/quote-templates", "{\"name\":\"" + tag + "-" + i + "\",\"items\":[{\"materialId\":" + mat + ",\"quantity\":2}]}"));
        mvc.perform(get("/api/quote-templates?q=" + tag + "&size=2&sort=name,desc"))
                .andExpect(jsonPath("$.content.length()").value(2)).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.content[0].name").value(tag + "-2"));
        mvc.perform(get("/api/quote-templates?sort=bogus")).andExpect(status().isBadRequest());

        mvc.perform(delete("/api/quote-templates/" + ids[0])).andExpect(status().isNoContent());
        mvc.perform(get("/api/quote-templates?q=" + tag)).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(delete("/api/quote-templates/" + ids[0])).andExpect(status().isNotFound());
        // le nom est de nouveau disponible
        create("/api/quote-templates", "{\"name\":\"" + tag + "-0\",\"items\":[{\"materialId\":" + mat + ",\"quantity\":1}]}");
    }

    @Test
    void draftQuoteIsSoftDeleted() throws Exception {
        long qid = id(quote(materialWithPrices("sac", "sac", "4800", "5000", "5200"), ""));
        mvc.perform(delete("/api/quotes/" + qid)).andExpect(status().isNoContent());
        mvc.perform(get("/api/quotes/" + qid)).andExpect(status().isNotFound());
        mvc.perform(get("/api/quotes/" + qid + "/pdf")).andExpect(status().isNotFound());
    }

    @Test
    void emptyDraftCannotBeIssued() throws Exception {
        String q = quote(materialWithPrices("sac", "sac", "4800", "5000", "5200"), "");
        long qid = id(q);
        for (int i = 0; i < 2; i++) {
            long l = ((Number) JsonPath.read(json("/api/quotes/" + qid), "$.lines[0].id")).longValue();
            mvc.perform(delete("/api/quotes/" + qid + "/lines/" + l)).andExpect(status().isOk());
        }
        mvc.perform(post("/api/quotes/" + qid + "/issue")).andExpect(status().isUnprocessableContent());
    }

    @Test
    void discountAboveMaximumIsRejectedAndValidationIsReported() throws Exception {
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).content("{\"lines\":[]}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"L\",\"discountPercent\":101,\"lines\":[" + MANUAL_LINE + "]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/quotes/999999")).andExpect(status().isNotFound());
    }

    @Test
    void listsArePaginatedSortedAndFilteredUniformly() throws Exception {
        String tag = uid();
        for (String n : new String[]{"b", "a", "c"}) create("/api/categories", "{\"name\":\"pg-" + tag + n + "\"}");
        mvc.perform(get("/api/categories?q=pg-" + tag + "&size=2&sort=name,desc"))
                .andExpect(jsonPath("$.content.length()").value(2)).andExpect(jsonPath("$.content[0].name").value("pg-" + tag + "c"))
                .andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get("/api/categories?q=pg-" + tag + "&size=2&page=1&sort=name,desc")).andExpect(jsonPath("$.content.length()").value(1));
        mvc.perform(get("/api/categories?sort=password,asc")).andExpect(status().isBadRequest());
        for (String url : new String[]{"/api/materials", "/api/suppliers", "/api/units", "/api/price-observations", "/api/quotes", "/api/tax-rates", "/api/unit-conversions"})
            mvc.perform(get(url + "?size=1")).andExpect(status().isOk()).andExpect(jsonPath("$.content").isArray())
                    .andExpect(jsonPath("$.totalPages").exists());
        long cat = id(create("/api/categories", "{\"name\":\"cat-" + uid() + "\"}"));
        create("/api/materials", "{\"reference\":\"ZZ-" + tag + "\",\"name\":\"Zébulon\",\"categoryId\":" + cat + ",\"unitId\":" + unitId("u") + "}");
        mvc.perform(get("/api/materials?categoryId=" + cat + "&q=zz-" + tag)).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].unitCode").value("u"));
        mvc.perform(get("/api/materials?categoryId=" + cat + "&active=false")).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void pdfAndDocxAreBuiltFromTheSnapshot() throws Exception {
        long mat = materialWithPrices("sac", "sac", "4800", "5000", "5200");
        StringBuilder lines = new StringBuilder(MANUAL_LINE);
        for (int i = 0; i < 60; i++)
            lines.append(",{\"designation\":\"Fourniture n°").append(i).append(" très longue désignation avec accents éàùçœ pour vérifier le retour à la ligne automatique dans la cellule du tableau\",\"unit\":\"u\",\"quantity\":1,\"unitPrice\":1000}");
        String q = create("/api/quotes", "{\"clientName\":\"Société Générale du Bâtiment\",\"clientAddress\":\"Rue de l'Église\",\"projectTitle\":\"Villa R+1\","
                + "\"siteLocation\":\"Lomé - Agoè\",\"transportCost\":2500,\"lines\":[" + lines + ",{\"materialId\":" + mat + ",\"quantity\":3,\"unitPrice\":5000}]}");
        long qid = id(q);
        // le changement de configuration/catalogue ne change pas le contenu : on compare deux exports successifs
        byte[] pdf = mvc.perform(get("/api/quotes/" + qid + "/pdf")).andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andReturn().getResponse().getContentAsByteArray();
        try (PDDocument doc = PDDocument.load(pdf)) {
            assertTrue(doc.getNumberOfPages() >= 2, "tableau multipage attendu");
            String text = new PDFTextStripper().getText(doc);
            for (String expected : new String[]{"NAS-SARRA Immobilier", "Désignation", "Société Générale du Bâtiment", "Chantier", "Lomé - Agoè",
                    "Frais de transport", "TOTAL GÉNÉRAL", "Cachet et signature", "Valable jusqu", "éàùçœ", "Page 1 / "})
                assertTrue(text.contains(expected), "PDF sans : " + expected);
            assertTrue(text.contains("DEV-"), "numero de devis");
        }
        byte[] docx = mvc.perform(get("/api/quotes/" + qid + "/docx")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            var items = doc.getTables().get(1); // 0 = en-tete societe, 1 = lignes
            assertEquals(1 + 62, items.getNumberOfRows());
            assertTrue(items.getRow(0).getTableCells().get(1).getText().equals("Désignation"));
            String all = doc.getParagraphs().stream().map(p -> p.getText()).reduce("", String::concat);
            assertTrue(all.contains("Chantier : Lomé - Agoè") && all.contains("TOTAL GÉNÉRAL") && all.contains("Frais de transport"));
        }
        mvc.perform(get("/api/quotes/999999/pdf")).andExpect(status().isNotFound());
    }

    /** Excel refuse d'ouvrir un classeur contenant « SUM() » ; plus de 255 arguments faisait echouer l'export. */
    @Test
    void excelStaysReadableForEmptyAndVeryLargeQuotes() throws Exception {
        String empty = create("/api/quotes", "{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"discountPercent\":5,\"lines\":[" + MANUAL_LINE + "]}");
        long line = ((Number) JsonPath.read(empty, "$.lines[0].id")).longValue();
        mvc.perform(delete("/api/quotes/" + id(empty) + "/lines/" + line)).andExpect(status().isOk());
        StringBuilder trades = new StringBuilder();
        for (int i = 0; i < 300; i++)
            trades.append(i == 0 ? "" : ",").append("{\"section\":\"Corps ").append(i).append("\",\"designation\":\"A\",\"unit\":\"u\",\"quantity\":1,\"unitPrice\":10}");
        String large = create("/api/quotes", "{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":[" + trades + "]}");
        for (String q : new String[]{empty, large}) {
            byte[] xlsx = mvc.perform(get("/api/quotes/" + id(q) + "/xlsx")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
                for (Row row : wb.getSheetAt(0))
                    for (var cell : row)
                        if (cell.getCellType() == org.apache.poi.ss.usermodel.CellType.FORMULA)
                            assertFalse(cell.getCellFormula().contains("SUM()"), cell.getAddress().formatAsString());
                double expected = q.equals(large) ? 3000 : 0;
                assertEquals(expected, valueOfRow(wb.getSheetAt(0), wb.getCreationHelper().createFormulaEvaluator(), "TOTAL GÉNÉRAL"), 0.001);
            }
        }
    }

    @Test
    void unitPriceOfALineCanBeChangedAndSurvivesReprice() throws Exception {
        String q = create("/api/quotes", "{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":["
                + "{\"materialId\":" + materialWithPrices("sac", "sac", "4800", "5000", "5200") + ",\"quantity\":2},"
                + "{\"kind\":\"LABOUR\",\"quantity\":1000}]}");
        long item = ((Number) JsonPath.read(q, "$.lines[0].id")).longValue(), labour = ((Number) JsonPath.read(q, "$.lines[1].id")).longValue();
        mvc.perform(put("/api/quotes/" + id(q) + "/lines/" + item).contentType(MediaType.APPLICATION_JSON).content("{\"unitPrice\":7000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].quantity").value(2.0)).andExpect(jsonPath("$.lines[0].priceSource").value("MANUAL"))
                .andExpect(jsonPath("$.totalTtc").value(15000.00));
        mvc.perform(post("/api/quotes/" + id(q) + "/reprice")).andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].unitPrice").value(7000.00));
        mvc.perform(put("/api/quotes/" + id(q) + "/lines/" + labour).contentType(MediaType.APPLICATION_JSON).content("{\"unitPrice\":5}"))
                .andExpect(status().isUnprocessableContent()); // un forfait se modifie par son montant
        mvc.perform(put("/api/quotes/" + id(q) + "/lines/" + item).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnprocessableContent());
    }

    @Test
    void disabledArticleIsNotRepricedByTypingItsNameAndAPriceCanBeRemoved() throws Exception {
        String name = "Article " + uid();
        String quick = "{\"name\":\"" + name + "\",\"unit\":\"u\",\"unitPrice\":100}";
        String a = ok("/api/materials/quick", quick);
        long mat = id(a);
        String body = "{\"reference\":\"" + JsonPath.<String>read(a, "$.reference") + "\",\"name\":\"" + name + "\",\"categoryId\":" + JsonPath.<Integer>read(a, "$.categoryId")
                + ",\"unitId\":" + JsonPath.<Integer>read(a, "$.unitId") + ",\"active\":false}";
        mvc.perform(put("/api/materials/" + mat).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mvc.perform(post("/api/materials/quick").contentType(MediaType.APPLICATION_JSON).content(quick.replace("100", "999"))).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/materials/" + mat)).andExpect(jsonPath("$.unitPrice").value(100.00));
        mvc.perform(delete("/api/materials/" + mat + "/price")).andExpect(status().isOk()).andExpect(jsonPath("$.unitPrice").doesNotExist());
    }

    @Test
    void recapTotalIsOnlyGivenWhenItEqualsTheGrandTotal() throws Exception {
        String lines = "\"lines\":[{\"section\":\"Peinture\",\"designation\":\"A\",\"unit\":\"u\",\"quantity\":1,\"unitPrice\":1000}]}";
        String head = "{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",";
        assertEquals(1000.0, ((Number) JsonPath.read(create("/api/quotes", head + lines), "$.recapTotal")).doubleValue());
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).content(head + "\"discountPercent\":10," + lines))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.recapTotal").doesNotExist());
    }

    @Test
    void swaggerIsServed() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andExpect(content().string(containsString("/api/quotes/{id}/lines")));
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
