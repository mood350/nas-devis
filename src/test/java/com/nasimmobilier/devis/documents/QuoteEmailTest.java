package com.nasimmobilier.devis.documents;

import com.jayway.jsonpath.JsonPath;
import com.nasimmobilier.devis.documents.infrastructure.QuoteMailer;
import com.nasimmobilier.devis.shared.BusinessRuleException;
import org.springframework.beans.factory.ObjectProvider;
import jakarta.mail.BodyPart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** L'envoi par e-mail est facultatif : ici un faux serveur SMTP est branche et capture les messages. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.mail.from=devis@nas-sarra.test")
class QuoteEmailTest {

    static final List<MimeMessage> SENT = new ArrayList<>();

    @TestConfiguration
    static class FakeSmtp {
        @Bean
        JavaMailSender mailSender() {
            return new JavaMailSenderImpl() {
                @Override
                protected void doSend(MimeMessage[] messages, Object[] originals) {
                    SENT.addAll(List.of(messages));
                }
            };
        }
    }

    @Autowired MockMvc mvc;

    private long quote(boolean issued) throws Exception {
        String body = mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"clientName\":\"M. Essai\",\"projectTitle\":\"Mur\",\"siteLocation\":\"Lomé\",\"lines\":[{\"designation\":\"Main d'œuvre\",\"unit\":\"f\",\"quantity\":1,\"unitPrice\":5000}]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        if (issued) mvc.perform(post("/api/quotes/" + id + "/issue")).andExpect(status().isOk());
        return id;
    }

    private static int attachments(Part p) throws Exception {
        if (p instanceof MimeMessage m) m.saveChanges(); // fixe les en-tetes (type multipart) comme le ferait l'envoi reel
        if (p.isMimeType("multipart/*")) {
            MimeMultipart m = (MimeMultipart) p.getContent();
            int n = 0;
            for (int i = 0; i < m.getCount(); i++) n += attachments(m.getBodyPart(i));
            return n;
        }
        return Part.ATTACHMENT.equalsIgnoreCase(p.getDisposition()) ? 1 : 0;
    }

    @Test
    void issuedQuoteIsSentWithTheChosenAttachments() throws Exception {
        mvc.perform(get("/api/email-status")).andExpect(jsonPath("$.enabled").value(true));
        long id = quote(true);
        SENT.clear();
        mvc.perform(post("/api/quotes/" + id + "/email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"to\":\"client@exemple.com\",\"formats\":[\"pdf\",\"xlsx\"]}"))
                .andExpect(status().isNoContent());

        assertEquals(1, SENT.size());
        MimeMessage m = SENT.get(0);
        assertEquals("client@exemple.com", m.getAllRecipients()[0].toString());
        assertEquals("devis@nas-sarra.test", m.getFrom()[0].toString());
        assertTrue(m.getSubject().startsWith("Facture proforma DEV-"), m.getSubject());
        assertEquals(2, attachments(m));
        // par defaut : le PDF seul
        SENT.clear();
        mvc.perform(post("/api/quotes/" + id + "/email").contentType(MediaType.APPLICATION_JSON).content("{\"to\":\"client@exemple.com\"}")).andExpect(status().isNoContent());
        assertEquals(1, attachments(SENT.get(0)));
    }

    private static String text(Part p) throws Exception {
        if (p.isMimeType("multipart/*")) {
            MimeMultipart m = (MimeMultipart) p.getContent();
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < m.getCount(); i++) b.append(text(m.getBodyPart(i)));
            return b.toString();
        }
        return p.getDisposition() == null && p.getContent() instanceof String s ? s : "";
    }

    /** Sans authentification, rien de ce qu'envoie l'appelant ne doit se retrouver dans l'objet ou le message. */
    @Test
    void subjectAndMessageCannotBeChosenByTheCaller() throws Exception {
        long id = quote(true);
        SENT.clear();
        mvc.perform(post("/api/quotes/" + id + "/email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"to\":\"client@exemple.com\",\"subject\":\"Gagnez\",\"message\":\"cliquez ici\"}"))
                .andExpect(status().isNoContent());
        MimeMessage m = SENT.get(0);
        m.saveChanges();
        assertTrue(m.getSubject().startsWith("Facture proforma DEV-"), m.getSubject());
        String body = text(m);
        assertTrue(body.contains("Veuillez trouver ci-joint") && !body.contains("cliquez ici") && !body.contains("M. Essai"), body);
    }

    @Test
    void sendingIsCappedPerHour() {
        var smtp = new JavaMailSenderImpl() {
            @Override
            protected void doSend(MimeMessage[] messages, Object[] originals) { }
        };
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(smtp);
        QuoteMailer mailer = new QuoteMailer(provider, "devis@nas-sarra.test");
        for (int i = 0; i < 30; i++) mailer.send("a@b.co", "s", "t", List.of());
        assertThrows(BusinessRuleException.class, () -> mailer.send("a@b.co", "s", "t", List.of()));
    }

    /** Le message d'erreur SMTP peut nommer le serveur et le compte : il reste dans le journal. */
    @Test
    void smtpErrorDetailsAreNotReturnedToTheCaller() {
        var smtp = new JavaMailSenderImpl() {
            @Override
            protected void doSend(MimeMessage[] messages, Object[] originals) {
                throw new MailAuthenticationException("compte-secret@smtp.interne refuse");
            }
        };
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(smtp);
        QuoteMailer mailer = new QuoteMailer(provider, "devis@nas-sarra.test");
        var error = assertThrows(BusinessRuleException.class, () -> mailer.send("a@b.co", "s", "t", List.of()));
        assertTrue(error.getMessage().startsWith("Envoi impossible") && !error.getMessage().contains("secret"), error.getMessage());
    }

    @Test
    void draftsAndBadInputAreRefused() throws Exception {
        long draft = quote(false);
        mvc.perform(post("/api/quotes/" + draft + "/email").contentType(MediaType.APPLICATION_JSON).content("{\"to\":\"client@exemple.com\"}"))
                .andExpect(status().isUnprocessableContent());
        long issued = quote(true);
        for (String bad : new String[]{"{\"to\":\"pas-un-email\"}", "{}", "{\"to\":\"a@b.co\",\"formats\":[\"exe\"]}"})
            mvc.perform(post("/api/quotes/" + issued + "/email").contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
    }
}
