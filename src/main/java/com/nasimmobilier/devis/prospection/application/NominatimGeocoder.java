package com.nasimmobilier.devis.prospection.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** OpenStreetMap Nominatim : seule la localite saisie est envoyee, avec un agent generique (politique d'usage : 1 requete/s). */
@Component
public class NominatimGeocoder implements Geocoder {

    private static final int MAX_CACHED = 500; // au-dela, on repart d'un cache vide
    private final Map<String, Optional<Place>> cache = new ConcurrentHashMap<>();
    private final PoliteHttp http;
    private final String country;

    public NominatimGeocoder(PoliteHttp http, @Value("${app.prospection.country-code:tg}") String country) {
        this.http = http;
        this.country = country;
    }

    @Override
    public Optional<Place> locate(String locality) throws IOException {
        String key = locality.trim().toLowerCase();
        Optional<Place> hit = cache.get(key);
        if (hit != null) return hit;
        String body = http.get("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&countrycodes=" + country + "&q="
                + URLEncoder.encode(locality.trim(), StandardCharsets.UTF_8));
        Optional<Place> place = parse(body);
        if (cache.size() >= MAX_CACHED) cache.clear();
        cache.put(key, place);
        return place;
    }

    private static Optional<Place> parse(String json) throws IOException {
        try {
            JsonNode first = JsonLd.MAPPER.readTree(json).path(0);
            if (!first.has("lat") || !first.has("lon")) return Optional.empty();
            Geo.Point point = new Geo.Point(Double.parseDouble(first.path("lat").asString("")), Double.parseDouble(first.path("lon").asString("")));
            return Optional.of(new Place(point, first.path("display_name").asString("")));
        } catch (JacksonException | NumberFormatException e) {
            throw new IOException("Reponse illisible de Nominatim", e);
        }
    }
}
