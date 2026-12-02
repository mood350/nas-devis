package com.nasimmobilier.devis.prospection.application;

import com.nasimmobilier.devis.prospection.application.ListingSource.Card;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Extraits reels (simplifies) des pages de CoinAfrique : si le site change son HTML, ce test echoue avant les utilisateurs. */
class CoinAfriqueParsingTest {

    private static final String AD = "https://tg.coinafrique.com/annonce/appartements/location-appartements-a-kegue-stage-6115646";

    private static final String CARD = """
            <div class="row adcard__listing"><div class="col s6 m4 l3"><div class="card ad__card round small hoverable">
            <a class="card-image ad__card-image" href="/annonce/appartements/location-appartements-a-kegue-stage-6115646" title="Location appartements à Kegué stage ">
            <img class="ad__card-img" src="https://images.coinafrique.com/thumb_6115646.jpg" alt="x"></a>
            <div class="card-content ad__card-content"><div>
            <p class="ad__card-price"><a href="/annonce/x">150 000<span>CFA</span></a></p>
            <p class="ad__card-description"><a href="/annonce/appartements/location-appartements-a-kegue-stage-6115646">Location appartements à Kegué stage </a></p>
            <p class="ad__card-location"><i class="material-icons">location_on</i><span>Lomé, Togo</span></p>
            </div></div></div></div></div>
            <div class="card ad__card"><a class="card-image ad__card-image" href="http://localhost:8080/api/quotes/1" title="piege"></a>
            <p class="ad__card-description"><a href="http://localhost:8080/api/quotes/1">Annonce piege</a></p></div>""";

    private static final String DETAIL = """
            <meta property="og:description" content="Appartement de 2 chambres salon à louer
            *Quartier: entre kegue stade et hedzranawoe*">
            <div data-x="{&quot;geolocation&quot;:{&quot;lat&quot;:6.1256261,&quot;lng&quot;:1.2254183},&quot;id&quot;:6115646}">position de la ville</div>""";

    @Test
    void readsCardsAndTheQuartierFromTheAdText() {
        // la 2e vignette pointe vers un autre hote (SSRF) : ignoree
        List<Card> cards = CoinAfriqueSource.parseCards(CARD, "appartements");
        assertEquals(List.of(new Card(AD, "Location appartements à Kegué stage", new BigDecimal("150000"), "Lomé, Togo",
                "https://images.coinafrique.com/thumb_6115646.jpg", "appartements")), cards);

        // le texte est gardé ; la position de la page (celle de la ville) est volontairement ignorée
        var d = CoinAfriqueSource.parseDetail(DETAIL);
        assertTrue(d.description().contains("Quartier: entre kegue stade et hedzranawoe"), d.description());
    }
}
