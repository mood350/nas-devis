//! Routeur : memes chemins et memes reponses que l'API Java, appeles directement par la fenetre (aucun port reseau).
use crate::base::*;
use crate::config::Config;
use crate::{catalog, pricing, quotes};
use rusqlite::{Connection, TransactionBehavior};
use serde_json::{Value, json};

pub struct App {
    pub db: Connection,
    pub config: Config,
}

pub struct Reply {
    pub status: u16,
    pub content_type: String,
    pub body: Vec<u8>,
}

fn id(s: &str) -> Res<i64> {
    s.parse().map_err(|_| bad_request("Identifiant invalide"))
}

/// `target` : chemin apres /api, avec ses parametres. Une ecriture est tout ou rien.
pub fn handle(app: &mut App, method: &str, target: &str, content_type: &str, body: &[u8]) -> Reply {
    let (path, query) = target.split_once('?').unwrap_or((target, ""));
    let segments: Vec<&str> = path.split('/').filter(|s| !s.is_empty()).collect();
    if let ("GET", ["materials", m, "image"]) = (method, segments.as_slice()) {
        return match id(m).and_then(|m| catalog::image(&app.db, m)) {
            Ok((content_type, body)) => Reply { status: 200, content_type, body },
            Err(e) => reply(Err(e)),
        };
    }
    let result = (|| {
        if method == "GET" {
            return route(&app.db, &app.config, method, &segments, query, content_type, body);
        }
        // sans `commit` (erreur), la transaction est annulee
        let tx = app.db.transaction_with_behavior(TransactionBehavior::Immediate)?;
        let done = route(&tx, &app.config, method, &segments, query, content_type, body)?;
        tx.commit()?;
        Ok(done)
    })();
    reply(result)
}

fn reply(result: Res<(u16, Value)>) -> Reply {
    let (status, v) = result.unwrap_or_else(|Fail(status, mut v)| {
        v["status"] = json!(status);
        (status, v)
    });
    let body = if v.is_null() { vec![] } else { v.to_string().into_bytes() };
    Reply { status, content_type: "application/json".into(), body }
}

fn route(c: &Connection, cfg: &Config, method: &str, segments: &[&str], query: &str, content_type: &str, raw: &[u8]) -> Res<(u16, Value)> {
    let q = &Query::parse(query);
    let ok = |v: Value| Ok((200, v));
    let created = |v: Value| Ok((201, v));
    let gone = |_: Value| Ok((204, Value::Null));
    if let ("PUT", ["materials", m, "image"]) = (method, segments) {
        return gone(catalog::save_image(c, id(m)?, content_type, raw)?);
    }
    let body = &if raw.is_empty() { Value::Null } else { serde_json::from_slice(raw).map_err(|_| bad_request("Requete illisible"))? };
    let version = q.int("version")?;
    match (method, segments) {
        ("GET", ["categories"]) => ok(catalog::list_categories(c, q)?),
        ("POST", ["categories"]) => created(catalog::save_category(c, None, body)?),
        ("PUT", ["categories", x]) => ok(catalog::save_category(c, Some(id(x)?), body)?),
        ("DELETE", ["categories", x]) => gone(catalog::delete(c, "categories", "Categorie", id(x)?)?),
        ("GET", ["units"]) => ok(catalog::list_units(c, q)?),
        ("POST", ["units"]) => created(catalog::save_unit(c, None, body)?),
        ("PUT", ["units", x]) => ok(catalog::save_unit(c, Some(id(x)?), body)?),
        ("DELETE", ["units", x]) => gone(catalog::delete(c, "measure_units", "Unite", id(x)?)?),
        ("GET", ["unit-conversions"]) => ok(catalog::list_conversions(c, q)?),
        ("POST", ["unit-conversions"]) => created(catalog::create_conversion(c, body)?),
        ("DELETE", ["unit-conversions", x]) => gone(catalog::delete(c, "unit_conversions", "Conversion", id(x)?)?),
        ("GET", ["suppliers"]) => ok(catalog::list_suppliers(c, q)?),
        ("POST", ["suppliers"]) => created(catalog::save_supplier(c, None, body)?),
        ("PUT", ["suppliers", x]) => ok(catalog::save_supplier(c, Some(id(x)?), body)?),
        ("DELETE", ["suppliers", x]) => gone(catalog::delete(c, "suppliers", "Fournisseur", id(x)?)?),
        ("GET", ["tax-rates"]) => ok(catalog::list_taxes(c, q)?),
        ("POST", ["tax-rates"]) => created(catalog::create_tax(c, body)?),
        ("POST", ["tax-rates", code, "validate"]) => ok(catalog::validate_tax(c, code)?),
        ("GET", ["materials"]) => ok(catalog::list_materials(c, q)?),
        ("POST", ["materials"]) => created(catalog::save_material(c, None, body)?),
        ("POST", ["materials", "quick"]) => ok(catalog::quick_material(c, body)?),
        ("GET", ["materials", x]) => ok(catalog::get_material(c, id(x)?)?),
        ("PUT", ["materials", x]) => ok(catalog::save_material(c, Some(id(x)?), body)?),
        ("DELETE", ["materials", x, "price"]) => ok(catalog::clear_price(c, id(x)?)?),
        ("GET", ["materials", x, "prices"]) => ok(pricing::list_observations(c, q, Some(id(x)?))?),
        ("GET", ["materials", x, "price-resolution"]) => ok(pricing::resolution(c, cfg, id(x)?, q)?),
        ("GET", ["price-observations"]) => ok(pricing::list_observations(c, q, None)?),
        ("POST", ["price-observations"]) => created(pricing::create_observation(c, body)?),
        ("POST", ["price-observations", x, "validate"]) => ok(pricing::decide(c, id(x)?, "VALIDATED")?),
        ("POST", ["price-observations", x, "reject"]) => ok(pricing::decide(c, id(x)?, "REJECTED")?),
        ("GET", ["quote-templates"]) => ok(quotes::list_templates(c, q)?),
        ("POST", ["quote-templates"]) => created(quotes::create_template(c, body)?),
        ("DELETE", ["quote-templates", x]) => gone(quotes::delete_template(c, id(x)?)?),
        ("POST", ["quote-templates", x, "quotes"]) => created(quotes::from_template(c, cfg, id(x)?, body)?),
        ("GET", ["quotes"]) => ok(quotes::list(c, q)?),
        ("POST", ["quotes"]) => created(quotes::create(c, cfg, body)?),
        ("GET", ["quotes", x]) => ok(quotes::get(c, id(x)?)?),
        ("PUT", ["quotes", x]) => ok(quotes::update_header(c, cfg, id(x)?, body, version)?),
        ("DELETE", ["quotes", x]) => gone(quotes::delete(c, id(x)?, version)?),
        ("POST", ["quotes", x, "lines"]) => created(quotes::add_line(c, cfg, id(x)?, body, q.get("defaultTaxCode"), version)?),
        ("PUT", ["quotes", x, "lines", l]) => ok(quotes::change_line(c, id(x)?, id(l)?, body, version)?),
        ("DELETE", ["quotes", x, "lines", l]) => ok(quotes::remove_line(c, id(x)?, id(l)?, version)?),
        ("POST", ["quotes", x, "reprice"]) => ok(quotes::reprice(c, cfg, id(x)?, version)?),
        ("POST", ["quotes", x, "issue"]) => ok(quotes::issue(c, cfg, id(x)?, version)?),
        // l'envoi par e-mail reste dans l'application Java : l'ecran masque le bouton
        ("GET", ["email-status"]) => ok(json!({ "enabled": false })),
        _ => Err(Fail(404, json!({ "detail": "Introuvable" }))),
    }
}

#[cfg(test)]
mod tests;
