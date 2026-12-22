package com.nasimmobilier.devis.documents.infrastructure;

import com.nasimmobilier.devis.quotes.application.QuoteService.CompanyInfo;
import com.nasimmobilier.devis.quotes.application.QuoteService.QuoteResponse;
import com.nasimmobilier.devis.quotes.application.QuoteService.RecapLine;
import com.nasimmobilier.devis.quotes.application.QuoteService.RowResponse;
import com.nasimmobilier.devis.quotes.application.QuoteService.TaxResponse;
import com.nasimmobilier.devis.quotes.application.QuoteService.TradeResponse;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Quote -> XLSX a formules vivantes (meme plan que le modele Excel de l'entreprise) : seuls les quantites, prix, forfaits,
 * taux et la remise sont des valeurs ; totaux de lignes, « Total Achats », sous-totaux, honoraires, taxes, total general et
 * recapitulatif sont des formules. Modifier une quantite dans Excel met donc tout le devis a jour.
 */
@Component
@RequiredArgsConstructor
public class XlsxQuoteRenderer {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final String BAND = "F1E4D3", SUB = "DCEEFA", MONEY = "#,##0.00", PCT = "General\" %\"";

    private final LogoProvider logo;

    public byte[] render(QuoteResponse q) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet("Devis");
            Book b = new Book(wb, sh);
            int[] widths = {8, 58, 10, 12, 18, 20};
            for (int i = 0; i < widths.length; i++) sh.setColumnWidth(i, widths[i] * 256);

            CompanyInfo c = q.company();
            logo(wb, sh, c);
            b.text(3, 0, "FACTURE PROFORMA " + q.number() + " - établi le " + q.issueDate().format(DATE) + ", valable jusqu'au "
                    + q.validUntil().format(DATE) + " (" + q.validityDays() + " jours)", b.st(true, null, null, false, 11));
            b.text(4, 0, "Doit : " + q.clientName() + (q.clientAddress() == null ? "" : " - " + q.clientAddress()), null);
            b.text(5, 0, "Chantier : " + q.siteLocation(), null);
            b.text(7, 0, "FACTURE PROFORMA QUANTITATIVE ET ESTIMATIVE - " + q.projectTitle().toUpperCase(Locale.ROOT), b.st(true, null, null, false, 12).centered());
            sh.addMergedRegion(new CellRangeAddress(7, 7, 0, 5));
            String[] head = {"N°", "Désignation", "Unité", "Quantité", "P.U. (FCFA)", "Total F CFA"};
            for (int i = 0; i < head.length; i++) b.text(9, i, head[i], b.st(true, BAND, null, false, 10));
            sh.createFreezePane(0, 10);

            int r = 10;
            List<Integer> general = new ArrayList<>();   // lignes dont la somme donne le sous-total general
            List<Integer> tradeTotals = new ArrayList<>(); // ligne du total de chaque corps de metier nomme (pour le recapitulatif)
            for (TradeResponse t : q.trades()) {
                boolean named = !t.title().isEmpty();
                if (named) {
                    b.text(r, 0, t.numeral() + ".", b.st(true, BAND, null, false, 10));
                    b.text(r, 1, t.title().toUpperCase(Locale.ROOT), b.st(true, BAND, null, false, 10));
                    for (int i = 2; i < 6; i++) b.text(r, i, "", b.st(true, BAND, null, false, 10));
                    r++;
                }
                List<Integer> block = new ArrayList<>(), purchases = new ArrayList<>(), tradeLines = new ArrayList<>(), blockSubs = new ArrayList<>();
                int tradeTotal = 0;
                List<RowResponse> rows = t.rows();
                for (int i = 0; i < rows.size(); i++, r++) {
                    RowResponse x = rows.get(i);
                    int n = r + 1; // numero de ligne Excel
                    b.text(r, 0, x.number(), null);
                    switch (x.kind()) {
                        case "BLOCK_TITLE" -> {
                            purchases.clear();
                            b.text(r, 1, x.label(), b.st(true, SUB, null, true, 10));
                            for (int k : new int[]{0, 2, 3, 4, 5}) b.text(r, k, k == 0 ? x.number() : "", b.st(true, SUB, null, false, 10));
                        }
                        case "ITEM" -> {
                            b.text(r, 1, x.label(), b.st(false, null, null, true, 10));
                            b.text(r, 2, x.unit() == null ? "" : x.unit(), null);
                            b.num(r, 3, x.quantity(), b.st(false, null, "General", false, 10));
                            b.num(r, 4, x.unitPrice(), b.st(false, null, MONEY, false, 10));
                            b.formula(r, 5, "ROUND(D" + n + "*E" + n + ",2)", b.st(false, null, MONEY, false, 10));
                            block.add(n); purchases.add(n); tradeLines.add(n);
                        }
                        case "TRANSPORT", "LABOUR" -> {
                            b.text(r, 1, x.label(), b.st(false, null, null, true, 10));
                            b.num(r, 5, x.total(), b.st(false, null, MONEY, false, 10));
                            block.add(n); tradeLines.add(n);
                            if (x.kind().equals("TRANSPORT")) purchases.add(n);
                        }
                        case "PURCHASES" -> {
                            b.text(r, 1, x.label(), b.st(true, null, null, false, 10));
                            b.sum(r, 5, purchases, b.st(true, null, MONEY, false, 10));
                            purchases.clear();
                        }
                        default -> { // SUBTOTAL : total du bloc, ou du corps de metier s'il a plusieurs blocs
                            b.text(r, 1, x.label(), b.st(true, SUB, null, true, 10));
                            for (int k : new int[]{0, 2, 3, 4}) b.text(r, k, k == 0 ? x.number() : "", b.st(true, SUB, null, false, 10));
                            boolean tradeLevel = i == rows.size() - 1 && blockSubs.size() >= 2;
                            b.sum(r, 5, tradeLevel ? blockSubs : block, b.st(true, SUB, MONEY, false, 10));
                            if (!tradeLevel) { blockSubs.add(n); block.clear(); purchases.clear(); }
                            if (i == rows.size() - 1) tradeTotal = n;
                        }
                    }
                }
                if (named) { general.add(tradeTotal); tradeTotals.add(tradeTotal); }
                else general.addAll(tradeLines);
            }

            // ---- totaux
            r++;
            boolean sectioned = q.trades().stream().anyMatch(t -> !t.title().isEmpty());
            int sub = r + 1;
            b.label(r, (sectioned ? "SOUS-TOTAL GÉNÉRAL" : "Sous-total") + (q.showTaxes() ? " HT" : ""), true);
            b.sum(r++, 5, general, b.st(true, null, MONEY, false, 11)); // 0 si le brouillon n'a plus de ligne
            List<String> net = new ArrayList<>(List.of("F" + sub)); // ce qui forme le net HT hors honoraires
            if (q.discountPercent().signum() > 0) {
                b.label(r, "Remise", false);
                b.num(r, 3, q.discountPercent(), b.st(false, null, PCT, false, 10));
                // shortcut: le serveur arrondit la remise par groupe fiscal ; avec plusieurs groupes on ecrit son montant tel quel (non recalcule dans Excel)
                boolean oneGroup = q.taxes().isEmpty() || q.taxes().size() == 1 && q.taxes().get(0).base().compareTo(q.netHt().subtract(q.feesAmount())) == 0;
                if (!oneGroup) b.num(r, 5, q.discountAmount().negate(), b.st(false, null, MONEY, false, 10));
                else b.formula(r, 5, "-ROUND(F" + sub + "*D" + (r + 1) + "/100,2)", b.st(false, null, MONEY, false, 10));
                net.add("F" + ++r);
            }
            if (q.transportCost().signum() > 0) {
                b.label(r, q.showTaxes() ? "Frais de transport HT" : "Frais de transport", false);
                b.num(r, 5, q.transportCost(), b.st(false, null, MONEY, false, 10));
                net.add("F" + ++r);
            }
            String beforeFees = String.join("+", net);
            int fees = 0;
            if (q.feesPercent().signum() > 0) {
                b.label(r, "Honoraires suivi de chantier (non taxés)", false);
                b.num(r, 3, q.feesPercent(), b.st(false, null, PCT, false, 10));
                // base des honoraires : sous-total apres remise, hors transport global (comme le serveur)
                String base = q.discountPercent().signum() > 0 ? "F" + sub + "+F" + (sub + 1) : "F" + sub;
                b.formula(r, 5, "ROUND((" + base + ")*D" + (r + 1) + "/100,2)", b.st(false, null, MONEY, false, 10));
                fees = ++r;
            }
            String netExpr = fees == 0 ? beforeFees : beforeFees + "+F" + fees;
            boolean showNet = net.size() > 1 || !q.taxes().isEmpty();
            if (showNet) {
                b.label(r, q.showTaxes() ? "Total net HT" : "Total net", true);
                b.formula(r, 5, netExpr, b.st(true, null, MONEY, false, 10));
                netExpr = "F" + ++r;
            }
            List<String> total = new ArrayList<>(List.of(netExpr));
            for (TaxResponse t : q.taxes()) {
                b.label(r, t.label() + " (" + t.rate().stripTrailingZeros().toPlainString() + " %) sur", false);
                b.num(r, 3, t.rate(), b.st(false, null, PCT, false, 10));
                // base liee aux lignes quand toute la base est taxee, sinon valeur du devis (taxes par ligne)
                if (t.base().compareTo(q.netHt().subtract(q.feesAmount())) == 0) b.formula(r, 4, beforeFees, b.st(false, null, MONEY, false, 10));
                else b.num(r, 4, t.base(), b.st(false, null, MONEY, false, 10));
                b.formula(r, 5, "ROUND(E" + (r + 1) + "*D" + (r + 1) + "/100,2)", b.st(false, null, MONEY, false, 10));
                total.add("F" + ++r);
            }
            for (int k = 0; k < 6; k++) b.text(r, k, k == 1 ? (q.showTaxes() ? "TOTAL GÉNÉRAL TTC" : "TOTAL GÉNÉRAL") : "", b.st(true, BAND, null, false, 12));
            b.formula(r, 5, String.join("+", total), b.st(true, BAND, MONEY, false, 12));
            r++;
            b.text(r, 0, "Arrêtée la présente facture proforma à la somme de : " + q.totalInWords() + ".", null);
            r += 2;

            // ---- recapitulatif
            if (!q.recap().isEmpty()) {
                b.text(r++, 0, "RÉCAPITULATIF", b.st(true, null, null, false, 11));
                int first = r + 1, named = 0;
                for (RecapLine l : q.recap()) {
                    b.text(r, 0, String.valueOf(l.number()), null);
                    b.text(r, 1, l.title(), null);
                    // corps de metier -> son total ; derniere ligne (honoraires) -> la cellule des honoraires
                    String ref = named < tradeTotals.size() ? "F" + tradeTotals.get(named++) : "F" + fees;
                    b.formula(r++, 5, ref, b.st(false, null, MONEY, false, 10));
                }
                if (q.recapTotal() != null) {
                    b.text(r, 1, "TOTAL", b.st(true, null, null, false, 10));
                    b.formula(r++, 5, "SUM(F" + first + ":F" + (r - 1) + ")", b.st(true, null, MONEY, false, 10));
                }
                r++;
            }
            if (!q.company().payment().isBlank()) {
                b.text(r++, 0, "Conditions de règlement", b.st(true, null, null, false, 10));
                for (String l : q.company().payment().split("\n")) b.text(r++, 0, l, null);
                r++;
            }
            b.text(r++, 0, "Facture proforma établie à titre d'estimation : elle n'est pas contractuelle et ne vaut pas facture définitive.", null);
            b.text(r, 0, q.company().contactLine(), b.st(false, null, null, true, 9).centered()); // trop long pour une ligne a l'impression
            sh.addMergedRegion(new CellRangeAddress(r, r, 0, 5));
            sh.getRow(r++).setHeightInPoints(26);
            if (q.containsDemoPrices()) b.text(r, 0, "DOCUMENT DE DÉMONSTRATION - prix fictifs, sans valeur commerciale.", b.st(true, null, null, false, 10));

            sh.setFitToPage(true);
            sh.getPrintSetup().setFitHeight((short) 0);
            sh.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);
            wb.getCreationHelper().createFormulaEvaluator().evaluateAll(); // valeurs en cache pour les lecteurs sans moteur de calcul
            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Echec de generation du XLSX", e);
        }
    }

    /** Logo seul en haut a gauche (150 px de large) ; sans logo, le nom de l'entreprise. */
    private void logo(XSSFWorkbook wb, Sheet sh, CompanyInfo c) throws Exception {
        var bytes = logo.bytes();
        BufferedImage img = bytes.isPresent() ? ImageIO.read(new ByteArrayInputStream(bytes.get())) : null;
        if (img == null) {
            Row row = sh.createRow(0);
            row.createCell(0).setCellValue(XmlChars.clean(c.name()));
            return;
        }
        sh.createRow(0).setHeightInPoints(40);
        ClientAnchor a = wb.getCreationHelper().createClientAnchor();
        a.setCol1(0);
        a.setRow1(0);
        sh.createDrawingPatriarch().createPicture(a, wb.addPicture(bytes.get(), Workbook.PICTURE_TYPE_PNG)).resize(Math.min(150.0 / img.getWidth(), 50.0 / img.getHeight()));
    }

    /** Numeros de ligne -> « F5:F9 », « F11 » (plages consecutives regroupees). */
    private static List<String> compress(List<Integer> unsorted) {
        List<Integer> rows = unsorted.stream().sorted().toList();
        List<String> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); ) {
            int j = i;
            while (j + 1 < rows.size() && rows.get(j + 1) == rows.get(j) + 1) j++;
            out.add(i == j ? "F" + rows.get(i) : "F" + rows.get(i) + ":F" + rows.get(j));
            i = j + 1;
        }
        return out;
    }

    /** Petit outil d'ecriture : styles mis en cache (Excel limite leur nombre) et cellules typees. */
    private static final class Book {
        private final XSSFWorkbook wb;
        private final Sheet sh;
        private final Map<String, CellStyle> cache = new HashMap<>();

        Book(XSSFWorkbook wb, Sheet sh) { this.wb = wb; this.sh = sh; }

        /** Style demande ; l'alignement centre s'ajoute avec {@link StyleRef#centered()}. */
        StyleRef st(boolean bold, String rgb, String fmt, boolean wrap, int size) {
            return new StyleRef(bold, rgb, fmt, wrap, size, false);
        }

        CellStyle build(StyleRef s) {
            return cache.computeIfAbsent(s.toString(), k -> {
                CellStyle cs = wb.createCellStyle();
                Font f = wb.createFont();
                f.setBold(s.bold);
                f.setFontHeightInPoints((short) s.size);
                cs.setFont(f);
                if (s.rgb != null) {
                    int c = Integer.parseInt(s.rgb, 16);
                    ((org.apache.poi.xssf.usermodel.XSSFCellStyle) cs).setFillForegroundColor(new XSSFColor(new byte[]{(byte) (c >> 16), (byte) (c >> 8), (byte) c}, null));
                    cs.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                }
                if (s.fmt != null) cs.setDataFormat(wb.createDataFormat().getFormat(s.fmt));
                cs.setWrapText(s.wrap);
                cs.setVerticalAlignment(VerticalAlignment.TOP);
                if (s.center) cs.setAlignment(HorizontalAlignment.CENTER);
                return cs;
            });
        }

        private Cell cell(int row, int col, StyleRef s) {
            Row r = sh.getRow(row) != null ? sh.getRow(row) : sh.createRow(row);
            Cell c = r.createCell(col);
            if (s != null) c.setCellStyle(build(s));
            return c;
        }

        void text(int row, int col, String v, StyleRef s) { cell(row, col, s).setCellValue(XmlChars.clean(v)); }

        void num(int row, int col, BigDecimal v, StyleRef s) { cell(row, col, s).setCellValue(v.doubleValue()); }

        void formula(int row, int col, String f, StyleRef s) { cell(row, col, s).setCellFormula(f); }

        /** Somme des cellules F des lignes donnees (0 si aucune). */
        void sum(int row, int col, List<Integer> rows, StyleRef s) {
            if (rows.isEmpty()) cell(row, col, s).setCellValue(0);
            else formula(row, col, sumOf(compress(rows)), s);
        }

        /** Excel limite une fonction a 255 arguments : au-dela, des SUM imbriquees. */
        private static String sumOf(List<String> refs) {
            if (refs.size() <= 255) return "SUM(" + String.join(",", refs) + ")";
            List<String> groups = new ArrayList<>();
            for (int i = 0; i < refs.size(); i += 255) groups.add(sumOf(refs.subList(i, Math.min(i + 255, refs.size()))));
            return sumOf(groups);
        }

        /** Libelle d'une ligne de totaux (colonne B). */
        void label(int row, String v, boolean bold) { text(row, 1, v, st(bold, null, null, false, bold ? 11 : 10)); }
    }

    private record StyleRef(boolean bold, String rgb, String fmt, boolean wrap, int size, boolean center) {
        StyleRef centered() { return new StyleRef(bold, rgb, fmt, wrap, size, true); }

        @Override public String toString() { return bold + "|" + rgb + "|" + fmt + "|" + wrap + "|" + size + "|" + center; }
    }
}
