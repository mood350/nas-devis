//! Devis -> Word modifiable (vrais tableaux, en-tete repete, logo en filigrane), meme mise en page que le PDF.
use crate::base::{money, plain};
use crate::layout::{recap, recap_total, trades};
use crate::quotes::Quote;
use crate::{LOGO, words};
use rust_decimal::Decimal;
use std::io::Write;
use zip::write::SimpleFileOptions;

const BLUE: &str = "004274";
const LIGHT_BLUE: &str = "DCEEFA";
const SAND: &str = "F1E4D3";
const GREY: &str = "CCCCCC";
const MUTED: &str = "666666";
/// A4 (11906 twips) moins 14 mm de marge de chaque cote.
const WIDTH: i32 = 10318;
const LINE_COLUMNS: [i32; 6] = [640, 4433, 1000, 1150, 1445, 1650];
const RECAP_COLUMNS: [i32; 3] = [700, 4722, 1800];
const LINE_ALIGN: [&str; 6] = ["left", "left", "center", "center", "right", "right"];

/// Sans les caracteres de controle interdits en XML (copier-coller), qui rendraient le fichier illisible.
pub fn clean(s: &str) -> String {
    s.chars().filter(|c| matches!(c, '\t' | '\n' | '\r') || (*c >= ' ' && !matches!(c, '\u{fffe}' | '\u{ffff}'))).collect()
}
pub fn escape(s: &str) -> String {
    clean(s).replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;")
}

/// Morceau de texte ; `style` : b (gras), i (italique). « \n » = retour a la ligne, « \t » = tabulation.
fn run(text: &str, size: u32, style: &str, color: &str) -> String {
    let mut p = String::new();
    if style.contains('b') {
        p += "<w:b/>";
    }
    if style.contains('i') {
        p += "<w:i/>";
    }
    if !color.is_empty() {
        p += &format!("<w:color w:val=\"{color}\"/>");
    }
    let body = escape(text).replace('\r', "").replace('\n', "</w:t><w:br/><w:t xml:space=\"preserve\">").replace('\t', "</w:t><w:tab/><w:t xml:space=\"preserve\">");
    format!("<w:r><w:rPr>{p}<w:sz w:val=\"{}\"/></w:rPr><w:t xml:space=\"preserve\">{body}</w:t></w:r>", size * 2)
}

fn border(side: &str, color: &str, eighths: u32) -> String {
    format!("<w:{side} w:val=\"single\" w:sz=\"{eighths}\" w:space=\"4\" w:color=\"{color}\"/>")
}
fn boxed(color: &str) -> String {
    format!("<w:pBdr>{}</w:pBdr>", ["top", "left", "bottom", "right"].map(|s| border(s, color, 6)).concat())
}

/// `props` : proprietes placees avant l'espacement (bordure, fond, tabulations), dans l'ordre impose par le format.
fn paragraph(keep: bool, props: &str, (before, after): (u32, u32), indent: i32, align: &str, runs: &str) -> String {
    let keep = if keep { "<w:keepNext/>" } else { "" };
    let indent = if indent > 0 { format!("<w:ind w:left=\"{indent}\"/>") } else { String::new() };
    format!("<w:p><w:pPr>{keep}{props}<w:spacing w:before=\"{before}\" w:after=\"{after}\"/>{indent}<w:jc w:val=\"{align}\"/></w:pPr>{runs}</w:p>")
}

fn cell(width: i32, span: usize, fill: &str, keep: bool, align: &str, runs: &str) -> String {
    let span = if span > 1 { format!("<w:gridSpan w:val=\"{span}\"/>") } else { String::new() };
    let fill = if fill.is_empty() { String::new() } else { format!("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"{fill}\"/>") };
    format!("<w:tc><w:tcPr><w:tcW w:w=\"{width}\" w:type=\"dxa\"/>{span}{fill}<w:vAlign w:val=\"top\"/></w:tcPr>{}</w:tc>", paragraph(keep, "", (0, 0), 0, align, runs))
}
fn row(props: &str, cells: &str) -> String {
    format!("<w:tr><w:trPr><w:cantSplit/>{props}</w:trPr>{cells}</w:tr>")
}
/// Colonnes fixes : sans grille, Word et les visionneuses les reduisent au texte.
fn table(borders: &str, widths: &[i32], rows: &str) -> String {
    let grid: String = widths.iter().map(|w| format!("<w:gridCol w:w=\"{w}\"/>")).collect();
    format!(
        "<w:tbl><w:tblPr><w:tblW w:w=\"{}\" w:type=\"dxa\"/><w:tblBorders>{borders}</w:tblBorders><w:tblLayout w:type=\"fixed\"/><w:tblCellMar><w:top w:w=\"60\" w:type=\"dxa\"/>\
         <w:left w:w=\"100\" w:type=\"dxa\"/><w:bottom w:w=\"60\" w:type=\"dxa\"/><w:right w:w=\"100\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr><w:tblGrid>{grid}</w:tblGrid>{rows}</w:tbl>",
        widths.iter().sum::<i32>()
    )
}
fn grid_borders() -> String {
    ["top", "left", "bottom", "right", "insideH", "insideV"].map(|s| format!("<w:{s} w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"{GREY}\"/>")).concat()
}
fn headings(labels: &[&str], widths: &[i32], align: &[&str]) -> String {
    let cells: String = labels.iter().zip(widths).zip(align).map(|((l, w), a)| cell(*w, 1, BLUE, true, a, &run(l, 9, "b", "FFFFFF"))).collect();
    row("<w:tblHeader/>", &cells)
}

/// Image de `width` x `height` EMU ; `anchor` : flottante, centree derriere le texte et palie (filigrane), sinon dans la ligne.
fn picture(id: u32, relation: &str, width: i64, height: i64, anchor: bool) -> String {
    let pale = if anchor { "<a:alphaModFix amt=\"10000\"/>" } else { "" };
    let graphic = format!(
        "<wp:docPr id=\"{id}\" name=\"Logo {id}\" descr=\"Logo\"/><a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">\
         <a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">\
         <pic:nvPicPr><pic:cNvPr id=\"{id}\" name=\"logo.png\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"{relation}\">{pale}</a:blip><a:stretch><a:fillRect/></a:stretch></pic:blipFill>\
         <pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"{width}\" cy=\"{height}\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic>"
    );
    let extent = format!("<wp:extent cx=\"{width}\" cy=\"{height}\"/>");
    let body = if anchor {
        format!(
            "<wp:anchor distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\" simplePos=\"0\" relativeHeight=\"0\" behindDoc=\"1\" locked=\"0\" layoutInCell=\"1\" allowOverlap=\"1\">\
             <wp:simplePos x=\"0\" y=\"0\"/><wp:positionH relativeFrom=\"page\"><wp:align>center</wp:align></wp:positionH><wp:positionV relativeFrom=\"page\"><wp:align>center</wp:align></wp:positionV>\
             {extent}<wp:wrapNone/>{graphic}</wp:anchor>"
        )
    } else {
        format!("<wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">{extent}{graphic}</wp:inline>")
    };
    format!("<w:r><w:drawing>{body}</w:drawing></w:r>")
}

/// Largeur et hauteur du logo, lues dans l'en-tete du PNG.
pub fn logo_size() -> (f64, f64) {
    let at = |i: usize| u32::from_be_bytes(LOGO[i..i + 4].try_into().unwrap()) as f64;
    (at(16), at(20))
}

fn document(q: &Quote) -> String {
    let mut d = String::new();
    let date = |d: chrono::NaiveDate| d.format("%d/%m/%Y").to_string();
    let (w, h) = logo_size();
    let scale = (150.0 / w).min(50.0 / h) * 12700.0; // tient dans 150 x 50 points, sans deformer
    let title = run("FACTURE PROFORMA\n", 16, "b", "") + &run(&format!("{}\n", q.number), 10, "", "")
        + &run(&format!("Établi le : {}\nValable jusqu'au : {} ({} jours)", date(q.issue_date), date(q.valid_until()), q.validity_days), 9, "", "");
    let head = cell(4300, 1, "", false, "left", &picture(1, "rId1", (w * scale) as i64, (h * scale) as i64, false)) + &cell(WIDTH - 4300, 1, "", false, "right", &title);
    d += &table(&format!("<w:bottom w:val=\"single\" w:sz=\"24\" w:space=\"0\" w:color=\"{BLUE}\"/>"), &[4300, WIDTH - 4300], &row("", &head));
    if q.demo() {
        d += &paragraph(false, &boxed("B91C1C"), (160, 0), 0, "center", &run("DOCUMENT DE DÉMONSTRATION - prix fictifs, sans valeur commerciale.", 10, "b", "B91C1C"));
    }
    let client = format!("{}{}", q.client_name, q.client_address.as_ref().map(|a| format!(" - {a}")).unwrap_or_default());
    d += &paragraph(false, "", (200, 0), 0, "left", &(run("Doit : ", 10, "b", "") + &run(&client, 10, "", "")));
    d += &paragraph(false, "", (40, 0), 0, "left", &(run("Chantier : ", 10, "b", "") + &run(&q.site_location, 10, "", "")));
    d += &paragraph(true, &boxed(BLUE), (200, 200), 0, "center", &run(&format!("FACTURE PROFORMA QUANTITATIVE ET ESTIMATIVE - {}", q.project_title.to_uppercase()), 11, "b", BLUE));

    let trades = trades(&q.lines);
    let mut rows = headings(&["N°", "Désignation", "Unité", "Quantité", "P.U. (FCFA)", "Total F CFA"], &LINE_COLUMNS, &LINE_ALIGN);
    for t in &trades {
        if !t.title.is_empty() {
            let band = cell(LINE_COLUMNS[0], 1, SAND, true, "center", &run(&format!("{}.", t.numeral), 10, "b", ""))
                + &cell(WIDTH - LINE_COLUMNS[0], 5, SAND, true, "center", &run(&t.title.to_uppercase(), 10, "b", ""));
            rows += &row("", &band);
        }
        for r in &t.rows {
            let (style, fill) = match r.kind {
                "SUBTOTAL" | "BLOCK_TITLE" => ("b", LIGHT_BLUE),
                "PURCHASES" => ("i", ""),
                _ => ("", ""),
            };
            let values = [
                r.number.clone(), r.label.clone(), r.item.map(|l| l.unit.clone()).unwrap_or_default(), r.item.map(|l| quantity(l.quantity)).unwrap_or_default(),
                r.item.map(|l| money(l.unit_price())).unwrap_or_default(), r.total.map(money).unwrap_or_default(),
            ];
            let cells: String = (0..6).map(|i| cell(LINE_COLUMNS[i], 1, fill, false, LINE_ALIGN[i], &run(&values[i], 9, style, ""))).collect();
            rows += &row("", &cells);
        }
    }
    d += &table(&grid_borders(), &LINE_COLUMNS, &rows);

    // totaux : libelle et montant cale a droite, dans la moitie droite de la page, solidaires jusqu'au total general
    let tab = format!("<w:tabs><w:tab w:val=\"right\" w:pos=\"{}\"/></w:tabs>", WIDTH - 100);
    for (i, (label, value, strong)) in total_rows(q, trades.iter().any(|t| !t.title.is_empty())).iter().enumerate() {
        d += &paragraph(true, &tab, (if i == 0 { 160 } else { 40 }, 0), 4300, "left", &run(&format!("{label}\t{value}"), 10, if *strong { "b" } else { "" }, ""));
    }
    let grand = format!("<w:pBdr>{}</w:pBdr><w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"{LIGHT_BLUE}\"/>{tab}", border("top", BLUE, 16));
    d += &paragraph(false, &grand, (40, 0), 4300, "left", &run(&format!("{}\t{} FCFA", grand_label(q), money(q.total)), 12, "b", ""));
    d += &paragraph(false, "", (160, 0), 0, "left", &(run("Arrêtée la présente facture proforma à la somme de : ", 10, "i", "") + &run(&format!("{}.", words::amount(q.total)), 10, "bi", "")));

    let recap = recap(q, &trades);
    if !recap.is_empty() {
        d += &paragraph(true, "", (240, 80), 0, "left", &run("RÉCAPITULATIF", 10, "b", ""));
        let align = ["left", "left", "right"];
        let line = |values: [&str; 3], style: &str, keep: bool| -> String {
            row("", &(0..3).map(|i| cell(RECAP_COLUMNS[i], 1, "", keep, align[i], &run(values[i], 9, style, ""))).collect::<String>())
        };
        let mut rows = headings(&["N°", "Corps de métier", "Total F CFA"], &RECAP_COLUMNS, &align);
        for (i, (title, total)) in recap.iter().enumerate() {
            rows += &line([&(i + 1).to_string(), title, &money(*total)], "", true);
        }
        if let Some(sum) = recap_total(q, &recap) {
            rows += &line(["", "TOTAL", &money(sum)], "b", false);
        }
        d += &table(&grid_borders(), &RECAP_COLUMNS, &rows);
    }
    let payment = q.company("payment").trim();
    if !payment.is_empty() {
        d += &paragraph(false, &boxed(GREY), (240, 0), 0, "left", &(run("Conditions de règlement\n", 10, "b", "") + &run(payment, 10, "", "")));
    }
    d += &paragraph(true, "", (240, 0), 0, "left", ""); // separe aussi les deux tableaux, que Word fusionnerait
    let sign = |who: &str, what: &str| cell(WIDTH / 2, 1, "", false, "left", &(run(&format!("{who}\n"), 10, "", "") + &run(what, 9, "", MUTED)));
    let boxes = sign("Bon pour accord - le client", "Date, signature") + &sign(q.company("name"), "Cachet et signature");
    d += &table(&grid_borders(), &[WIDTH / 2, WIDTH / 2], &row("<w:trHeight w:val=\"1400\"/>", &boxes));
    d + &paragraph(false, "", (160, 0), 0, "left", &run(DISCLAIMER, 8, "", MUTED))
}

pub const DISCLAIMER: &str = "Facture proforma établie à titre d'estimation : elle n'est pas contractuelle et ne vaut pas facture définitive. Prix figés à la date d'établissement. Montants en francs CFA (XOF).";

pub fn quantity(d: Decimal) -> String {
    plain(d).replace('.', ",")
}
pub fn grand_label(q: &Quote) -> &'static str {
    if q.show_taxes { "TOTAL GÉNÉRAL TTC" } else { "TOTAL GÉNÉRAL" }
}
/// Lignes de totaux avant le total general (libelle, montant, en gras), communes au PDF et au Word.
pub fn total_rows(q: &Quote, by_trade: bool) -> Vec<(String, String, bool)> {
    let ht = if q.show_taxes { " HT" } else { "" };
    let positive = |d: Decimal| d > Decimal::ZERO;
    let mut rows = vec![(format!("{}{ht}", if by_trade { "SOUS-TOTAL GÉNÉRAL" } else { "Sous-total" }), money(q.subtotal), true)];
    if positive(q.discount_amount) {
        rows.push((format!("Remise ({} %)", quantity(q.discount_percent)), format!("-{}", money(q.discount_amount)), false));
    }
    if positive(q.transport_cost) {
        rows.push((format!("Frais de transport{ht}"), money(q.transport_cost), false));
    }
    if positive(q.fees_amount) {
        rows.push((format!("Honoraires suivi de chantier ({} %)", quantity(q.fees_percent)), money(q.fees_amount), false));
    }
    if positive(q.discount_amount) || positive(q.transport_cost) || !q.taxes.is_empty() {
        rows.push((format!("Total net{ht}"), money(q.net_ht), true));
    }
    for t in &q.taxes {
        rows.push((format!("{} ({} %) sur {}", t.tax.label, quantity(t.tax.rate), money(t.base)), money(t.amount), false));
    }
    if q.show_taxes && q.taxes.is_empty() {
        rows.push(("Aucune taxe appliquée".into(), String::new(), false));
    }
    rows
}

const NS: &str = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" \
    xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\"";
const HEAD: &str = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n";

pub fn render(q: &Quote) -> Result<Vec<u8>, String> {
    let rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    let relations = |list: &[(&str, &str)]| {
        let items: String = list.iter().enumerate().map(|(i, (kind, target))| format!("<Relationship Id=\"rId{}\" Type=\"{rel}/{kind}\" Target=\"{target}\"/>", i + 1)).collect();
        format!("{HEAD}<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">{items}</Relationships>")
    };
    let field = |name: &str| {
        let part = |x: &str| format!("<w:r><w:rPr><w:color w:val=\"{MUTED}\"/><w:sz w:val=\"16\"/></w:rPr>{x}</w:r>");
        part("<w:fldChar w:fldCharType=\"begin\"/>") + &part(&format!("<w:instrText>{name}</w:instrText>")) + &part("<w:fldChar w:fldCharType=\"separate\"/>")
            + &part("<w:t>1</w:t>") + &part("<w:fldChar w:fldCharType=\"end\"/>")
    };
    let grey = |t: &str| run(t, 8, "", MUTED);
    let footer = paragraph(false, "", (0, 0), 0, "center", &run(&q.contact_line().replace(" - NIF : ", "\nNIF : "), 7, "", MUTED))
        + &paragraph(false, "", (0, 0), 0, "right", &(grey("Page ") + &field("PAGE") + &grey(" / ") + &field("NUMPAGES")));
    let (w, h) = logo_size();
    let watermark = picture(2, "rId1", 4_500_000, (4_500_000.0 * h / w) as i64, true); // 125 mm de large, comme le PDF
    let margin = (11906 - WIDTH) / 2;
    let section = format!(
        "<w:sectPr><w:headerReference w:type=\"default\" r:id=\"rId2\"/><w:footerReference w:type=\"default\" r:id=\"rId3\"/><w:pgSz w:w=\"11906\" w:h=\"16838\"/>\
         <w:pgMar w:top=\"900\" w:right=\"{margin}\" w:bottom=\"1100\" w:left=\"{margin}\" w:header=\"400\" w:footer=\"400\" w:gutter=\"0\"/></w:sectPr>"
    );
    let types = "http://schemas.openxmlformats.org/package/2006/content-types";
    let word = "application/vnd.openxmlformats-officedocument.wordprocessingml";
    let overrides: String = [("document", "document.main"), ("styles", "styles"), ("header1", "header"), ("footer1", "footer")]
        .map(|(part, kind)| format!("<Override PartName=\"/word/{part}.xml\" ContentType=\"{word}.{kind}+xml\"/>")).concat();
    let files: [(&str, Vec<u8>); 9] = [
        ("[Content_Types].xml", format!("{HEAD}<Types xmlns=\"{types}\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/>{overrides}</Types>").into()),
        ("_rels/.rels", relations(&[("officeDocument", "word/document.xml")]).into()),
        ("word/_rels/document.xml.rels", relations(&[("image", "media/logo.png"), ("header", "header1.xml"), ("footer", "footer1.xml"), ("styles", "styles.xml")]).into()),
        ("word/_rels/header1.xml.rels", relations(&[("image", "media/logo.png")]).into()),
        ("word/document.xml", format!("{HEAD}<w:document {NS}><w:body>{}{section}</w:body></w:document>", document(q)).into()),
        ("word/header1.xml", format!("{HEAD}<w:hdr {NS}>{}</w:hdr>", paragraph(false, "", (0, 0), 0, "left", &watermark)).into()),
        ("word/footer1.xml", format!("{HEAD}<w:ftr {NS}>{footer}</w:ftr>").into()),
        ("word/styles.xml", format!("{HEAD}<w:styles {NS}><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\" w:cs=\"Arial\" w:eastAsia=\"Arial\"/><w:sz w:val=\"20\"/><w:lang w:val=\"fr-FR\"/></w:rPr></w:rPrDefault><w:pPrDefault/></w:docDefaults></w:styles>").into()),
        ("word/media/logo.png", LOGO.to_vec()),
    ];
    let mut zip = zip::ZipWriter::new(std::io::Cursor::new(vec![]));
    let write = || -> std::io::Result<Vec<u8>> {
        for (name, data) in files {
            zip.start_file(name, SimpleFileOptions::default())?;
            zip.write_all(&data)?;
        }
        Ok(zip.finish()?.into_inner())
    };
    write().map_err(|e| format!("Word : {e}"))
}
