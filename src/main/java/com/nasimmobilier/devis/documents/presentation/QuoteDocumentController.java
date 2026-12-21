package com.nasimmobilier.devis.documents.presentation;

import com.nasimmobilier.devis.documents.infrastructure.DocxQuoteRenderer;
import com.nasimmobilier.devis.documents.infrastructure.PdfQuoteRenderer;
import com.nasimmobilier.devis.documents.infrastructure.QuoteMailer;
import com.nasimmobilier.devis.documents.infrastructure.XlsxQuoteRenderer;
import com.nasimmobilier.devis.quotes.application.QuoteService;
import com.nasimmobilier.devis.quotes.application.QuoteService.QuoteResponse;
import com.nasimmobilier.devis.shared.BusinessRuleException;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import java.util.List;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/quotes/{id}")
@RequiredArgsConstructor
@Tag(name = "Documents", description = "Export des devis en PDF, DOCX et XLSX")
public class QuoteDocumentController {

    private static final MediaType DOCX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    // Volontairement sans @Transactional : QuoteService.get lit le devis dans sa propre transaction read-only,
    // puis le rendu lourd s'execute sans connexion SQL ouverte.
    private final QuoteService quotes;
    private final PdfQuoteRenderer pdfRenderer;
    private final DocxQuoteRenderer docxRenderer;
    private final XlsxQuoteRenderer xlsxRenderer;
    private final QuoteMailer mailer;

    @GetMapping(value = "/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @Operation(summary = "Exporter le devis en PDF (A4)")
    @ApiResponse(responseCode = "200", description = "Fichier PDF")
    @ApiResponse(responseCode = "404", description = "Devis introuvable")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id) {
        QuoteResponse q = quotes.get(id);
        return file(pdfRenderer.render(q), MediaType.APPLICATION_PDF, name(q, "pdf"));
    }

    @GetMapping(value = "/docx", produces = "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    @Operation(summary = "Exporter le devis en DOCX")
    @ApiResponse(responseCode = "200", description = "Fichier Word")
    @ApiResponse(responseCode = "404", description = "Devis introuvable")
    public ResponseEntity<byte[]> docx(@PathVariable Long id) {
        QuoteResponse q = quotes.get(id);
        return file(docxRenderer.render(q), DOCX, name(q, "docx"));
    }

    @GetMapping(value = "/xlsx", produces = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    @Operation(summary = "Exporter le devis en Excel (formules vivantes)")
    @ApiResponse(responseCode = "200", description = "Fichier Excel")
    @ApiResponse(responseCode = "404", description = "Devis introuvable")
    public ResponseEntity<byte[]> xlsx(@PathVariable Long id) {
        QuoteResponse q = quotes.get(id);
        return file(xlsxRenderer.render(q), XLSX, name(q, "xlsx"));
    }

    /** Ni objet ni message libres : sans authentification, un appelant ferait envoyer n'importe quel texte au nom de l'entreprise. */
    public record EmailRequest(
            @Schema(example = "client@exemple.com") @NotBlank @Email @Size(max = 200) String to,
            @Schema(description = "Pieces jointes : pdf, docx, xlsx ; defaut pdf") List<@Pattern(regexp = "pdf|docx|xlsx") String> formats) {}

    @PostMapping("/email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Envoyer la facture proforma emise au client par e-mail (facultatif)",
            description = "Refuse (422) si l'envoi n'est pas configure (SPRING_MAIL_HOST, MAIL_FROM) ou si le document n'est pas emis.")
    public void email(@PathVariable Long id, @Valid @RequestBody EmailRequest r) {
        if (!mailer.enabled()) throw new BusinessRuleException("Envoi par e-mail non configuré (voir SPRING_MAIL_HOST et MAIL_FROM dans le README)");
        QuoteResponse q = quotes.get(id);
        if (!"ISSUED".equals(q.status())) throw new BusinessRuleException("Émettez la facture proforma avant de l'envoyer au client");
        List<String> formats = r.formats() == null || r.formats().isEmpty() ? List.of("pdf") : r.formats().stream().distinct().toList();
        List<QuoteMailer.Attachment> files = formats.stream().map(f -> switch (f) {
            case "docx" -> new QuoteMailer.Attachment(name(q, "docx"), DOCX.toString(), docxRenderer.render(q));
            case "xlsx" -> new QuoteMailer.Attachment(name(q, "xlsx"), XLSX.toString(), xlsxRenderer.render(q));
            default -> new QuoteMailer.Attachment(name(q, "pdf"), MediaType.APPLICATION_PDF_VALUE, pdfRenderer.render(q));
        }).toList();
        // texte fixe : ni le nom du client ni l'objet du devis (saisis par l'appelant) ne sont repris dans le message
        String subject = "Facture proforma " + q.number() + " - " + q.company().name();
        String text = "Bonjour,\n\nVeuillez trouver ci-joint la facture proforma " + q.number() + ".\n\nCordialement,\n" + q.company().name();
        mailer.send(r.to(), subject, text, files);
    }

    private static String name(QuoteResponse q, String ext) {
        return q.number() + "." + ext;
    }

    private static ResponseEntity<byte[]> file(byte[] body, MediaType type, String filename) {
        return ResponseEntity.ok()
                .contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(body);
    }
}
