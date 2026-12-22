package com.nasimmobilier.devis.prospection.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Les sites lus par {@link LinkSource}. Chacun s'eteint avec `app.prospection.<nom>=false`. Seules les rubriques listees ici et
 * leurs annonces sont lues ; le robots.txt de chaque site les autorisait au moment de l'ajout (decembre 2026).
 */
@Configuration
class ListingSites {

    /** Images deja televersees sur le site (les logos sont au meme endroit : on les ecarte). */
    private static final String UPLOADED = "img[src*=/uploads/]:not([src*=logo])";

    @Bean
    @ConditionalOnProperty(name = "app.prospection.wiinia", havingValue = "true", matchIfMissing = true)
    LinkSource wiinia(PoliteHttp http) {
        return new LinkSource(new LinkSource.Site("Wiinia", "https://wiinia.com", "/biens/annonces/\\d+-[^?#]+/", Map.of(
                "appartements", List.of("/location/lome/appartement/", "/location/lome/2-chambres-salon/"),
                "villas", List.of("/location/lome/villa/", "/vente/lome/villa/", "/vente/lome/maison/"),
                "chambres", List.of("/location/lome/chambre-salon/", "/location/lome/piece/"),
                "bureaux-et-commerces", List.of("/location/lome/boutique-magasin/"),
                "terrains", List.of("/vente/lome/terrain/")),
                Map.of(), "a[href]", "h1", null, null, UPLOADED, Set.of("wiinia.com")), http);
    }

    @Bean
    @ConditionalOnProperty(name = "app.prospection.habitatafrik", havingValue = "true", matchIfMissing = true)
    LinkSource habitatAfrik(PoliteHttp http) {
        return new LinkSource(new LinkSource.Site("Habitat-Afrik", "https://habitat-afrik.com", "/annonces/[^?#/]{20,}", Map.of(
                "appartements", List.of("/immobilier/togo/appartement"),
                "villas", List.of("/immobilier/togo/villa", "/immobilier/togo/maison"),
                "bureaux-et-commerces", List.of("/immobilier/togo/bureau", "/immobilier/togo/boutique"),
                "terrains", List.of("/immobilier/togo/terrain")),
                Map.of(), "a[href]", "h1", null, null, UPLOADED, Set.of("pub-e36e1ca05af142f39c36365166fff09b.r2.dev")), http);
    }

    @Bean
    @ConditionalOnProperty(name = "app.prospection.imonga", havingValue = "true", matchIfMissing = true)
    LinkSource imonga(PoliteHttp http) {
        String lome = "/fr/immobilier/togo/lome/";
        return new LinkSource(new LinkSource.Site("Imonga", "https://imonga.com", "/fr/properties/\\d+-[^?#]+", Map.of(
                "appartements", List.of(lome + "appartement-a-louer", lome + "appartement-a-vendre"),
                "villas", List.of(lome + "villa-a-louer", lome + "maison-a-louer", lome + "maison-a-vendre"),
                "bureaux-et-commerces", List.of(lome + "bureau-a-louer", lome + "local-commercial-a-louer"),
                "terrains", List.of(lome + "terrain-a-vendre", lome + "terrain-a-louer")),
                Map.of(), "a[href]", "h1", null, null, UPLOADED, Set.of("api.imonga.com")), http);
    }

    @Bean
    @ConditionalOnProperty(name = "app.prospection.landlw", havingValue = "true", matchIfMissing = true)
    LinkSource landlw(PoliteHttp http) {
        String rent = "&status=rent&reset=true", sell = "&status=sell&reset=true";
        // le titre visible repete le prix et oublie le quartier : on prend og:title
        return new LinkSource(new LinkSource.Site("LandLw", "https://togo.landlw.com", "/view/[a-z]+/[^?#]+", Map.of(
                "appartements", List.of("/search?type=apartment" + rent),
                "villas", List.of("/search?type=house" + rent, "/search?type=house" + sell),
                "bureaux-et-commerces", List.of("/search?type=commercial" + rent, "/search?type=commercial" + sell),
                "terrains", List.of("/search?type=land" + sell, "/search?type=land" + rent)),
                Map.of(), "a[href]", "meta[property=og:title]", null, null, UPLOADED, Set.of("cdn.landlw.com", "togo.landlw.com")), http);
    }

    @Bean
    @ConditionalOnProperty(name = "app.prospection.afribaba", havingValue = "true", matchIfMissing = true)
    LinkSource afribaba(PoliteHttp http) {
        String base = "/lome/immobilier-location-vente/";
        // pas de selecteur de prix : ceux de la page sont ceux d'autres annonces
        return new LinkSource(new LinkSource.Site("Afribaba", "https://tg.afribaba.com", "/lome/[^?#/]+-\\d+\\.html", Map.of(
                "appartements", List.of(base + "locations-appartement-maison/", base + "location-meublee-appartements-meubles/"),
                "chambres", List.of(base + "location-chambres/"),
                "bureaux-et-commerces", List.of(base + "locaux-commerciaux-bureaux-location-vente/"),
                "terrains", List.of(base + "terrain-location-vente/")),
                Map.of(), "a[href]", "h1", null, ".description", "img[src*=cdn.afribaba.com/tg/]", Set.of("cdn.afribaba.com")), http);
    }

    /** Site en HTTP seulement : ses photos (non chiffrees) ne sont pas reprises. */
    @Bean
    @ConditionalOnProperty(name = "app.prospection.dorilus", havingValue = "true", matchIfMissing = true)
    LinkSource dorilus(PoliteHttp http) {
        return new LinkSource(new LinkSource.Site("Dorilus", "http://dorilus-immobilier.com", "/property/[^?#]+/", Map.of(
                "appartements", List.of("/property-type/apartment/"),
                "villas", List.of("/property-type/house/"),
                "terrains", List.of("/property-type/terrain/")),
                Map.of(), "a[href]", "h1", ".es-price-badge", null, UPLOADED, Set.of()), http);
    }

    @Bean
    @ConditionalOnProperty(name = "app.prospection.icielabas", havingValue = "true", matchIfMissing = true)
    LinkSource icielabas(PoliteHttp http) {
        List<String> homes = List.of("/liste/location/", "/liste/vente/");
        return new LinkSource(new LinkSource.Site("Icielabas", "https://immobiliertogo.icielabas.com",
                "/(location|vente|terrain|bureaux|local-commercial|propriete-rurale)/[^?#]{15,}/", Map.of(
                "appartements", homes,
                "villas", homes,
                "bureaux-et-commerces", List.of("/liste/bureaux/", "/liste/local-commercial/"),
                "terrains", List.of("/liste/terrain/")),
                Map.of("appartements", "appartement|studio", "villas", "villa|maison"),
                "a[href]", "h1", ".page-price", null, ".gallery img[src*=/uploads/]", Set.of("immobiliertogo.icielabas.com")), http);
    }

    @Bean
    @ConditionalOnProperty(name = "app.prospection.residanzia", havingValue = "true", matchIfMissing = true)
    LinkSource residanzia(PoliteHttp http) {
        return new LinkSource(new LinkSource.Site("Residanzia", "https://residanzia.com", "/property/[^?#]+/", Map.of(
                "appartements", List.of("/property-type/apartment/"),
                "villas", List.of("/property-type/house/"),
                "bureaux-et-commerces", List.of("/property-type/commercial/", "/property-type/office/"),
                "terrains", List.of("/property-type/lands/")),
                Map.of(), ".listing-view a[href]", "h1", "li.item-price", null, UPLOADED, Set.of("residanzia.com")), http);
    }

    @Bean
    @ConditionalOnProperty(name = "app.prospection.immoaneho", havingValue = "true", matchIfMissing = true)
    LinkSource immoAneho(PoliteHttp http) {
        // le quartier (« #SEGBE #Lomé ») est sous le titre : lu avant la description
        return new LinkSource(new LinkSource.Site("ImmoAneho", "https://www.immoaneho.com", "/single/\\d+", Map.of(
                "appartements", List.of("/categories/Appartement/1"),
                "villas", List.of("/categories/Villa/5", "/categories/Maison/3"),
                "bureaux-et-commerces", List.of("/categories/Bureau/2"),
                "terrains", List.of("/categories/Terrain/4")),
                Map.of(), "a[href]", ".heading-properties h3 + h3", ".heading-properties .badge",
                ".heading-properties .row, .heading-properties h3", ".properties-gallery img", Set.of("www.immoaneho.com")), http);
    }

    @Bean
    @ConditionalOnProperty(name = "app.prospection.phillison", havingValue = "true", matchIfMissing = true)
    LinkSource phillison(PoliteHttp http) {
        return new LinkSource(new LinkSource.Site("Phillison", "https://phillison.com", "/proprietes/[^?#]+/", Map.of(
                "appartements", List.of("/type-property/appartement/"),
                "villas", List.of("/type-property/villa/", "/type-property/maison/"),
                "bureaux-et-commerces", List.of("/type-property/commercial/"),
                "terrains", List.of("/type-property/terrain/")),
                Map.of(), "a[href]", "h1", ".mh-estate__details__price__single", null, UPLOADED, Set.of("phillison.com")), http);
    }
}
