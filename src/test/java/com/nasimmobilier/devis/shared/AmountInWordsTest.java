package com.nasimmobilier.devis.shared;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AmountInWordsTest {

    private static String w(String v) { return AmountInWords.of(new BigDecimal(v)); }

    @Test
    void writesFrenchAmounts() {
        assertEquals("Zéro", w("0"));
        assertEquals("Soixante et onze", w("71"));
        assertEquals("Quatre-vingts", w("80"));
        assertEquals("Quatre-vingt-quinze", w("95"));
        assertEquals("Deux cents", w("200"));
        assertEquals("Mille", w("1000"));
        assertEquals("Quatre-vingt mille", w("80000"));
        assertEquals("Deux cent mille", w("200000"));
        assertEquals("Un million cinq cent trente-neuf mille deux cent deux", w("1539202"));
        assertEquals("Onze millions huit cent mille cinq cent cinquante-deux et cinquante centimes", w("11800552.50"));
        assertEquals("Deux milliards quatre-vingts millions", w("2080000000"));
        assertEquals("Mille milliards", w("1000000000000"));
        assertEquals("Neuf mille neuf cent quatre-vingt-dix-neuf milliards neuf cent quatre-vingt-dix-neuf millions neuf cent quatre-vingt-dix-neuf mille neuf cent quatre-vingt-dix-neuf et quatre-vingt-dix-neuf centimes", w("9999999999999.99"));
    }
}
