package com.nasimmobilier.devis.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Montant en francs CFA, en lettres (« Arretee la presente facture a la somme de … »), avec centimes s'il y en a. */
public final class AmountInWords {

    private static final String[] UNITS = {"zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix", "onze",
            "douze", "treize", "quatorze", "quinze", "seize"};
    private static final String[] TENS = {"", "", "vingt", "trente", "quarante", "cinquante", "soixante"};

    private AmountInWords() {}

    public static String of(BigDecimal amount) {
        BigDecimal a = amount.setScale(2, RoundingMode.HALF_UP).abs();
        long whole = a.longValue();
        int cents = a.remainder(BigDecimal.ONE).movePointRight(2).intValue();
        String s = number(whole) + (whole > 0 && whole % 1_000_000 == 0 ? " de" : "") + (whole < 2 ? " franc CFA" : " francs CFA"); // « un million de francs »
        if (cents > 0) s += " et " + number(cents) + (cents > 1 ? " centimes" : " centime");
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static String number(long n) {
        if (n == 0) return UNITS[0];
        StringBuilder b = new StringBuilder();
        long billions = n / 1_000_000_000L; // jusqu'a 9 999 : « mille milliards » est un nombre complet
        if (billions > 0) b.append(number(billions)).append(billions > 1 ? " milliards" : " milliard");
        append(b, (int) (n / 1_000_000L % 1000), " million", true);
        int thousands = (int) (n / 1000 % 1000);
        if (thousands == 1) b.append(b.isEmpty() ? "" : " ").append("mille");
        else if (thousands > 1) b.append(b.isEmpty() ? "" : " ").append(below1000(thousands, false)).append(" mille");
        int rest = (int) (n % 1000);
        if (rest > 0) b.append(b.isEmpty() ? "" : " ").append(below1000(rest, true));
        return b.toString();
    }

    private static void append(StringBuilder b, int n, String unit, boolean plural) {
        if (n == 0) return;
        b.append(b.isEmpty() ? "" : " ").append(below1000(n, true)).append(unit).append(n > 1 && plural ? "s" : "");
    }

    /** `plural` : « cents » et « quatre-vingts » prennent un s en fin de nombre, pas devant « mille ». */
    private static String below1000(int n, boolean plural) {
        int h = n / 100, r = n % 100;
        String s = h == 0 ? "" : h == 1 ? "cent" : UNITS[h] + " cent" + (r == 0 && plural ? "s" : "");
        if (r > 0) s += (h > 0 ? " " : "") + below100(r, plural);
        return s;
    }

    private static String below100(int n, boolean plural) {
        if (n < 17) return UNITS[n];
        if (n < 20) return "dix-" + UNITS[n - 10];
        if (n < 70) {
            int t = n / 10, u = n % 10;
            return u == 0 ? TENS[t] : u == 1 ? TENS[t] + " et un" : TENS[t] + "-" + UNITS[u];
        }
        if (n < 80) return n == 71 ? "soixante et onze" : "soixante-" + below100(n - 60, false);
        return n == 80 ? "quatre-vingt" + (plural ? "s" : "") : "quatre-vingt-" + below100(n - 80, false);
    }
}
