package com.nasimmobilier.devis.documents.infrastructure;

import com.nasimmobilier.devis.quotes.application.QuoteService.CompanyInfo;
import com.nasimmobilier.devis.quotes.application.QuoteService.QuoteResponse;
import com.nasimmobilier.devis.quotes.application.QuoteService.RecapLine;
import com.nasimmobilier.devis.quotes.application.QuoteService.RowResponse;
import com.nasimmobilier.devis.quotes.application.QuoteService.TradeResponse;
import com.nasimmobilier.devis.quotes.application.QuoteService.TaxResponse;
import lombok.RequiredArgsConstructor;
import org.apache.poi.util.Units;
import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xwpf.usermodel.*;
import org.openxmlformats.schemas.drawingml.x2006.wordprocessingDrawing.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.*;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;

import static org.apache.poi.xwpf.usermodel.ParagraphAlignment.CENTER;
import static org.apache.poi.xwpf.usermodel.ParagraphAlignment.LEFT;
import static org.apache.poi.xwpf.usermodel.ParagraphAlignment.RIGHT;

/**
 * Quote -> DOCX editable dans Word (vrais tableaux, en-tete de tableau repete). Derive du snapshot du devis.
 * Meme mise en page que le PDF (templates/quotes/quote.html).
 */
@Component
@RequiredArgsConstructor
public class DocxQuoteRenderer {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final String BLUE = "004274", LIGHT_BLUE = "DCEEFA", SAND = "F1E4D3", GREY = "CCCCCC", MUTED = "666666";
    /** A4 (11906 twips) moins 14 mm de marge de chaque cote. */
    private static final int WIDTH = 10318;
    private static final int[] LINE_COLUMNS = {640, 4433, 1000, 1150, 1445, 1650};
    private static final int[] RECAP_COLUMNS = {700, 4722, 1800};

    private final LogoProvider logo;

    public byte[] render(QuoteResponse q) {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            page(doc);
            footer(doc, q.company());
            watermark(doc);
            header(doc, q);
            if (q.containsDemoPrices()) {
                XWPFParagraph demo = paragraph(doc, 160, CENTER);
                box(demo, "B91C1C");
                run(demo, "DOCUMENT DE DÉMONSTRATION - prix fictifs, sans valeur commerciale.", true, 10).setColor("B91C1C");
            }
            XWPFParagraph client = paragraph(doc, 200, LEFT);
            run(client, "Doit : ", true, 10);
            run(client, q.clientName() + (q.clientAddress() == null ? "" : " - " + q.clientAddress()), false, 10);
            XWPFParagraph site = paragraph(doc, 40, LEFT);
            run(site, "Chantier : ", true, 10);
            run(site, q.siteLocation(), false, 10);
            XWPFParagraph title = paragraph(doc, 200, CENTER);
            box(title, BLUE);
            title.setSpacingAfter(200);
            title.setKeepNext(true);
            run(title, "FACTURE PROFORMA QUANTITATIVE ET ESTIMATIVE - " + q.projectTitle().toUpperCase(Locale.ROOT), true, 11).setColor(BLUE);
            lines(doc, q);
            totals(doc, q);
            XWPFParagraph words = paragraph(doc, 160, LEFT);
            run(words, "Arrêtée la présente facture proforma à la somme de : ", false, 10).setItalic(true);
            run(words, q.totalInWords() + ".", true, 10).setItalic(true);
            recap(doc, q);
            if (!q.company().payment().isBlank()) {
                XWPFParagraph payment = paragraph(doc, 240, LEFT);
                box(payment, GREY);
                run(payment, "Conditions de règlement\n", true, 10);
                run(payment, q.company().payment().strip(), false, 10);
            }
            paragraph(doc, 240, LEFT).setKeepNext(true); // separe aussi les deux tableaux, que Word fusionnerait
            signatures(doc, q.company());
            run(paragraph(doc, 160, LEFT), "Facture proforma établie à titre d'estimation : elle n'est pas contractuelle et ne vaut pas facture définitive."
                    + " Prix figés à la date d'établissement. Montants en francs CFA (XOF).", false, 8).setColor(MUTED);
            doc.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Echec de generation du DOCX", e);
        }
    }

    private static void page(XWPFDocument doc) {
        CTSectPr section = doc.getDocument().getBody().addNewSectPr();
        CTPageSz size = section.addNewPgSz();
        size.setW(twips(11906));
        size.setH(twips(16838));
        CTPageMar margins = section.addNewPgMar();
        margins.setTop(twips(900));
        margins.setBottom(twips(1100));
        margins.setLeft(twips((11906 - WIDTH) / 2));
        margins.setRight(twips((11906 - WIDTH) / 2));
        margins.setFooter(twips(400));
        margins.setHeader(twips(400));
    }

    /** Pied de chaque page : coordonnees de l'entreprise et numero de page. */
    private static void footer(XWPFDocument doc, CompanyInfo c) {
        XWPFFooter footer = doc.createFooter(HeaderFooterType.DEFAULT);
        XWPFParagraph contact = compact(footer.createParagraph(), CENTER);
        run(contact, c.contactLine().replace(" - NIF : ", "\nNIF : "), false, 7).setColor(MUTED);
        XWPFParagraph page = compact(footer.createParagraph(), RIGHT);
        grey(page, "Page ");
        field(page, "PAGE");
        grey(page, " / ");
        field(page, "NUMPAGES");
    }

    /** Logo pale derriere le texte, comme sur le PDF. Il vit dans l'en-tete de page, que Word repete sur chaque page. */
    private void watermark(XWPFDocument doc) throws Exception {
        var bytes = logo.watermark();
        if (bytes.isEmpty()) return;
        var img = javax.imageio.ImageIO.read(new ByteArrayInputStream(bytes.get()));
        int width = 125 * Units.EMU_PER_CENTIMETER / 10; // 125 mm, comme le PDF
        XWPFRun r = compact(doc.createHeader(HeaderFooterType.DEFAULT).createParagraph(), LEFT).createRun();
        r.addPicture(new ByteArrayInputStream(bytes.get()), Document.PICTURE_TYPE_PNG, "filigrane.png",
                width, (int) ((double) width * img.getHeight() / img.getWidth()));
        // POI ne sait inserer qu'une image "dans le texte" : on la transforme en image flottante, centree, derriere le texte
        CTDrawing drawing = r.getCTR().getDrawingArray(0);
        CTInline inline = drawing.getInlineArray(0);
        CTAnchor anchor = drawing.addNewAnchor();
        anchor.setBehindDoc(true);
        anchor.setSimplePos2(false);
        anchor.setRelativeHeight(0);
        anchor.setLocked(false);
        anchor.setLayoutInCell(true);
        anchor.setAllowOverlap(true);
        var origin = anchor.addNewSimplePos();
        origin.setX(0);
        origin.setY(0);
        CTPosH horizontal = anchor.addNewPositionH();
        horizontal.setRelativeFrom(STRelFromH.PAGE);
        horizontal.setPosOffset((11906 * Units.EMU_PER_DXA - width) / 2); // centre : la version allegee de POI n'a pas STAlignH
        CTPosV vertical = anchor.addNewPositionV();
        vertical.setRelativeFrom(STRelFromV.PAGE);
        vertical.setPosOffset((int) (16838 * Units.EMU_PER_DXA - inline.getExtent().getCy()) / 2);
        anchor.setExtent(inline.getExtent());
        anchor.addNewWrapNone();
        anchor.setDocPr(inline.getDocPr());
        anchor.setGraphic(inline.getGraphic());
        drawing.removeInline(0);
    }

    /** Champ Word (numero de page) : tous ses morceaux portent la taille, sinon Word l'affiche plus gros que "Page". */
    private static void field(XWPFParagraph p, String instruction) {
        grey(p, "").getCTR().addNewFldChar().setFldCharType(STFldCharType.BEGIN);
        grey(p, "").getCTR().addNewInstrText().setStringValue(instruction);
        grey(p, "").getCTR().addNewFldChar().setFldCharType(STFldCharType.SEPARATE);
        grey(p, "1");
        grey(p, "").getCTR().addNewFldChar().setFldCharType(STFldCharType.END);
    }

    private static XWPFRun grey(XWPFParagraph p, String text) {
        XWPFRun r = run(p, text, false, 8);
        r.setColor(MUTED);
        return r;
    }

    /** Logo a gauche, titre, numero et dates a droite, filet bleu dessous. */
    private void header(XWPFDocument doc, QuoteResponse q) throws Exception {
        XWPFTable t = table(doc, null, 4300, WIDTH - 4300);
        t.setBottomBorder(XWPFTable.XWPFBorderType.SINGLE, 24, 0, BLUE);
        XWPFTableCell left = t.getRow(0).getCell(0);
        left.setVerticalAlignment(XWPFTableCell.XWPFVertAlign.CENTER);
        var logoBytes = logo.bytes();
        var img = logoBytes.isPresent() ? javax.imageio.ImageIO.read(new ByteArrayInputStream(logoBytes.get())) : null;
        if (img != null) {
            double scale = Math.min(150.0 / img.getWidth(), 50.0 / img.getHeight()); // tient dans 150 x 50, sans deformer
            compact(left.getParagraphs().get(0), LEFT).createRun().addPicture(new ByteArrayInputStream(logoBytes.get()),
                    Document.PICTURE_TYPE_PNG, "logo.png", Units.toEMU(img.getWidth() * scale), Units.toEMU(img.getHeight() * scale));
        } else {
            cell(left, q.company().name(), true, 16, LEFT).getRuns().get(0).setColor(BLUE); // sans logo : le nom, a defaut
        }
        XWPFParagraph right = cell(t.getRow(0).getCell(1), "FACTURE PROFORMA\n", true, 16, RIGHT);
        run(right, q.number() + "\n", false, 10);
        run(right, "Établi le : " + q.issueDate().format(DATE) + "\n", false, 9);
        run(right, "Valable jusqu'au : " + q.validUntil().format(DATE) + " (" + q.validityDays() + " jours)", false, 9);
    }

    private void lines(XWPFDocument doc, QuoteResponse q) {
        XWPFTable t = table(doc, GREY, LINE_COLUMNS);
        headings(t, new String[]{"N°", "Désignation", "Unité", "Quantité", "P.U. (FCFA)", "Total F CFA"},
                LEFT, LEFT, CENTER, CENTER, RIGHT, RIGHT);
        for (TradeResponse trade : q.trades()) {
            if (!trade.title().isEmpty()) { // bandeau du corps de metier
                XWPFTableRow band = row(t, LINE_COLUMNS);
                for (int i = 5; i > 1; i--) band.removeCell(i);
                XWPFTableCell name = band.getCell(1);
                name.getCTTc().getTcPr().addNewGridSpan().setVal(BigInteger.valueOf(5));
                name.setWidth(String.valueOf(WIDTH - LINE_COLUMNS[0]));
                cell(band.getCell(0), trade.numeral() + ".", true, 10, CENTER).setKeepNext(true);
                cell(name, trade.title().toUpperCase(Locale.ROOT), true, 10, CENTER).setKeepNext(true);
                band.getCell(0).setColor(SAND);
                name.setColor(SAND);
            }
            for (RowResponse r : trade.rows()) {
                XWPFTableRow row = row(t, LINE_COLUMNS);
                boolean item = "ITEM".equals(r.kind());
                boolean strong = "SUBTOTAL".equals(r.kind()) || "BLOCK_TITLE".equals(r.kind());
                String[] values = {r.number(), r.label(), item ? r.unit() : "", item ? qty(r.quantity()) : "",
                        item ? num(r.unitPrice()) : "", r.total() == null ? "" : num(r.total())};
                ParagraphAlignment[] align = {LEFT, LEFT, CENTER, CENTER, RIGHT, RIGHT};
                for (int i = 0; i < values.length; i++) {
                    XWPFParagraph p = cell(row.getCell(i), values[i], strong, 9, align[i]);
                    if ("PURCHASES".equals(r.kind())) p.getRuns().get(0).setItalic(true);
                    if (strong) row.getCell(i).setColor(LIGHT_BLUE);
                }
            }
        }
    }

    /** Recapitulatif par corps de metier (modele Excel) ; absent d'un devis sans decoupage. */
    private void recap(XWPFDocument doc, QuoteResponse q) {
        if (q.recap().isEmpty()) return;
        XWPFParagraph heading = paragraph(doc, 240, LEFT);
        heading.setSpacingAfter(80);
        heading.setKeepNext(true);
        run(heading, "RÉCAPITULATIF", true, 10);
        XWPFTable t = table(doc, GREY, RECAP_COLUMNS);
        headings(t, new String[]{"N°", "Corps de métier", "Total F CFA"}, LEFT, LEFT, RIGHT);
        for (RecapLine r : q.recap()) {
            XWPFTableRow row = row(t, RECAP_COLUMNS);
            cell(row.getCell(0), String.valueOf(r.number()), false, 9, LEFT).setKeepNext(true);
            cell(row.getCell(1), r.title(), false, 9, LEFT).setKeepNext(true);
            cell(row.getCell(2), num(r.total()), false, 9, RIGHT).setKeepNext(true);
        }
        if (q.recapTotal() == null) return;
        XWPFTableRow total = row(t, RECAP_COLUMNS);
        cell(total.getCell(0), "", false, 9, LEFT);
        cell(total.getCell(1), "TOTAL", true, 9, LEFT);
        cell(total.getCell(2), num(q.recapTotal()), true, 9, RIGHT);
    }

    private void totals(XWPFDocument doc, QuoteResponse q) {
        boolean trades = q.trades().stream().anyMatch(t -> !t.title().isEmpty());
        amount(doc, (trades ? "SOUS-TOTAL GÉNÉRAL" : "Sous-total") + (q.showTaxes() ? " HT" : ""), num(q.subtotal()), true).setSpacingBefore(160);
        if (q.discountAmount().signum() > 0)
            amount(doc, "Remise (" + q.discountPercent() + " %)", "-" + num(q.discountAmount()), false);
        if (q.transportCost().signum() > 0)
            amount(doc, q.showTaxes() ? "Frais de transport HT" : "Frais de transport", num(q.transportCost()), false);
        if (q.feesAmount().signum() > 0)
            amount(doc, "Honoraires suivi de chantier (" + q.feesPercent().stripTrailingZeros().toPlainString() + " %)", num(q.feesAmount()), false);
        if (q.discountAmount().signum() > 0 || q.transportCost().signum() > 0 || !q.taxes().isEmpty())
            amount(doc, q.showTaxes() ? "Total net HT" : "Total net", num(q.netHt()), true);
        if (q.showTaxes() && q.taxes().isEmpty()) amount(doc, "Aucune taxe appliquée", "", false);
        for (TaxResponse t : q.taxes())
            amount(doc, t.label() + " (" + t.rate() + " %) sur " + num(t.base()), num(t.amount()), false);
        XWPFParagraph grand = paragraph(doc, 40, LEFT);
        CTPPr properties = amountLayout(grand);
        CTShd fill = properties.addNewShd();
        fill.setVal(STShd.CLEAR);
        fill.setFill(LIGHT_BLUE);
        border(properties.addNewPBdr().addNewTop(), BLUE, 16);
        run(grand, (q.showTaxes() ? "TOTAL GÉNÉRAL TTC" : "TOTAL GÉNÉRAL") + "\t" + num(q.totalTtc()) + " FCFA", true, 12);
    }

    /** Ligne de total : libelle et montant cale a droite, dans la moitie droite de la page ; solidaire de la suivante. */
    private static XWPFParagraph amount(XWPFDocument doc, String label, String value, boolean bold) {
        XWPFParagraph p = paragraph(doc, 40, LEFT);
        amountLayout(p);
        p.setKeepNext(true);
        run(p, label + "\t" + value, bold, 10);
        return p;
    }

    private static CTPPr amountLayout(XWPFParagraph p) {
        p.setIndentationLeft(4300);
        CTPPr properties = properties(p);
        CTTabStop stop = properties.addNewTabs().addNewTab();
        stop.setVal(STTabJc.RIGHT);
        stop.setPos(twips(WIDTH - 100));
        return properties;
    }

    private void signatures(XWPFDocument doc, CompanyInfo c) {
        XWPFTable t = table(doc, GREY, WIDTH / 2, WIDTH / 2);
        XWPFTableRow row = t.getRow(0);
        row.setHeight(1400);
        row.setCantSplitRow(true);
        String[][] boxes = {{"Bon pour accord - le client\n", "Date, signature"}, {c.name() + "\n", "Cachet et signature"}};
        for (int i = 0; i < boxes.length; i++)
            run(cell(row.getCell(i), boxes[i][0], false, 10, LEFT), boxes[i][1], false, 9).setColor(MUTED);
    }

    /**
     * Tableau a colonnes fixes (twips) : sans grille, Word et les visionneuses reduisent les colonnes au texte.
     * Couleur de bordure nulle : sans bordures.
     */
    private static XWPFTable table(XWPFDocument doc, String border, int... widths) {
        XWPFTable t = doc.createTable(1, widths.length);
        t.setWidth(String.valueOf(Arrays.stream(widths).sum()));
        t.getCTTbl().getTblPr().addNewTblLayout().setType(STTblLayoutType.FIXED);
        CTTblGrid grid = t.getCTTbl().getTblGrid() == null ? t.getCTTbl().addNewTblGrid() : t.getCTTbl().getTblGrid();
        while (grid.sizeOfGridColArray() > 0) grid.removeGridCol(0);
        for (int w : widths) grid.addNewGridCol().setW(twips(w));
        t.setCellMargins(60, 100, 60, 100);
        var type = border == null ? XWPFTable.XWPFBorderType.NONE : XWPFTable.XWPFBorderType.SINGLE;
        String color = border == null ? "FFFFFF" : border;
        t.setTopBorder(type, 4, 0, color);
        t.setBottomBorder(type, 4, 0, color);
        t.setLeftBorder(type, 4, 0, color);
        t.setRightBorder(type, 4, 0, color);
        t.setInsideHBorder(type, 4, 0, color);
        t.setInsideVBorder(type, 4, 0, color);
        for (int i = 0; i < widths.length; i++) t.getRow(0).getCell(i).setWidth(String.valueOf(widths[i]));
        return t;
    }

    private static XWPFTableRow row(XWPFTable t, int[] widths) {
        XWPFTableRow row = t.createRow();
        row.setCantSplitRow(true);
        for (int i = 0; i < widths.length; i++) row.getCell(i).setWidth(String.valueOf(widths[i]));
        return row;
    }

    /** Premiere ligne : en-tetes blancs sur fond bleu, repetes sur chaque page. */
    private static void headings(XWPFTable t, String[] labels, ParagraphAlignment... align) {
        XWPFTableRow row = t.getRow(0);
        row.setRepeatHeader(true);
        row.setCantSplitRow(true);
        for (int i = 0; i < labels.length; i++) {
            XWPFParagraph p = cell(row.getCell(i), labels[i], true, 9, align[i]);
            p.getRuns().get(0).setColor("FFFFFF");
            p.setKeepNext(true);
            row.getCell(i).setColor(BLUE);
        }
    }

    private static XWPFParagraph cell(XWPFTableCell cell, String text, boolean bold, int size, ParagraphAlignment align) {
        XWPFParagraph p = compact(cell.getParagraphs().get(0), align);
        properties(p).addNewRPr().addNewSz().setVal(twips(size * 2)); // sinon une case vide prend la taille par defaut et grandit la ligne
        run(p, text, bold, size);
        return p;
    }

    private static XWPFParagraph paragraph(XWPFDocument doc, int before, ParagraphAlignment align) {
        XWPFParagraph p = compact(doc.createParagraph(), align);
        p.setSpacingBefore(before);
        return p;
    }

    /** Sans l'interligne ni l'espace apres par defaut de Word, qui gonflent les tableaux. */
    private static XWPFParagraph compact(XWPFParagraph p, ParagraphAlignment align) {
        p.setSpacingAfter(0);
        p.setSpacingBetween(1.0);
        p.setAlignment(align);
        return p;
    }

    private static CTPPr properties(XWPFParagraph p) {
        return p.getCTP().isSetPPr() ? p.getCTP().getPPr() : p.getCTP().addNewPPr();
    }

    private static void box(XWPFParagraph p, String color) {
        CTPBdr b = properties(p).addNewPBdr();
        for (CTBorder side : new CTBorder[]{b.addNewTop(), b.addNewLeft(), b.addNewBottom(), b.addNewRight()}) border(side, color, 6);
    }

    private static void border(CTBorder side, String color, int eighthsOfPoint) {
        side.setVal(STBorder.SINGLE);
        side.setSz(BigInteger.valueOf(eighthsOfPoint));
        side.setSpace(BigInteger.valueOf(4));
        side.setColor(color);
    }

    private static BigInteger twips(int v) {
        return BigInteger.valueOf(v);
    }

    /** "\n" devient un retour a la ligne et "\t" une tabulation Word. */
    private static XWPFRun run(XWPFParagraph p, String text, boolean bold, int size) {
        XWPFRun r = p.createRun();
        r.setBold(bold);
        r.setFontSize(size);
        r.setFontFamily("Arial");
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) r.addBreak();
            String[] parts = lines[i].split("\t", -1);
            for (int j = 0; j < parts.length; j++) {
                if (j > 0) r.addTab();
                if (!parts[j].isEmpty()) r.setText(XmlChars.clean(parts[j]));
            }
        }
        return r;
    }

    /** Quantite sans zeros inutiles : 4 et non 4,000. */
    private static String qty(BigDecimal v) {
        return v == null ? "" : v.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static String num(BigDecimal v) {
        DecimalFormatSymbols s = DecimalFormatSymbols.getInstance(Locale.FRANCE);
        s.setGroupingSeparator(' '); // l'espace insecable de Locale.FRANCE s'affiche mal selon les polices
        return new DecimalFormat("#,##0.00", s).format(v);
    }
}
