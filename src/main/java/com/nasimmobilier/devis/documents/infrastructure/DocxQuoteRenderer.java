package com.nasimmobilier.devis.documents.infrastructure;

import com.nasimmobilier.devis.quotes.application.QuoteService.CompanyInfo;
import com.nasimmobilier.devis.quotes.application.QuoteService.QuoteResponse;
import com.nasimmobilier.devis.quotes.application.QuoteService.RecapLine;
import com.nasimmobilier.devis.quotes.application.QuoteService.RowResponse;
import com.nasimmobilier.devis.quotes.application.QuoteService.TradeResponse;
import com.nasimmobilier.devis.quotes.application.QuoteService.TaxResponse;
import lombok.RequiredArgsConstructor;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.*;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Quote -> DOCX editable dans Word (vrais tableaux, en-tete de tableau repete). Derive du snapshot du devis. */
@Component
@RequiredArgsConstructor
public class DocxQuoteRenderer {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final LogoProvider logo;

    public byte[] render(QuoteResponse q) {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            header(doc, q.company());
            paragraph(doc, "FACTURE PROFORMA " + q.number(), true, 16);
            paragraph(doc, "Établi le " + q.issueDate().format(DATE) + " - valable jusqu'au " + q.validUntil().format(DATE)
                    + " (" + q.validityDays() + " jours)", false, 10);
            paragraph(doc, "Doit : " + q.clientName() + (q.clientAddress() == null ? "" : " - " + q.clientAddress()), false, 11);
            paragraph(doc, "Chantier : " + q.siteLocation(), false, 11);
            paragraph(doc, "", false, 6);
            XWPFParagraph title = doc.createParagraph();
            title.setAlignment(ParagraphAlignment.CENTER);
            run(title, "FACTURE PROFORMA QUANTITATIVE ET ESTIMATIVE - " + q.projectTitle().toUpperCase(Locale.ROOT), true, 12);
            lines(doc, q);
            paragraph(doc, "", false, 6);
            totals(doc, q);
            paragraph(doc, "Arrêtée la présente facture proforma à la somme de : " + q.totalInWords() + " francs CFA.", false, 10);
            recap(doc, q);
            if (!q.company().payment().isBlank()) {
                paragraph(doc, "", false, 6);
                paragraph(doc, "Conditions de règlement", true, 10);
                for (String l : q.company().payment().split("\n")) paragraph(doc, l, false, 10);
            }
            paragraph(doc, "", false, 14);
            signatures(doc, q.company());
            paragraph(doc, "Facture proforma établie à titre d'estimation : elle n'est pas contractuelle et ne vaut pas facture définitive.", false, 8);
            paragraph(doc, q.company().contactLine(), false, 8);
            if (q.containsDemoPrices()) paragraph(doc, "DOCUMENT DE DÉMONSTRATION - prix fictifs, sans valeur commerciale.", true, 10);
            doc.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Echec de generation du DOCX", e);
        }
    }

    private void header(XWPFDocument doc, CompanyInfo c) throws Exception {
        XWPFTable t = doc.createTable(1, 2);
        clearBorders(t);
        var logoBytes = logo.bytes();
        if (logoBytes.isPresent())
            t.getRow(0).getCell(0).getParagraphs().get(0).createRun()
                    .addPicture(new ByteArrayInputStream(logoBytes.get()), Document.PICTURE_TYPE_PNG, "logo.png", Units.toEMU(150), Units.toEMU(36));
        if (logoBytes.isEmpty()) run(t.getRow(0).getCell(0).getParagraphs().get(0), c.name(), true, 18); // sans logo : le nom, a defaut
    }

    private void lines(XWPFDocument doc, QuoteResponse q) {
        XWPFTable t = doc.createTable(1, 6);
        String[] head = {"N°", "Désignation", "Unité", "Quantité", "P.U. (FCFA)", "Total F CFA"};
        XWPFTableRow header = t.getRow(0);
        header.setRepeatHeader(true);
        for (int i = 0; i < head.length; i++) setCell(header.getCell(i), head[i], true);
        for (TradeResponse trade : q.trades()) {
            if (!trade.title().isEmpty()) { // bandeau du corps de metier
                XWPFTableRow band = t.createRow();
                setCell(band.getCell(0), trade.numeral() + ".", true);
                setCell(band.getCell(1), trade.title().toUpperCase(Locale.ROOT), true);
                for (int i = 0; i < 6; i++) band.getCell(i).setColor("F1E4D3");
            }
            for (RowResponse r : trade.rows()) {
                XWPFTableRow row = t.createRow();
                boolean item = "ITEM".equals(r.kind());
                boolean strong = "SUBTOTAL".equals(r.kind()) || "BLOCK_TITLE".equals(r.kind());
                setCell(row.getCell(0), r.number(), false);
                setCell(row.getCell(1), r.label(), strong);
                setCell(row.getCell(2), item ? r.unit() : "", false);
                setCell(row.getCell(3), item ? qty(r.quantity()) : "", false);
                setCell(row.getCell(4), item ? num(r.unitPrice(), 2) : "", false);
                setCell(row.getCell(5), r.total() == null ? "" : num(r.total(), 2), strong);
                if (strong) for (int i = 0; i < 6; i++) row.getCell(i).setColor("DCEEFA");
            }
        }
    }

    /** Recapitulatif par corps de metier (modele Excel) ; absent d'un devis sans decoupage. */
    private void recap(XWPFDocument doc, QuoteResponse q) {
        if (q.recap().isEmpty()) return;
        paragraph(doc, "", false, 6);
        paragraph(doc, "RÉCAPITULATIF", true, 11);
        XWPFTable t = doc.createTable(1, 3);
        String[] head = {"N°", "Corps de métier", "Total F CFA"};
        for (int i = 0; i < head.length; i++) setCell(t.getRow(0).getCell(i), head[i], true);
        for (RecapLine r : q.recap()) {
            XWPFTableRow row = t.createRow();
            setCell(row.getCell(0), String.valueOf(r.number()), false);
            setCell(row.getCell(1), r.title(), false);
            setCell(row.getCell(2), num(r.total(), 2), false);
        }
        XWPFTableRow total = t.createRow();
        setCell(total.getCell(1), "TOTAL", true);
        setCell(total.getCell(2), num(q.recap().stream().map(RecapLine::total).reduce(BigDecimal.ZERO, BigDecimal::add), 2), true);
    }

    private void totals(XWPFDocument doc, QuoteResponse q) {
        paragraph(doc, (q.trades().stream().anyMatch(t -> !t.title().isEmpty()) ? "SOUS-TOTAL GÉNÉRAL" : "Sous-total") + (q.showTaxes() ? " HT" : "") + " : " + num(q.subtotal(), 2) + " FCFA", true, 11);
        if (q.discountAmount().signum() > 0)
            paragraph(doc, "Remise (" + q.discountPercent() + " %) : -" + num(q.discountAmount(), 2) + " FCFA", false, 11);
        if (q.transportCost().signum() > 0)
            paragraph(doc, (q.showTaxes() ? "Frais de transport HT : " : "Frais de transport : ") + num(q.transportCost(), 2) + " FCFA", false, 11);
        if (q.feesAmount().signum() > 0)
            paragraph(doc, "Honoraires suivi de chantier (" + q.feesPercent().stripTrailingZeros().toPlainString() + " %) : " + num(q.feesAmount(), 2) + " FCFA", false, 11);
        if (q.discountAmount().signum() > 0 || q.transportCost().signum() > 0 || !q.taxes().isEmpty())
            paragraph(doc, (q.showTaxes() ? "Total net HT : " : "Total net : ") + num(q.netHt(), 2) + " FCFA", true, 11);
        if (q.showTaxes() && q.taxes().isEmpty()) paragraph(doc, "Aucune taxe appliquée.", false, 11);
        for (TaxResponse t : q.taxes())
            paragraph(doc, t.label() + " (" + t.rate() + " %) sur " + num(t.base(), 2) + " : " + num(t.amount(), 2) + " FCFA", false, 11);
        paragraph(doc, (q.showTaxes() ? "TOTAL GÉNÉRAL TTC : " : "TOTAL GÉNÉRAL : ") + num(q.totalTtc(), 2) + " FCFA", true, 13);
    }

    private void signatures(XWPFDocument doc, CompanyInfo c) {
        XWPFTable t = doc.createTable(1, 2);
        XWPFTableRow row = t.getRow(0);
        row.setHeight(1800);
        setCell(row.getCell(0), "Bon pour accord - le client\n(date, signature)", false);
        setCell(row.getCell(1), c.name() + "\nCachet et signature", false);
    }

    private static void clearBorders(XWPFTable t) {
        t.setInsideHBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        t.setInsideVBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        t.setTopBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        t.setBottomBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        t.setLeftBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
        t.setRightBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF");
    }

    private static void setCell(XWPFTableCell cell, String text, boolean bold) {
        XWPFParagraph p = cell.getParagraphs().get(0);
        XWPFRun r = p.createRun();
        r.setBold(bold);
        r.setFontSize(10);
        String[] parts = text.split("\n", -1);
        for (int i = 0; i < parts.length; i++) {
            r.setText(XmlChars.clean(parts[i]));
            if (i < parts.length - 1) r.addBreak();
        }
    }

    private static void run(XWPFParagraph p, String text, boolean bold, int size) {
        XWPFRun r = p.createRun();
        r.setText(XmlChars.clean(text));
        r.setBold(bold);
        r.setFontSize(size);
    }

    private static void paragraph(XWPFDocument doc, String text, boolean bold, int size) {
        run(doc.createParagraph(), text, bold, size);
    }

    /** Quantite sans zeros inutiles : 4 et non 4,000. */
    private static String qty(BigDecimal v) {
        return v == null ? "" : v.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static String num(BigDecimal v, int decimals) {
        DecimalFormatSymbols s = DecimalFormatSymbols.getInstance(Locale.FRANCE);
        s.setGroupingSeparator(' '); // l'espace insecable de Locale.FRANCE s'affiche mal selon les polices
        return new DecimalFormat(decimals == 0 ? "#,##0" : "#,##0." + "0".repeat(decimals), s).format(v);
    }
}
