package com.nasimmobilier.devis.configuration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** L'API n'a pas d'authentification : ces garde-fous limitent qui peut l'atteindre et avec quelle taille de requete. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.web.allowed-hosts=devis.maison")
class WebGuardTest {

    @Autowired MockMvc mvc;
    @Autowired Environment environment;

    @Test
    void listensOnTheLocalMachineOnlyByDefault() {
        assertEquals("127.0.0.1", environment.getProperty("server.address"));
    }

    /** DNS rebinding : le domaine de l'attaquant pointe sur 127.0.0.1, mais l'en-tete Host le trahit, meme derriere le proxy. */
    @Test
    void unknownHostNamesAreRefused() throws Exception {
        for (String host : new String[]{"localhost:8080", "127.0.0.1:8080", "[::1]:8080", "devis.maison"})
            mvc.perform(get("/api/units").header("Host", host)).andExpect(status().isOk());
        mvc.perform(get("/api/units").header("Host", "pirate.example:8080")).andExpect(status().isForbidden());
        mvc.perform(get("/api/units").header("X-Forwarded-Host", "localhost:3000")).andExpect(status().isOk());
        mvc.perform(get("/api/units").header("X-Forwarded-Host", "pirate.example:3000")).andExpect(status().isForbidden());
        mvc.perform(get("/api/units").header("X-Forwarded-Host", "localhost, pirate.example")).andExpect(status().isForbidden());
    }

    /** CSRF : les POST sans corps sont des requetes « simples » qu'une page tierce peut envoyer sans autorisation prealable. */
    @Test
    void writesFromAnotherSiteAreRefused() throws Exception {
        String[] bodyless = {"/api/price-observations/999999/validate", "/api/price-observations/999999/reject",
                "/api/tax-rates/INCONNU/validate", "/api/quotes/999999/issue", "/api/quotes/999999/reprice"};
        for (String path : bodyless) {
            mvc.perform(post(path).header("Origin", "https://pirate.example")).andExpect(status().isForbidden());
            mvc.perform(post(path).header("Origin", "null")).andExpect(status().isForbidden());
            mvc.perform(post(path).header("Sec-Fetch-Site", "cross-site")).andExpect(status().isForbidden());
            mvc.perform(post(path).header("Sec-Fetch-Site", "same-site")).andExpect(status().isForbidden());
            // l'interface (proxy Next.js), Swagger et curl passent : la requete atteint le service (404, objet inexistant)
            mvc.perform(post(path).header("Origin", "http://localhost:3000").header("Sec-Fetch-Site", "same-origin")).andExpect(status().isNotFound());
            mvc.perform(post(path)).andExpect(status().isNotFound());
        }
    }

    @Test
    void oversizedOrUnsizedBodiesAreRefused() throws Exception {
        byte[] tooBig = new byte[(int) WebGuard.MAX_BODY_BYTES + 1];
        mvc.perform(put("/api/materials/1/image").contentType(MediaType.IMAGE_PNG).content(tooBig)).andExpect(status().isContentTooLarge());
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).content(tooBig)).andExpect(status().isContentTooLarge());
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).header("Transfer-Encoding", "chunked").content("{}"))
                .andExpect(status().isLengthRequired());
    }

    @Test
    void listsAreBounded() throws Exception {
        String line = "{\"designation\":\"x\",\"unit\":\"u\",\"quantity\":1,\"unitPrice\":1}";
        String head = "{\"clientName\":\"C\",\"projectTitle\":\"P\",\"siteLocation\":\"Lomé\",\"lines\":[";
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).content(head + repeat(line, 1001) + "]}"))
                .andExpect(status().isBadRequest());
        String full = mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).content(head + repeat(line, 1000) + "]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(full, "$.id")).longValue();
        mvc.perform(post("/api/quotes/" + id + "/lines").contentType(MediaType.APPLICATION_JSON).content(line))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post("/api/quote-templates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"M\",\"items\":[" + repeat("{\"materialId\":1,\"quantity\":1}", 201) + "]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/prospection/search").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"locality\":\"Lomé\",\"categories\":[" + repeat("\"villas\"", 21) + "]}"))
                .andExpect(status().isBadRequest());
    }

    private static String repeat(String item, int times) {
        return String.join(",", Collections.nCopies(times, item));
    }
}
