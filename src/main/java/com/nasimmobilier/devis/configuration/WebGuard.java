package com.nasimmobilier.devis.configuration;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Garde-fous HTTP d'une API sans authentification (ce n'en est pas une) : noms d'hote autorises (contre le DNS rebinding),
 * aucune ecriture declenchee par la page d'un autre site (CSRF), corps de requete borne avant toute lecture.
 */
@Component
public class WebGuard extends OncePerRequestFilter {

    /** Au-dessus de la photo d'article (5 Mo, controlee ensuite par MaterialService) et de tout devis legitime. */
    static final long MAX_BODY_BYTES = 6L * 1024 * 1024;
    private static final Set<String> READ_ONLY = Set.of("GET", "HEAD", "OPTIONS");

    private final Set<String> hosts = new HashSet<>(List.of("localhost", "127.0.0.1", "[::1]"));

    public WebGuard(@Value("${app.web.allowed-hosts:}") List<String> extraHosts) {
        extraHosts.forEach(h -> hosts.add(h.trim().toLowerCase(Locale.ROOT)));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        if (!allowedHost(request.getServerName()) || !allowedForwardedHost(request.getHeader("X-Forwarded-Host")))
            refuse(response, 403, "Nom d'hote non autorise (voir ALLOWED_HOSTS)");
        else if (!READ_ONLY.contains(request.getMethod()) && fromAnotherSite(request))
            refuse(response, 403, "Requete d'ecriture venant d'un autre site refusee");
        else if (request.getHeader("Transfer-Encoding") != null) // sans longueur annoncee, la taille ne peut pas etre bornee d'avance
            refuse(response, 411, "Longueur du corps requise (Content-Length)");
        else if (request.getContentLengthLong() > MAX_BODY_BYTES)
            refuse(response, 413, "Requete trop volumineuse");
        else
            chain.doFilter(request, response);
    }

    private boolean allowedHost(String host) {
        return host != null && hosts.contains(host.toLowerCase(Locale.ROOT));
    }

    /** Le proxy Next.js remplace Host par celui de l'API et transmet celui du navigateur dans X-Forwarded-Host. */
    private boolean allowedForwardedHost(String header) {
        if (header == null || header.isBlank()) return true;
        for (String value : header.split(",")) if (!allowedHost(hostOf("http://" + value.trim()))) return false;
        return true;
    }

    /** Un navigateur annonce l'origine de la page (Sec-Fetch-Site, Origin) ; curl et les scripts n'envoient ni l'un ni l'autre. */
    private boolean fromAnotherSite(HttpServletRequest request) {
        String site = request.getHeader("Sec-Fetch-Site");
        if ("cross-site".equals(site) || "same-site".equals(site)) return true; // « same-site » : un autre port de la meme machine
        String origin = request.getHeader("Origin");
        return origin != null && !allowedHost(hostOf(origin));
    }

    private static String hostOf(String url) {
        try {
            return URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static void refuse(HttpServletResponse response, int status, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"status\":" + status + ",\"detail\":\"" + detail + "\"}");
    }
}
