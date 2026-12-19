//! Exports texte : CSV (protection contre l'injection de formules, séparateur décimal), JSON et
//! noms de fichiers.

use serde_json::{Value, json};
use track_desktop::analysis::{Options, analyze, js_round, mean, median, pct};
use track_desktop::data::{Dataset, normalize};
use track_desktop::export::{self, Kind};
use track_desktop::raw::{RawExport, string_to_number, value_to_number, value_truthy};
use track_desktop::time;

fn dataset(records: Value, exercises: Value, extra: Value) -> Dataset {
    let mut v = json!({ "exercises": exercises, "records": records });
    for (k, x) in extra.as_object().unwrap() {
        v[k] = x.clone();
    }
    normalize(&RawExport::from_value(&v)).unwrap()
}

fn t(s: &str) -> i64 {
    time::parse_iso(s).unwrap()
}

#[test]
fn default_names_and_extensions() {
    let now = t("2026-12-12T23:30Z");
    assert_eq!(Kind::Pdf.default_name(now), "track-rapport.pdf");
    assert_eq!(Kind::Csv.default_name(now), "track-analyse-2026-12-12.csv");
    assert_eq!(Kind::Markdown.default_name(now), "track-analyse-2026-12-12.md");
    assert_eq!(Kind::Json.default_name(now), "track-analyse-2026-12-12.json");
    let exts: Vec<_> = Kind::ALL.iter().map(|k| k.extension()).collect();
    assert_eq!(exts, ["pdf", "csv", "md", "json"]);
    for k in Kind::ALL {
        assert!(!k.filter_name().is_empty());
    }
}

#[test]
fn csv_neutralises_formulas_and_quotes() {
    let d = dataset(
        json!([
            { "id": 1, "exerciseId": 1, "date": t("2026-10-01T10:00Z"), "weight": 62.5, "reps": 8, "note": "=HYPERLINK(\"x\")" },
            { "id": 2, "exerciseId": 1, "date": t("2026-10-02T10:00Z"), "weight": 60, "reps": 20, "note": "@cmd" },
        ]),
        json!([{ "id": 1, "name": "+Tirage \"lourd\"", "category": "-Dos" }]),
        json!({}),
    );
    let a = analyze(&d, &Options::default());
    let csv = export::csv_with(&d, &a, ',');
    let lines: Vec<&str> = csv.split("\r\n").collect();
    assert_eq!(lines.len(), 3, "en-tête + 2 séries, fins de ligne CRLF");
    assert!(lines[0].starts_with("\"id\";\"date_iso\";\"exercice\""));
    assert!(csv.contains("\"'+Tirage \"\"lourd\"\"\""), "nom protégé et guillemets doublés : {csv}");
    assert!(csv.contains("\"'-Dos\""));
    assert!(csv.contains("\"'=HYPERLINK(\"\"x\"\")\""));
    assert!(csv.contains("\"'@cmd\""));
    assert!(csv.contains("\"62,5\""), "décimale de la locale : {csv}");
    assert!(csv.contains("\"2026-10-01T10:00:00.000Z\""));
    // Plus de 12 répétitions : pas de 1RM estimé (cellule vide).
    let second: Vec<&str> = lines[2].split(';').collect();
    assert_eq!(second[8], "\"\"");
    assert_eq!(second[6], "\"\"", "pas de poids du corps");

    let dot = export::csv_with(&d, &a, '.');
    assert!(dot.contains("\"62.5\""));
}

#[test]
fn csv_file_starts_with_a_bom_only() {
    let bytes = export::file_bytes(Kind::Csv, "a;b".into());
    assert_eq!(&bytes[..3], [0xEF, 0xBB, 0xBF]);
    assert_eq!(&bytes[3..], b"a;b");
    assert_eq!(export::file_bytes(Kind::Json, "{}".into()), b"{}");
    assert_eq!(export::file_bytes(Kind::Markdown, "# x".into()), b"# x");
}

#[test]
fn json_export_round_trips_through_normalize() {
    let d = dataset(
        json!([
            { "id": 7, "exerciseId": 1, "date": t("2026-10-01T10:00Z"), "weight": 0, "reps": 10, "bodyweightKg": 80, "note": "propre" },
            { "id": 8, "exerciseId": 2, "date": t("2026-10-03T10:00Z"), "weight": 100, "reps": 5 },
        ]),
        json!([
            { "id": 1, "name": "Tractions", "category": "Dos", "isBodyweight": true },
            { "id": 2, "name": "Squat", "category": "Jambes" },
        ]),
        json!({ "timezone": "Europe/Brussels", "favoriteRecordIds": [8] }),
    );
    let text = export::json(&d, "fichier.json");
    let v: Value = serde_json::from_str(&text).unwrap();
    assert_eq!(v["timezone"], "Europe/Brussels");
    assert_eq!(v["timezoneSource"], "data");
    assert_eq!(v["desktopSource"], "fichier.json");
    assert_eq!(v["records"].as_array().unwrap().len(), 2);
    assert_eq!(v["favoriteRecordIds"], json!([8]));

    let again = normalize(&RawExport::from_json(text.as_bytes()).unwrap()).unwrap();
    assert_eq!(again.records.len(), d.records.len());
    assert_eq!(again.exercises.len(), d.exercises.len());
    assert_eq!(again.zone().name(), "Europe/Brussels");
    assert!(again.is_favorite(8));
    for (a, b) in again.records.iter().zip(&d.records) {
        assert_eq!((a.id, a.date, a.weight, a.reps, a.bodyweight_kg), (b.id, b.date, b.weight, b.reps, b.bodyweight_kg));
    }
    assert_eq!(again.note(&again.records[0]), "propre");
}

#[test]
fn markdown_summary_mentions_the_selection() {
    let d = dataset(
        json!([{ "id": 1, "exerciseId": 1, "date": t("2026-10-01T10:00Z"), "weight": 50, "reps": 5 }]),
        json!([{ "id": 1, "name": "Développé", "category": "Pecs" }]),
        json!({}),
    );
    let a = analyze(&d, &Options::default());
    let cx = export::Context { data: &d, source_name: "test", demo: false, from: "2026-10-01", to: "2026-10-31", category: "Tous", gap_minutes: 120 };
    let md = export::markdown(&cx, &a);
    assert!(md.starts_with('#'), "titre Markdown : {md}");
    assert!(md.contains("Source : test"), "{md}");
    assert!(md.contains("Période : 2026-10-01 → 2026-10-31"), "{md}");
    assert!(md.contains("- Séries : 1"), "{md}");
    assert!(md.contains("- Tonnage : 250 kg"), "{md}");
    assert!(md.contains("## Méthodes et limites"), "{md}");
    for bad in ["NaN", "undefined", "inf"] {
        assert!(!md.contains(bad), "valeur invalide « {bad} » : {md}");
    }
}

#[test]
fn javascript_number_conversions() {
    assert_eq!(string_to_number(""), 0.0);
    assert_eq!(string_to_number("  42  "), 42.0);
    assert_eq!(string_to_number("0x1F"), 31.0);
    assert_eq!(string_to_number("0b101"), 5.0);
    assert_eq!(string_to_number("0o17"), 15.0);
    assert_eq!(string_to_number("1e3"), 1000.0);
    assert_eq!(string_to_number("-Infinity"), f64::NEG_INFINITY);
    assert!(string_to_number("12kg").is_nan());
    assert!(string_to_number("0xZZ").is_nan());
    assert!(string_to_number("1,5").is_nan());
    assert_eq!(value_to_number(Some(&Value::Null)), 0.0);
    assert!(value_to_number(None).is_nan());
    assert_eq!(value_to_number(Some(&json!(true))), 1.0);
    assert_eq!(value_to_number(Some(&json!([7]))), 7.0, "Number([7]) === 7");
    assert_eq!(value_to_number(Some(&json!([]))), 0.0, "Number([]) === 0");
    assert!(value_to_number(Some(&json!([1, 2]))).is_nan());
    assert!(value_to_number(Some(&json!({}))).is_nan());
    assert!(!value_truthy(None));
    assert!(!value_truthy(Some(&json!(""))));
    assert!(!value_truthy(Some(&json!(0))));
    assert!(value_truthy(Some(&json!([]))), "un tableau vide est « vrai »");
    assert!(value_truthy(Some(&json!("0"))));
}

#[test]
fn statistics_helpers() {
    assert_eq!(mean(&[]), None);
    assert_eq!(mean(&[1.0, 2.0, 6.0]), Some(3.0));
    assert_eq!(median(&[]), None);
    assert_eq!(median(&[5.0]), Some(5.0));
    assert_eq!(median(&[4.0, 1.0, 3.0, 2.0]), Some(2.5));
    assert_eq!(median(&[9.0, 1.0, 5.0]), Some(5.0));
    assert_eq!(pct(110.0, 100.0), Some(10.0));
    assert_eq!(pct(1.0, 0.0), None);
    assert_eq!(js_round(2.5), 3.0);
    assert_eq!(js_round(-2.5), -2.0, "Math.round arrondit vers +∞ à égalité");
    assert_eq!(js_round(-2.6), -3.0);
}

/// Issue #91 : l'export JSON garde le RIR et le RPE saisis, au format de l'app (`null` sans
/// saisie), et sa relecture donne le même 1RM estimé.
#[test]
fn json_export_keeps_rir_and_rpe() {
    let d = dataset(
        json!([
            { "id": 1, "exerciseId": 1, "date": t("2026-10-01T10:00Z"), "weight": 100, "reps": 5, "rir": 2 },
            { "id": 2, "exerciseId": 1, "date": t("2026-10-02T10:00Z"), "weight": 100, "reps": 5, "rpe": 8.5 },
            { "id": 3, "exerciseId": 1, "date": t("2026-10-03T10:00Z"), "weight": 100, "reps": 5 },
            { "id": 4, "exerciseId": 1, "date": t("2026-10-04T10:00Z"), "weight": 100, "reps": 5, "rir": 0 },
        ]),
        json!([{ "id": 1, "name": "Développé couché", "category": "Pectoraux" }]),
        json!({}),
    );
    let text = export::json(&d, "fichier.json");
    let v: Value = serde_json::from_str(&text).unwrap();
    let records = v["records"].as_array().unwrap();
    let effort: Vec<(Value, Value)> = records.iter().map(|r| (r["rir"].clone(), r["rpe"].clone())).collect();
    assert_eq!(effort, [(json!(2), Value::Null), (Value::Null, json!(8.5)), (Value::Null, Value::Null), (json!(0), Value::Null)]);
    let again = normalize(&RawExport::from_value(&v)).unwrap();
    assert_eq!(again.records, d.records, "relecture identique");
    let e = &again.exercises[0];
    let first = track_desktop::data::e1rm(e, &again.records[0]).unwrap();
    assert!((first - 123.333).abs() < 0.001, "100 × 5 RIR 2 : {first}");
}
