//! Profil local (copie chiffrée, repli en clair, compte, reprise Electron) et exports texte.

use serde_json::{Value, json};
use std::fs;
use std::path::PathBuf;
use track_desktop::analysis::{Options, analyze};
use track_desktop::cloud::Auth;
use track_desktop::data::normalize;
use track_desktop::export::{self, Context, Kind};
use track_desktop::raw::RawExport;
use track_desktop::storage::{MemoryKeyring, NoKeyring, Payload, Source, Storage, import_file};
use track_desktop::time;

fn temp(name: &str) -> PathBuf {
    let dir = std::env::temp_dir().join(format!("track-storage-{name}-{}", std::process::id()));
    let _ = fs::remove_dir_all(&dir);
    fs::create_dir_all(&dir).unwrap();
    dir
}

fn small() -> Value {
    let now = time::now_ms() - 3_600_000;
    json!({
        "exercises": [
            { "id": 1, "name": "Développé couché", "category": "Pectoraux" },
            { "id": 2, "name": "=CMD()", "category": "Autres", "isBodyweight": true },
        ],
        "records": [
            { "id": 10, "exerciseId": 1, "date": now, "weight": 80, "reps": 5, "note": "dit \"facile\"" },
            { "id": 11, "exerciseId": 2, "date": now + 1000, "weight": -10, "reps": 8, "bodyweightKg": 72.5 },
        ],
        "timezone": "Europe/Paris",
        "goals": [{ "name": "100 kg", "linkedExerciseId": 1, "targetWeight": 100 }],
        "dailyActivity": [{ "day": "2026-01-02", "steps": 8000, "caloriesKcal": 0 }],
        "favoriteRecordIds": [11],
    })
}

fn payload() -> Payload {
    Payload {
        source: Source::File,
        filename: Some("export.json".into()),
        email: None,
        uid: None,
        imported_at: 1,
        last_sync: None,
        active: None,
        data: normalize(&RawExport::from_value(&small())).unwrap(),
        alternative: None,
    }
}

#[test]
fn encrypted_snapshot_round_trip() {
    let dir = temp("sealed");
    let storage = Storage::new(dir.clone(), Box::new(MemoryKeyring::default()));
    assert!(storage.can_remember());
    let demo = Payload::demo();
    storage.save_snapshot(&demo).unwrap();
    let bytes = fs::read(dir.join("snapshot.dat")).unwrap();
    assert_eq!(&bytes[..3], b"TRK");
    assert!(!bytes.windows(9).any(|w| w == b"Squat ari"), "données en clair dans la copie chiffrée");
    let back = storage.load_snapshot().unwrap();
    assert_eq!(back.source, Source::Demo);
    assert_eq!(back.data.records, demo.data.records);
    assert_eq!(back.data.exercises, demo.data.exercises);
    assert_eq!(back.data.goals.len(), demo.data.goals.len());
    assert_eq!(back.data.zone().name(), "Europe/Brussels");
    // Autre clé : copie ignorée.
    let other = Storage::new(dir.clone(), Box::new(MemoryKeyring::default()));
    assert!(other.load_snapshot().is_none());
    storage.remove_snapshot().unwrap();
    assert!(storage.load_snapshot().is_none());
    let _ = fs::remove_dir_all(dir);
}

#[test]
fn sealed_snapshot_is_never_replaced_by_plaintext() {
    let dir = temp("no-downgrade");
    let sealed = Storage::new(dir.clone(), Box::new(MemoryKeyring::default()));
    sealed.save_snapshot(&payload()).unwrap();
    // Même profil, trousseau indisponible : pas de copie en clair à la place de la copie chiffrée.
    let unavailable = Storage::new(dir.clone(), Box::new(NoKeyring));
    unavailable.save_snapshot(&payload()).unwrap();
    assert!(!dir.join("snapshot.dat").exists(), "copie chiffrée périmée retirée, rien d'écrit en clair");
    assert!(unavailable.load_snapshot().is_none());
    let _ = fs::remove_dir_all(dir);
}

#[test]
fn plaintext_fallback_is_checked() {
    let dir = temp("plain");
    let storage = Storage::new(dir.clone(), Box::new(NoKeyring));
    assert!(!storage.can_remember());
    storage.save_snapshot(&payload()).unwrap();
    let back = storage.load_snapshot().unwrap();
    assert_eq!(back.filename.as_deref(), Some("export.json"));
    assert_eq!(back.data.records.len(), 2);
    assert_eq!(back.data.note(&back.data.records[0]), "dit \"facile\"");
    assert!(back.data.is_favorite(11));
    // Fichier altéré : ignoré.
    let path = dir.join("snapshot.dat");
    let mut bytes = fs::read(&path).unwrap();
    let last = bytes.len() - 1;
    bytes[last] ^= 1;
    fs::write(&path, bytes).unwrap();
    assert!(storage.load_snapshot().is_none());
    let _ = fs::remove_dir_all(dir);
}

#[test]
fn account_needs_keyring() {
    let auth = Auth { id_token: "id".into(), refresh_token: "refresh".into(), uid: "u1".into(), email: "a@b.c".into(), expires_at: 42 };
    let dir = temp("account");
    let plain = Storage::new(dir.clone(), Box::new(NoKeyring));
    plain.save_account(&auth).unwrap();
    assert!(!dir.join("account.dat").exists(), "jetons écrits sans trousseau");
    assert!(plain.load_account().is_none());

    let sealed = Storage::new(dir.clone(), Box::new(MemoryKeyring::default()));
    sealed.save_account(&auth).unwrap();
    let bytes = fs::read(dir.join("account.dat")).unwrap();
    assert!(!bytes.windows(7).any(|w| w == b"refresh"));
    assert_eq!(sealed.load_account(), Some(auth));
    fs::write(dir.join("account.bin"), b"electron").unwrap();
    sealed.remove_account().unwrap();
    assert!(sealed.load_account().is_none());
    assert!(!dir.join("account.bin").exists());
    let _ = fs::remove_dir_all(dir);
}

#[test]
fn electron_plaintext_snapshot_is_migrated() {
    let dir = temp("migrate");
    let electron = json!({
        "data": small(),
        "alternative": small(),
        "source": "cloud",
        "email": "a@b.c",
        "uid": "u1",
        "importedAt": 1_700_000_000_000i64,
        "lastSync": 1_699_000_000_000i64,
        "active": "backup-1",
    });
    fs::write(dir.join("snapshot.json"), serde_json::to_vec(&electron).unwrap()).unwrap();
    fs::write(dir.join("snapshot.bin"), b"electron").unwrap();
    let storage = Storage::new(dir.clone(), Box::new(MemoryKeyring::default()));
    let p = storage.load_snapshot().unwrap();
    assert_eq!(p.source, Source::Cloud);
    assert_eq!(p.uid.as_deref(), Some("u1"));
    assert_eq!(p.last_sync, Some(1_699_000_000_000.0));
    assert_eq!(p.active.as_deref(), Some("backup-1"));
    assert!(p.alternative.is_some());
    assert!(!dir.join("snapshot.json").exists());
    assert!(!dir.join("snapshot.bin").exists());
    assert!(dir.join("snapshot.dat").exists());
    assert_eq!(storage.load_snapshot().unwrap().data.records.len(), 2);
    let _ = fs::remove_dir_all(dir);
}

#[test]
fn import_checks_file() {
    let dir = temp("import");
    let path = dir.join("track.json");
    let mut bytes = "\u{feff}".as_bytes().to_vec();
    bytes.extend(serde_json::to_vec(&small()).unwrap());
    fs::write(&path, bytes).unwrap();
    let p = import_file(&path).unwrap();
    assert_eq!(p.source, Source::File);
    assert_eq!(p.filename.as_deref(), Some("track.json"));
    assert_eq!(p.source_name(), "track.json");

    let bad = dir.join("bad.json");
    fs::write(&bad, br#"{"exercises": []}"#).unwrap();
    assert_eq!(import_file(&bad).unwrap_err(), "Ce fichier n’est pas un export Track : exercices et séries sont requis.");
    let big = dir.join("big.json");
    fs::File::create(&big).unwrap().set_len(100 * 1024 * 1024 + 1).unwrap();
    assert_eq!(import_file(&big).unwrap_err(), "Fichier trop volumineux (100 Mo maximum).");
    let _ = fs::remove_dir_all(dir);
}

#[test]
fn source_names() {
    let mut p = payload();
    p.source = Source::Cloud;
    p.email = None;
    assert_eq!(p.source_name(), "Cloud · compte Google");
    p.email = Some("x@y.z".into());
    assert_eq!(p.source_name(), "Cloud · x@y.z");
    assert_eq!(Payload::demo().source_name(), "Démonstration · données fictives");
    p.source = Source::File;
    p.filename = None;
    assert_eq!(p.source_name(), "Fichier Track");
}

#[test]
fn csv_export() {
    let p = payload();
    let a = analyze(&p.data, &Options::default());
    let csv = export::csv_with(&p.data, &a, '.');
    let lines: Vec<&str> = csv.split("\r\n").collect();
    assert_eq!(
        lines[0],
        "\"id\";\"date_iso\";\"exercice\";\"groupe\";\"charge_kg\";\"repetitions\";\"poids_corps_kg\";\"charge_effective_kg\";\"1rm_estime_kg\";\"note\""
    );
    assert_eq!(lines.len(), 3);
    let first = time::iso_utc(p.data.records[0].date);
    assert_eq!(
        lines[1],
        format!("\"10\";\"{first}\";\"Développé couché\";\"Pectoraux\";\"80\";\"5\";\"\";\"80\";\"93.33333333333334\";\"dit \"\"facile\"\"\"")
    );
    // Protection contre les formules sur le texte saisi ; une charge négative (assistance) reste
    // un nombre lisible par le tableur.
    assert!(lines[2].contains("\"'=CMD()\";\"Autres\";\"-10\";\"8\";\"72.5\";\"62.5\";\"79.16666666666666\";\"\""));
    // Décimales de la locale (Excel en français attend la virgule).
    let fr = export::csv_with(&p.data, &a, ',');
    assert!(fr.split("\r\n").nth(2).unwrap().contains("\"-10\";\"8\";\"72,5\";\"62,5\";\"79,16666666666666\""));
    let bytes = export::file_bytes(Kind::Csv, csv);
    assert_eq!(&bytes[..3], b"\xef\xbb\xbf");
}

#[test]
fn markdown_and_json_exports() {
    let p = Payload::demo();
    let a = analyze(&p.data, &Options::default());
    let name = p.source_name();
    let cx = Context { data: &p.data, source_name: &name, demo: true, from: "2026-01-01", to: "2026-03-01", category: "", gap_minutes: 120 };
    let md = export::markdown(&cx, &a);
    assert!(md.starts_with("# Analyse Track — DÉMONSTRATION\n\nSource : Démonstration · données fictives\nPériode : 2026-01-01 → 2026-03-01\nGroupe : Tous\nFuseau : Europe/Brussels\n\n- Jours actifs : "));
    assert!(md.contains("(pause > 120 minutes)"));
    assert!(md.contains("## Observations\n\n### "));
    assert!(md.contains("## Méthodes et limites"));

    let text = export::json(&p.data, &name);
    let v: Value = serde_json::from_str(&text).unwrap();
    assert_eq!(v["records"].as_array().unwrap().len(), p.data.records.len());
    assert!(v["records"].as_array().unwrap().len() >= 1000);
    assert_eq!(v["desktopSource"], "Démonstration · données fictives");
    assert_eq!(v["timezone"], "Europe/Brussels");
    assert_eq!(v["timezoneSource"], "data");
    assert_eq!(v["goals"].as_array().unwrap().len(), 2);
    // Ordre des clés et nombres au format JavaScript.
    assert!(text.starts_with("{\n  \"exercises\": [\n    {\n      \"id\": "));
    assert!(!text.contains(".0,") && !text.contains(".0\n"));
    let keys: Vec<&str> = v.as_object().unwrap().keys().map(String::as_str).collect();
    assert!(keys.contains(&"favoriteRecordIds") && keys.contains(&"warnings") && keys.contains(&"rejected"));
}

#[test]
fn export_names() {
    let t = time::parse_iso("2026-12-08T23:30:00Z").unwrap();
    assert_eq!(Kind::Csv.default_name(t), "track-analyse-2026-12-08.csv");
    assert_eq!(Kind::Markdown.default_name(t), "track-analyse-2026-12-08.md");
    assert_eq!(Kind::Json.default_name(t), "track-analyse-2026-12-08.json");
    assert_eq!(Kind::Pdf.default_name(t), "track-rapport.pdf");
}
