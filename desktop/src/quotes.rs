//! Devis (factures proforma) et modeles. Lignes, taxes et identite de l'entreprise sont figees : le catalogue n'est jamais relu apres coup.
use crate::base::*;
use crate::config::{COMPANY, Config};
use crate::pricing::{self, Tax, TaxRow};
use crate::{catalog, layout, words};
use chrono::{Datelike, NaiveDate};
use rusqlite::{Connection, OptionalExtension, Row, params};
use rust_decimal::Decimal;
use serde_json::{Map, Value, json};
use std::collections::HashMap;

/// Bien au-dela d'un devis reel : borne la memoire et le temps d'export.
const MAX_LINES: usize = 1000;
const TAXES_OFF: &str = "Activez les taxes (showTaxes) pour appliquer une taxe";

/// Prix d'une ligne et sa provenance figee.
#[derive(Clone)]
struct Price {
    amount: Decimal,
    source: String,
    confidence: Option<String>,
    basis: Option<String>,
    demo: bool,
    observed_on: Option<NaiveDate>,
}

impl Price {
    fn manual(amount: Decimal) -> Self {
        Price { amount, source: "MANUAL".into(), confidence: None, basis: Some("Prix saisi manuellement".into()), demo: false, observed_on: Some(today()) }
    }
}

pub struct Line {
    /// 0 tant que la ligne n'est pas enregistree
    pub id: i64,
    material_id: Option<i64>,
    pub designation: String,
    pub unit: String,
    pub quantity: Decimal,
    price: Price,
    pub total: Decimal,
    tax: Option<Tax>,
    pub section: Option<String>,
    pub block: Option<String>,
    /// ITEM, ou forfait du bloc TRANSPORT / LABOUR (quantite = montant, prix unitaire 1)
    pub kind: String,
}

impl Line {
    pub fn unit_price(&self) -> Decimal {
        self.price.amount
    }
}

pub struct Quote {
    pub id: i64,
    version: i64,
    pub number: String,
    status: String,
    pub company: [String; 9],
    pub client_name: String,
    pub client_address: Option<String>,
    pub project_title: String,
    pub site_location: String,
    pub issue_date: NaiveDate,
    pub validity_days: i64,
    pub discount_percent: Decimal,
    pub transport_cost: Decimal,
    transport_tax: Option<Tax>,
    pub fees_percent: Decimal,
    pub fees_amount: Decimal,
    pub show_taxes: bool,
    pub subtotal: Decimal,
    pub discount_amount: Decimal,
    pub net_ht: Decimal,
    tax_total: Decimal,
    pub total: Decimal,
    pub lines: Vec<Line>,
    pub taxes: Vec<TaxRow>,
}

impl Quote {
    pub fn valid_until(&self) -> NaiveDate {
        self.issue_date + chrono::Duration::days(self.validity_days)
    }
    pub fn demo(&self) -> bool {
        self.lines.iter().any(|l| l.price.demo)
    }
    pub fn company(&self, key: &str) -> &str {
        &self.company[COMPANY.iter().position(|k| *k == key).unwrap()]
    }
    /// Coordonnees de l'entreprise sur une ligne (pied de page des documents).
    pub fn contact_line(&self) -> String {
        [("", "address"), ("Tél : ", "phone"), ("", "email"), ("", "website"), ("NIF : ", "nif"), ("RCCM : ", "rccm")]
            .iter()
            .filter(|(_, k)| !self.company(k).trim().is_empty())
            .map(|(label, k)| format!("{label}{}", self.company(k)))
            .collect::<Vec<_>>()
            .join(" - ")
    }

    fn recalculate(&mut self) -> Res<()> {
        let t = pricing::totals(self.lines.iter().map(|l| (l.total, l.tax.as_ref())), self.discount_percent, self.transport_cost, self.transport_tax.as_ref())?;
        // honoraires : % du sous-total apres remise (hors transport global), ajoutes sans taxe
        self.fees_amount = pricing::percent(t.subtotal - t.discount, self.fees_percent);
        self.subtotal = t.subtotal;
        self.discount_amount = t.discount;
        self.net_ht = t.net + self.fees_amount;
        self.tax_total = t.tax_total;
        self.total = t.total + self.fees_amount;
        self.taxes = t.taxes;
        Ok(())
    }

    fn check_issuable(&self) -> Res<()> {
        if self.lines.is_empty() {
            return Err(rule("Une facture proforma vide ne peut pas etre emise"));
        }
        if self.demo() {
            return Err(rule("Une facture proforma contenant des prix de demonstration ne peut pas etre emise"));
        }
        Ok(())
    }

    fn json(&self, c: &Connection) -> Res {
        let trades = layout::trades(&self.lines);
        let recap = layout::recap(self, &trades);
        let company: Map<String, Value> = COMPANY.iter().zip(&self.company).map(|(k, v)| (k.to_string(), json!(v))).collect();
        let history = c
            .prepare_cached("select from_status, to_status, changed_at from quote_status_history where quote_id = ?1 order by id")?
            .query_map([self.id], |r| Ok(json!({ "from": r.get::<_, Option<String>>(0)?, "to": r.get::<_, String>(1)?, "at": r.get::<_, String>(2)? })))?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(json!({
            "id": self.id, "version": self.version, "number": self.number, "status": self.status, "company": company,
            "clientName": self.client_name, "clientAddress": self.client_address, "projectTitle": self.project_title, "siteLocation": self.site_location,
            "issueDate": self.issue_date.to_string(), "validUntil": self.valid_until().to_string(), "validityDays": self.validity_days,
            "discountPercent": num(self.discount_percent), "subtotal": num(self.subtotal), "discountAmount": num(self.discount_amount),
            "transportCost": num(self.transport_cost), "feesPercent": num(self.fees_percent), "feesAmount": num(self.fees_amount), "netHt": num(self.net_ht),
            "taxes": self.taxes.iter().map(|t| json!({ "code": t.tax.code, "label": t.tax.label, "rate": num(t.tax.rate), "base": num(t.base), "amount": num(t.amount) })).collect::<Vec<_>>(),
            "taxTotal": num(self.tax_total), "totalTtc": num(self.total), "totalInWords": words::amount(self.total), "showTaxes": self.show_taxes,
            "containsDemoPrices": self.demo(),
            "lines": self.lines.iter().enumerate().map(|(i, l)| json!({
                "id": l.id, "order": i + 1, "materialId": l.material_id, "designation": l.designation, "unit": l.unit, "quantity": num(l.quantity),
                "unitPrice": num(l.price.amount), "lineTotal": num(l.total), "taxCode": l.tax.as_ref().map(|t| &t.code), "taxRate": opt_num(l.tax.as_ref().map(|t| t.rate)),
                "priceSource": l.price.source, "priceConfidence": l.price.confidence, "priceBasis": l.price.basis, "demoPrice": l.price.demo,
                "section": l.section, "block": l.block, "kind": l.kind,
            })).collect::<Vec<_>>(),
            "trades": trades.iter().map(|t| json!({
                "numeral": t.numeral, "title": t.title, "subtotal": num(t.subtotal),
                "rows": t.rows.iter().map(|r| json!({
                    "lineId": r.line_id, "number": r.number, "kind": r.kind, "label": r.label, "unit": r.item.map(|l| &l.unit),
                    "quantity": opt_num(r.item.map(|l| l.quantity)), "unitPrice": opt_num(r.item.map(|l| l.price.amount)), "total": opt_num(r.total),
                })).collect::<Vec<_>>(),
            })).collect::<Vec<_>>(),
            "recap": recap.iter().enumerate().map(|(i, (title, total))| json!({ "number": i + 1, "title": title, "total": num(*total) })).collect::<Vec<_>>(),
            "recapTotal": opt_num(layout::recap_total(self, &recap)),
            "history": history,
        }))
    }
}

// ---- lecture et enregistrement

fn tax_columns(r: &Row, prefix: &str) -> rusqlite::Result<Option<Tax>> {
    let Some(code) = r.get::<_, Option<String>>(format!("{prefix}tax_code").as_str())? else { return Ok(None) };
    Ok(Some(Tax { code, label: r.get(format!("{prefix}tax_label").as_str())?, rate: dec(r, &format!("{prefix}tax_rate"))? }))
}

pub fn load(c: &Connection, id: i64) -> Res<Quote> {
    let mut q = c
        .prepare_cached("select * from quotes where id = ?1 and deleted_at is null")?
        .query_row([id], |r| {
            let mut company: [String; 9] = Default::default();
            for (slot, k) in company.iter_mut().zip(COMPANY) {
                *slot = r.get(format!("company_{k}").as_str())?;
            }
            Ok(Quote {
                id, version: r.get("version")?, number: r.get("quote_number")?, status: r.get("status")?, company,
                client_name: r.get("client_name")?, client_address: r.get("client_address")?, project_title: r.get("project_title")?, site_location: r.get("site_location")?,
                issue_date: opt_date(r, "issue_date")?.unwrap(), validity_days: r.get("validity_days")?, discount_percent: dec(r, "discount_percent")?,
                transport_cost: dec(r, "transport_cost")?, transport_tax: tax_columns(r, "transport_")?, fees_percent: dec(r, "fees_percent")?, fees_amount: dec(r, "fees_amount")?,
                show_taxes: r.get("show_taxes")?, subtotal: dec(r, "subtotal")?, discount_amount: dec(r, "discount_amount")?, net_ht: dec(r, "net_ht")?,
                tax_total: dec(r, "tax_total")?, total: dec(r, "total_ttc")?, lines: vec![], taxes: vec![],
            })
        })
        .optional()?
        .ok_or_else(|| not_found("Facture proforma", id))?;
    q.lines = c
        .prepare_cached("select * from quote_lines where quote_id = ?1 order by line_order, id")?
        .query_map([id], |r| {
            Ok(Line {
                id: r.get("id")?, material_id: r.get("material_id")?, designation: r.get("designation")?, unit: r.get("unit_label")?, quantity: dec(r, "quantity")?,
                price: Price {
                    amount: dec(r, "unit_price")?, source: r.get("price_source")?, confidence: r.get("price_confidence")?, basis: r.get("price_basis")?,
                    demo: r.get("demo_price")?, observed_on: opt_date(r, "price_observed_on")?,
                },
                total: dec(r, "line_total")?, tax: tax_columns(r, "")?, section: r.get("section")?, block: r.get("block_title")?, kind: r.get("kind")?,
            })
        })?
        .collect::<Result<_, _>>()?;
    q.taxes = c
        .prepare_cached("select * from quote_taxes where quote_id = ?1 order by id")?
        .query_map([id], |r| Ok(TaxRow { tax: Tax { code: r.get("code")?, label: r.get("label")?, rate: dec(r, "rate")? }, base: dec(r, "base_amount")?, amount: dec(r, "tax_amount")? }))?
        .collect::<Result<_, _>>()?;
    Ok(q)
}

/// `version` : celle que l'utilisateur a vue ; si le devis a change depuis, 409 au lieu d'ecraser l'autre modification.
fn load_for_change(c: &Connection, id: i64, version: Option<i64>) -> Res<Quote> {
    let q = load(c, id)?;
    if version.is_some_and(|v| v != q.version) { Err(conflict()) } else { Ok(q) }
}

/// Enregistre tout le devis (en-tete, lignes, taxes) et le renvoie. Un devis emis reste modifiable, mais jamais vide.
fn save(c: &Connection, q: &mut Quote) -> Res {
    if q.status == "ISSUED" {
        q.check_issuable()?;
    }
    q.version += 1;
    let (code, label, rate) = tax_values(&q.transport_tax);
    c.prepare_cached(
        "update quotes set client_name = ?2, client_address = ?3, project_title = ?4, site_location = ?5, status = ?6, issue_date = ?7, validity_days = ?8,
         discount_percent = ?9, transport_cost = ?10, transport_tax_code = ?11, transport_tax_label = ?12, transport_tax_rate = ?13, fees_percent = ?14, fees_amount = ?15,
         show_taxes = ?16, subtotal = ?17, discount_amount = ?18, net_ht = ?19, tax_total = ?20, total_ttc = ?21, version = ?22, quote_number = ?23 where id = ?1",
    )?
    .execute(params![
        q.id, q.client_name, q.client_address, q.project_title, q.site_location, q.status, q.issue_date.to_string(), q.validity_days,
        q.discount_percent.to_string(), q.transport_cost.to_string(), code, label, rate, q.fees_percent.to_string(), q.fees_amount.to_string(),
        q.show_taxes, q.subtotal.to_string(), q.discount_amount.to_string(), q.net_ht.to_string(), q.tax_total.to_string(), q.total.to_string(), q.version, q.number,
    ])?;
    let mut upsert = c.prepare_cached(
        "insert into quote_lines (id, quote_id, line_order, material_id, designation, unit_label, quantity, unit_price, line_total, tax_code, tax_label, tax_rate,
         price_source, price_confidence, price_basis, demo_price, price_observed_on, section, block_title, kind)
         values (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17, ?18, ?19, ?20)
         on conflict (id) do update set line_order = excluded.line_order, quantity = excluded.quantity, unit_price = excluded.unit_price, line_total = excluded.line_total,
         tax_code = excluded.tax_code, tax_label = excluded.tax_label, tax_rate = excluded.tax_rate, price_source = excluded.price_source,
         price_confidence = excluded.price_confidence, price_basis = excluded.price_basis, demo_price = excluded.demo_price, price_observed_on = excluded.price_observed_on",
    )?;
    for (i, l) in q.lines.iter_mut().enumerate() {
        let (code, label, rate) = tax_values(&l.tax);
        upsert.execute(params![
            (l.id != 0).then_some(l.id), q.id, i as i64 + 1, l.material_id, l.designation, l.unit, l.quantity.to_string(), l.price.amount.to_string(), l.total.to_string(),
            code, label, rate, l.price.source, l.price.confidence, l.price.basis, l.price.demo, l.price.observed_on.map(|d| d.to_string()), l.section, l.block, l.kind,
        ])?;
        if l.id == 0 {
            l.id = c.last_insert_rowid();
        }
    }
    c.execute("delete from quote_taxes where quote_id = ?1", [q.id])?;
    for t in &q.taxes {
        c.execute(
            "insert into quote_taxes (quote_id, code, label, rate, base_amount, tax_amount) values (?1, ?2, ?3, ?4, ?5, ?6)",
            params![q.id, t.tax.code, t.tax.label, t.tax.rate.to_string(), t.base.to_string(), t.amount.to_string()],
        )?;
    }
    q.json(c)
}

fn tax_values(t: &Option<Tax>) -> (Option<&str>, Option<&str>, Option<String>) {
    (t.as_ref().map(|t| t.code.as_str()), t.as_ref().map(|t| t.label.as_str()), t.as_ref().map(|t| t.rate.to_string()))
}

fn log_status(c: &Connection, id: i64, from: Option<&str>, to: &str) -> Res<()> {
    c.execute("insert into quote_status_history (quote_id, from_status, to_status, changed_at) values (?1, ?2, ?3, ?4)", params![id, from, to, now()])?;
    Ok(())
}

// ---- prix des lignes

fn price_unavailable(message: String) -> Fail {
    Fail(422, json!({ "detail": message, "code": "PRICE_UNAVAILABLE" }))
}

fn resolve(c: &Connection, cfg: &Config, material: i64, site: &str, cache: &mut HashMap<i64, Price>) -> Res<Price> {
    if let Some(p) = cache.get(&material) {
        return Ok(p.clone());
    }
    let m = catalog::find_material(c, material)?;
    let price = if let Some(amount) = m.unit_price {
        // prix saisi par l'utilisateur : prioritaire sur les releves, sans limite d'age
        let on = m.price_updated_on;
        let basis = format!("Prix de l'article saisi le {}", on.map(|d| d.to_string()).unwrap_or_default());
        Price { amount, source: "ARTICLE".into(), confidence: None, basis: Some(basis), demo: false, observed_on: on }
    } else {
        let r = pricing::resolve(c, cfg, &m, site, today(), "COMMERCIAL")?;
        let Some(amount) = r.price else {
            return Err(price_unavailable(format!("PRICE_UNAVAILABLE pour {} : {}", m.reference, r.explanation)));
        };
        Price { amount, source: "CATALOG".into(), confidence: r.confidence.map(str::to_owned), basis: Some(r.explanation), demo: false, observed_on: r.oldest }
    };
    cache.insert(material, price.clone());
    Ok(price)
}

/// Tout ou rien : si un prix manque, l'erreur les liste tous et rien n'est applique. `article_prices` : reprendre aussi les prix saisis sur l'article.
fn reprice_lines(c: &Connection, cfg: &Config, q: &mut Quote, article_prices: bool) -> Res<()> {
    let (mut cache, mut failures) = (HashMap::new(), vec![]);
    for l in &mut q.lines {
        let Some(material) = l.material_id.filter(|_| l.price.source != "MANUAL" && (article_prices || l.price.source != "ARTICLE")) else { continue };
        match resolve(c, cfg, material, &q.site_location, &mut cache) {
            Ok(price) => {
                l.total = pricing::line_total(l.quantity, price.amount)?;
                l.price = price;
            }
            Err(Fail(422, e)) if e["code"] == "PRICE_UNAVAILABLE" => failures.push(format!("{} : {}", l.designation, e["detail"].as_str().unwrap())),
            Err(e) => return Err(e),
        }
    }
    if !failures.is_empty() {
        return Err(price_unavailable(format!("PRICE_UNAVAILABLE a '{}' (facture proforma inchangee) : {}", q.site_location, failures.join(" | "))));
    }
    Ok(())
}

// ---- lecture des demandes

struct LineRequest {
    material: Option<i64>,
    designation: Option<String>,
    unit: Option<String>,
    quantity: Decimal,
    price: Option<Decimal>,
    tax_code: Option<String>,
    section: Option<String>,
    block: Option<String>,
    kind: String,
}

fn filled(s: Option<String>) -> Option<String> {
    s.map(|s| s.trim().to_owned()).filter(|s| !s.is_empty())
}

fn line_request(b: &mut Body) -> LineRequest {
    let r = LineRequest {
        material: b.id("materialId"), designation: b.text("designation", 255), unit: b.text("unit", 20),
        quantity: b.required_dec("quantity", "0.001", None, (12, 3)), price: b.dec("unitPrice", "0", None, (13, 2)),
        tax_code: filled(b.text("taxCode", 30)), section: filled(b.text("section", 150)), block: filled(b.text("block", 255)),
        kind: b.text("kind", 10).unwrap_or_else(|| "ITEM".into()),
    };
    if !["ITEM", "TRANSPORT", "LABOUR"].contains(&r.kind.as_str()) {
        b.error("kind", "ITEM, TRANSPORT ou LABOUR attendu");
    }
    r
}

/// En-tete commun a la creation, a la modification et aux modeles ; un champ absent garde sa valeur actuelle ou sa valeur par defaut.
struct Header {
    client_name: String,
    client_address: Option<String>,
    project_title: String,
    site_location: String,
    validity_days: Option<i64>,
    discount: Option<Decimal>,
    transport: Option<Decimal>,
    transport_tax_code: Option<String>,
    tax_code: Option<String>,
    fees: Option<Decimal>,
    show_taxes: Option<bool>,
}

impl Header {
    fn read(b: &mut Body) -> Self {
        Header {
            client_name: b.required("clientName", 200), client_address: b.text("clientAddress", 255), project_title: b.required("projectTitle", 255),
            site_location: b.required("siteLocation", 255), validity_days: b.int("validityDays", 1, 365), discount: b.dec("discountPercent", "0", Some(100), (3, 2)),
            transport: b.dec("transportCost", "0", None, (13, 2)), transport_tax_code: b.text("transportTaxCode", 30), tax_code: b.text("taxCode", 30),
            fees: b.dec("feesPercent", "0", Some(100), (3, 2)), show_taxes: b.flag("showTaxes"),
        }
    }
    fn taxed(&self) -> bool {
        [&self.tax_code, &self.transport_tax_code].iter().any(|c| c.as_ref().is_some_and(|s| !s.trim().is_empty()))
    }
    fn checked_discount(&self, cfg: &Config) -> Res<Option<Decimal>> {
        if self.discount.is_some_and(|d| d > cfg.max_discount_percent) {
            return Err(rule(format!("Remise superieure au maximum autorise ({} %)", cfg.max_discount_percent)));
        }
        Ok(self.discount)
    }
}

fn new_line(c: &Connection, cfg: &Config, site: &str, r: LineRequest, default_tax: Option<&str>, cache: &mut HashMap<i64, Price>) -> Res<Line> {
    let tax = catalog::applicable_tax(c, r.tax_code.as_deref().or(default_tax))?;
    let (material_id, designation, unit, price) = if r.kind != "ITEM" {
        let name = filled(r.designation).unwrap_or_else(|| if r.kind == "TRANSPORT" { "Transport" } else { "Main d'oeuvre" }.into());
        (None, name, String::new(), Price::manual(Decimal::ONE))
    } else if let Some(id) = r.material {
        let m = catalog::find_material(c, id)?;
        if !m.active {
            return Err(rule(format!("Materiau inactif : {}", m.reference)));
        }
        let price = match r.price {
            Some(p) => Price::manual(p),
            None => resolve(c, cfg, id, site, cache)?,
        };
        (Some(id), r.designation.unwrap_or(m.name), m.unit_code, price)
    } else {
        let (Some(designation), Some(unit), Some(price)) = (r.designation, r.unit, r.price) else {
            return Err(rule("Sans materialId, designation, unit et unitPrice sont obligatoires"));
        };
        (None, designation, unit, Price::manual(price))
    };
    let total = pricing::line_total(r.quantity, price.amount)?;
    Ok(Line { id: 0, material_id, designation, unit, quantity: r.quantity, price, total, tax, section: r.section, block: r.block, kind: r.kind })
}

// ---- cas d'usage (chacun s'execute dans une transaction ouverte par le routeur)

pub fn create(c: &Connection, cfg: &Config, v: &Value) -> Res {
    let mut b = Body::new(v);
    let header = Header::read(&mut b);
    let empty = vec![];
    let raw = b.get("lines").and_then(Value::as_array).unwrap_or(&empty);
    if raw.len() > MAX_LINES {
        b.error("lines", format!("{MAX_LINES} lignes au plus"));
    }
    let mut lines = vec![];
    for (i, l) in raw.iter().enumerate() {
        if l.is_null() {
            b.error(&format!("lines[{i}]"), "ne doit pas être vide");
            continue;
        }
        let mut lb = Body::nested(l, format!("lines[{i}]."));
        lines.push(line_request(&mut lb));
        b.absorb(lb);
    }
    b.check()?;
    insert(c, cfg, header, lines)
}

fn insert(c: &Connection, cfg: &Config, h: Header, requests: Vec<LineRequest>) -> Res {
    if requests.is_empty() {
        return Err(rule("Une facture proforma doit comporter au moins une ligne"));
    }
    let any_tax = h.taxed() || requests.iter().any(|l| l.tax_code.is_some());
    let show_taxes = h.show_taxes.unwrap_or(any_tax);
    if !show_taxes && any_tax {
        return Err(rule(TAXES_OFF));
    }
    let discount_percent = h.checked_discount(cfg)?.unwrap_or_default();
    let transport_tax = catalog::applicable_tax(c, h.transport_tax_code.as_deref())?;
    let mut cache = HashMap::new(); // un article n'est resolu qu'une fois par devis
    let lines = requests.into_iter().map(|l| new_line(c, cfg, &h.site_location, l, h.tax_code.as_deref(), &mut cache)).collect::<Res<Vec<_>>>()?;
    let mut company = cfg.company.clone();
    company[7] = company[7].replace("\\n", "\n");
    let mut q = Quote {
        id: 0, version: 0, number: String::new(), status: "DRAFT".into(), company, client_name: h.client_name, client_address: filled(h.client_address),
        project_title: h.project_title, site_location: h.site_location, issue_date: today(), validity_days: h.validity_days.unwrap_or(30), discount_percent,
        transport_cost: h.transport.unwrap_or_default(), transport_tax, fees_percent: h.fees.unwrap_or_default(), fees_amount: Decimal::ZERO, show_taxes,
        subtotal: Decimal::ZERO, discount_amount: Decimal::ZERO, net_ht: Decimal::ZERO, tax_total: Decimal::ZERO, total: Decimal::ZERO, lines, taxes: vec![],
    };
    q.recalculate()?;
    // ligne minimale : `save` remplit le reste ; l'identifiant sert au numero
    let columns = COMPANY.map(|k| format!("company_{k}")).join(", ");
    let mut args: Vec<String> = vec![today().to_string(), now()];
    args.extend(q.company.iter().cloned());
    c.execute(
        &format!(
            "insert into quotes (issue_date, created_at, {columns}, client_name, project_title, site_location, status, validity_days, discount_percent, transport_cost,
             fees_percent, fees_amount, show_taxes, subtotal, discount_amount, net_ht, tax_total, total_ttc, version)
             values (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, '', '', '', 'DRAFT', 30, '0', '0', '0', '0', 0, '0', '0', '0', '0', '0', 0)"
        ),
        rusqlite::params_from_iter(args),
    )?;
    q.id = c.last_insert_rowid();
    q.number = format!("DEV-{}-{:06}", q.issue_date.year(), q.id);
    log_status(c, q.id, None, "DRAFT")?;
    save(c, &mut q)
}

pub fn get(c: &Connection, id: i64) -> Res {
    load(c, id)?.json(c)
}

pub fn list(c: &Connection, q: &Query) -> Res {
    List::new("select * from quotes")
        .and("deleted_at is ?", Some(rusqlite::types::Value::Null))
        .and("status = ?", q.get("status").map(str::to_owned))
        .search(q, &["client_name", "project_title", "quote_number"])
        .page(
            c, q,
            &[("id", "id"), ("issueDate", "issue_date"), ("clientName", "key(client_name)"), ("totalTtc", "cast(total_ttc as real)"), ("status", "status")],
            "id desc",
            |r| {
                Ok(json!({
                    "id": r.get::<_, i64>("id")?, "number": r.get::<_, String>("quote_number")?, "status": r.get::<_, String>("status")?,
                    "clientName": r.get::<_, String>("client_name")?, "projectTitle": r.get::<_, String>("project_title")?,
                    "totalTtc": num(dec(r, "total_ttc")?), "issueDate": r.get::<_, String>("issue_date")?,
                }))
            },
        )
}

pub fn update_header(c: &Connection, cfg: &Config, id: i64, v: &Value, version: Option<i64>) -> Res {
    let mut b = Body::new(v);
    let h = Header::read(&mut b);
    b.check()?;
    let mut q = load_for_change(c, id, version)?;
    let show_taxes = h.show_taxes.unwrap_or(q.show_taxes);
    if !show_taxes && h.taxed() {
        return Err(rule(TAXES_OFF));
    }
    q.show_taxes = show_taxes;
    if !show_taxes {
        q.transport_tax = None;
        q.lines.iter_mut().for_each(|l| l.tax = None);
    } else {
        // code vide = retirer la taxe ; absent = inchangee
        if h.tax_code.is_some() {
            let tax = catalog::applicable_tax(c, h.tax_code.as_deref())?;
            q.lines.iter_mut().for_each(|l| l.tax = tax.clone());
        }
        if h.transport_tax_code.is_some() {
            q.transport_tax = catalog::applicable_tax(c, h.transport_tax_code.as_deref())?;
        }
    }
    if let Some(d) = h.checked_discount(cfg)? {
        q.discount_percent = d;
    }
    // memes localites a la casse et aux accents pres : pas de nouvelle selection de prix
    let moved = text_key(&q.site_location) != text_key(&h.site_location);
    q.client_name = h.client_name;
    if h.client_address.is_some() {
        q.client_address = filled(h.client_address);
    }
    q.project_title = h.project_title;
    q.site_location = h.site_location;
    q.validity_days = h.validity_days.unwrap_or(q.validity_days);
    q.transport_cost = h.transport.unwrap_or(q.transport_cost);
    q.fees_percent = h.fees.unwrap_or(q.fees_percent);
    if moved {
        reprice_lines(c, cfg, &mut q, false)?;
    }
    q.recalculate()?;
    save(c, &mut q)
}

pub fn add_line(c: &Connection, cfg: &Config, id: i64, v: &Value, default_tax: Option<&str>, version: Option<i64>) -> Res {
    let mut b = Body::new(v);
    let r = line_request(&mut b);
    b.check()?;
    let mut q = load_for_change(c, id, version)?;
    if !q.show_taxes && (default_tax.is_some() || r.tax_code.is_some()) {
        return Err(rule(TAXES_OFF));
    }
    if q.lines.len() >= MAX_LINES {
        return Err(rule(format!("Une facture proforma ne peut pas depasser {MAX_LINES} lignes")));
    }
    let line = new_line(c, cfg, &q.site_location, r, default_tax, &mut HashMap::new())?;
    q.lines.push(line);
    q.recalculate()?;
    save(c, &mut q)
}

pub fn change_line(c: &Connection, id: i64, line: i64, v: &Value, version: Option<i64>) -> Res {
    let mut b = Body::new(v);
    let (quantity, price) = (b.dec("quantity", "0.001", None, (12, 3)), b.dec("unitPrice", "0", None, (13, 2)));
    b.check()?;
    if quantity.is_none() && price.is_none() {
        return Err(rule("Indiquez une quantite ou un prix unitaire"));
    }
    let mut q = load_for_change(c, id, version)?;
    let l = q.lines.iter_mut().find(|l| l.id == line).ok_or_else(|| not_found("Ligne de facture proforma", line))?;
    if let Some(p) = price.filter(|p| *p != l.price.amount) {
        if l.kind != "ITEM" {
            return Err(rule("Un forfait se modifie par son montant (quantite)"));
        }
        l.price = Price::manual(p); // un prix saisi ici devient « manuel » : le recalcul le conserve
    }
    l.quantity = quantity.unwrap_or(l.quantity);
    l.total = pricing::line_total(l.quantity, l.price.amount)?;
    q.recalculate()?;
    save(c, &mut q)
}

pub fn remove_line(c: &Connection, id: i64, line: i64, version: Option<i64>) -> Res {
    let mut q = load_for_change(c, id, version)?;
    let i = q.lines.iter().position(|l| l.id == line).ok_or_else(|| not_found("Ligne de facture proforma", line))?;
    q.lines.remove(i);
    c.execute("delete from quote_lines where id = ?1", [line])?;
    q.recalculate()?;
    save(c, &mut q)
}

pub fn reprice(c: &Connection, cfg: &Config, id: i64, version: Option<i64>) -> Res {
    let mut q = load_for_change(c, id, version)?;
    reprice_lines(c, cfg, &mut q, true)?;
    q.recalculate()?;
    save(c, &mut q)
}

pub fn issue(c: &Connection, cfg: &Config, id: i64, version: Option<i64>) -> Res {
    let mut q = load_for_change(c, id, version)?;
    // date inconnue = prix a actualiser
    let stale = |l: &&Line| l.price.source == "CATALOG" && l.price.observed_on.is_none_or(|d| (today() - d).num_days() > cfg.max_observation_age_days);
    let stale: Vec<Value> = q.lines.iter().filter(stale)
        .map(|l| json!({ "lineId": l.id, "designation": l.designation, "priceDate": l.price.observed_on.map(|d| d.to_string()) })).collect();
    if !stale.is_empty() {
        let detail = format!("QUOTE_PRICES_STALE : {} ligne(s) au prix perime, actualiser les prix (reprice) avant l'emission", stale.len());
        return Err(Fail(422, json!({ "detail": detail, "code": "QUOTE_PRICES_STALE", "lines": stale })));
    }
    if q.status != "DRAFT" {
        return Err(rule("Facture proforma deja emise"));
    }
    q.check_issuable()?;
    q.status = "ISSUED".into();
    q.issue_date = today();
    log_status(c, id, Some("DRAFT"), "ISSUED")?;
    save(c, &mut q)
}

/// Suppression douce : masque de toutes les listes, conserve en base.
pub fn delete(c: &Connection, id: i64, version: Option<i64>) -> Res {
    load_for_change(c, id, version)?;
    c.execute("update quotes set deleted_at = ?2, version = version + 1 where id = ?1", params![id, now()])?;
    Ok(Value::Null)
}

// ---- modeles : listes (article, quantite) transformees en devis aux prix du jour

fn template(c: &Connection, id: i64) -> Res {
    let (name, description) = c
        .query_row("select name, description from quote_templates where id = ?1 and deleted_at is null", [id], |r| Ok((r.get::<_, String>(0)?, r.get::<_, Option<String>>(1)?)))
        .optional()?
        .ok_or_else(|| not_found("Modele", id))?;
    let items = c
        .prepare_cached("select material_id, quantity from quote_template_items where template_id = ?1 order by id")?
        .query_map([id], |r| Ok(json!({ "materialId": r.get::<_, i64>(0)?, "quantity": num(dec(r, "quantity")?) })))?
        .collect::<Result<Vec<_>, _>>()?;
    Ok(json!({ "id": id, "name": name, "description": description, "items": items }))
}

pub fn list_templates(c: &Connection, q: &Query) -> Res {
    let mut page = List::new("select * from quote_templates")
        .and("deleted_at is ?", Some(rusqlite::types::Value::Null))
        .search(q, &["name"])
        .page(c, q, &[("id", "id"), ("name", "key(name)")], "key(name), id", |r| Ok(json!(r.get::<_, i64>("id")?)))?;
    for t in page["content"].as_array_mut().unwrap() {
        *t = template(c, t.as_i64().unwrap())?;
    }
    Ok(page)
}

pub fn create_template(c: &Connection, v: &Value) -> Res {
    let mut b = Body::new(v);
    let (name, description) = (b.required("name", 150), b.text("description", 255));
    let empty = vec![];
    let raw = b.get("items").and_then(Value::as_array).unwrap_or(&empty);
    if raw.is_empty() || raw.len() > 200 {
        b.error("items", "de 1 à 200 articles");
    }
    let mut items = vec![];
    for (i, item) in raw.iter().enumerate() {
        let mut ib = Body::nested(item, format!("items[{i}]."));
        items.push((ib.required_id("materialId"), ib.required_dec("quantity", "0.001", None, (12, 3))));
        b.absorb(ib);
    }
    b.check()?;
    c.execute("insert into quote_templates (name, description) values (?1, ?2)", params![name, description])?;
    let id = c.last_insert_rowid();
    for (material, quantity) in items {
        catalog::exists(c, "materials", "Materiau", material)?;
        c.execute("insert into quote_template_items (template_id, material_id, quantity) values (?1, ?2, ?3)", params![id, material, quantity.to_string()])?;
    }
    template(c, id)
}

/// Suppression douce ; le nom est libere en le suffixant.
pub fn delete_template(c: &Connection, id: i64) -> Res {
    template(c, id)?;
    c.execute("update quote_templates set deleted_at = ?2, name = name || ' [supprime #' || id || ']' where id = ?1", params![id, now()])?;
    Ok(Value::Null)
}

pub fn from_template(c: &Connection, cfg: &Config, id: i64, v: &Value) -> Res {
    let mut b = Body::new(v);
    let header = Header::read(&mut b);
    b.check()?;
    let t = template(c, id)?;
    let lines = t["items"].as_array().unwrap().iter().map(|i| line_request(&mut Body::new(i))).collect();
    insert(c, cfg, header, lines)
}
