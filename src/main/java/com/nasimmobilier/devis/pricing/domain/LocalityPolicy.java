package com.nasimmobilier.devis.pricing.domain;

import com.nasimmobilier.devis.shared.TextKey;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Politique unique de comparaison des localites : forme normalisee (voir TextKey) + alias explicitement declares.
 * Aucune correspondance approximative : deux noms proches mais differents restent deux localites.
 */
public final class LocalityPolicy {

    private final Map<String, Set<String>> groups = new java.util.HashMap<>();

    /** aliases : localite de reference -> autres noms equivalents (app.pricing.locality-aliases). */
    public LocalityPolicy(Map<String, List<String>> aliases) {
        aliases.forEach((canonical, others) -> {
            Set<String> group = new HashSet<>();
            group.add(TextKey.of(canonical));
            others.forEach(o -> group.add(TextKey.of(o)));
            group.forEach(k -> groups.merge(k, group, (a, b) -> {
                Set<String> merged = new HashSet<>(a);
                merged.addAll(b);
                return merged;
            }));
        });
    }

    public static String key(String locality) {
        return TextKey.of(locality);
    }

    /** Toutes les formes normalisees equivalentes a cette localite (au minimum la sienne). */
    public Set<String> equivalentKeys(String locality) {
        String k = key(locality);
        return groups.getOrDefault(k, Set.of(k));
    }

    public boolean same(String a, String b) {
        return equivalentKeys(a).contains(key(b));
    }
}
