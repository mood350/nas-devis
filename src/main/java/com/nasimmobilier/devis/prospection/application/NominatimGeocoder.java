package com.nasimmobilier.devis.prospection.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** OpenStreetMap Nominatim : seule la localite saisie est envoyee, avec un agent generique (politique d'usage : 1 requete/s). */
@Component
public class NominatimGeocoder implements Geocoder {

    // JSON simple et stable : une regex evite une dependance de plus pour deux champs
    private static final Pattern RESULT = Pattern.compile("\"lat\":\"(-?[0-9.]+)\",\"lon\":\"(-?[0-9.]+)\".*?\"display_name\":\"([^\"]*)\"");
    // shortcut: cache memoire sans limite (quelques localites par session) ; a borner si l'usage grandit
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
        Matcher m = RESULT.matcher(body);
        Optional<Place> place = m.find() ? Optional.of(new Place(new Geo.Point(Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2))), m.group(3))) : Optional.empty();
        cache.put(key, place);
        return place;
    }
}
