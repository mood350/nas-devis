//! Mise en page « par corps de metier » du devis, partagee par l'ecran, le PDF, le Word et l'Excel.
use crate::base::plain;
use crate::quotes::{Line, Quote};
use rust_decimal::Decimal;

pub struct Row<'a> {
    pub line_id: Option<i64>,
    pub number: String,
    /// ITEM, TRANSPORT, LABOUR, BLOCK_TITLE, PURCHASES ou SUBTOTAL
    pub kind: &'a str,
    pub label: String,
    pub item: Option<&'a Line>,
    pub total: Option<Decimal>,
}

/// Corps de metier ; numero et titre vides pour un devis sans decoupage.
pub struct Trade<'a> {
    pub numeral: String,
    pub title: String,
    pub rows: Vec<Row<'a>>,
    pub subtotal: Decimal,
}

/// Position de `key`, ajoutee a la fin si elle est nouvelle : les groupes gardent leur ordre d'apparition.
fn slot<'v, T: Default>(groups: &'v mut Vec<(String, T)>, key: &str) -> &'v mut T {
    let i = groups.iter().position(|g| g.0 == key).unwrap_or_else(|| {
        groups.push((key.to_owned(), T::default()));
        groups.len() - 1
    });
    &mut groups[i].1
}

pub fn trades(lines: &[Line]) -> Vec<Trade<'_>> {
    let mut tree: Vec<(String, Vec<(String, Vec<&Line>)>)> = vec![];
    // des qu'un corps de metier est nomme, les lignes sans section en forment un aussi : sinon elles sortiraient du recapitulatif
    let any_named = lines.iter().any(|l| l.section.is_some());
    for l in lines {
        let section = l.section.as_deref().unwrap_or(if any_named { "Divers" } else { "" });
        slot(slot(&mut tree, section), l.block.as_deref().unwrap_or_default()).push(l);
    }
    let mut out = vec![];
    for (n, (title, blocks)) in tree.into_iter().enumerate() {
        let named = !title.is_empty();
        let mut rows: Vec<Row> = vec![];
        let mut subtotal = Decimal::ZERO;
        let mut add = |line: Option<&Line>, kind, label: String, item, total| {
            let k = rows.len() + 1;
            let number = if named { format!("{}.{k}", n + 1) } else { k.to_string() };
            rows.push(Row { line_id: line.map(|l| l.id), number, kind, label, item, total });
        };
        let several = blocks.len() > 1;
        for (block, ls) in blocks {
            if !block.is_empty() {
                add(None, "BLOCK_TITLE", block.clone(), None, None);
            }
            let (mut purchases, mut block_total) = (Decimal::ZERO, Decimal::ZERO);
            let extras = ls.iter().any(|l| l.kind != "ITEM");
            for kind in ["ITEM", "TRANSPORT", "LABOUR"] {
                // « Total Achats » (articles + transport) precede la main d'oeuvre des qu'un bloc a un forfait
                if kind == "LABOUR" && extras {
                    add(None, "PURCHASES", "Total Achats".into(), None, Some(purchases));
                }
                for &l in ls.iter().filter(|l| l.kind == kind) {
                    block_total += l.total;
                    if kind != "LABOUR" {
                        purchases += l.total;
                    }
                    add(Some(l), kind, l.designation.clone(), (kind == "ITEM").then_some(l), Some(l.total));
                }
            }
            if named {
                add(None, "SUBTOTAL", format!("Sous-total {}", if several && !block.is_empty() { &block } else { &title }), None, Some(block_total));
            }
            subtotal += block_total;
        }
        if named && several {
            add(None, "SUBTOTAL", format!("Sous-total {title}"), None, Some(subtotal));
        }
        out.push(Trade { numeral: if named { roman(n + 1) } else { String::new() }, title, rows, subtotal });
    }
    out
}

/// Recapitulatif par corps de metier (vide pour un devis sans decoupage), honoraires en derniere ligne.
pub fn recap(q: &Quote, trades: &[Trade]) -> Vec<(String, Decimal)> {
    let mut out: Vec<_> = trades.iter().filter(|t| !t.title.is_empty()).map(|t| (t.title.clone(), t.subtotal)).collect();
    if !out.is_empty() && q.fees_amount > Decimal::ZERO {
        out.push((format!("Honoraires suivi de chantier ({} %)", plain(q.fees_percent)), q.fees_amount));
    }
    out
}

/// Un second « TOTAL » different du total general ferait douter du montant a payer : il n'est alors pas affiche.
pub fn recap_total(q: &Quote, recap: &[(String, Decimal)]) -> Option<Decimal> {
    let sum: Decimal = recap.iter().map(|r| r.1).sum();
    (!recap.is_empty() && sum == q.total).then_some(sum)
}

fn roman(mut n: usize) -> String {
    let mut s = String::new();
    for (v, r) in [(10, "X"), (9, "IX"), (5, "V"), (4, "IV"), (1, "I")] {
        while n >= v {
            s += r;
            n -= v;
        }
    }
    s
}
