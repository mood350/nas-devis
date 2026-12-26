//! Calcul d'un devis, releves de prix et choix du prix (mediane des releves valides). Aucun prix n'est jamais invente.
use crate::base::*;
use crate::catalog;
use crate::config::Config;
use chrono::NaiveDate;
use rusqlite::{Connection, OptionalExtension, Row, params};
use rust_decimal::Decimal;
use serde_json::{Value, json};

#[derive(Clone, Default, PartialEq, Debug)]
pub struct Tax {
    pub code: String,
    pub label: String,
    pub rate: Decimal,
}

pub struct TaxRow {
    pub tax: Tax,
    pub base: Decimal,
    pub amount: Decimal,
}

pub struct Totals {
    pub subtotal: Decimal,
    pub discount: Decimal,
    pub net: Decimal,
    pub taxes: Vec<TaxRow>,
    pub tax_total: Decimal,
    pub total: Decimal,
}

fn checked(d: Decimal) -> Res<Decimal> {
    if d.abs() >= Decimal::from(10_000_000_000_000_i64) {
        return Err(rule("Montant trop eleve (maximum 9 999 999 999 999,99)"));
    }
    Ok(d)
}

pub fn line_total(quantity: Decimal, price: Decimal) -> Res<Decimal> {
    checked(half_up(quantity * price, 2))
}

pub fn percent(base: Decimal, pct: Decimal) -> Decimal {
    half_up(base * pct / Decimal::ONE_HUNDRED, 2)
}

/// Remise par groupe fiscal AVANT taxe ; transport ajoute apres remise (jamais remise) ; puis taxe de chaque groupe.
pub fn totals<'a>(lines: impl Iterator<Item = (Decimal, Option<&'a Tax>)>, discount_percent: Decimal, transport: Decimal, transport_tax: Option<&Tax>) -> Res<Totals> {
    struct Group {
        tax: Option<Tax>,
        lines: Decimal,
        transport: Decimal,
    }
    let mut groups: Vec<Group> = vec![];
    // le taux fait partie de la cle : deux taux figes differents sous un meme code ne s'ecrasent jamais
    fn group<'g>(groups: &'g mut Vec<Group>, tax: Option<&Tax>) -> &'g mut Group {
        let same = |g: &Group| g.tax.as_ref().map(|t| (&t.code, t.rate)) == tax.map(|t| (&t.code, t.rate));
        let i = groups.iter().position(same).unwrap_or_else(|| {
            groups.push(Group { tax: tax.cloned(), lines: Decimal::ZERO, transport: Decimal::ZERO });
            groups.len() - 1
        });
        &mut groups[i]
    }
    for (amount, tax) in lines {
        group(&mut groups, tax).lines += amount;
    }
    if transport > Decimal::ZERO {
        group(&mut groups, transport_tax).transport = half_up(transport, 2);
    }
    let zero = Decimal::new(0, 2);
    let mut t = Totals { subtotal: zero, discount: zero, net: zero, taxes: vec![], tax_total: zero, total: zero };
    for g in groups {
        let discount = percent(g.lines, discount_percent);
        let base = g.lines - discount + g.transport;
        t.subtotal += g.lines;
        t.discount += discount;
        t.net += base;
        if let Some(tax) = g.tax {
            let amount = percent(base, tax.rate);
            t.tax_total += amount;
            t.taxes.push(TaxRow { tax, base, amount });
        }
    }
    t.total = t.net + t.tax_total;
    for d in [t.subtotal, t.net, t.tax_total, t.total] {
        checked(d)?;
    }
    Ok(t)
}

struct Candidate {
    id: i64,
    supplier: Option<i64>,
    locality_key: String,
    characteristics_key: String,
    observed_on: NaiveDate,
    status: String,
    demo: bool,
    /// Prix par unite du materiau ; vide si l'unite de vente n'est pas convertible.
    price: Option<Decimal>,
}

pub struct Resolution {
    pub status: &'static str,
    pub price: Option<Decimal>,
    pub confidence: Option<&'static str>,
    pub explanation: String,
    pub oldest: Option<NaiveDate>,
    used: Vec<i64>,
    observations: usize,
    suppliers: usize,
    excluded: Vec<(i64, &'static str)>,
}

impl Resolution {
    pub fn json(&self) -> Value {
        json!({
            "status": self.status, "price": opt_num(self.price), "confidence": self.confidence,
            "observationsUsed": self.observations, "distinctSuppliers": self.suppliers, "demo": false, "usedObservationIds": self.used,
            "excluded": self.excluded.iter().map(|(id, reason)| json!({ "observationId": id, "reason": reason })).collect::<Vec<_>>(),
            "explanation": self.explanation, "oldestObservation": self.oldest.map(|d| d.to_string()),
        })
    }
}

/// Selection pure : ecarte les releves incompatibles (avec la raison), prend la mediane, juge la confiance.
fn select(characteristics_key: &str, locality_key: &str, as_of: NaiveDate, candidates: Vec<Candidate>, cfg: &Config) -> Resolution {
    let mut excluded = vec![];
    let mut kept: Vec<(Candidate, Decimal)> = vec![];
    for c in candidates {
        let reason = if c.status != "VALIDATED" {
            "NOT_VALIDATED"
        } else if c.demo {
            "DEMO_EXCLUDED"
        } else if c.observed_on > as_of {
            "FUTURE_DATE"
        } else if cfg.require_same_locality && c.locality_key != locality_key {
            "LOCALITY_MISMATCH"
        } else if c.characteristics_key != characteristics_key {
            "CHARACTERISTICS_MISMATCH"
        } else if c.price.is_none() {
            "UNIT_INCOMPATIBLE"
        } else if (as_of - c.observed_on).num_days() > cfg.max_observation_age_days {
            "STALE"
        } else {
            let price = c.price.unwrap();
            kept.push((c, price));
            continue;
        };
        excluded.push((c.id, reason));
    }
    let n = kept.len();
    if n == 0 || n < cfg.min_observations {
        let explanation = format!("Observations valides insuffisantes : {n} retenue(s), {} requise(s), {} exclue(s).", cfg.min_observations, excluded.len());
        return Resolution { status: "PRICE_UNAVAILABLE", price: None, confidence: None, explanation, oldest: None, used: vec![], observations: n, suppliers: 0, excluded };
    }
    let mut prices: Vec<Decimal> = kept.iter().map(|k| k.1).collect();
    prices.sort();
    let median = half_up(if n % 2 == 1 { prices[n / 2] } else { half_up((prices[n / 2 - 1] + prices[n / 2]) / Decimal::TWO, 4) }, 2);
    let mut suppliers: Vec<i64> = kept.iter().filter_map(|k| k.0.supplier).collect();
    suppliers.sort();
    suppliers.dedup();
    let suppliers = suppliers.len();
    let spread = if median.is_zero() { Decimal::ZERO } else { half_up((prices[n - 1] - prices[0]) * Decimal::ONE_HUNDRED / median, 1) };
    // un seul fournisseur = une seule source
    let confidence = match (n, suppliers) {
        (3.., 2..) if spread <= Decimal::from(25) => "HIGH",
        (2.., 2..) => "MEDIUM",
        _ => "LOW",
    };
    let oldest = kept.iter().map(|k| k.0.observed_on).min().unwrap();
    let newest = kept.iter().map(|k| k.0.observed_on).max().unwrap();
    let explanation = format!("Mediane de {n} observation(s) validee(s) du {oldest} au {newest}, {suppliers} fournisseur(s), ecart min/max {spread} %, confiance {confidence}.");
    Resolution {
        status: "OK", price: Some(median), confidence: Some(confidence), explanation, oldest: Some(oldest),
        used: kept.iter().map(|k| k.0.id).collect(), observations: n, suppliers, excluded,
    }
}

/// Prix retenu pour un materiau a une localite et une date ; un seul type de source, jamais melange.
pub fn resolve(c: &Connection, cfg: &Config, material: &catalog::Material, locality: &str, as_of: NaiveDate, source: &str) -> Res<Resolution> {
    let characteristics_key = text_key(material.characteristics.as_deref().unwrap_or_default());
    if material.characteristics_required && characteristics_key.is_empty() {
        let explanation = "Materiau insuffisamment specifie : caracteristiques obligatoires non renseignees, aucun prix calcule.".into();
        return Ok(Resolution { status: "MATERIAL_UNDERSPECIFIED", price: None, confidence: None, explanation, oldest: None, used: vec![], observations: 0, suppliers: 0, excluded: vec![] });
    }
    let key = text_key(locality);
    let read = |r: &Row| {
        let factor = catalog::conversion_factor(c, r.get("sale_unit_id")?, material.unit_id)?;
        let price = dec(r, "unit_price")?;
        Ok(Candidate {
            id: r.get("id")?, supplier: r.get("supplier_id")?, locality_key: r.get("locality_key")?, characteristics_key: r.get("characteristics_key")?,
            observed_on: opt_date(r, "observed_on")?.unwrap(), status: r.get("status")?, demo: r.get("demo")?,
            price: factor.map(|f| half_up(price / f, 4)),
        })
    };
    // les filtres passent avant la limite : des releves recents d'autres villes ne masquent jamais les bons
    let mut found: Vec<Candidate> = c
        .prepare_cached(
            "select * from price_observations where material_id = ?1 and source_type = ?2 and status = 'VALIDATED' and observed_on between ?3 and ?4
             and characteristics_key = ?5 and (?6 or locality_key = ?7) order by observed_on desc, id desc limit 200",
        )?
        .query_map(
            params![material.id, source, (as_of - chrono::Duration::days(cfg.max_observation_age_days)).to_string(), as_of.to_string(), characteristics_key, !cfg.require_same_locality, key],
            read,
        )?
        .collect::<Result<_, _>>()?;
    // echantillon recent, tous statuts : seulement pour expliquer les exclusions
    let recent: Vec<Candidate> = c
        .prepare_cached("select * from price_observations where material_id = ?1 and source_type = ?2 order by observed_on desc, id desc limit 20")?
        .query_map(params![material.id, source], read)?
        .collect::<Result<_, _>>()?;
    for r in recent {
        if found.iter().all(|f| f.id != r.id) {
            found.push(r);
        }
    }
    Ok(select(&characteristics_key, &key, as_of, found, cfg))
}

pub fn resolution(c: &Connection, cfg: &Config, material: i64, q: &Query) -> Res {
    let m = catalog::find_material(c, material)?;
    let locality = q.get("locality").ok_or_else(|| bad_request("Parametre obligatoire : locality"))?;
    let date = match q.get("date") {
        Some(d) => d.parse().map_err(|_| bad_request("Date invalide"))?,
        None => today(),
    };
    Ok(resolve(c, cfg, &m, locality, date, source_type(q.get("sourceType"))?)?.json())
}

fn source_type(s: Option<&str>) -> Res<&'static str> {
    match s {
        None | Some("COMMERCIAL") => Ok("COMMERCIAL"),
        Some("ADMINISTRATIVE_REFERENCE") => Ok("ADMINISTRATIVE_REFERENCE"),
        Some(_) => Err(bad_request("Type de source inconnu")),
    }
}

fn observation(r: &Row) -> rusqlite::Result<Value> {
    Ok(json!({
        "id": r.get::<_, i64>("id")?, "materialId": r.get::<_, i64>("material_id")?, "supplierId": r.get::<_, Option<i64>>("supplier_id")?,
        "locality": r.get::<_, String>("locality")?, "saleUnitId": r.get::<_, i64>("sale_unit_id")?, "unitPrice": num(dec(r, "unit_price")?),
        "observedOn": r.get::<_, String>("observed_on")?, "sourceType": r.get::<_, String>("source_type")?, "status": r.get::<_, String>("status")?,
        "demo": r.get::<_, bool>("demo")?, "characteristics": r.get::<_, Option<String>>("characteristics")?,
        "sourceReference": r.get::<_, Option<String>>("source_reference")?, "createdAt": r.get::<_, String>("created_at")?,
        "validatedAt": r.get::<_, Option<String>>("validated_at")?,
    }))
}

fn get_observation(c: &Connection, id: i64) -> Res {
    c.query_row("select * from price_observations where id = ?1", [id], observation).optional()?.ok_or_else(|| not_found("Observation de prix", id))
}

pub fn list_observations(c: &Connection, q: &Query, material: Option<i64>) -> Res {
    List::new("select * from price_observations")
        .and("material_id = ?", material.or(q.int("materialId")?))
        .and("supplier_id = ?", q.int("supplierId")?)
        .and("status = ?", q.get("status").map(str::to_owned))
        .and("source_type = ?", q.get("sourceType").map(str::to_owned))
        .and("locality_key = ?", q.get("locality").map(text_key))
        .search(q, &["source_reference"])
        .page(
            c, q,
            &[("id", "id"), ("observedOn", "observed_on"), ("unitPrice", "cast(unit_price as real)"), ("createdAt", "created_at")],
            "observed_on desc, id desc",
            observation,
        )
}

pub fn create_observation(c: &Connection, v: &Value) -> Res {
    let mut b = Body::new(v);
    let (material, supplier) = (b.required_id("materialId"), b.id("supplierId"));
    let (locality, sale_unit) = (b.required("locality", 100), b.id("saleUnitId"));
    let price = b.required_dec("unitPrice", "0", None, (13, 2));
    let (characteristics, reference) = (b.text("characteristics", 255), b.text("sourceReference", 255));
    let observed_on = match b.text("observedOn", 10).map(|s| s.parse::<NaiveDate>()) {
        None => today(),
        Some(Ok(d)) => d,
        Some(Err(_)) => {
            b.error("observedOn", "date attendue");
            today()
        }
    };
    let source = b.text("sourceType", 30);
    b.check()?;
    let source = source_type(source.as_deref())?;
    let m = catalog::find_material(c, material)?;
    if source == "COMMERCIAL" && supplier.is_none() {
        return Err(rule("Une observation commerciale doit identifier son fournisseur"));
    }
    if let Some(s) = supplier {
        catalog::exists(c, "suppliers", "Fournisseur", s)?;
    }
    if observed_on > today() {
        return Err(rule("Date d'observation dans le futur"));
    }
    let sale_unit = sale_unit.unwrap_or(m.unit_id);
    if catalog::conversion_factor(c, sale_unit, m.unit_id)?.is_none() {
        return Err(rule("Aucune conversion declaree entre l'unite de vente et l'unite du materiau"));
    }
    c.execute(
        "insert into price_observations (material_id, supplier_id, locality, sale_unit_id, unit_price, observed_on, source_type, characteristics,
         source_reference, created_at, locality_key, characteristics_key) values (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)",
        params![material, supplier, locality.trim(), sale_unit, price.to_string(), observed_on.to_string(), source, characteristics, reference, now(),
            text_key(&locality), text_key(characteristics.as_deref().unwrap_or_default())],
    )?;
    get_observation(c, c.last_insert_rowid())
}

/// PENDING -> VALIDATED ou REJECTED, une seule fois : un releve n'est jamais modifie autrement.
pub fn decide(c: &Connection, id: i64, status: &str) -> Res {
    let current = get_observation(c, id)?;
    if current["status"] != "PENDING" {
        return Err(rule(format!("Observation deja traitee : {}", current["status"].as_str().unwrap())));
    }
    c.execute("update price_observations set status = ?2, validated_at = ?3 where id = ?1", params![id, status, now()])?;
    get_observation(c, id)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn d(s: &str) -> Decimal {
        s.parse().unwrap()
    }

    #[test]
    fn discount_before_tax_and_transport_never_discounted() {
        let vat = Tax { code: "TVA".into(), label: "TVA".into(), rate: d("18") };
        let t = totals([(d("100000"), Some(&vat)), (d("50000"), None)].into_iter(), d("10"), d("20000"), Some(&vat)).unwrap();
        assert_eq!((t.subtotal, t.discount, t.net), (d("150000"), d("15000"), d("155000")));
        assert_eq!((t.taxes[0].base, t.tax_total, t.total), (d("110000"), d("19800"), d("174800")));
    }

    #[test]
    fn same_code_with_two_frozen_rates_stays_apart() {
        let (a, b) = (Tax { code: "T".into(), label: "T".into(), rate: d("10") }, Tax { code: "T".into(), label: "T".into(), rate: d("18") });
        let t = totals([(d("100"), Some(&a)), (d("100"), Some(&b))].into_iter(), d("0"), d("0"), None).unwrap();
        assert_eq!((t.taxes.len(), t.tax_total), (2, d("28")));
    }

    #[test]
    fn amounts_round_half_up_and_are_bounded() {
        assert_eq!(line_total(d("0.333"), d("0.05")).unwrap(), d("0.02"));
        assert_eq!(line_total(d("999999999999.999"), d("9999999999999.99")).unwrap_err().0, 422);
    }
}
