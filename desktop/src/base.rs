//! Socle commun : base SQLite, erreurs, lecture validee des corps JSON, listes paginees.
use chrono::{Local, NaiveDate};
use rusqlite::functions::FunctionFlags;
use rusqlite::types::Value as Sql;
use rusqlite::{Connection, Row};
use rust_decimal::{Decimal, RoundingStrategy};
use serde_json::{Map, Value, json};
use std::collections::HashMap;
use std::path::Path;
use unicode_normalization::UnicodeNormalization;
use unicode_normalization::char::is_combining_mark;

/// Statut HTTP + corps JSON : l'interface web attend les memes erreurs que celles de l'API Java.
#[derive(Debug)]
pub struct Fail(pub u16, pub Value);
pub type Res<T = Value> = Result<T, Fail>;

pub fn rule(message: impl Into<String>) -> Fail {
    Fail(422, json!({ "detail": message.into() }))
}
pub fn not_found(what: &str, id: impl std::fmt::Display) -> Fail {
    Fail(404, json!({ "detail": format!("{what} introuvable : {id}") }))
}
pub fn bad_request(message: impl Into<String>) -> Fail {
    Fail(400, json!({ "detail": message.into() }))
}
pub fn conflict() -> Fail {
    Fail(409, json!({ "detail": "Conflit : doublon, ressource referencee ou modification concurrente" }))
}
impl From<rusqlite::Error> for Fail {
    fn from(e: rusqlite::Error) -> Self {
        match e.sqlite_error_code() {
            Some(rusqlite::ErrorCode::ConstraintViolation) => conflict(),
            _ => Fail(500, json!({ "detail": format!("Erreur de la base de donnees : {e}") })),
        }
    }
}

pub fn open(path: &Path) -> rusqlite::Result<Connection> {
    setup(Connection::open(path)?)
}

pub fn setup(mut c: Connection) -> rusqlite::Result<Connection> {
    c.busy_timeout(std::time::Duration::from_secs(5))?;
    // journal « delete » : fenetre fermee, devis.db contient tout et sa copie suffit comme sauvegarde
    c.execute_batch("pragma journal_mode = delete; pragma synchronous = full; pragma foreign_keys = on;")?;
    let flags = FunctionFlags::SQLITE_UTF8 | FunctionFlags::SQLITE_DETERMINISTIC;
    // le lower() de SQLite ignore les lettres accentuees
    c.create_scalar_function("lower", 1, flags, |x| Ok(x.get::<Option<String>>(0)?.map(|s| s.to_lowercase())))?;
    c.create_scalar_function("key", 1, flags, |x| Ok(text_key(&x.get::<Option<String>>(0)?.unwrap_or_default())))?;
    let tx = c.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
    if tx.pragma_query_value(None, "user_version", |r| r.get::<_, i64>(0))? == 0 {
        tx.execute_batch(include_str!("schema.sql"))?;
    }
    tx.commit()?;
    Ok(c)
}

/// Sans accents, en minuscules, ponctuation reduite a un espace ; virgule decimale = point (compare localites et caracteristiques).
pub fn text_key(s: &str) -> String {
    let t: Vec<char> = s.nfkd().filter(|c| !is_combining_mark(*c)).collect::<String>().to_lowercase().chars().collect();
    let digit = |i: Option<usize>| i.and_then(|i| t.get(i)).is_some_and(|c| c.is_numeric());
    let kept: String = (0..t.len())
        .map(|i| match t[i] {
            ',' if digit(i.checked_sub(1)) && digit(Some(i + 1)) => '.',
            c if c.is_alphanumeric() || c == '.' => c,
            _ => ' ',
        })
        .collect();
    kept.split_whitespace().collect::<Vec<_>>().join(" ")
}

pub fn today() -> NaiveDate {
    Local::now().date_naive()
}
pub fn now() -> String {
    Local::now().format("%Y-%m-%dT%H:%M:%S%.6f").to_string()
}

/// Arrondi commercial (HALF_UP), avec exactement `dp` decimales.
pub fn half_up(d: Decimal, dp: u32) -> Decimal {
    let mut r = d.round_dp_with_strategy(dp, RoundingStrategy::MidpointAwayFromZero);
    r.rescale(dp);
    r
}
/// « 1 234,50 »
pub fn money(d: Decimal) -> String {
    let s = half_up(d.abs(), 2).to_string();
    let (whole, cents) = s.split_once('.').unwrap();
    let mut out = String::from(if d.is_sign_negative() && !d.is_zero() { "-" } else { "" });
    for (i, c) in whole.chars().enumerate() {
        if i > 0 && (whole.len() - i) % 3 == 0 {
            out.push(' ');
        }
        out.push(c);
    }
    format!("{out},{cents}")
}
/// Sans zeros inutiles : 4 et non 4,000.
pub fn plain(d: Decimal) -> String {
    d.normalize().to_string()
}
pub fn num(d: Decimal) -> Value {
    json!(d.to_string().parse::<f64>().unwrap())
}
pub fn opt_num(d: Option<Decimal>) -> Value {
    d.map_or(Value::Null, num)
}

fn bad_column(column: &str, e: impl std::error::Error + Send + Sync + 'static) -> rusqlite::Error {
    let _ = column;
    rusqlite::Error::FromSqlConversionFailure(0, rusqlite::types::Type::Text, Box::new(e))
}
pub fn opt_dec(r: &Row, column: &str) -> rusqlite::Result<Option<Decimal>> {
    r.get::<_, Option<String>>(column)?.map(|s| s.parse().map_err(|e: rust_decimal::Error| bad_column(column, e))).transpose()
}
pub fn dec(r: &Row, column: &str) -> rusqlite::Result<Decimal> {
    r.get::<_, String>(column)?.parse().map_err(|e: rust_decimal::Error| bad_column(column, e))
}
pub fn opt_date(r: &Row, column: &str) -> rusqlite::Result<Option<NaiveDate>> {
    r.get::<_, Option<String>>(column)?.map(|s| s.parse().map_err(|e: chrono::ParseError| bad_column(column, e))).transpose()
}

/// Lecture d'un corps JSON : toutes les erreurs de champs sont reunies, puis renvoyees par `check` (400).
pub struct Body<'a> {
    value: &'a Value,
    prefix: String,
    errors: Map<String, Value>,
}

impl<'a> Body<'a> {
    pub fn new(value: &'a Value) -> Self {
        Self::nested(value, String::new())
    }
    pub fn nested(value: &'a Value, prefix: String) -> Self {
        Body { value, prefix, errors: Map::new() }
    }
    pub fn error(&mut self, key: &str, message: impl Into<String>) {
        self.errors.entry(format!("{}{key}", self.prefix)).or_insert(Value::String(message.into()));
    }
    pub fn absorb(&mut self, other: Body) {
        self.errors.extend(other.errors);
    }
    pub fn check(self) -> Res<()> {
        if self.errors.is_empty() { Ok(()) } else { Err(Fail(400, json!({ "detail": "Requete invalide", "errors": self.errors }))) }
    }
    pub fn get(&self, key: &str) -> Option<&'a Value> {
        self.value.get(key).filter(|v| !v.is_null())
    }
    /// Texte facultatif, `max` caracteres au plus.
    pub fn text(&mut self, key: &str, max: usize) -> Option<String> {
        let v = self.get(key)?;
        let Some(s) = v.as_str() else {
            self.error(key, "texte attendu");
            return None;
        };
        if s.chars().count() > max {
            self.error(key, format!("{max} caractères au plus"));
        }
        Some(s.to_owned())
    }
    /// Texte obligatoire et non vide.
    pub fn required(&mut self, key: &str, max: usize) -> String {
        let s = self.text(key, max).unwrap_or_default();
        if s.trim().is_empty() {
            self.error(key, "ne doit pas être vide");
        }
        s
    }
    pub fn flag(&mut self, key: &str) -> Option<bool> {
        let v = self.get(key)?;
        if v.as_bool().is_none() {
            self.error(key, "vrai ou faux attendu");
        }
        v.as_bool()
    }
    pub fn int(&mut self, key: &str, min: i64, max: i64) -> Option<i64> {
        let v = self.get(key)?;
        let n = v.as_i64().or_else(|| v.as_f64().filter(|f| f.fract() == 0.0).map(|f| f as i64)).or_else(|| v.as_str()?.parse().ok());
        match n {
            Some(n) if (min..=max).contains(&n) => Some(n),
            Some(_) => {
                self.error(key, format!("doit être compris entre {min} et {max}"));
                None
            }
            None => {
                self.error(key, "nombre entier attendu");
                None
            }
        }
    }
    pub fn id(&mut self, key: &str) -> Option<i64> {
        self.int(key, i64::MIN, i64::MAX)
    }
    pub fn required_id(&mut self, key: &str) -> i64 {
        if self.get(key).is_none() {
            self.error(key, "ne doit pas être vide");
        }
        self.id(key).unwrap_or_default()
    }
    /// Nombre decimal : minimum, maximum facultatif, chiffres avant et apres la virgule.
    pub fn dec(&mut self, key: &str, min: &str, max: Option<i64>, digits: (usize, u32)) -> Option<Decimal> {
        let v = self.get(key)?;
        let raw = v.as_str().map_or_else(|| v.to_string(), str::to_owned);
        let Some(d) = raw.parse::<Decimal>().or_else(|_| Decimal::from_scientific(&raw)).ok().map(|d| d.normalize()) else {
            self.error(key, "nombre attendu");
            return None;
        };
        let whole = d.trunc().abs().to_string();
        if d < min.parse().unwrap() {
            self.error(key, format!("doit être au moins {min}"));
        } else if max.is_some_and(|m| d > Decimal::from(m)) {
            self.error(key, format!("doit être au plus {}", max.unwrap()));
        } else if d.scale() > digits.1 || (whole != "0" && whole.len() > digits.0) {
            self.error(key, format!("{} chiffres et {} décimales au plus", digits.0, digits.1));
        }
        Some(d)
    }
    pub fn required_dec(&mut self, key: &str, min: &str, max: Option<i64>, digits: (usize, u32)) -> Decimal {
        if self.get(key).is_none() {
            self.error(key, "ne doit pas être vide");
        }
        self.dec(key, min, max, digits).unwrap_or_default()
    }
}

/// Parametres d'adresse (?a=1&b=2) ; une valeur vide compte comme absente.
pub struct Query(pub HashMap<String, String>);

impl Query {
    pub fn parse(s: &str) -> Self {
        Query(form_urlencoded::parse(s.as_bytes()).into_owned().filter(|(_, v)| !v.trim().is_empty()).collect())
    }
    pub fn get(&self, key: &str) -> Option<&str> {
        self.0.get(key).map(|s| s.trim())
    }
    pub fn int(&self, key: &str) -> Res<Option<i64>> {
        self.get(key).map(|s| s.parse().map_err(|_| bad_request(format!("Parametre invalide : {key}")))).transpose()
    }
}

/// Requete de liste en construction : les conditions s'ajoutent, puis `page` compte, trie et decoupe.
pub struct List {
    sql: String,
    args: Vec<Sql>,
}

impl List {
    pub fn new(select: &str) -> Self {
        List { sql: format!("{select} where 1 = 1"), args: vec![] }
    }
    pub fn and(mut self, condition: &str, value: Option<impl Into<Sql>>) -> Self {
        if let Some(v) = value {
            self.args.push(v.into());
            self.sql += &format!(" and {}", condition.replace('?', &format!("?{}", self.args.len())));
        }
        self
    }
    /// Recherche `q` sans tenir compte de la casse dans une des colonnes.
    pub fn search(self, q: &Query, columns: &[&str]) -> Self {
        let any = columns.iter().map(|c| format!("instr(lower({c}), ?) > 0")).collect::<Vec<_>>().join(" or ");
        self.and(&format!("({any})"), q.get("q").map(str::to_lowercase))
    }
    /// `sorts` : champ public -> expression SQL (liste blanche, sinon 400).
    pub fn page(self, c: &Connection, q: &Query, sorts: &[(&str, &str)], default: &str, map: impl Fn(&Row) -> rusqlite::Result<Value>) -> Res {
        let page = q.int("page")?.unwrap_or(0).max(0);
        let size = q.int("size")?.unwrap_or(20).clamp(1, 100);
        let order = match q.get("sort") {
            None => default.to_owned(),
            Some(s) => {
                let (field, dir) = s.split_once(',').unwrap_or((s, "asc"));
                let (_, sql) = sorts.iter().find(|(f, _)| *f == field.trim()).ok_or_else(|| bad_request(format!("Tri non supporte : {field}")))?;
                // id en second critere : pagination stable meme avec des valeurs identiques
                format!("{sql} {}, id", if dir.trim().eq_ignore_ascii_case("desc") { "desc" } else { "asc" })
            }
        };
        let total: i64 = c.query_row(&format!("select count(*) from ({})", self.sql), rusqlite::params_from_iter(&self.args), |r| r.get(0))?;
        let mut st = c.prepare_cached(&format!("{} order by {order} limit {size} offset {}", self.sql, page.saturating_mul(size)))?;
        let rows = st.query_map(rusqlite::params_from_iter(&self.args), map)?.collect::<Result<Vec<_>, _>>()?;
        Ok(json!({ "content": rows, "page": page, "size": size, "totalElements": total, "totalPages": (total + size - 1) / size }))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn formats_and_keys() {
        assert_eq!(money("1234567.5".parse().unwrap()), "1 234 567,50");
        assert_eq!(money("-999".parse().unwrap()), "-999,00");
        assert_eq!(half_up("2.345".parse().unwrap(), 2).to_string(), "2.35");
        assert_eq!(text_key("  LOMÉ--Tokoin "), "lome tokoin");
        assert_eq!(text_key("CPJ 42,5 ; sac 50 kg"), "cpj 42.5 sac 50 kg");
    }
}
