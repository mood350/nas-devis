package com.nasimmobilier.devis.prospection.application;

import com.nasimmobilier.devis.prospection.application.ListingSource.Card;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PagesTest {

    private static final Card CARD = new Card("u", "t", null, "", null, "appartements");

    @Test
    void oneBrokenListPageKeepsTheOthersAndAllBrokenFails() throws Exception {
        PoliteHttp http = mock(PoliteHttp.class);
        when(http.get("ko")).thenThrow(new IOException("HTTP 404"));
        when(http.get("ok")).thenReturn("page");

        assertEquals(List.of(CARD), Pages.crawl(http, List.of("ko", "ok"), 1, 1, html -> List.of(CARD)));
        assertThrows(IOException.class, () -> Pages.crawl(http, List.of("ko"), 1, 1, html -> List.of(CARD)));
    }
}
