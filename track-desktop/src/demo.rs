//! Données de démonstration synthétiques et déterministes (24 semaines, 8 exercices).

use crate::data::{Dataset, normalize};
use crate::format::{fixed1, system_zone};
use crate::raw::RawExport;
use crate::time::{self, DAY_MS};
use serde_json::{Value, json};

pub fn demo_data() -> Dataset {
    normalize(&RawExport::from_value(&demo_export())).expect("données de démonstration valides")
}

/// Export Track brut des données de démonstration (format du fichier importé).
pub fn demo_export() -> Value {
    let mut seed: u32 = 42;
    let mut random = move || {
        seed = (u64::from(seed) * 1_664_525 + 1_013_904_223) as u32;
        f64::from(seed) / 4_294_967_296.0
    };
    let zone = system_zone();
    let now = time::now_ms();
    // Aujourd'hui à midi, heure locale.
    let noon = zone.wall_to_instant(i64::from(zone.day(now)) * DAY_MS + 12 * 3_600_000);
    let exercises = json!([
        { "id": 1, "name": "Développé couché", "category": "Pectoraux" },
        { "id": 2, "name": "Squat", "category": "Jambes" },
        { "id": 3, "name": "Tractions lestées", "category": "Dos", "isBodyweight": true },
        { "id": 4, "name": "Développé militaire", "category": "Épaules" },
        { "id": 5, "name": "Rowing barre", "category": "Dos" },
        { "id": 6, "name": "Curl incliné", "category": "Biceps" },
        { "id": 7, "name": "Extension triceps", "category": "Triceps" },
        { "id": 8, "name": "Soulevé de terre", "category": "Jambes" },
    ]);
    const START: [f64; 9] = [0.0, 55.0, 75.0, 5.0, 30.0, 40.0, 12.0, 22.0, 90.0];
    const SLOPE: [f64; 9] = [0.0, 0.75, 1.0, 0.4, 0.35, 0.55, 0.15, 0.2, 1.1];
    let js_round = crate::analysis::js_round;
    let mut records: Vec<Value> = Vec::new();
    let mut activity: Vec<Value> = Vec::new();
    let mut id = 1;
    for i in (0..=167i64).rev() {
        let date = noon - i * DAY_MS;
        let week = (167 - i) as f64 / 7.0;
        let bw = 77.0 + week * 0.04 + random() * 0.5;
        let steps = js_round(4000.0 + random() * 8000.0);
        let calories = js_round(280.0 + random() * 400.0);
        activity.push(json!({ "day": time::day_key(zone.day(date)), "steps": steps, "caloriesKcal": calories }));
        // Jour de la semaine JavaScript (dimanche = 0).
        let js_day = (time::weekday(zone.day(date)) + 1) % 7;
        if [1, 3, 5, 6].contains(&js_day) {
            let plan: &[usize] = if js_day % 2 == 1 { &[1, 3, 4, 6, 7] } else { &[2, 5, 8] };
            for (position, &ex) in plan.iter().enumerate() {
                for s in 0..3i64 {
                    let weight = js_round((START[ex] + week * SLOPE[ex] + random() * 2.0) / 2.5) * 2.5;
                    let reps = 6.0 + (random() * 5.0).floor();
                    let note = if s == 2 && random() > 0.7 { "Dernière série difficile, technique propre." } else { "" };
                    records.push(json!({
                        "id": id,
                        "exerciseId": ex,
                        "date": date + 6 * 3_600_000 + position as i64 * 15 * 60_000 + s * 3 * 60_000,
                        "weight": weight,
                        "reps": reps,
                        "bodyweightKg": fixed1(bw).parse::<f64>().unwrap_or(bw),
                        "note": note,
                    }));
                    id += 1;
                }
            }
        }
    }
    json!({
        "exercises": exercises,
        "records": records,
        "dailyActivity": activity,
        "currentBodyweightKg": 78.2,
        "exportedAt": time::iso_utc(now),
        "timezone": "Europe/Brussels",
        "goals": [
            { "id": "g1", "name": "Cap des 100 kg au couché", "linkedExerciseId": 1, "targetWeight": 100, "targetReps": 6 },
            { "id": "g2", "name": "Squat 120 kg", "linkedExerciseId": 2, "targetWeight": 120, "targetReps": 5 },
        ],
    })
}
