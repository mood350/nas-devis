package com.nasimmobilier.devis.documents.infrastructure;

import com.nasimmobilier.devis.shared.BusinessRuleException;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Envoi facultatif d'un document par e-mail. Sans serveur SMTP configure (SPRING_MAIL_HOST) ni expediteur (MAIL_FROM),
 * rien n'est actif : l'application demarre et fonctionne exactement comme avant.
 */
@Component
@Slf4j
public class QuoteMailer {

    public record Attachment(String name, String contentType, byte[] data) {}

    // shortcut: plafond global en memoire (remis a zero au redemarrage, non partage entre instances) ; a remplacer par une
    // authentification des que l'application est exposee
    static final int MAX_PER_HOUR = 30;
    private final Deque<Instant> recent = new ArrayDeque<>();

    private final ObjectProvider<JavaMailSender> sender;
    private final String from;

    public QuoteMailer(ObjectProvider<JavaMailSender> sender, @Value("${app.mail.from:}") String from) {
        this.sender = sender;
        this.from = from;
    }

    public boolean enabled() {
        return !from.isBlank() && sender.getIfAvailable() != null;
    }

    public void send(String to, String subject, String text, List<Attachment> attachments) {
        JavaMailSender s = sender.getIfAvailable();
        if (s == null || from.isBlank()) throw new BusinessRuleException("Envoi par e-mail non configuré (voir SPRING_MAIL_HOST et MAIL_FROM dans le README)");
        count();
        try {
            MimeMessage message = s.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(text);
            for (Attachment a : attachments) helper.addAttachment(a.name(), new ByteArrayResource(a.data()), a.contentType());
            s.send(message);
        } catch (MessagingException | MailException e) {
            // le detail (serveur, compte SMTP) reste dans le journal
            log.warn("Envoi d'e-mail impossible", e);
            throw new BusinessRuleException("Envoi impossible : le serveur de messagerie ne répond pas ou a refusé le message");
        }
    }

    /** Borne les degats d'une boucle de requetes (l'API n'a pas d'authentification) : MAX_PER_HOUR tentatives par heure glissante. */
    private synchronized void count() {
        Instant limit = Instant.now().minus(Duration.ofHours(1));
        while (!recent.isEmpty() && recent.peekFirst().isBefore(limit)) recent.pollFirst();
        if (recent.size() >= MAX_PER_HOUR) throw new BusinessRuleException("Trop d'envois : " + MAX_PER_HOUR + " e-mails par heure au maximum, réessayez plus tard");
        recent.addLast(Instant.now());
    }
}
