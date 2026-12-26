//! Rejoue tests/java.json (reponses de l'API Java, voir tests/scenario.mjs) sur le moteur Rust.
use super::*;
use std::collections::HashMap;

fn app() -> App {
    App { db: setup(Connection::open_in_memory().unwrap()).unwrap(), config: Config::from(&json!({})).unwrap() }
}

fn call(a: &mut App, method: &str, path: &str, body: &Value) -> (u16, Value) {
    let raw = if body.is_null() { vec![] } else { body.to_string().into_bytes() };
    let r = handle(a, method, path, "application/json", &raw);
    (r.status, if r.body.is_empty() { Value::Null } else { serde_json::from_slice(&r.body).unwrap() })
}

fn fill(v: &Value, vars: &HashMap<String, Value>) -> Value {
    match v {
        Value::String(s) if s.starts_with('@') => json!((today() + chrono::Duration::days(s[1..].parse().unwrap())).to_string()),
        Value::String(s) if s.starts_with('$') => vars[&s[1..]].clone(),
        Value::Array(a) => a.iter().map(|x| fill(x, vars)).collect(),
        Value::Object(o) => o.iter().map(|(k, x)| (k.clone(), fill(x, vars))).collect(),
        _ => v.clone(),
    }
}

/// Retire ce qui differe forcement d'une base ou d'un jour a l'autre : identifiants, versions, dates.
fn comparable(v: &Value) -> Value {
    const SKIP: [&str; 16] = [
        "id", "version", "lineId", "materialId", "supplierId", "categoryId", "unitId", "saleUnitId", "fromUnitId", "toUnitId", "observationId", "usedObservationIds",
        "createdAt", "validatedAt", "at", "instance",
    ];
    match v {
        Value::Object(o) => o.iter().filter(|(k, _)| !SKIP.contains(&k.as_str())).map(|(k, x)| (k.clone(), if k == "number" && x.is_string() && x.as_str().unwrap().starts_with("DEV-") || k == "reference" && x.as_str().unwrap().starts_with("ART-") { json!("#") } else { comparable(x) })).collect(),
        Value::Array(a) => a.iter().map(comparable).collect(),
        Value::Number(n) => json!(n.as_f64()),
        Value::String(s) => {
            let varies = |w: &str| w.trim_end_matches([',', '.']).parse::<chrono::NaiveDate>().is_ok() || w.starts_with("ART-");
            let s = s.split_once("introuvable : ").filter(|(_, id)| id.parse::<i64>().is_ok()).map_or(s.as_str(), |(what, _)| what);
            let words = s.split(' ').map(|w| if varies(w) { "<variable>" } else { w });
            json!(words.collect::<Vec<_>>().join(" "))
        }
        _ => v.clone(),
    }
}

#[test]
fn same_answers_as_the_java_api() {
    let steps: Vec<Value> = serde_json::from_str(include_str!("../../tests/java.json")).unwrap();
    let (mut a, mut vars, mut differences) = (app(), HashMap::<String, Value>::new(), vec![]);
    for (i, s) in steps.iter().enumerate() {
        let mut path = s["path"].as_str().unwrap().to_owned();
        let mut names: Vec<_> = vars.keys().cloned().collect();
        names.sort_by_key(|k| std::cmp::Reverse(k.len())); // $l0 avant $l
        for k in names {
            path = path.replace(&format!("${k}"), &vars[&k].to_string());
        }
        let method = s["method"].as_str().unwrap();
        let (status, got) = call(&mut a, method, &path, &fill(&s["body"], &vars));
        for (k, p) in s["save"].as_object().into_iter().flatten() {
            let pointer = format!("/{}", p.as_str().unwrap().replace('.', "/"));
            vars.insert(k.clone(), got.pointer(&pointer).unwrap_or_else(|| panic!("{i} {method} {path} : {got}")).clone());
        }
        let want = &s["reply"];
        // erreurs : le statut, le code et le message metier ; en 400, les champs fautifs (les textes de validation different)
        let same = match status {
            400 => want["errors"].as_object().map(|o| { let mut k: Vec<_> = o.keys().collect(); k.sort(); k })
                == got["errors"].as_object().map(|o| { let mut k: Vec<_> = o.keys().collect(); k.sort(); k }),
            404.. => comparable(&want["detail"]) == comparable(&got["detail"]) && want["code"] == got["code"],
            _ => comparable(want) == comparable(&got),
        };
        if s["status"] != status || !same {
            differences.push(format!("#{i} {method} {path} {}\n  Java {} {}\n  Rust {status} {}", s["body"], s["status"], comparable(want), comparable(&got)));
        }
    }
    assert!(differences.is_empty(), "{} difference(s) sur {}\n{}", differences.len(), steps.len(), differences.join("\n"));
}

#[test]
fn a_failed_write_leaves_nothing_behind() {
    let mut a = app();
    let line = json!({ "designation": "x", "unit": "u", "quantity": 1, "unitPrice": 1 });
    let body = json!({ "clientName": "C", "projectTitle": "P", "siteLocation": "L", "lines": [line, { "materialId": 9, "quantity": 1 }] });
    assert_eq!(call(&mut a, "POST", "/quotes", &body).0, 404);
    let template = json!({ "name": "T", "items": [{ "materialId": 9, "quantity": 1 }] });
    assert_eq!(call(&mut a, "POST", "/quote-templates", &template).0, 404);
    for table in ["quotes", "quote_lines", "quote_status_history", "quote_templates"] {
        assert_eq!(a.db.query_row(&format!("select count(*) from {table}"), [], |r| r.get::<_, i64>(0)).unwrap(), 0, "{table}");
    }
}

#[test]
fn catalogue_prices_older_than_the_limit_block_the_issue() {
    let mut a = app();
    a.db.execute_batch("insert into materials (id, reference, name, category_id, unit_id) values (1, 'R', 'M', 1, 1); insert into suppliers (id, name) values (1, 'S');").unwrap();
    for _ in 0..2 {
        let (_, o) = call(&mut a, "POST", "/price-observations", &json!({ "materialId": 1, "supplierId": 1, "locality": "L", "unitPrice": 10 }));
        call(&mut a, "POST", &format!("/price-observations/{}/validate", o["id"]), &Value::Null);
    }
    let body = json!({ "clientName": "C", "projectTitle": "P", "siteLocation": "L", "lines": [{ "materialId": 1, "quantity": 1 }] });
    assert_eq!(call(&mut a, "POST", "/quotes", &body).1["lines"][0]["priceSource"], "CATALOG");
    a.db.execute("update quote_lines set price_observed_on = ?1", [(today() - chrono::Duration::days(91)).to_string()]).unwrap();
    let (status, e) = call(&mut a, "POST", "/quotes/1/issue", &Value::Null);
    assert_eq!((status, &e["code"]), (422, &json!("QUOTE_PRICES_STALE")));
    assert_eq!(call(&mut a, "POST", "/quotes/1/reprice", &Value::Null).0, 200);
    assert_eq!(call(&mut a, "POST", "/quotes/1/issue", &Value::Null).1["status"], "ISSUED");
}

#[test]
fn photos_are_checked_and_served() {
    let mut a = app();
    call(&mut a, "POST", "/materials/quick", &json!({ "name": "A", "unit": "u", "unitPrice": 1 }));
    assert_eq!(handle(&mut a, "PUT", "/materials/1/image", "image/png", b"pas une image").status, 422);
    assert_eq!(handle(&mut a, "PUT", "/materials/1/image", "image/png", b"\x89PNG...").status, 204);
    let r = handle(&mut a, "GET", "/materials/1/image?v=2", "", b"");
    assert_eq!((r.content_type.as_str(), r.body.as_slice()), ("image/png", &b"\x89PNG..."[..]));
}

#[test]
fn imported_data_is_complete_and_exported_safely() {
    let mut a = app();
    let mut data: serde_json::Map<String, Value> = [
        "categories", "measure_units", "suppliers", "unit_conversions", "tax_rates", "materials", "material_images", "price_observations", "quotes", "quote_lines", "quote_taxes",
        "quote_status_history", "quote_templates", "quote_template_items",
    ].map(|t| (t.to_owned(), json!([]))).into_iter().collect();
    assert!(crate::import::run(&mut a.db, "{}").is_err());
    let units: i64 = a.db.query_row("select count(*) from measure_units", [], |r| r.get(0)).unwrap();
    assert!(units > 0, "un import refuse ne change rien");
    data["measure_units"] = json!([{ "id": 7, "code": "sac", "name": "Sac", "colonne_inconnue": 1 }]);
    assert_eq!(crate::import::run(&mut a.db, &Value::Object(data.clone()).to_string()), Ok((0, 0)));

    let line = json!({ "designation": "Ciment <b>&\u{1}", "unit": "sac", "quantity": 2.5, "unitPrice": 7000 });
    let body = json!({ "clientName": "A & B", "projectTitle": "Mur", "siteLocation": "Lomé", "lines": [line] });
    let (status, quote) = call(&mut a, "POST", "/quotes", &body);
    assert_eq!(status, 201, "{quote}");
    assert!(crate::import::run(&mut a.db, &Value::Object(data).to_string()).is_err(), "jamais par-dessus des donnees existantes");

    let q = crate::quotes::load(&a.db, quote["id"].as_i64().unwrap()).unwrap();
    assert!(crate::pdf::html(&q).contains("Ciment &lt;b&gt;&amp;<td"));
    let part = |file: Vec<u8>, name: &str| std::io::read_to_string(zip::ZipArchive::new(std::io::Cursor::new(file)).unwrap().by_name(name).unwrap()).unwrap();
    assert!(part(crate::docx::render(&q).unwrap(), "word/document.xml").contains("Ciment &lt;b&gt;&amp;<"));
    assert!(part(crate::xlsx::render(&q).unwrap(), "xl/worksheets/sheet1.xml").contains("<f>ROUND(D11*E11,2)</f><v>17500</v>"));
}
