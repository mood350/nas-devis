package com.nasimmobilier.devis.shared;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Forme normalisee unique pour comparer ou rechercher du texte libre (localites, caracteristiques). */
public final class TextKey {

    private static final Pattern MARKS = Pattern.compile("\\p{M}");
    private static final Pattern DECIMAL_COMMA = Pattern.compile("(?<=\\d),(?=\\d)");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}.]+");

    private TextKey() {}

    /** Sans accents, minuscules, ponctuation et espaces multiples reduits a un espace ; virgule decimale = point. Jamais nul. */
    public static String of(String s) {
        if (s == null) return "";
        String t = MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFKD)).replaceAll("").toLowerCase(Locale.ROOT);
        return SEPARATORS.matcher(DECIMAL_COMMA.matcher(t).replaceAll(".")).replaceAll(" ").trim();
    }
}
