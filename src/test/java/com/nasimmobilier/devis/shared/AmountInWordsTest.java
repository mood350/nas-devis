package com.nasimmobilier.devis.shared;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AmountInWordsTest {

    private static String w(String v) { return AmountInWords.of(new BigDecimal(v)); }

    @Test
    void writesFrenchAmounts() {
        assertEquals("Zéro franc CFA", w("0"));
        assertEquals("Soixante et onze francs CFA", w("71"));
        assertEquals("Quatre-vingts francs CFA", w("80"));
        assertEquals("Quatre-vingt-quinze francs CFA", w("95"));
        assertEquals("Deux cents francs CFA", w("200"));
        assertEquals("Mille francs CFA", w("1000"));
        assertEquals("Quatre-vingt mille francs CFA", w("80000"));
        assertEquals("Deux cent mille francs CFA", w("200000"));
        assertEquals("Un million cinq cent trente-neuf mille deux cent deux francs CFA", w("1539202"));
        assertEquals("Onze millions huit cent mille cinq cent cinquante-deux francs CFA et cinquante centimes", w("11800552.50"));
        assertEquals("Un million de francs CFA", w("1000000"));
        assertEquals("Deux milliards quatre-vingts millions de francs CFA", w("2080000000"));
        assertEquals("Mille milliards de francs CFA", w("1000000000000"));
        assertEquals("Neuf mille neuf cent quatre-vingt-dix-neuf milliards neuf cent quatre-vingt-dix-neuf millions neuf cent quatre-vingt-dix-neuf mille neuf cent quatre-vingt-dix-neuf francs CFA et quatre-vingt-dix-neuf centimes", w("9999999999999.99"));
    }
}
