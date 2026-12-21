package com.nasimmobilier.devis.prospection.application;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Quartiers d'OpenStreetMap (API Overpass) : « suburb », « neighbourhood », « quarter », « village », « hamlet » autour du centre. */
@Component
@RequiredArgsConstructor
public class OverpassPlaceFinder implements PlaceFinder {

    // regex : trois champs d'un JSON simple (Overpass le met en page : espaces et retours a la ligne), sans dependance de plus
    private static final Pattern NODE = Pattern.compile("\"lat\":\\s*(-?[0-9.]+),\\s*\"lon\":\\s*(-?[0-9.]+),\\s*\"tags\":\\s*\\{[^}]*?\"name\":\\s*\"([^\"]+)\"");
    // cle = centre arrondi a 0,01 degre + perimetre ; au-dela de MAX_CACHED, on repart d'un cache vide
    private static final int MAX_CACHED = 500;
    private final Map<String, List<Place>> cache = new ConcurrentHashMap<>();
    private static final List<String> ENDPOINTS = List.of("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter");
    private static final long DOWN_MS = 5 * 60_000;
    private volatile long downUntil;
    private final PoliteHttp http;

    /** Les serveurs Overpass publics sont souvent surcharges (502, delais) : on essaie le suivant avant d'abandonner. */
    private String fetch(String encodedQuery) throws IOException {
        if (System.currentTimeMillis() < downUntil) throw new IOException("service indisponible, nouvel essai dans quelques minutes");
        IOException last = null;
        for (String endpoint : ENDPOINTS) {
            try {
                return http.get(endpoint + "?data=" + encodedQuery, 8); // optionnel : on n'attend pas 20 s un service secondaire
            } catch (IOException e) {
                last = e;
            }
        }
        downUntil = System.currentTimeMillis() + DOWN_MS; // les prochaines recherches ne reattendent pas
        throw last;
    }

    @Override
    public List<Place> around(Geo.Point c, double radiusKm) throws IOException {
        int meters = (int) Math.ceil((radiusKm + 1) * 1000); // +1 km : un quartier au bord du disque compte
        String key = Math.round(c.lat() * 100) + "/" + Math.round(c.lng() * 100) + "/" + meters;
        List<Place> hit = cache.get(key);
        if (hit != null) return hit;
        String query = "[out:json][timeout:25];node[\"place\"~\"^(suburb|neighbourhood|quarter|village|hamlet)$\"][\"name\"](around:" + meters + "," + c.lat() + "," + c.lng() + ");out;";
        List<Place> places = parse(fetch(URLEncoder.encode(query, StandardCharsets.UTF_8)));
        if (cache.size() >= MAX_CACHED) cache.clear();
        cache.put(key, places);
        return places;
    }

    static List<Place> parse(String json) {
        Matcher m = NODE.matcher(json);
        List<Place> places = new ArrayList<>();
        while (m.find()) places.add(new Place(m.group(3), new Geo.Point(Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)))));
        return places;
    }
}
