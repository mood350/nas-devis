package com.nasimmobilier.devis.prospection.application;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Lecture HTTP « polie » pour les sites tiers : agent identifie, delai entre deux requetes, delais maximums. */
@Component
public class PoliteHttp {

    private static final long DELAY_MS = 600;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private final Map<String, long[]> perHost = new ConcurrentHashMap<>(); // hote -> {heure de la derniere requete}

    public String get(String url) throws IOException {
        return get(url, 20);
    }

    /** Une requete a la fois et une pause par hote : une longue lecture d'un site ne bloque pas les autres. */
    public String get(String url, int timeoutSeconds) throws IOException {
        long[] last = perHost.computeIfAbsent(URI.create(url).getHost(), h -> new long[1]);
        synchronized (last) {
            return fetch(url, timeoutSeconds, last);
        }
    }

    private String fetch(String url, int timeoutSeconds, long[] last) throws IOException {
        try {
            long wait = last[0] + DELAY_MS - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("User-Agent", "NasSarraProspection/1.0").header("Accept", "*/*").header("Accept-Language", "fr").GET().build();
            // le delai de la requete s'arrete aux en-tetes : get(...) borne aussi la lecture du corps
            var call = client.sendAsync(req, HttpResponse.BodyHandlers.ofString());
            HttpResponse<String> res;
            try {
                res = call.get(timeoutSeconds, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                call.cancel(true);
                throw new IOException("Delai depasse pour " + url, e);
            } catch (ExecutionException e) {
                throw new IOException("Lecture impossible : " + url, e.getCause());
            }
            last[0] = System.currentTimeMillis();
            if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode() + " pour " + url);
            return res.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrompu", e);
        }
    }
}
