package com.nasimmobilier.devis.prospection.application;

import com.nasimmobilier.devis.prospection.application.ListingSource.Card;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LinkSourceTest {

    private static final LinkSource SOURCE = new LinkSource(new LinkSource.Site("Test", "https://site.test", "/bien/[^?#]+/",
            Map.of("appartements", List.of("/liste/")), Map.of("appartements", "appartement|studio"),
            "main a[href]", "h1", ".prix", null, "img[src*=/uploads/]:not([src*=logo])", Set.of("site.test")), null);

    /** Liens HTML ou ranges en JSON ; jamais un autre hote, ni un bien d'un autre type. */
    @Test
    void onlyAdsOfTheSiteAndOfTheRightKindAreFollowed() {
        List<Card> cards = SOURCE.parseCards("""
                <aside><a href="/bien/studio-a-la-une/">encart</a></aside><main>
                <a href="/bien/a-louer-studio/">1</a> <a href="/bien/a-louer-studio/">doublon</a> <a href="/contact/">x</a>
                <a href="https://evil.test/bien/appartement/">x</a> <a href="/bien/terrain-nu/">x</a></main>
                <script>var l = [{"link":"https:\\/\\/site.test\\/bien\\/appartement-neuf\\/"}]</script>
                """, "appartements");

        assertEquals(List.of("https://site.test/bien/a-louer-studio/", "https://site.test/bien/appartement-neuf/"), cards.stream().map(Card::url).toList());
        assertEquals("a louer studio", cards.get(0).title());
    }

    @Test
    void priceAndPeriodComeFromTheAdAndOnlyHttpsPhotosAreKept() {
        var shown = SOURCE.parseDetail("""
                <h1>Studio à Agoè</h1><span class="prix">20.000 F CFA/Jour</span>
                <meta property="og:image" content="https://site.test/uploads/a.jpg"><meta property="og:description" content="Près du carrefour">
                """);
        assertEquals(new BigDecimal("20000"), shown.price());
        assertEquals("jour", shown.pricePeriod());
        assertEquals("Studio à Agoè", shown.title());
        assertEquals("https://site.test/uploads/a.jpg", shown.imageUrl());
        assertEquals("À louer - Studio à Agoè - Près du carrefour", shown.description());

        var structured = SOURCE.parseDetail("""
                <h1>Villa à louer, 250 000 FCFA/mois</h1><img src="http://site.test/uploads/b.jpg">
                <script type="application/ld+json">{"@type":"RealEstateListing","offers":{"price":250000.0},
                 "address":{"streetAddress":"Kégué"}}</script>
                """);
        assertEquals(0, new BigDecimal("250000").compareTo(structured.price()));
        assertNull(structured.pricePeriod());
        assertNull(structured.imageUrl(), "pas en https");
        assertEquals("Villa à louer, 250 000 FCFA/mois - Kégué", structured.description());

        // prix numerique grand (« 4.5E7 » en texte), location devinee par « /mois », logo ecarte mais pas un domaine en « togo »
        var large = SOURCE.parseDetail("""
                <h1>Bureau 45 000 000 FCFA/mois</h1><img src="https://togo.test/uploads/Logo.png"><img src="https://togo.test/uploads/c.jpg">
                <script type="application/ld+json">{"@type":"RealEstateListing","offers":{"price":45000000.0}}</script>
                """);
        assertEquals(0, new BigDecimal("45000000").compareTo(large.price()), String.valueOf(large.price()));
        assertEquals("https://togo.test/uploads/c.jpg", large.imageUrl());
        assertEquals("À louer - Bureau 45 000 000 FCFA/mois", large.description());

        assertEquals(new BigDecimal("45000"), SOURCE.parseDetail("<h1>Chambre</h1><meta name=\"description\" content=\"Prix: 45 000 F CFA  par Mois\">").price());
    }
}
