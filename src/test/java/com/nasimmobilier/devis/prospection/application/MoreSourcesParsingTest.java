package com.nasimmobilier.devis.prospection.application;

import com.nasimmobilier.devis.prospection.application.ListingSource.Card;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Extraits reels (simplifies) de Loger Togo et d'immooz : si un site change ses pages, ce test echoue avant les utilisateurs. */
class MoreSourcesParsingTest {

    private static final String LOGER_LIST = """
            <a href="/annonces/appartement-meuble-e4192df5/">Appartement meublé</a>
            <a href="/annonces/appartement-meuble-e4192df5/">doublon</a>
            <a href="/annonces/nouvelle/">Publier</a>
            <a href="https://evil.test/annonces/piege-e4192df5/">piege</a>""";

    private static final String LOGER_AD = """
            <script type="application/ld+json">{"@context":"https://schema.org","@graph":[{"@type":"Organization","name":"Loger Togo"}]}</script>
            <script type="application/ld+json">{"@context":"https://schema.org","@graph":[{"@type":"BreadcrumbList"},
              {"@type":"RealEstateListing","name":"Appartement meublé","description":"Super appartement de 4 chambres",
               "image":["https://cdn.test/a.jpg","https://cdn.test/b.jpg"],
               "mainEntity":{"@type":"Apartment","address":{"streetAddress":"Nukafu","addressLocality":"Lomé"},
                             "geo":{"@type":"GeoCoordinates","latitude":6.15695,"longitude":1.2382}},
               "offers":{"@type":"Offer","price":39000,"businessFunction":"http://purl.org/goodrelations/v1#LeaseOut",
                         "priceSpecification":{"unitCode":"DAY"}}}]}</script>""";

    private static final String IMMOOZ_LIST = """
            <a href="https://immooz.com/tg/louer/appartement-a-louer/lome/tokoin/appartement-45-m2-a-louer-a-tokoin-soted-1152/"><img src="https://immooz.com/storage/1152.webp" alt="Appartement 45 m2 à Tokoin"></a>
            <a href="https://immooz.com/tg/louer/">rubrique</a>
            <a href="https://evil.test/tg/louer/x/piege-12/">piege</a>""";

    private static final String IMMOOZ_AD = """
            <meta property="og:description" content="15 000 XOF/jour · 1 chambre · Tokoin, Lomé.">
            <script type="application/ld+json">{"@type":"BreadcrumbList"}</script>
            <script type="application/ld+json">{"@context":"https://schema.org","@type":"RealEstateListing","name":"Appartements meublés à Tokoin Protestant",
              "description":"Des appartements nickels","price":"15000","priceCurrency":"XOF","image":["https://immooz.com/storage/1641/a.jpg"],
              "address":{"streetAddress":"Tokoin","addressLocality":"Lomé"}}</script>""";

    @Test
    void logerTogoGivesTheExactPositionPriceAndPeriod() {
        List<Card> cards = LogerTogoSource.parseCards(LOGER_LIST, "appartements");
        assertEquals(List.of(new Card("https://logertogo.com/annonces/appartement-meuble-e4192df5/", "appartement meuble", null, "", null, "appartements")), cards);

        var d = LogerTogoSource.parseDetail(LOGER_AD);
        assertEquals("Appartement meublé", d.title());
        assertEquals(new BigDecimal("39000"), d.price());
        assertEquals("jour", d.pricePeriod());
        assertEquals(6.15695, d.latitude());
        assertEquals(1.2382, d.longitude());
        assertEquals("https://cdn.test/a.jpg", d.imageUrl());
        assertTrue(d.description().startsWith("À louer - Nukafu - Super appartement"), d.description());
        assertEquals("LOCATION", new LogerTogoSource(null).siteOffer(cards.get(0), d));
    }

    @Test
    void immoozGivesTheQuartierAndThePricePeriodButNoPosition() {
        List<Card> cards = ImmoozSource.parseCards(IMMOOZ_LIST, "appartements");
        assertEquals(1, cards.size());
        assertEquals("Appartement 45 m2 à Tokoin", cards.get(0).title());
        assertEquals("https://immooz.com/storage/1152.webp", cards.get(0).imageUrl());

        var d = ImmoozSource.parseDetail(IMMOOZ_AD, "https://immooz.com/tg/louer/appartement-meuble-a-louer/lome/tokoin/x-1641/");
        assertEquals(new BigDecimal("15000"), d.price());
        assertEquals("jour", d.pricePeriod());
        assertNull(d.latitude());
        var sale = new Card("https://immooz.com/tg/acheter/villa-a-vendre/x-9/", "Maison de location à vendre", null, "", null, "villas");
        assertEquals("VENTE", new ImmoozSource(null).siteOffer(sale, d));
        assertTrue(d.description().startsWith("À louer - Tokoin - Des appartements"), d.description());
        assertEquals("VENTE", ProspectionService.offer(ImmoozSource.parseDetail(IMMOOZ_AD, "https://immooz.com/tg/acheter/villa-a-vendre/x-9/").description()));
    }
}
