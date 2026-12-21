package com.nasimmobilier.devis.documents.presentation;

import com.nasimmobilier.devis.documents.infrastructure.QuoteMailer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/email-status")
@RequiredArgsConstructor
@Tag(name = "Documents")
public class EmailStatusController {

    private final QuoteMailer mailer;

    @GetMapping
    @Operation(summary = "L'envoi par e-mail est-il configure ? (facultatif : l'ecran masque le bouton sinon)")
    public Map<String, Boolean> status() {
        return Map.of("enabled", mailer.enabled());
    }
}
