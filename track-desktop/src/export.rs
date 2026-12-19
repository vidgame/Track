//! Exports texte : tableau CSV des séries filtrées, synthèse Markdown et historique JSON.
//!
//! Contenus identiques à la version Electron (mêmes colonnes, mêmes textes). Le PDF est produit
//! par [`crate::pdf`].

use crate::analysis::{Analysis, insights};
use crate::data::{Dataset, e1rm, load_for};
use crate::format::{self, js_number};
use crate::time;
use serde::Serialize;
use serde_json::Value;
use std::fmt::Write;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Kind {
    Pdf,
    Csv,
    Markdown,
    Json,
}

impl Kind {
    pub const ALL: [Kind; 4] = [Kind::Pdf, Kind::Csv, Kind::Markdown, Kind::Json];

    pub fn extension(self) -> &'static str {
        match self {
            Kind::Pdf => "pdf",
            Kind::Csv => "csv",
            Kind::Markdown => "md",
            Kind::Json => "json",
        }
    }

    /// Nom proposé dans la boîte d'enregistrement (date UTC, comme `toISOString`).
    pub fn default_name(self, now_ms: i64) -> String {
        match self {
            Kind::Pdf => "track-rapport.pdf".into(),
            _ => format!("track-analyse-{}.{}", &time::iso_utc(now_ms)[..10], self.extension()),
        }
    }

    pub fn filter_name(self) -> &'static str {
        match self {
            Kind::Pdf => "Rapport PDF",
            Kind::Csv => "CSV",
            Kind::Markdown => "MD",
            Kind::Json => "JSON",
        }
    }
}

/// Contexte d'un export : filtres affichés et source.
pub struct Context<'a> {
    pub data: &'a Dataset,
    pub source_name: &'a str,
    pub demo: bool,
    /// Jours civils inclus (clés AAAA-MM-JJ).
    pub from: &'a str,
    pub to: &'a str,
    pub category: &'a str,
    pub gap_minutes: i64,
}

/// Cellule CSV.
enum CsvCell<'a> {
    /// Texte saisi par l'utilisateur : protégé contre l'injection de formules.
    Text(&'a str),
    /// Nombre produit par l'application (jamais une formule) : écrit tel quel, avec le séparateur
    /// décimal de la locale pour qu'Excel le reconnaisse.
    Number(Option<f64>),
    /// Identifiant entier (exact au-delà de 2^53).
    Integer(i64),
}

fn csv_cell(out: &mut String, cell: &CsvCell, decimal: char) {
    out.push('"');
    match cell {
        CsvCell::Text(s) => {
            if s.starts_with(['=', '+', '-', '@', '\t', '\r']) {
                out.push('\'');
            }
            for c in s.chars() {
                if c == '"' {
                    out.push('"');
                }
                out.push(c);
            }
        }
        CsvCell::Number(Some(x)) => out.extend(js_number(*x).chars().map(|c| if c == '.' { decimal } else { c })),
        CsvCell::Number(None) => {}
        CsvCell::Integer(n) => out.push_str(&n.to_string()),
    }
    out.push('"');
}

const CSV_HEADER: [&str; 10] =
    ["id", "date_iso", "exercice", "groupe", "charge_kg", "repetitions", "poids_corps_kg", "charge_effective_kg", "1rm_estime_kg", "note"];

/// Séries de la sélection (séparateur `;`, fins de ligne CRLF, décimales de la locale du système).
/// Le BOM est ajouté à l'écriture.
pub fn csv(data: &Dataset, a: &Analysis) -> String {
    csv_with(data, a, format::locale().decimal)
}

/// [`csv`] avec un séparateur décimal donné.
pub fn csv_with(data: &Dataset, a: &Analysis, decimal: char) -> String {
    let mut out = String::with_capacity(64 + a.records.len() * 120);
    let row = |out: &mut String, cells: &[CsvCell]| {
        for (i, c) in cells.iter().enumerate() {
            if i > 0 {
                out.push(';');
            }
            csv_cell(out, c, decimal);
        }
    };
    row(&mut out, &CSV_HEADER.map(CsvCell::Text));
    for &i in &a.records {
        let r = &data.records[i as usize];
        let e = data.exercise(r);
        out.push_str("\r\n");
        row(
            &mut out,
            &[
                CsvCell::Integer(r.id),
                CsvCell::Text(&time::iso_utc(r.date)),
                CsvCell::Text(&e.name),
                CsvCell::Text(&e.category),
                CsvCell::Number(Some(r.weight)),
                CsvCell::Integer(i64::from(r.reps)),
                CsvCell::Number((r.bodyweight_kg != 0.0).then_some(r.bodyweight_kg)),
                CsvCell::Number(load_for(e, r)),
                CsvCell::Number(e1rm(e, r)),
                CsvCell::Text(data.note(r)),
            ],
        );
    }
    out
}

/// Synthèse Markdown de la sélection.
pub fn markdown(cx: &Context, a: &Analysis) -> String {
    let mut s = String::with_capacity(4096);
    let _ = write!(
        s,
        "# Analyse Track{}\n\nSource : {}\nPériode : {} → {}\nGroupe : {}\nFuseau : {}\n\n",
        if cx.demo { " — DÉMONSTRATION" } else { "" },
        cx.source_name,
        cx.from,
        cx.to,
        if cx.category.is_empty() { "Tous" } else { cx.category },
        cx.data.zone().name(),
    );
    let _ = write!(
        s,
        "- Jours actifs : {}\n- Séances estimées : {} (pause > {} minutes)\n- Séries : {}\n- Répétitions : {}\n- Tonnage : {} kg\n\n## Observations\n\n",
        a.training_days,
        a.sessions.len(),
        cx.gap_minutes,
        a.sets,
        a.reps,
        format::n(a.volume),
    );
    let observations: Vec<String> = insights(cx.data, a).into_iter().map(|i| format!("### {}\n\n{}", i.title, i.text)).collect();
    s.push_str(&observations.join("\n\n"));
    s.push_str(
        "\n\n## Méthodes et limites\n\n1RM : Epley, 1 à 12 répétitions uniquement. Les séances sont estimées à partir des horaires. Les séries au poids du corps sans poids historique n’entrent pas dans les calculs de charge. Le tonnage ne mesure pas la prise de muscle. Les observations sont descriptives et ne prouvent pas de causalité.\n",
    );
    s
}

/// Nombre JSON au format de JavaScript (`80` et non `80.0`).
fn number(x: f64) -> Value {
    if x.fract() == 0.0 && x.abs() < 9_007_199_254_740_992.0 {
        Value::from(x as i64)
    } else {
        serde_json::Number::from_f64(x).map_or(Value::Null, Value::Number)
    }
}

fn opt_number(x: Option<f64>) -> Value {
    x.map_or(Value::Null, number)
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct JsonExercise<'a> {
    id: i64,
    name: &'a str,
    category: &'a str,
    is_bodyweight: bool,
    bodyweight_kg: Value,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct JsonRecord<'a> {
    id: i64,
    exercise_id: i64,
    date: i64,
    weight: Value,
    reps: u16,
    bodyweight_kg: Value,
    note: &'a str,
    /// `null` sans saisie, comme l'export de l'app.
    rir: Option<u8>,
    rpe: Option<f32>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct JsonActivity {
    day: String,
    steps: Value,
    calories_kcal: Value,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct JsonExport<'a> {
    exercises: Vec<JsonExercise<'a>>,
    records: Vec<JsonRecord<'a>>,
    goals: Vec<Value>,
    daily_activity: Vec<JsonActivity>,
    timezone: &'a str,
    timezone_source: &'a str,
    current_bodyweight_kg: Value,
    exported_at: Option<&'a str>,
    favorite_record_ids: &'a [i64],
    warnings: Vec<String>,
    rejected: u32,
    desktop_source: &'a str,
}

/// Historique normalisé complet (non filtré), comme l'export JSON de la version Electron.
pub fn json(data: &Dataset, source_name: &str) -> String {
    let export = JsonExport {
        exercises: data
            .exercises
            .iter()
            .map(|e| JsonExercise {
                id: e.id,
                name: &e.name,
                category: &e.category,
                is_bodyweight: e.is_bodyweight,
                bodyweight_kg: number(e.bodyweight_kg),
            })
            .collect(),
        records: data
            .records
            .iter()
            .map(|r| JsonRecord {
                id: r.id,
                exercise_id: data.exercise(r).id,
                date: r.date,
                weight: number(r.weight),
                reps: r.reps,
                bodyweight_kg: number(r.bodyweight_kg),
                note: data.note(r),
                rir: r.rir,
                rpe: r.rpe,
            })
            .collect(),
        goals: data.goals.iter().map(|g| serde_json::from_str(&g.json).unwrap_or(Value::Null)).collect(),
        daily_activity: data
            .daily_activity
            .iter()
            .map(|d| JsonActivity { day: time::day_key(d.day), steps: number(d.steps), calories_kcal: opt_number(d.calories_kcal) })
            .collect(),
        timezone: data.zone().name(),
        timezone_source: if data.timezone_from_data() { "data" } else { "system" },
        current_bodyweight_kg: opt_number(data.current_bodyweight_kg),
        exported_at: data.exported_at.as_deref(),
        favorite_record_ids: &data.favorite_record_ids,
        warnings: data.warnings(),
        rejected: data.rejected,
        desktop_source: source_name,
    };
    serde_json::to_string_pretty(&export).unwrap_or_default()
}

/// Octets écrits sur le disque (BOM UTF-8 en tête du CSV pour Excel).
pub fn file_bytes(kind: Kind, content: String) -> Vec<u8> {
    if kind == Kind::Csv {
        let mut v = Vec::with_capacity(content.len() + 3);
        v.extend_from_slice("\u{feff}".as_bytes());
        v.extend_from_slice(content.as_bytes());
        v
    } else {
        content.into_bytes()
    }
}
