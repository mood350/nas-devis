//! Reprise des donnees de l'application Java : fichier JSON produit par exporter-postgres.ps1 (une liste de lignes par table).
use rusqlite::types::Value as Sql;
use rusqlite::{Connection, TransactionBehavior, params_from_iter};
use serde_json::Value;

/// Dans l'ordre des dependances.
const TABLES: [&str; 14] = [
    "categories", "measure_units", "suppliers", "unit_conversions", "tax_rates", "materials", "material_images", "price_observations", "quotes", "quote_lines",
    "quote_taxes", "quote_status_history", "quote_templates", "quote_template_items",
];

/// Remplace les donnees d'une base encore vierge, tout ou rien. Renvoie le nombre de devis et d'articles repris.
pub fn run(db: &mut Connection, json: &str) -> Result<(usize, usize), String> {
    let data: Value = serde_json::from_str(json.trim_start_matches('\u{feff}')).map_err(|e| format!("fichier illisible ({e})"))?;
    let sql = |e: rusqlite::Error| e.to_string();
    let tx = db.transaction_with_behavior(TransactionBehavior::Immediate).map_err(sql)?;
    let used: bool = tx.query_row("select exists (select 1 from quotes) or exists (select 1 from materials)", [], |r| r.get(0)).map_err(sql)?;
    if used {
        return Err("cette application contient déjà des articles ou des factures : rien n'a été modifié".into());
    }
    for t in TABLES.iter().rev() {
        tx.execute(&format!("delete from {t}"), []).map_err(sql)?;
    }
    let mut counts = std::collections::HashMap::new();
    for t in TABLES {
        let columns: Vec<String> = tx.prepare(&format!("select * from {t} limit 0")).map_err(sql)?.column_names().map(|s| s.to_string()).collect();
        let rows = data.get(t).ok_or(format!("table « {t} » absente du fichier"))?;
        for row in rows.as_array().map(Vec::as_slice).unwrap_or_default() {
            // les colonnes propres a PostgreSQL (verrou des releves) sont ignorees
            let known: Vec<&str> = columns.iter().map(String::as_str).filter(|c| row.get(c).is_some()).collect();
            let values = known.iter().map(|c| value(c, &row[*c])).collect::<Result<Vec<_>, _>>()?;
            let names = known.join(", ");
            let marks = vec!["?"; known.len()].join(", ");
            tx.execute(&format!("insert into {t} ({names}) values ({marks})"), params_from_iter(values)).map_err(|e| format!("table « {t} » : {e}"))?;
        }
        counts.insert(t, rows.as_array().map_or(0, Vec::len));
    }
    tx.commit().map_err(sql)?;
    Ok((counts["quotes"], counts["materials"]))
}

fn value(column: &str, v: &Value) -> Result<Sql, String> {
    Ok(match v {
        Value::Null => Sql::Null,
        Value::Bool(b) => Sql::Integer(*b as i64),
        Value::Number(n) => n.as_i64().map_or_else(|| Sql::Text(n.to_string()), Sql::Integer),
        // bytea : « \x » suivi de l'hexadecimal
        Value::String(s) if column == "data" => {
            let hex = s.strip_prefix("\\x").ok_or("photo illisible")?.as_bytes();
            Sql::Blob(hex.chunks(2).map(|p| std::str::from_utf8(p).ok().and_then(|p| u8::from_str_radix(p, 16).ok())).collect::<Option<_>>().ok_or("photo illisible")?)
        }
        Value::String(s) => Sql::Text(s.clone()),
        _ => return Err(format!("valeur inattendue pour « {column} »")),
    })
}
