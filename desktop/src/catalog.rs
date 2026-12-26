//! Referentiels et catalogue : categories, unites, conversions, fournisseurs, taxes, articles et leurs photos.
use crate::base::*;
use crate::pricing::Tax;
use rusqlite::{Connection, OptionalExtension, Row, params};
use rust_decimal::Decimal;
use serde_json::{Value, json};

pub fn exists(c: &Connection, table: &str, what: &str, id: i64) -> Res<()> {
    let found: bool = c.query_row(&format!("select exists (select 1 from {table} where id = ?1)"), [id], |r| r.get(0))?;
    if found { Ok(()) } else { Err(not_found(what, id)) }
}

pub fn delete(c: &Connection, table: &str, what: &str, id: i64) -> Res {
    exists(c, table, what, id)?;
    c.execute(&format!("delete from {table} where id = ?1"), [id])?;
    Ok(Value::Null)
}

// ---- categories

fn category(r: &Row) -> rusqlite::Result<Value> {
    Ok(json!({ "id": r.get::<_, i64>("id")?, "name": r.get::<_, String>("name")? }))
}
pub fn list_categories(c: &Connection, q: &Query) -> Res {
    List::new("select * from categories").search(q, &["name"]).page(c, q, &[("id", "id"), ("name", "key(name)")], "key(name), id", category)
}
/// `id` absent : creation.
pub fn save_category(c: &Connection, id: Option<i64>, v: &Value) -> Res {
    let mut b = Body::new(v);
    let name = b.required("name", 100);
    b.check()?;
    let id = match id {
        Some(id) => {
            exists(c, "categories", "Categorie", id)?;
            c.execute("update categories set name = ?2 where id = ?1", params![id, name])?;
            id
        }
        None => {
            c.execute("insert into categories (name) values (?1)", [name])?;
            c.last_insert_rowid()
        }
    };
    Ok(c.query_row("select * from categories where id = ?1", [id], category)?)
}

// ---- unites et conversions

fn unit(r: &Row) -> rusqlite::Result<Value> {
    Ok(json!({ "id": r.get::<_, i64>("id")?, "code": r.get::<_, String>("code")?, "name": r.get::<_, String>("name")? }))
}
pub fn list_units(c: &Connection, q: &Query) -> Res {
    List::new("select * from measure_units").search(q, &["code", "name"]).page(c, q, &[("id", "id"), ("code", "key(code)"), ("name", "key(name)")], "key(code), id", unit)
}
pub fn save_unit(c: &Connection, id: Option<i64>, v: &Value) -> Res {
    let mut b = Body::new(v);
    let (code, name) = (b.required("code", 20), b.required("name", 100));
    b.check()?;
    let id = match id {
        Some(id) => {
            exists(c, "measure_units", "Unite", id)?;
            c.execute("update measure_units set code = ?2, name = ?3 where id = ?1", params![id, code, name])?;
            id
        }
        None => {
            c.execute("insert into measure_units (code, name) values (?1, ?2)", params![code, name])?;
            c.last_insert_rowid()
        }
    };
    Ok(c.query_row("select * from measure_units where id = ?1", [id], unit)?)
}

fn conversion(r: &Row) -> rusqlite::Result<Value> {
    Ok(json!({ "id": r.get::<_, i64>("id")?, "fromUnitId": r.get::<_, i64>("from_unit_id")?, "toUnitId": r.get::<_, i64>("to_unit_id")?, "factor": num(dec(r, "factor")?) }))
}
pub fn list_conversions(c: &Connection, q: &Query) -> Res {
    List::new("select * from unit_conversions").page(c, q, &[("id", "id"), ("fromUnitId", "from_unit_id"), ("toUnitId", "to_unit_id")], "id", conversion)
}
pub fn create_conversion(c: &Connection, v: &Value) -> Res {
    let mut b = Body::new(v);
    let (from, to) = (b.required_id("fromUnitId"), b.required_id("toUnitId"));
    let factor = b.required_dec("factor", "0.000001", None, (12, 6));
    b.check()?;
    if from == to {
        return Err(rule("Les deux unites doivent differer"));
    }
    if direct_factor(c, to, from)?.is_some() {
        return Err(rule("Conversion inverse deja declaree : le sens inverse est deduit, ne pas le declarer deux fois"));
    }
    exists(c, "measure_units", "Unite", from)?;
    exists(c, "measure_units", "Unite", to)?;
    c.execute("insert into unit_conversions (from_unit_id, to_unit_id, factor) values (?1, ?2, ?3)", params![from, to, factor.to_string()])?;
    Ok(c.query_row("select * from unit_conversions where id = ?1", [c.last_insert_rowid()], conversion)?)
}
fn direct_factor(c: &Connection, from: i64, to: i64) -> rusqlite::Result<Option<Decimal>> {
    c.prepare_cached("select factor from unit_conversions where from_unit_id = ?1 and to_unit_id = ?2")?.query_row([from, to], |r| dec(r, "factor")).optional()
}
/// Nombre d'unites `to` dans une unite `from` ; vide si aucune conversion n'est declaree, dans un sens ou dans l'autre.
pub fn conversion_factor(c: &Connection, from: i64, to: i64) -> rusqlite::Result<Option<Decimal>> {
    if from == to {
        return Ok(Some(Decimal::ONE));
    }
    if let Some(f) = direct_factor(c, from, to)? {
        return Ok(Some(f));
    }
    Ok(direct_factor(c, to, from)?.map(|f| half_up(Decimal::ONE / f, 12)))
}

// ---- fournisseurs

fn supplier(r: &Row) -> rusqlite::Result<Value> {
    let text = |k: &str| r.get::<_, Option<String>>(k);
    Ok(json!({ "id": r.get::<_, i64>("id")?, "name": text("name")?, "phone": text("phone")?, "email": text("email")?, "address": text("address")? }))
}
pub fn list_suppliers(c: &Connection, q: &Query) -> Res {
    List::new("select * from suppliers").search(q, &["name"]).page(c, q, &[("id", "id"), ("name", "key(name)")], "key(name), id", supplier)
}
pub fn save_supplier(c: &Connection, id: Option<i64>, v: &Value) -> Res {
    let mut b = Body::new(v);
    let (name, phone, email, address) = (b.required("name", 150), b.text("phone", 50), b.text("email", 150), b.text("address", 255));
    if email.as_ref().is_some_and(|e| !e.is_empty() && !e.split_once('@').is_some_and(|(a, d)| !a.is_empty() && !d.is_empty() && !d.contains('@') && !e.contains(' '))) {
        b.error("email", "adresse e-mail invalide");
    }
    b.check()?;
    let id = match id {
        Some(id) => {
            exists(c, "suppliers", "Fournisseur", id)?;
            c.execute("update suppliers set name = ?2, phone = ?3, email = ?4, address = ?5 where id = ?1", params![id, name, phone, email, address])?;
            id
        }
        None => {
            c.execute("insert into suppliers (name, phone, email, address) values (?1, ?2, ?3, ?4)", params![name, phone, email, address])?;
            c.last_insert_rowid()
        }
    };
    Ok(c.query_row("select * from suppliers where id = ?1", [id], supplier)?)
}

// ---- taxes : aucun taux par defaut ; un taux est cree, puis valide avant tout usage

fn tax_rate(r: &Row) -> rusqlite::Result<Value> {
    Ok(json!({
        "id": r.get::<_, i64>("id")?, "code": r.get::<_, String>("code")?, "label": r.get::<_, String>("label")?, "ratePercent": num(dec(r, "rate_percent")?),
        "validated": r.get::<_, bool>("validated")?, "validatedAt": r.get::<_, Option<String>>("validated_at")?,
    }))
}
fn find_tax(c: &Connection, code: &str) -> Res {
    c.query_row("select * from tax_rates where code = ?1", [code], tax_rate).optional()?.ok_or_else(|| not_found("Taux fiscal", code))
}
pub fn list_taxes(c: &Connection, q: &Query) -> Res {
    List::new("select * from tax_rates")
        .search(q, &["code", "label"])
        .page(c, q, &[("id", "id"), ("code", "key(code)"), ("ratePercent", "cast(rate_percent as real)")], "key(code), id", tax_rate)
}
pub fn create_tax(c: &Connection, v: &Value) -> Res {
    let mut b = Body::new(v);
    let (code, label) = (b.required("code", 30), b.required("label", 100));
    if !code.chars().all(|ch| ch.is_ascii_alphanumeric() || ch == '_' || ch == '-') {
        b.error("code", "lettres, chiffres, _ et - seulement");
    }
    let rate = b.required_dec("ratePercent", "0", Some(100), (3, 2));
    b.check()?;
    c.execute("insert into tax_rates (code, label, rate_percent) values (?1, ?2, ?3)", params![code, label, half_up(rate, 2).to_string()])?;
    find_tax(c, &code)
}
pub fn validate_tax(c: &Connection, code: &str) -> Res {
    find_tax(c, code)?;
    c.execute("update tax_rates set validated = 1, validated_at = ?2 where code = ?1 and validated = 0", params![code, now()])?;
    find_tax(c, code)
}
/// Taux utilisable dans un devis : existant et valide. Code absent ou vide = aucune taxe.
pub fn applicable_tax(c: &Connection, code: Option<&str>) -> Res<Option<Tax>> {
    let Some(code) = code.filter(|s| !s.trim().is_empty()) else { return Ok(None) };
    if find_tax(c, code)?["validated"] != true {
        return Err(rule(format!("Taux fiscal non valide : {code}")));
    }
    Ok(Some(c.query_row("select * from tax_rates where code = ?1", [code], |r| Ok(Tax { code: r.get("code")?, label: r.get("label")?, rate: dec(r, "rate_percent")? }))?))
}

// ---- articles

pub struct Material {
    pub id: i64,
    pub reference: String,
    pub name: String,
    pub unit_id: i64,
    pub unit_code: String,
    pub characteristics: Option<String>,
    pub characteristics_required: bool,
    pub active: bool,
    pub unit_price: Option<Decimal>,
    pub price_updated_on: Option<chrono::NaiveDate>,
}

const MATERIALS: &str = "select * from (select m.*, c.name as category_name, u.code as unit_code,
    exists (select 1 from material_images i where i.material_id = m.id) as has_image
    from materials m join categories c on c.id = m.category_id join measure_units u on u.id = m.unit_id)";

fn material(r: &Row) -> rusqlite::Result<Value> {
    Ok(json!({
        "id": r.get::<_, i64>("id")?, "reference": r.get::<_, String>("reference")?, "name": r.get::<_, String>("name")?,
        "categoryId": r.get::<_, i64>("category_id")?, "categoryName": r.get::<_, String>("category_name")?,
        "unitId": r.get::<_, i64>("unit_id")?, "unitCode": r.get::<_, String>("unit_code")?,
        "characteristics": r.get::<_, Option<String>>("characteristics")?, "characteristicsRequired": r.get::<_, bool>("characteristics_required")?,
        "active": r.get::<_, bool>("active")?, "unitPrice": opt_num(opt_dec(r, "unit_price")?),
        "priceUpdatedOn": r.get::<_, Option<String>>("price_updated_on")?, "hasImage": r.get::<_, bool>("has_image")?,
    }))
}
pub fn get_material(c: &Connection, id: i64) -> Res {
    c.query_row(&format!("{MATERIALS} where id = ?1"), [id], material).optional()?.ok_or_else(|| not_found("Materiau", id))
}
pub fn find_material(c: &Connection, id: i64) -> Res<Material> {
    c.prepare_cached("select m.*, u.code as unit_code from materials m join measure_units u on u.id = m.unit_id where m.id = ?1")?
        .query_row([id], |r| {
            Ok(Material {
                id, reference: r.get("reference")?, name: r.get("name")?, unit_id: r.get("unit_id")?, unit_code: r.get("unit_code")?,
                characteristics: r.get("characteristics")?, characteristics_required: r.get("characteristics_required")?, active: r.get("active")?,
                unit_price: opt_dec(r, "unit_price")?, price_updated_on: opt_date(r, "price_updated_on")?,
            })
        })
        .optional()?
        .ok_or_else(|| not_found("Materiau", id))
}
pub fn list_materials(c: &Connection, q: &Query) -> Res {
    List::new(MATERIALS)
        .and("category_id = ?", q.int("categoryId")?)
        .and("active = ?", q.get("active").map(|a| (a == "true") as i64))
        .search(q, &["name", "reference"])
        .page(c, q, &[("id", "id"), ("reference", "key(reference)"), ("name", "key(name)"), ("active", "active")], "key(name), id", material)
}
/// La date de mise a jour ne bouge que si le prix change vraiment.
fn change_price(c: &Connection, id: i64, price: Option<Decimal>) -> Res<()> {
    if let Some(p) = price.filter(|p| find_material(c, id).is_ok_and(|m| m.unit_price != Some(*p))) {
        c.execute("update materials set unit_price = ?2, price_updated_on = ?3 where id = ?1", params![id, half_up(p, 2).to_string(), today().to_string()])?;
    }
    Ok(())
}
pub fn save_material(c: &Connection, id: Option<i64>, v: &Value) -> Res {
    let mut b = Body::new(v);
    let (reference, name) = (b.required("reference", 50), b.required("name", 200));
    let (category, unit) = (b.required_id("categoryId"), b.required_id("unitId"));
    let characteristics = b.text("characteristics", 255);
    let (required, active) = (b.flag("characteristicsRequired"), b.flag("active"));
    let price = b.dec("unitPrice", "0", None, (13, 2));
    b.check()?;
    if let Some(id) = id {
        exists(c, "materials", "Materiau", id)?;
    }
    exists(c, "categories", "Categorie", category)?;
    exists(c, "measure_units", "Unite", unit)?;
    let id = match id {
        Some(id) => {
            c.execute(
                "update materials set reference = ?2, name = ?3, category_id = ?4, unit_id = ?5, characteristics = ?6,
                 characteristics_required = coalesce(?7, characteristics_required), active = coalesce(?8, active) where id = ?1",
                params![id, reference, name, category, unit, characteristics, required, active],
            )?;
            id
        }
        None => {
            c.execute(
                "insert into materials (reference, name, category_id, unit_id, characteristics, characteristics_required, active) values (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
                params![reference, name, category, unit, characteristics, required.unwrap_or(false), active.unwrap_or(true)],
            )?;
            c.last_insert_rowid()
        }
    };
    change_price(c, id, price)?;
    get_material(c, id)
}

/// Article saisi dans un devis : retrouve par son identifiant ou son nom (casse ignoree), sinon cree ; puis son prix est mis a jour.
pub fn quick_material(c: &Connection, v: &Value) -> Res {
    let mut b = Body::new(v);
    let (name, unit) = (b.required("name", 200), b.required("unit", 20));
    let price = b.required_dec("unitPrice", "0", None, (13, 2));
    let (category, id) = (b.text("category", 100), b.id("materialId"));
    b.check()?;
    let (name, unit) = (name.trim(), unit.trim());
    let by_name = |table: &str, column: &str, value: &str, order: &str| {
        c.query_row(&format!("select id from {table} where lower({column}) = ?1 order by {order} limit 1"), [value.to_lowercase()], |r| r.get::<_, i64>(0)).optional()
    };
    let known = match id {
        Some(id) => Some(id),
        None => by_name("materials", "name", name, "active desc, id")?, // un homonyme desactive ne doit pas bloquer la saisie
    };
    let id = match known {
        Some(id) => {
            let m = find_material(c, id)?;
            if !m.active {
                return Err(rule(format!("L'article « {} » est désactivé : réactivez-le dans Matériaux", m.name)));
            }
            // un prix par sac ne doit jamais devenir un prix par kg : l'unite de l'article existant fait foi
            if m.unit_code.to_lowercase() != unit.to_lowercase() {
                return Err(rule(format!("L'article « {} » existe en unité « {} » : gardez cette unité", m.name, m.unit_code)));
            }
            id
        }
        None => {
            let category = category.as_deref().map(str::trim).filter(|s| !s.is_empty()).unwrap_or("Divers");
            let category_id = match by_name("categories", "name", category, "id")? {
                Some(id) => id,
                None => {
                    c.execute("insert into categories (name) values (?1)", [category])?;
                    c.last_insert_rowid()
                }
            };
            let unit_id = match by_name("measure_units", "code", unit, "id")? {
                Some(id) => id,
                None => {
                    c.execute("insert into measure_units (code, name) values (?1, ?1)", [unit])?;
                    c.last_insert_rowid()
                }
            };
            c.execute("insert into materials (reference, name, category_id, unit_id) values ('ART-' || hex(randomblob(4)), ?1, ?2, ?3)", params![name, category_id, unit_id])?;
            c.last_insert_rowid()
        }
    };
    change_price(c, id, Some(price))?;
    get_material(c, id)
}

pub fn clear_price(c: &Connection, id: i64) -> Res {
    exists(c, "materials", "Materiau", id)?;
    c.execute("update materials set unit_price = null, price_updated_on = null where id = ?1", [id])?;
    get_material(c, id)
}

pub fn save_image(c: &Connection, id: i64, content_type: &str, data: &[u8]) -> Res {
    exists(c, "materials", "Materiau", id)?;
    let kind = content_type.split(';').next().unwrap().trim().to_lowercase();
    // signature du fichier, pas seulement l'etiquette envoyee
    let genuine = match kind.as_str() {
        "image/png" => data.starts_with(b"\x89PNG"),
        "image/jpeg" => data.starts_with(b"\xff\xd8"),
        "image/webp" => data.starts_with(b"RIFF") && data.get(8..12) == Some(b"WEBP"),
        _ => return Err(rule("Image attendue : jpeg, png ou webp")),
    };
    if data.is_empty() || data.len() > 5 * 1024 * 1024 {
        return Err(rule("Image vide ou superieure a 5 Mo"));
    }
    if !genuine {
        return Err(rule(format!("Le fichier n'est pas une image {kind}")));
    }
    c.execute("insert or replace into material_images (material_id, content_type, data) values (?1, ?2, ?3)", params![id, kind, data])?;
    Ok(Value::Null)
}
pub fn image(c: &Connection, id: i64) -> Res<(String, Vec<u8>)> {
    c.query_row("select content_type, data from material_images where material_id = ?1", [id], |r| Ok((r.get(0)?, r.get(1)?)))
        .optional()?
        .ok_or_else(|| not_found("Image du materiau", id))
}
