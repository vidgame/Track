//! Port des tests `analysis.test.mjs` de la version Electron.

use serde_json::{Value, json};
use track_desktop::analysis::*;
use track_desktop::data::{Dataset, e1rm, load_for, normalize};
use track_desktop::demo::demo_data;
use track_desktop::raw::RawExport;
use track_desktop::time::{self, DAY_MS, Zone};

fn base() -> i64 {
    time::parse_iso("2026-10-01T10:00Z").unwrap()
}

fn exercise() -> Value {
    json!({ "id": 1, "name": "Test", "category": "Dos" })
}

fn record(id: i64, extra: Value) -> Value {
    let mut r = json!({ "id": id, "exerciseId": 1, "date": base() + (id - 1) * DAY_MS, "weight": 60, "reps": 10 });
    for (k, v) in extra.as_object().unwrap() {
        r[k] = v.clone();
    }
    r
}

fn raw(records: Vec<Value>, exercises: Vec<Value>, extra: Value) -> RawExport {
    let mut v = json!({ "exercises": exercises, "records": records });
    for (k, x) in extra.as_object().unwrap() {
        v[k] = x.clone();
    }
    RawExport::from_value(&v)
}

fn data(records: Vec<Value>, exercises: Vec<Value>, extra: Value) -> Dataset {
    normalize(&raw(records, exercises, extra)).unwrap()
}

fn simple(records: Vec<Value>) -> Dataset {
    data(records, vec![exercise()], json!({}))
}

fn first_record(d: &Dataset) -> (&track_desktop::data::Exercise, &track_desktop::data::Record) {
    (&d.exercises[0], &d.records[0])
}

#[test]
fn epley_uses_actual_single_and_excludes_long_sets() {
    let d = simple(vec![record(1, json!({})), record(2, json!({"reps": 1})), record(3, json!({"reps": 13}))]);
    let e = &d.exercises[0];
    assert_eq!(e1rm(e, &d.records[0]), Some(80.0));
    assert_eq!(e1rm(e, &d.records[1]), Some(60.0));
    assert_eq!(e1rm(e, &d.records[2]), None);
}

#[test]
fn bodyweight_uses_historical_mass_and_assistance_never_current_mass() {
    let bw_ex = json!({ "id": 1, "name": "Test", "category": "Dos", "isBodyweight": true, "bodyweightKg": 90 });
    let d = data(
        vec![
            record(1, json!({"weight": -20, "bodyweightKg": 80})),
            record(2, json!({"weight": 10, "bodyweightKg": 80, "reps": 1})),
            record(3, json!({})),
        ],
        vec![bw_ex.clone()],
        json!({}),
    );
    let e = &d.exercises[0];
    assert_eq!(load_for(e, &d.records[0]), Some(60.0));
    assert_eq!(e1rm(e, &d.records[1]), Some(90.0));
    assert_eq!(load_for(e, &d.records[2]), None);
    let d = data(vec![record(1, json!({}))], vec![bw_ex], json!({"currentBodyweightKg": 100}));
    let a = analyze(&d, &Options::default());
    assert_eq!(a.volume, 0.0);
    assert_eq!(a.sets, 1);
    assert_eq!(a.quality.missing_bodyweight, 1);
}

#[test]
fn invalid_historical_entries_are_excluded_without_breaking_valid_ones() {
    let d =
        simple(vec![record(1, json!({})), record(2, json!({"exerciseId": 99})), record(3, json!({"reps": 0})), record(4, json!({"weight": -10}))]);
    assert_eq!(d.records.len(), 1);
    assert_eq!(d.rejected, 3);
    assert_eq!(d.warnings().len(), 1);
}

#[test]
fn duplicate_ids_and_malformed_exports_are_rejected() {
    let err = |r: RawExport| normalize(&r).unwrap_err();
    assert!(err(raw(vec![record(1, json!({})), record(1, json!({}))], vec![exercise()], json!({}))).contains("dupliqué"));
    assert!(err(RawExport::from_value(&json!({"records": []}))).contains("export Track"));
    assert!(err(raw(vec![], vec![exercise(), exercise()], json!({}))).contains("dupliqué"));
    assert!(err(raw(vec![], vec![exercise()], json!({"schemaVersion": 2}))).contains("Version"));
    assert!(err(raw(vec![], vec![exercise()], json!({"weightUnit": "lb"}))).contains("kg"));
    assert!(err(raw(vec![], vec![exercise()], json!({"timezone": "Mars/Olympus"}))).contains("Fuseau"));
}

#[test]
fn zero_load_remains_a_valid_series() {
    let a = analyze(&simple(vec![record(1, json!({"weight": 0}))]), &Options::default());
    assert_eq!(a.sets, 1);
    assert_eq!(a.volume, 0.0);
    assert_eq!(a.reps, 10);
}

#[test]
fn sessions_sorted_by_timestamps_with_exact_gap_boundary() {
    let b = base();
    let d = simple(vec![record(3, json!({"date": b + 121 * 60_000})), record(1, json!({"date": b})), record(2, json!({"date": b + 120 * 60_000}))]);
    let all: Vec<u32> = (0..3).collect();
    assert_eq!(sessions(&d, &all, 120).len(), 1);
    // Séries 1 et 3 seulement (index 0 et 2 une fois triées).
    assert_eq!(sessions(&d, &[0, 2], 120).len(), 2);
}

#[test]
fn daily_timezone_and_monday_week_key_across_dst_boundary() {
    let z = Zone::get("Europe/Brussels").unwrap();
    assert_eq!(time::day_key(z.day(time::parse_iso("2026-10-24T22:30Z").unwrap())), "2026-10-25");
    let day = z.day(time::parse_iso("2026-10-25T23:30Z").unwrap());
    assert_eq!(time::day_key(time::week_start(day)), "2026-10-26");
}

#[test]
fn analytics_match_hand_calculated_counts_and_tonnage() {
    let d = data(
        vec![record(1, json!({})), record(2, json!({"weight": 70, "reps": 5})), record(3, json!({"exerciseId": 2, "weight": 20, "reps": 8}))],
        vec![exercise(), json!({"id": 2, "name": "Curl", "category": "Biceps"})],
        json!({}),
    );
    let a = analyze(&d, &Options::default());
    assert_eq!(a.volume, 1110.0);
    assert_eq!(a.sets, 3);
    assert_eq!(a.reps, 23);
    assert_eq!(a.training_days, 3);
    assert_eq!(a.muscles.iter().find(|m| &*m.name == "Dos").unwrap().sets, 2);
}

#[test]
fn filters_are_inclusive_and_isolate_exercises_and_categories() {
    let d = data(
        vec![record(1, json!({})), record(2, json!({})), record(3, json!({"exerciseId": 2}))],
        vec![exercise(), json!({"id": 2, "name": "Curl", "category": "Biceps"})],
        json!({}),
    );
    let b = base();
    let o = |from, to, category: Option<&str>, ex| Options {
        from,
        to,
        category: category.map(Into::into),
        exercise_id: ex,
        gap_minutes: 120,
        trend_days: 14,
    };
    assert_eq!(analyze(&d, &o(Some(b), Some(b), None, None)).sets, 1);
    assert_eq!(analyze(&d, &o(None, None, Some("Biceps"), None)).sets, 1);
    assert_eq!(analyze(&d, &o(None, None, None, Some(1))).sets, 2);
}

#[test]
fn first_baseline_is_not_a_pr() {
    let a = analyze(
        &simple(vec![record(1, json!({})), record(2, json!({})), record(3, json!({"weight": 70})), record(4, json!({"weight": 65}))]),
        &Options::default(),
    );
    let d = simple(vec![record(1, json!({})), record(2, json!({})), record(3, json!({"weight": 70})), record(4, json!({"weight": 65}))]);
    assert_eq!(a.prs.len(), 1);
    assert_eq!(d.records[a.prs[0].record as usize].weight, 70.0);
}

#[test]
fn period_records_never_erase_an_earlier_all_time_reference() {
    let d = simple(vec![
        record(1, json!({"weight": 100, "reps": 1})),
        record(2, json!({"weight": 60, "reps": 1})),
        record(3, json!({"weight": 70, "reps": 1})),
    ]);
    let a = analyze(&d, &Options { from: Some(base() + DAY_MS), ..Options::default() });
    assert_eq!(a.prs.len(), 0);
    assert_eq!(a.exercises[0].best, Some(70.0));
}

#[test]
fn recent_comparison_uses_two_calendar_windows() {
    // Jours 1 à 6 : 60 kg les trois premiers, 66 kg ensuite.
    let d = simple((0..6).map(|i| record(i + 1, json!({"weight": if i < 3 { 60 } else { 66 }, "reps": 1}))).collect());
    let a = analyze(&d, &Options { trend_days: 3, ..Options::default() });
    assert!((a.exercises[0].change.unwrap() - 10.0).abs() < 1e-8);
    // Sur 14 jours, tout tombe dans le bloc récent : pas de comparaison possible.
    let a = analyze(&d, &Options::default());
    assert_eq!(a.trend_days, 14);
    assert_eq!(a.exercises[0].change, None);
}

#[test]
fn recent_comparison_over_fourteen_days_by_default() {
    // Une séance par semaine sur 4 semaines : 60, 60, puis 63, 63 kg.
    let d =
        simple([1, 8, 15, 22].iter().enumerate().map(|(i, day)| record(*day, json!({"weight": if i < 2 { 60 } else { 63 }, "reps": 1}))).collect());
    let a = analyze(&d, &Options::default());
    assert!((a.exercises[0].change.unwrap() - 5.0).abs() < 1e-8);
}

#[test]
fn goals_require_a_real_set_at_required_reps_and_respect_exact_matching() {
    let goals = |g: Value| {
        data(
            vec![record(1, json!({"weight": 100, "reps": 3})), record(2, json!({"weight": 80, "reps": 10}))],
            vec![exercise()],
            json!({ "goals": [g] }),
        )
    };
    let g = json!({"linkedExerciseId": 1, "targetWeight": 90, "targetReps": 8});
    let d = goals(g.clone());
    assert_eq!(goal_progress(&d, 0).best, 80.0);
    assert!(!goal_progress(&d, 0).achieved);
    let d = goals(json!({"linkedExerciseId": 1, "targetWeight": 80, "targetReps": 8}));
    assert!(goal_progress(&d, 0).achieved);
    let d = goals(json!({"linkedExerciseId": 1, "targetWeight": 80, "targetReps": 8, "exactMatch": true}));
    assert!(!goal_progress(&d, 0).achieved);
    let d = goals(json!({"linkedExerciseId": 4, "targetWeight": 80, "targetReps": 8}));
    assert_eq!(goal_progress(&d, 0).progress, None);
    let d = goals(json!({"linkedExerciseId": 1, "target": "80", "targetReps": 8}));
    assert_eq!(goal_progress(&d, 0).label, "80 / 80 kg × 8+");
}

#[test]
fn regression_reports_known_slope_and_requires_distinct_dates() {
    let b = base() as f64;
    let pts: Vec<(f64, f64)> = (0..3).map(|i| (b + f64::from(i) * DAY_MS as f64, 10.0 + f64::from(i) * 2.0)).collect();
    let r = regression(&pts).unwrap();
    assert_eq!(r.slope, 2.0);
    assert_eq!(r.r2, 1.0);
    assert!(regression(&[(0.0, 1.0), (0.0, 2.0), (0.0, 3.0)]).is_none());
}

#[test]
fn correlations_require_paired_data_minimum_seven_and_variance() {
    assert!(correlation(&[(1.0, 1.0), (2.0, 2.0)]).is_none());
    assert!(correlation(&[(1.0, 1.0); 7]).is_none());
    let pairs: Vec<(f64, f64)> = (0..7).map(|i| (f64::from(i), 2.0 * f64::from(i))).collect();
    assert_eq!(correlation(&pairs).unwrap().r, 1.0);
}

#[test]
fn activity_is_deduplicated_and_zero_calories_are_unknown() {
    let d = data(
        vec![],
        vec![exercise()],
        json!({"dailyActivity": [
            {"day": "2026-10-01", "steps": 5, "caloriesKcal": 0},
            {"day": "2026-10-01", "steps": 10, "caloriesKcal": 0},
        ]}),
    );
    assert_eq!(d.daily_activity.len(), 1);
    assert_eq!(d.daily_activity[0].steps, 10.0);
    assert_eq!(d.daily_activity[0].calories_kcal, None);
}

#[test]
fn empty_history_is_analyzable_without_nan() {
    let a = analyze(&simple(vec![]), &Options::default());
    assert_eq!(a.frequency, 0.0);
    assert_eq!(a.volume, 0.0);
    assert_eq!(a.median_gap, None);
}

#[test]
fn calendar_frequency_counts_inclusive_days() {
    let d = data(vec![record(1, json!({}))], vec![exercise()], json!({"timezone": "UTC"}));
    let a = analyze(&d, &Options { from: time::parse_iso("2026-10-01T00:00Z"), to: time::parse_iso("2026-10-28T21:59:59Z"), ..Options::default() });
    assert_eq!(a.span, 28.0);
    assert_eq!(a.frequency, 0.25);
}

#[test]
fn demo_is_deterministic_broad_and_distinct_from_user_data() {
    let d = demo_data();
    assert!(d.records.len() > 1000);
    assert_eq!(d.exercises.len(), 8);
    assert_eq!(d.daily_activity.len(), 168);
    assert_eq!(demo_data().records[0].weight, d.records[0].weight);
    assert!(!analyze(&d, &Options::default()).prs.is_empty());
}

#[test]
fn performance_factors_exclude_same_day_sets_from_previous_seven_days() {
    let b = base();
    let d = simple(vec![
        record(1, json!({"bodyweightKg": 80})),
        record(2, json!({"bodyweightKg": 80})),
        record(3, json!({"date": b + 8 * DAY_MS, "bodyweightKg": 80})),
    ]);
    let all: Vec<u32> = (0..3).collect();
    let p = performance_factors(&d, 0, &all);
    assert_eq!(p[0].gap, None);
    assert_eq!(p[1].previous7_sets, 1);
    assert_eq!(p[2].gap, Some(7.0));
    assert_eq!(p[2].previous7_sets, 1);
    assert_eq!(p[0].relative, Some(1.0));
}

#[test]
fn session_retention_requires_identical_reps_and_nonzero_first_load() {
    let b = base();
    let d = simple(vec![record(1, json!({"weight": 100, "reps": 8})), record(2, json!({"date": b + 60_000, "weight": 90, "reps": 8}))]);
    assert_eq!(session_retention(&d, 0, &[0, 1], 120)[0].change, Some(-10.0));
    let d = simple(vec![record(1, json!({"weight": 100, "reps": 8})), record(2, json!({"date": b + 60_000, "weight": 90, "reps": 7}))]);
    assert!(session_retention(&d, 0, &[0, 1], 120).is_empty());
}

/// Cas partagés avec le test Android (EstimatedOneRepMaxTest.kt) : une seule définition du 1RM.
#[test]
fn estimated_1rm_matches_the_shared_android_pc_reference_cases() {
    let cases: Value = serde_json::from_str(include_str!("../../docs/e1rm-cases.json")).unwrap();
    for c in cases["cases"].as_array().unwrap() {
        let mut ex = json!({"id": 1, "name": "x", "category": "y"});
        if c["isBodyweight"].as_bool() == Some(true) {
            ex["isBodyweight"] = json!(true);
        }
        let mut r = json!({"id": 1, "exerciseId": 1, "date": base(), "weight": c["weight"], "reps": c["reps"]});
        if !c["bodyweightKg"].is_null() {
            r["bodyweightKg"] = c["bodyweightKg"].clone();
        }
        for key in ["rir", "rpe"] {
            if !c[key].is_null() {
                r[key] = c[key].clone();
            }
        }
        let d = data(vec![r], vec![ex], json!({}));
        let (e, rec) = first_record(&d);
        let actual = e1rm(e, rec);
        let name = c["name"].as_str().unwrap();
        match c["expected"].as_f64() {
            None => assert_eq!(actual, None, "{name}"),
            Some(x) => assert!((actual.unwrap() - x).abs() < 0.001, "{name}: {actual:?}"),
        }
    }
}

/// Mêmes règles que l'app : RPE par pas de 0,5, jamais RIR et RPE à la fois. L'effort invalide est
/// ignoré (la série reste estimée sans réserve), au lieu d'être compté différemment de l'Android.
#[test]
fn invalid_or_conflicting_effort_is_ignored_in_the_estimated_1rm() {
    for effort in [json!({"rpe": 8.3}), json!({"rir": 2, "rpe": 8}), json!({"rir": 11}), json!({"rpe": 0.5})] {
        let mut r = json!({"id": 1, "exerciseId": 1, "date": base(), "weight": 100, "reps": 10});
        for (k, v) in effort.as_object().unwrap() {
            r[k] = v.clone();
        }
        let d = data(vec![r], vec![json!({"id": 1, "name": "x", "category": "y"})], json!({}));
        let (e, rec) = first_record(&d);
        assert!((e1rm(e, rec).unwrap() - 133.3333).abs() < 0.001, "{effort}");
    }
}
