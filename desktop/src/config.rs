//! Reglages (identite de l'entreprise, regles de prix) : fichier config.json, cree avec les valeurs par defaut.
use rust_decimal::Decimal;
use serde_json::{Value, json};
use std::path::Path;

/// Cles de l'identite de l'entreprise, dans l'ordre des colonnes `company_*` ; figees dans chaque devis.
pub const COMPANY: [&str; 9] = ["name", "tagline", "address", "phone", "email", "nif", "rccm", "payment", "website"];

pub struct Config {
    pub company: [String; 9],
    pub max_observation_age_days: i64,
    pub min_observations: usize,
    pub require_same_locality: bool,
    pub max_discount_percent: Decimal,
}

fn defaults() -> Value {
    json!({
        "name": "NAS-SARRA Immobilier", "tagline": "Entreprise de construction - BTP", "address": "Lome, Togo",
        "phone": "(+228) 98 77 66 57 | 70 65 15 46", "email": "nassarraimmobiliertogo@gmail.com", "nif": "1001809478",
        "rccm": "TG-LFW-01-2022-B12-01107", "payment": "", "website": "www.nassarraimmobilier.com",
        "maxObservationAgeDays": 90, "minObservations": 2, "requireSameLocality": true, "maxDiscountPercent": 100,
    })
}

impl Config {
    /// Une cle absente garde sa valeur par defaut ; une valeur du mauvais type est une erreur, jamais ignoree.
    pub fn from(user: &Value) -> Result<Config, String> {
        let base = defaults();
        let get = |k: &str| user.get(k).unwrap_or(&base[k]).clone();
        let wrong = |k: &str| format!("config.json : valeur invalide pour « {k} »");
        let mut company: [String; 9] = Default::default();
        for (slot, k) in company.iter_mut().zip(COMPANY) {
            *slot = get(k).as_str().ok_or_else(|| wrong(k))?.to_owned();
        }
        let int = |k: &str| get(k).as_u64().filter(|n| *n < 100_000).ok_or_else(|| wrong(k));
        Ok(Config {
            company,
            max_observation_age_days: int("maxObservationAgeDays")? as i64,
            min_observations: int("minObservations")? as usize,
            require_same_locality: get("requireSameLocality").as_bool().ok_or_else(|| wrong("requireSameLocality"))?,
            max_discount_percent: get("maxDiscountPercent").to_string().parse().map_err(|_| wrong("maxDiscountPercent"))?,
        })
    }

    pub fn load(path: &Path) -> Result<Config, String> {
        if !path.exists() {
            std::fs::write(path, serde_json::to_string_pretty(&defaults()).unwrap()).map_err(|e| format!("config.json : {e}"))?;
        }
        let text = std::fs::read_to_string(path).map_err(|e| format!("config.json : {e}"))?;
        // le Bloc-notes peut ajouter un BOM en tete de fichier
        Config::from(&serde_json::from_str(text.trim_start_matches('\u{feff}')).map_err(|e| format!("config.json illisible : {e}"))?)
    }
}
