package com.nasimmobilier.devis.prospection.application;

import com.nasimmobilier.devis.prospection.application.ListingSource.Card;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Extraits reels (simplifies) de togoimmobilier.tg : si le site change son HTML, ce test echoue avant les utilisateurs. */
class TogoImmobilierParsingTest {

    private static final String LIST = """
            <div class="views-row clearfix row-1">
              <div class="views-col col-1"><div class="views-field views-field-title"><span class="field-content"><p>Petite maison lomé ville quartier residentiel</p></span></div>
              <div class="views-field views-field-field-images-de-l-annonce"><div class="field-content">
                <a href="/fr/publier_une_annonce/petite-maison-lome-ville-quartier-residentiel" hreflang="fr"><img src="/sites/togoimmobilier.tg/files/a.jpg" alt="Jardin"></a></div></div>
              <div class="views-field views-field-field-prix"><div class="field-content">39 000 000 CFA</div></div></div>
              <div class="views-col col-2"><div class="views-field views-field-title"><span class="field-content"><p>Recherche d'une chambre</p></span></div>
                <a href="/fr/publier_une_annonce/recherche-dune-chambre-salon">demande</a></div>
              <div class="views-col col-3"><a href="/fr/publier_une_annonce/villa-meublee-adidogome">lien nu</a></div>
              <div class="views-col col-4"><a href="http://localhost:8080/fr/publier_une_annonce/piege">piege</a></div>
            </div>""";

    private static final String DETAIL = """
            <h1 class="title page-title"><span> Loue appartement neuf de standing àTokoin Wuiti </span></h1>
            <div class="field field--name-field-choisissez-une-categorie-p field--label-hidden field__item">LOCATIONS » Appartements</div>
            <div class="field"><div class="field__label">Description de l&#039;annonce</div><div class="field__item">Loue dans immeuble de standing type F5</div></div>
            <div class="field field--name-field-prix field--type-integer"><div class="field__label">Prix</div><div content="350000" class="field__item">350 000 CFA</div></div>
            <iframe src="https://www.google.com/maps/embed?origin=mfe&amp;pb=!1m4!2m1!1sTokoin+Wuiti+Rue+de+Tchamba!5e0!6i14"></iframe>""";

    @Test
    void readsCardsAndSkipsRequestsAndForeignLinks() {
        List<Card> cards = TogoImmobilierSource.parseCards(LIST, "villas");
        assertEquals(List.of(
                new Card("https://togoimmobilier.tg/fr/publier_une_annonce/petite-maison-lome-ville-quartier-residentiel", "Petite maison lomé ville quartier residentiel",
                        new BigDecimal("39000000"), "", "https://togoimmobilier.tg/sites/togoimmobilier.tg/files/a.jpg", "villas"),
                new Card("https://togoimmobilier.tg/fr/publier_une_annonce/villa-meublee-adidogome", "villa meublee adidogome", null, "", null, "villas")), cards);
    }

    @Test
    void readsTitlePriceAndTheQuartierText() {
        var d = TogoImmobilierSource.parseDetail(DETAIL);
        assertEquals("Loue appartement neuf de standing àTokoin Wuiti", d.title());
        assertEquals(new BigDecimal("350000"), d.price());
        assertTrue(d.description().contains("LOCATIONS » Appartements") && d.description().contains("Loue dans immeuble de standing")
                && d.description().contains("Tokoin Wuiti Rue de Tchamba"), d.description());
        assertEquals("LOCATION", ProspectionService.offer(d.description()));
        // la categorie (« VENTES ») est portee par le champ lui-meme : elle decide de l'offre meme si le titre ne dit rien
        var sale = TogoImmobilierSource.parseDetail("<h1 class=\"page-title\">Petite maison</h1><div class=\"field--name-field-choisissez-une-categorie-p field__item\">VENTES » Maisons - villas</div>");
        assertEquals("VENTE", new TogoImmobilierSource(null).siteOffer(null, sale));
        assertEquals("LOCATION", new TogoImmobilierSource(null).siteOffer(null, d));
    }
}
