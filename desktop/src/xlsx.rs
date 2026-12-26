//! Devis -> Excel a formules vivantes : seuls quantites, prix, forfaits, taux et remise sont des valeurs ; modifier une quantite met tout a jour.
use crate::base::{half_up, plain};
use crate::layout::{recap, recap_total, trades};
use crate::quotes::Quote;
use crate::{LOGO, words};
use rust_decimal::Decimal;
use rust_decimal::prelude::ToPrimitive;
use rust_xlsxwriter::{Color, Format, FormatAlign, Formula, Image, Workbook, Worksheet, XlsxError};

const BAND: u32 = 0xF1E4D3;
const SUB: u32 = 0xDCEEFA;
const MONEY: &str = "#,##0.00";
const PERCENT: &str = "General\" %\"";
type Done = Result<(), XlsxError>;

fn style(bold: bool, fill: Option<u32>, format: Option<&str>, wrap: bool, size: u8) -> Format {
    let mut f = Format::new().set_font_size(size).set_align(FormatAlign::Top);
    if bold {
        f = f.set_bold();
    }
    if let Some(rgb) = fill {
        f = f.set_background_color(Color::RGB(rgb));
    }
    if let Some(n) = format {
        f = f.set_num_format(n);
    }
    if wrap { f.set_text_wrap() } else { f }
}

struct Sheet<'a>(&'a mut Worksheet);

impl Sheet<'_> {
    fn text(&mut self, row: u32, col: u16, v: &str, f: &Format) -> Done {
        self.0.write_string_with_format(row, col, crate::docx::clean(v), f).map(drop)
    }
    fn num(&mut self, row: u32, col: u16, v: Decimal, f: &Format) -> Done {
        self.0.write_number_with_format(row, col, v.to_f64().unwrap(), f).map(drop)
    }
    /// La valeur connue est jointe a la formule, pour les lecteurs sans moteur de calcul.
    fn formula(&mut self, row: u32, col: u16, formula: &str, value: Decimal, f: &Format) -> Done {
        self.0.write_formula_with_format(row, col, Formula::new(formula).set_result(plain(value)), f).map(drop)
    }
    /// Somme des cellules F des lignes donnees (0 si aucune).
    fn sum(&mut self, row: u32, rows: &[u32], value: Decimal, f: &Format) -> Done {
        if rows.is_empty() { self.num(row, 5, Decimal::ZERO, f) } else { self.formula(row, 5, &sum_of(&compress(rows)), value, f) }
    }
}

/// Numeros de ligne -> « F5:F9 », « F11 » (plages consecutives regroupees).
fn compress(rows: &[u32]) -> Vec<String> {
    let mut rows = rows.to_vec();
    rows.sort();
    rows.chunk_by(|a, b| a + 1 == *b).map(|r| if r.len() == 1 { format!("F{}", r[0]) } else { format!("F{}:F{}", r[0], r[r.len() - 1]) }).collect()
}

/// Excel limite une fonction a 255 arguments : au-dela, des SUM imbriquees.
fn sum_of(refs: &[String]) -> String {
    if refs.len() <= 255 {
        return format!("SUM({})", refs.join(","));
    }
    sum_of(&refs.chunks(255).map(sum_of).collect::<Vec<_>>())
}

pub fn render(q: &Quote) -> Result<Vec<u8>, String> {
    build(q).map_err(|e| format!("Excel : {e}"))
}

fn build(q: &Quote) -> Result<Vec<u8>, XlsxError> {
    let mut wb = Workbook::new();
    let sheet = wb.add_worksheet().set_name("Devis")?;
    for (i, w) in [8, 58, 10, 12, 18, 20].into_iter().enumerate() {
        sheet.set_column_width(i as u16, w)?;
    }
    let logo = Image::new_from_buffer(LOGO)?;
    let scale = (150.0 / logo.width()).min(50.0 / logo.height());
    sheet.set_row_height(0, 40)?.insert_image(0, 0, &logo.set_scale_width(scale).set_scale_height(scale))?;
    sheet.set_freeze_panes(10, 0)?.set_paper_size(9).set_print_fit_to_pages(1, 0);
    let mut sh = Sheet(sheet);

    let normal = style(false, None, None, false, 10);
    let wrapped = style(false, None, None, true, 10);
    let amount = style(false, None, Some(MONEY), false, 10);
    let bold_amount = style(true, None, Some(MONEY), false, 10);
    let percent = style(false, None, Some(PERCENT), false, 10);
    let bold = style(true, None, None, false, 10);
    let bold11 = style(true, None, None, false, 11);
    let band = style(true, Some(BAND), None, false, 10);
    let sub = style(true, Some(SUB), None, false, 10);
    let sub_wrapped = style(true, Some(SUB), None, true, 10);

    let date = |d: chrono::NaiveDate| d.format("%d/%m/%Y").to_string();
    sh.text(3, 0, &format!("FACTURE PROFORMA {} - établi le {}, valable jusqu'au {} ({} jours)", q.number, date(q.issue_date), date(q.valid_until()), q.validity_days), &bold11)?;
    sh.text(4, 0, &format!("Doit : {}{}", q.client_name, q.client_address.as_ref().map(|a| format!(" - {a}")).unwrap_or_default()), &normal)?;
    sh.text(5, 0, &format!("Chantier : {}", q.site_location), &normal)?;
    let title = crate::docx::clean(&format!("FACTURE PROFORMA QUANTITATIVE ET ESTIMATIVE - {}", q.project_title.to_uppercase()));
    sh.0.merge_range(7, 0, 7, 5, &title, &style(true, None, None, false, 12).set_align(FormatAlign::Center))?;
    for (i, h) in ["N°", "Désignation", "Unité", "Quantité", "P.U. (FCFA)", "Total F CFA"].into_iter().enumerate() {
        sh.text(9, i as u16, h, &band)?;
    }

    // ---- lignes ; `r` compte a partir de 0, les formules a partir de 1
    let trades = trades(&q.lines);
    let mut r = 10;
    let mut general = vec![]; // lignes dont la somme donne le sous-total general
    let mut trade_totals = vec![]; // ligne du total de chaque corps de metier nomme (recapitulatif)
    for t in &trades {
        let named = !t.title.is_empty();
        if named {
            sh.text(r, 0, &format!("{}.", t.numeral), &band)?;
            sh.text(r, 1, &t.title.to_uppercase(), &band)?;
            for k in 2..6 {
                sh.text(r, k, "", &band)?;
            }
            r += 1;
        }
        let (mut block, mut purchases, mut block_subs, mut trade_total) = (vec![], vec![], vec![], 0);
        for (i, x) in t.rows.iter().enumerate() {
            let n = r + 1;
            let total = x.total.unwrap_or_default();
            sh.text(r, 0, &x.number, &normal)?;
            match x.kind {
                "BLOCK_TITLE" => {
                    purchases.clear();
                    for k in 0..6 {
                        sh.text(r, k, ["", x.label.as_str()][(k == 1) as usize], &sub_wrapped)?;
                    }
                    sh.text(r, 0, &x.number, &sub)?;
                }
                "ITEM" => {
                    let l = x.item.unwrap();
                    sh.text(r, 1, &x.label, &wrapped)?;
                    sh.text(r, 2, &l.unit, &normal)?;
                    sh.num(r, 3, l.quantity, &normal)?;
                    sh.num(r, 4, l.unit_price(), &amount)?;
                    sh.formula(r, 5, &format!("ROUND(D{n}*E{n},2)"), total, &amount)?;
                    block.push(n);
                    purchases.push(n);
                }
                "PURCHASES" => {
                    sh.text(r, 1, &x.label, &bold)?;
                    sh.sum(r, &purchases, total, &bold_amount)?;
                    purchases.clear();
                }
                "SUBTOTAL" => {
                    for k in 0..5 {
                        sh.text(r, k, ["", x.label.as_str()][(k == 1) as usize], &sub_wrapped)?;
                    }
                    sh.text(r, 0, &x.number, &sub)?;
                    let last = i == t.rows.len() - 1;
                    let whole_trade = last && block_subs.len() >= 2;
                    sh.sum(r, if whole_trade { &block_subs } else { &block }, total, &style(true, Some(SUB), Some(MONEY), false, 10))?;
                    if !whole_trade {
                        block_subs.push(n);
                        block.clear();
                        purchases.clear();
                    }
                    if last {
                        trade_total = n;
                    }
                }
                kind => {
                    sh.text(r, 1, &x.label, &wrapped)?;
                    sh.num(r, 5, total, &amount)?;
                    block.push(n);
                    if kind == "TRANSPORT" {
                        purchases.push(n);
                    }
                }
            }
            r += 1;
        }
        if named {
            general.push(trade_total);
            trade_totals.push(trade_total);
        } else {
            general.append(&mut block);
        }
    }

    // ---- totaux
    r += 1;
    let ht = if q.show_taxes { " HT" } else { "" };
    let first = r + 1;
    sh.text(r, 1, &format!("{}{ht}", if trade_totals.is_empty() { "Sous-total" } else { "SOUS-TOTAL GÉNÉRAL" }), &bold11)?;
    sh.sum(r, &general, q.subtotal, &style(true, None, Some(MONEY), false, 11))?;
    r += 1;
    let before_fees_value = q.net_ht - q.fees_amount;
    let one_group = q.taxes.is_empty() || q.taxes.len() == 1 && q.taxes[0].base == before_fees_value;
    let discounted = q.discount_percent > Decimal::ZERO;
    let mut net = vec![format!("F{first}")];
    if discounted {
        sh.text(r, 1, "Remise", &normal)?;
        sh.num(r, 3, q.discount_percent, &percent)?;
        if one_group {
            sh.formula(r, 5, &format!("-ROUND(F{first}*D{}/100,2)", r + 1), -q.discount_amount, &amount)?;
        } else {
            // shortcut: remise arrondie par groupe fiscal, donc ecrite telle quelle (non recalculee dans Excel) s'il y en a plusieurs
            sh.num(r, 5, -q.discount_amount, &amount)?;
        }
        r += 1;
        net.push(format!("F{r}"));
    }
    if q.transport_cost > Decimal::ZERO {
        sh.text(r, 1, &format!("Frais de transport{ht}"), &normal)?;
        sh.num(r, 5, q.transport_cost, &amount)?;
        r += 1;
        net.push(format!("F{r}"));
    }
    let before_fees = net.join("+");
    let mut fees = 0;
    if q.fees_percent > Decimal::ZERO {
        sh.text(r, 1, "Honoraires suivi de chantier (non taxés)", &normal)?;
        sh.num(r, 3, q.fees_percent, &percent)?;
        let base = if discounted { format!("F{first}+F{}", first + 1) } else { format!("F{first}") };
        sh.formula(r, 5, &format!("ROUND(({base})*D{}/100,2)", r + 1), q.fees_amount, &amount)?;
        r += 1;
        fees = r;
    }
    let mut net_formula = if fees == 0 { before_fees.clone() } else { format!("{before_fees}+F{fees}") };
    if net.len() > 1 || !q.taxes.is_empty() {
        sh.text(r, 1, if q.show_taxes { "Total net HT" } else { "Total net" }, &bold11)?;
        sh.formula(r, 5, &net_formula, q.net_ht, &bold_amount)?;
        r += 1;
        net_formula = format!("F{r}");
    }
    let mut total = vec![net_formula];
    for t in &q.taxes {
        sh.text(r, 1, &format!("{} ({} %) sur", t.tax.label, plain(t.tax.rate)), &normal)?;
        sh.num(r, 3, t.tax.rate, &percent)?;
        // base liee aux lignes quand toute la base est taxee, sinon valeur du devis
        if t.base == before_fees_value {
            sh.formula(r, 4, &before_fees, t.base, &amount)?;
        } else {
            sh.num(r, 4, t.base, &amount)?;
        }
        sh.formula(r, 5, &format!("ROUND(E{0}*D{0}/100,2)", r + 1), t.amount, &amount)?;
        r += 1;
        total.push(format!("F{r}"));
    }
    let grand = style(true, Some(BAND), Some(MONEY), false, 12);
    for k in 0..5 {
        sh.text(r, k, if k != 1 { "" } else if q.show_taxes { "TOTAL GÉNÉRAL TTC" } else { "TOTAL GÉNÉRAL" }, &grand)?;
    }
    sh.formula(r, 5, &total.join("+"), half_up(q.total, 2), &grand)?;
    r += 1;
    sh.text(r, 0, &format!("Arrêtée la présente facture proforma à la somme de : {}.", words::amount(q.total)), &normal)?;
    r += 2;

    // ---- recapitulatif
    let recap = recap(q, &trades);
    if !recap.is_empty() {
        sh.text(r, 0, "RÉCAPITULATIF", &bold11)?;
        r += 1;
        let start = r + 1;
        for (i, (title, value)) in recap.iter().enumerate() {
            sh.text(r, 0, &(i + 1).to_string(), &normal)?;
            sh.text(r, 1, title, &normal)?;
            sh.formula(r, 5, &format!("F{}", trade_totals.get(i).unwrap_or(&fees)), *value, &amount)?;
            r += 1;
        }
        if let Some(sum) = recap_total(q, &recap) {
            sh.text(r, 1, "TOTAL", &bold)?;
            sh.formula(r, 5, &format!("SUM(F{start}:F{r})"), sum, &bold_amount)?;
            r += 1;
        }
        r += 1;
    }
    if !q.company("payment").trim().is_empty() {
        sh.text(r, 0, "Conditions de règlement", &bold)?;
        r += 1;
        for l in q.company("payment").lines() {
            sh.text(r, 0, l, &normal)?;
            r += 1;
        }
        r += 1;
    }
    sh.text(r, 0, "Facture proforma établie à titre d'estimation : elle n'est pas contractuelle et ne vaut pas facture définitive.", &normal)?;
    r += 1;
    sh.0.merge_range(r, 0, r, 5, &crate::docx::clean(&q.contact_line()), &style(false, None, None, true, 9).set_align(FormatAlign::Center))?;
    sh.0.set_row_height(r, 26)?;
    if q.demo() {
        sh.text(r + 1, 0, "DOCUMENT DE DÉMONSTRATION - prix fictifs, sans valeur commerciale.", &bold)?;
    }
    wb.save_to_buffer()
}
