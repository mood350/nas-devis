//! Devis -> page HTML A4, que WebView2 imprime en PDF (voir main.rs).
use crate::base::money;
use crate::docx::{DISCLAIMER, escape, grand_label, quantity, total_rows};
use crate::layout::{recap, recap_total, trades};
use crate::quotes::Quote;
use crate::words;

const STYLE: &str = r#"
* { box-sizing: border-box; }
body { margin: 0; font-family: Arial, sans-serif; font-size: 9.5pt; color: #222; }
header { display: flex; justify-content: space-between; border-bottom: 3px solid #004274; padding-bottom: 8px; margin-bottom: 12px; }
header img { max-width: 150px; max-height: 50px; } header div { text-align: right; }
h1 { font-size: 16pt; margin: 0; }
.watermark { position: fixed; top: 105mm; left: 28mm; width: 125mm; opacity: .1; z-index: -1; }
.meta { display: flex; justify-content: space-between; line-height: 1.45; }
.muted { color: #666; font-size: 8.5pt; }
.r { text-align: right; white-space: nowrap; } .c { text-align: center; white-space: nowrap; }
table { width: 100%; border-collapse: collapse; } tr { break-inside: avoid; }
th { background: #004274; color: #fff; padding: 5px; text-align: left; font-size: 8.5pt; } th.r { text-align: right; } th.c { text-align: center; }
td { padding: 4px 5px; border: 1px solid #ccc; vertical-align: top; overflow-wrap: anywhere; }
.trade td { background: #f1e4d3; font-weight: bold; text-align: center; font-size: 10pt; } .trade, .BLOCK_TITLE { break-after: avoid; }
.BLOCK_TITLE td, .SUBTOTAL td { background: #dceefa; font-weight: bold; } .PURCHASES td { font-style: italic; }
.title { border: 1px solid #004274; padding: 6px 8px; margin: 10px 0; text-align: center; font-weight: bold; font-size: 10.5pt; color: #004274; }
.totals { width: 58%; margin: 10px 0 0 42%; break-inside: avoid; } .totals td { border: 0; padding: 3px 6px; }
.totals .grand td { background: #dceefa; font-weight: bold; font-size: 11.5pt; border-top: 2px solid #004274; }
.words { margin: 10px 0; font-style: italic; }
.recap { padding-top: 14px; break-inside: avoid; } .recap table { width: 70%; margin-top: 6px; }
.box { border: 1px solid #ccc; padding: 6px 8px; margin: 10px 0; white-space: pre-line; }
.sign { margin-top: 24px; break-inside: avoid; table-layout: fixed; } .sign td { height: 80px; border-color: #bbb; padding: 6px; }
.demo { margin: 8px 0; padding: 6px; border: 2px solid #b91c1c; color: #b91c1c; font-weight: bold; text-align: center; }
"#;

/// Texte place dans une chaine CSS (`content`), elle-meme dans <style> : rien ne doit pouvoir en sortir.
fn css_string(s: &str) -> String {
    s.chars().map(|c| if c.is_alphanumeric() || " .,-@+|()/:".contains(c) { c.to_string() } else { format!("\\{:x} ", c as u32) }).collect()
}

pub fn html(q: &Quote) -> String {
    let e = escape;
    let date = |d: chrono::NaiveDate| d.format("%d/%m/%Y").to_string();
    let trades = trades(&q.lines);
    let mut rows = String::new();
    for t in &trades {
        if !t.title.is_empty() {
            rows += &format!("<tr class=trade><td>{}.<td colspan=5>{}", t.numeral, e(&t.title.to_uppercase()));
        }
        for r in &t.rows {
            let (unit, qty, price) = r.item.map(|l| (e(&l.unit), quantity(l.quantity), money(l.unit_price()))).unwrap_or_default();
            rows += &format!("<tr class={}><td>{}<td>{}<td class=c>{unit}<td class=c>{qty}<td class=r>{price}<td class=r>{}", r.kind, r.number, e(&r.label), r.total.map(money).unwrap_or_default());
        }
    }
    let totals: String = total_rows(q, trades.iter().any(|t| !t.title.is_empty())).iter()
        .map(|(label, value, strong)| if *strong { format!("<tr><td><b>{}</b><td class=r><b>{value}</b>", e(label)) } else { format!("<tr><td>{}<td class=r>{value}", e(label)) }).collect();
    let recap = recap(q, &trades);
    let mut summary: String = recap.iter().enumerate().map(|(i, (title, total))| format!("<tr><td>{}<td>{}<td class=r>{}", i + 1, e(title), money(*total))).collect();
    if let Some(sum) = recap_total(q, &recap) {
        summary += &format!("<tr><td><td><b>TOTAL</b><td class=r><b>{}</b>", money(sum));
    }
    if !recap.is_empty() {
        summary = format!("<div class=recap><b>RÉCAPITULATIF</b><table><thead><tr><th>N°<th>Corps de métier<th class=r>Total F CFA<tbody>{summary}</table></div>");
    }
    let payment = q.company("payment").trim();
    let payment = if payment.is_empty() { String::new() } else { format!("<div class=box><b>Conditions de règlement</b>\n{}</div>", e(payment)) };
    let demo = if q.demo() { "<div class=demo>DOCUMENT DE DÉMONSTRATION - prix fictifs, sans valeur commerciale</div>" } else { "" };
    format!(
        "<!DOCTYPE html><html lang=fr><meta charset=utf-8><title>Facture proforma {number}</title><style>\
         @page {{ size: A4; margin: 16mm 14mm 22mm; @bottom-left {{ content: \"{contact}\"; width: 150mm; font: 7pt Arial; color: #666; white-space: pre-line; }}\
         @bottom-right {{ content: \"Page \" counter(page) \" / \" counter(pages); font: 8pt Arial; color: #777; white-space: nowrap; }} }}{STYLE}</style>\
         <img class=watermark src=/logo.png><header><img src=/logo.png><div><h1>FACTURE PROFORMA</h1>{number}</div></header>{demo}\
         <div class=meta><div><b>Doit</b><br>{client}<br>{address}<b>Chantier</b> : {site}</div>\
         <div class=r>Établi le : {issued}<br>Valable jusqu'au : {until} ({days} jours)</div></div>\
         <div class=title>FACTURE PROFORMA QUANTITATIVE ET ESTIMATIVE - {project}</div>\
         <table><thead><tr><th style=\"width:7%\">N°<th>Désignation<th class=c style=\"width:11%\">Unité<th class=c style=\"width:9%\">Quantité\
         <th class=r style=\"width:14%\">P.U. (FCFA)<th class=r style=\"width:16%\">Total F CFA<tbody>{rows}</table>\
         <table class=totals>{totals}<tr class=grand><td>{grand}<td class=r>{total} FCFA</table>\
         <div class=words>Arrêtée la présente facture proforma à la somme de : <b>{words}</b>.</div>{summary}{payment}\
         <table class=sign><tr><td>Bon pour accord - le client<br><span class=muted>Date, signature</span><td>{company}<br><span class=muted>Cachet et signature</span></table>\
         <p class=muted>{DISCLAIMER}</p>",
        number = e(&q.number), contact = css_string(&q.contact_line().replace(" - NIF : ", "\nNIF : ")), client = e(&q.client_name),
        address = q.client_address.as_ref().map(|a| format!("{}<br>", e(a))).unwrap_or_default(), site = e(&q.site_location),
        issued = date(q.issue_date), until = date(q.valid_until()), days = q.validity_days, project = e(&q.project_title.to_uppercase()),
        grand = grand_label(q), total = money(q.total), words = words::amount(q.total), company = e(q.company("name")),
    )
}
