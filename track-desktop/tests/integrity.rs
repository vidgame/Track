//! Port des tests `integrity.test.mjs` : empreintes identiques à celles d'Android.

use serde_json::{Value, json};
use track_desktop::integrity::{fingerprint, java_float, verify_snapshot};
use track_desktop::raw::RawExport;

fn base() -> Value {
    json!({
        "exercises": [{ "id": 1, "name": "Squat été", "category": "Jambes", "bodyweightKg": 72.35 }],
        "records": [{ "id": 2, "exerciseId": 1, "date": 1_700_000_000_000i64, "weight": 0.1, "reps": 5, "bodyweightKg": 72.35, "note": null }],
        "goals": [],
    })
}

fn raw(v: &Value) -> RawExport {
    RawExport::from_value(v)
}

fn fp(v: &Value, version: u8) -> String {
    fingerprint(&raw(v), version, true).unwrap()
}

fn with(mut v: Value, key: &str, x: Value) -> Value {
    v[key] = x;
    v
}

#[test]
fn typed_hash_is_identical_to_the_android_golden() {
    let data = base();
    assert_eq!(fp(&data, 2), "v2:2e6ae7247cc357b78b5b992727f11be30d1541e88d2f228137c6f41e40612c7b");
    assert_eq!(fp(&data, 1), "1238c84ee19af44aba46b45669b8808df7c8db2ada771cb951ae6dca4093e35b");
}

#[test]
fn both_old_and_additive_new_backups_are_verified_altered_content_is_rejected() {
    let data = base();
    let r = raw(&data);
    verify_snapshot(&r, &json!({ "fingerprint": fp(&data, 1) })).unwrap();
    verify_snapshot(&r, &json!({ "fingerprint": fp(&data, 1), "fingerprint_v2": fp(&data, 2) })).unwrap();
    let mut altered = data.clone();
    altered["records"][0]["weight"] = json!(100);
    let a = raw(&altered);
    assert!(verify_snapshot(&a, &json!({ "fingerprint": fp(&data, 1) })).unwrap_err().contains("historique invalide"));
    assert!(verify_snapshot(&a, &json!({ "fingerprint_v2": fp(&data, 2) })).unwrap_err().contains("invalide"));
    assert!(verify_snapshot(&r, &json!({})).unwrap_err().contains("historique invalide"));
}

#[test]
fn null_and_literal_null_differ_under_v2() {
    let data = base();
    let mut literal = data.clone();
    literal["records"][0]["note"] = json!("<null>");
    assert_eq!(fp(&data, 1), fp(&literal, 1));
    assert_ne!(fp(&data, 2), fp(&literal, 2));
}

#[test]
fn optional_profile_weight_is_protected_by_v3() {
    let data = base();
    let with_weight = with(data.clone(), "currentBodyweightKg", json!(72.35));
    assert_ne!(fp(&with_weight, 2), fp(&data, 2));
    assert_eq!(fp(&with_weight, 1), fp(&data, 1));
    assert!(fp(&with_weight, 2).starts_with("v3:"));
    let metadata = json!({
        "fingerprint": fp(&data, 1),
        "fingerprint_v2": fp(&data, 2),
        "fingerprint_v3": fp(&with_weight, 2),
    });
    verify_snapshot(&raw(&with_weight), &metadata).unwrap();
    let other = with(data.clone(), "currentBodyweightKg", json!(75));
    assert!(verify_snapshot(&raw(&other), &metadata).unwrap_err().contains("invalide"));
    assert!(verify_snapshot(&raw(&with_weight), &json!({ "fingerprint_v2": fp(&data, 2) })).unwrap_err().contains("manquante"));
    verify_snapshot(&raw(&data), &json!({ "fingerprint_v2": metadata["fingerprint_v2"] })).unwrap();
    for bad in [json!(-1), json!("72"), json!(1e99)] {
        let err = fingerprint(&raw(&with(data.clone(), "currentBodyweightKg", bad)), 2, true).unwrap_err();
        assert!(err.contains("invalide"), "{err}");
    }
}

#[test]
fn order_is_irrelevant_and_numeric_record_ids_sort_numerically() {
    let data = base();
    let mut expanded = data.clone();
    let mut second = data["records"][0].clone();
    second["id"] = json!(10);
    second["note"] = json!("été");
    expanded["records"] = json!([data["records"][0].clone(), second.clone()]);
    let mut reversed = expanded.clone();
    reversed["records"] = json!([second, data["records"][0].clone()]);
    assert_eq!(fp(&expanded, 2), fp(&reversed, 2));
}

#[test]
fn legacy_hashes_preserve_java_rounding_ties_subnormals_exponents_and_signed_zero() {
    for (bits, hash) in [
        ("00000001", "9e39879842c3579293006e1e69693817ea2182078c4aa7eba09f57b66fe77616"),
        ("00800000", "191261f0399f8a24d2f26d3a58c23b0e840a105ca861cc1ce183f4a9aed1647b"),
        ("7f7fffff", "dc46df81563030bd9c0f7a0b0e4cee8d6d3c4c027710140f9a2a20a9e0f09ca4"),
        ("38d1b717", "9dc208ef3ea4078a83c4ab2c1db3be007999c503ed852417bb76edce6964dee8"),
        ("80000000", "2695ecc24ed614bfe7e0bb1b9f2853946c3b2aee336ea650e2539d9d3a117581"),
        ("43c37a00", "9179cc05a6f20d69aa35ebc2c6ac8c6a5ba8360381c6a0d4917d66679f26fae8"),
    ] {
        let weight = f64::from(f32::from_bits(u32::from_str_radix(bits, 16).unwrap()));
        let sample = json!({
            "exercises": [{ "id": 1, "name": "Test", "category": "Dos" }],
            "records": [{ "id": 1, "exerciseId": 1, "date": 1000, "weight": weight, "reps": 5 }],
            "goals": [],
        });
        assert_eq!(fp(&sample, 1), hash, "{bits}");
    }
}

#[test]
fn java_float_strings() {
    assert_eq!(java_float(0.1).unwrap(), "0.1");
    assert_eq!(java_float(72.35).unwrap(), "72.35");
    assert_eq!(java_float(100.0).unwrap(), "100.0");
    assert_eq!(java_float(-0.0).unwrap(), "-0.0");
    assert_eq!(java_float(f64::from(f32::MAX)).unwrap(), "3.4028235E38");
    assert_eq!(java_float(f64::from(f32::from_bits(1))).unwrap(), "1.4E-45");
    assert_eq!(java_float(1e7).unwrap(), "1.0E7");
    assert_eq!(java_float(390.953125).unwrap(), "390.95312");
}
