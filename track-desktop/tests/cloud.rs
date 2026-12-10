//! Port des tests `cloud.test.mjs` : lecture Firestore (GET uniquement), intégrité, jetons et
//! connexion par boucle locale.

use serde_json::{Map, Value, json};
use std::collections::HashMap;
use std::io::{Read, Write};
use std::net::TcpStream;
use std::sync::atomic::AtomicBool;
use std::sync::{Arc, Mutex, mpsc};
use track_desktop::cloud::*;
use track_desktop::integrity::fingerprint;
use track_desktop::raw::RawExport;

type Route = Box<dyn Fn() -> (u16, Value) + Send + Sync>;

#[derive(Default)]
struct Fake {
    routes: HashMap<String, Route>,
    calls: Mutex<Vec<(String, String, String)>>,
}

impl Fake {
    fn route(mut self, url: &str, body: Value) -> Self {
        self.routes.insert(url.into(), Box::new(move || (200, body.clone())));
        self
    }
    fn status(mut self, url: &str, status: u16) -> Self {
        self.routes.insert(url.into(), Box::new(move || (status, json!({}))));
        self
    }
    fn dynamic(mut self, url: &str, f: impl Fn() -> (u16, Value) + Send + Sync + 'static) -> Self {
        self.routes.insert(url.into(), Box::new(f));
        self
    }
    fn calls(&self) -> Vec<(String, String, String)> {
        self.calls.lock().unwrap().clone()
    }
    fn answer(&self, method: &str, url: &str, auth: &str) -> Result<HttpResponse, String> {
        self.calls.lock().unwrap().push((method.into(), url.into(), auth.into()));
        let route = self.routes.get(url).ok_or_else(|| format!("Unexpected request {url}"))?;
        let (status, body) = route();
        Ok(HttpResponse { status, body: body.to_string().into_bytes() })
    }
}

impl Http for Fake {
    fn get(&self, url: &str, bearer: &str) -> Result<HttpResponse, String> {
        self.answer("GET", url, &format!("Bearer {bearer}"))
    }
    fn post(&self, url: &str, _: &str, _: &[u8]) -> Result<HttpResponse, String> {
        self.answer("POST", url, "")
    }
}

/// Valeur JSON → représentation Firestore REST.
fn value(v: &Value) -> Value {
    match v {
        Value::Null => json!({ "nullValue": null }),
        Value::Bool(b) => json!({ "booleanValue": b }),
        Value::Number(n) => json!({ "integerValue": n.to_string() }),
        Value::String(s) => json!({ "stringValue": s }),
        Value::Array(a) => json!({ "arrayValue": { "values": a.iter().map(value).collect::<Vec<_>>() } }),
        Value::Object(_) => json!({ "mapValue": fields(v) }),
    }
}

fn fields(x: &Value) -> Value {
    let map: Map<String, Value> = x.as_object().unwrap().iter().map(|(k, v)| (k.clone(), value(v))).collect();
    json!({ "fields": map })
}

fn config() -> CloudConfig {
    CloudConfig::parse(r#"{"apiKey":"test-api-key","projectId":"demo-track"}"#)
}

fn auth() -> Auth {
    Auth {
        uid: "user".into(),
        id_token: "test".into(),
        refresh_token: "refresh".into(),
        email: "test@example.invalid".into(),
        expires_at: track_desktop::time::now_ms() + 3_600_000,
    }
}

const ROOT: &str = "https://firestore.googleapis.com/v1/projects/demo-track/databases/(default)/documents/users/user";

fn exercise() -> Value {
    json!({ "id": 1, "name": "Test", "category": "Dos" })
}
fn record() -> Value {
    json!({ "id": 1, "exerciseId": 1, "date": 1_700_000_000_000i64, "weight": 40, "reps": 5 })
}

fn fp(v: &Value, version: u8) -> String {
    fingerprint(&RawExport::from_value(v), version, true).unwrap()
}

fn fresh(r: Result<CloudRead, String>) -> CloudSnapshot {
    match r.unwrap() {
        CloudRead::Fresh(s) => *s,
        CloudRead::Unchanged => panic!("lecture attendue"),
    }
}

fn read(fake: &Fake) -> Result<CloudRead, String> {
    read_cloud(&config(), fake, &auth(), None)
}

#[test]
fn cloud_reader_paginates_legacy_data_supplies_ids_and_performs_get_only() {
    let mut no_id = fields(&record());
    no_id["fields"].as_object_mut().unwrap().remove("id");
    no_id["name"] = json!("records/1");
    let mut ex = fields(&exercise());
    ex["name"] = json!("exercises/1");
    let fake = Fake::default()
        .route(ROOT, fields(&json!({ "last_sync": 1_700_000_000_000i64 })))
        .route(&format!("{ROOT}/exercises?pageSize=1000"), json!({ "documents": [ex] }))
        .route(&format!("{ROOT}/records?pageSize=1000"), json!({ "documents": [no_id], "nextPageToken": "next" }))
        .route(&format!("{ROOT}/records?pageSize=1000&pageToken=next"), json!({ "documents": [] }))
        .route(&format!("{ROOT}/goals?pageSize=1000"), json!({}));
    let result = fresh(read(&fake));
    let records = result.data.records.as_ref().unwrap();
    assert_eq!(records.len(), 1);
    assert_eq!(records[0].id.num(), Some(1.0));
    assert_eq!(result.data.exercises.as_ref().unwrap()[0].name.str(), Some("Test"));
    let calls = fake.calls();
    assert!(calls.iter().all(|c| c.0 == "GET"));
    assert!(calls.iter().all(|c| c.2 == "Bearer test"));
}

fn versioned(data: &Value, legacy: &Value, metadata: Value, active: &str) -> Fake {
    let mut fake = Fake::default()
        .route(ROOT, fields(&json!({ "active_backup": active, "last_sync": 1_700_000_000_000i64 })))
        .route(&format!("{ROOT}/backups/{active}"), fields(&metadata));
    for (parent, snap) in [(ROOT.to_owned(), legacy), (format!("{ROOT}/backups/{active}"), data)] {
        for key in ["exercises", "records", "goals"] {
            let docs: Vec<Value> = snap[key].as_array().unwrap().iter().map(fields).collect();
            fake = fake.route(&format!("{parent}/{key}?pageSize=1000"), json!({ "documents": docs }));
        }
    }
    fake
}

#[test]
fn versioned_data_is_selected_and_differing_historical_data_preserved() {
    let mut legacy_record = record();
    legacy_record["weight"] = json!(30);
    let legacy = json!({ "exercises": [exercise()], "records": [legacy_record], "goals": [] });
    let data = json!({ "exercises": [exercise()], "records": [record()], "goals": [] });
    let mut fake = versioned(&data, &legacy, json!({ "fingerprint": fp(&data, 1) }), "v1");
    fake = fake.route(
        ROOT,
        fields(&json!({ "active_backup": "v1", "last_sync": 1_700_000_000_000i64, "counts": { "exercises": 1, "records": 1, "goals": 0 } })),
    );
    let result = fresh(read(&fake));
    assert_eq!(result.data.records.as_ref().unwrap()[0].weight.num(), Some(40.0));
    assert_eq!(result.alternative.unwrap().records.unwrap()[0].weight.num(), Some(30.0));
    assert_eq!(result.data.exported_at.str(), Some("2023-11-14T22:13:20.000Z"));
}

#[test]
fn cloud_pointer_changes_reject_inconsistent_snapshots() {
    let n = Arc::new(Mutex::new(0));
    let mut fake = Fake::default().dynamic(ROOT, move || {
        let mut n = n.lock().unwrap();
        *n += 1;
        (200, fields(&json!({ "last_sync": *n })))
    });
    for k in ["exercises", "records", "goals"] {
        fake = fake.route(&format!("{ROOT}/{k}?pageSize=1000"), json!({}));
    }
    assert!(read(&fake).unwrap_err().contains("changé"));
}

#[test]
fn permission_errors_are_actionable() {
    let fake = Fake::default().status(ROOT, 403);
    assert!(read(&fake).unwrap_err().contains("même compte Google"));
}

#[test]
fn historical_changes_to_exercises_without_any_sets_are_still_offered() {
    let data = json!({ "exercises": [exercise()], "records": [], "goals": [] });
    let legacy = json!({ "exercises": [{ "id": 1, "name": "Ancien nom", "category": "Dos" }], "records": [], "goals": [] });
    let fake = versioned(&data, &legacy, json!({ "fingerprint_v2": fp(&data, 2), "fingerprint": fp(&data, 1) }), "v2");
    let result = fresh(read(&fake));
    assert_eq!(result.alternative.unwrap().exercises.unwrap()[0].name.str(), Some("Ancien nom"));
}

#[test]
fn matching_valid_v1_cannot_mask_corrupted_v2_metadata() {
    let data = json!({ "exercises": [exercise()], "records": [record()], "goals": [] });
    let fake = versioned(&data, &data, json!({ "fingerprint": fp(&data, 1), "fingerprint_v2": "v2:invalid" }), "v2");
    assert!(read(&fake).unwrap_err().contains("Empreinte"));
}

#[test]
fn modified_content_with_an_unchanged_fingerprint_is_refused() {
    let data = json!({ "exercises": [exercise()], "records": [record()], "goals": [] });
    let mut altered = data.clone();
    altered["records"][0]["weight"] = json!(99);
    let fake = versioned(&altered, &data, json!({ "fingerprint": fp(&data, 1) }), "v2");
    assert!(read(&fake).unwrap_err().contains("Empreinte"));
}

#[test]
fn current_profile_weight_is_restored_from_cloud_metadata_and_covered_by_integrity() {
    let legacy = json!({ "exercises": [exercise()], "records": [record()], "goals": [] });
    let mut data = legacy.clone();
    data["currentBodyweightKg"] = json!(72.35);
    let metadata = json!({
        "currentBodyweightKg": 72.35,
        "fingerprint": fp(&data, 1),
        "fingerprint_v2": fp(&legacy, 2),
        "fingerprint_v3": fp(&data, 2),
    });
    // La valeur 72.35 doit circuler comme double Firestore.
    let fake = versioned(&data, &legacy, metadata.clone(), "v2").route(&format!("{ROOT}/backups/v2"), {
        let mut f = fields(&metadata);
        f["fields"]["currentBodyweightKg"] = json!({ "doubleValue": 72.35 });
        f
    });
    let result = fresh(read(&fake));
    assert_eq!(result.data.current_bodyweight_kg.num(), Some(72.35));
    assert!(result.alternative.is_none(), "le poids du profil seul n'est pas une divergence");
    let mut other = metadata.clone();
    other["fields"] = json!(null);
    let fake = versioned(&data, &legacy, metadata, "v2").route(&format!("{ROOT}/backups/v2"), {
        let mut f = fields(&json!({
            "fingerprint": fp(&data, 1),
            "fingerprint_v3": fp(&data, 2),
        }));
        f["fields"]["currentBodyweightKg"] = json!({ "doubleValue": 75.0 });
        f
    });
    assert!(read(&fake).unwrap_err().contains("Empreinte"));
}

#[test]
fn favorites_published_by_android_are_read_without_affecting_integrity() {
    let legacy = json!({ "exercises": [exercise()], "records": [record()], "goals": [] });
    let metadata = json!({
        "fingerprint": fp(&legacy, 1),
        "fingerprint_v2": fp(&legacy, 2),
        "fingerprint_v4": "v4:android",
        "favorite_record_ids": [1, 999],
    });
    let result = fresh(read(&versioned(&legacy, &legacy, metadata, "v2")));
    let favs: Vec<f64> = result.data.favorite_record_ids.unwrap().iter().filter_map(|s| s.num()).collect();
    assert_eq!(favs, vec![1.0], "les favoris orphelins sont écartés");
    assert!(result.alternative.is_none());
}

#[test]
fn old_backups_keep_an_unknown_profile_weight() {
    let data = json!({ "exercises": [exercise()], "records": [record()], "goals": [] });
    let fake = versioned(&data, &data, json!({ "fingerprint": fp(&data, 1), "fingerprint_v2": fp(&data, 2) }), "v2");
    assert!(fresh(read(&fake)).data.current_bodyweight_kg.is_null());
}

#[test]
fn token_refresh_uses_the_token_endpoint_and_preserves_account_identity() {
    let fake = Fake::default().route(
        "https://securetoken.googleapis.com/v1/token?key=test-api-key",
        json!({ "id_token": "new", "refresh_token": "new-refresh", "expires_in": "3600" }),
    );
    let refreshed = refresh(&config(), &fake, &Auth { expires_at: 0, ..auth() }, 1000).unwrap();
    assert_eq!(refreshed.uid, "user");
    assert_eq!(refreshed.id_token, "new");
    assert_eq!(refreshed.expires_at, 1000 + 3_600_000);
    assert_eq!(fake.calls()[0].0, "POST");
}

#[test]
fn token_refresh_distinguishes_a_revoked_token_from_a_service_outage() {
    const URL: &str = "https://securetoken.googleapis.com/v1/token?key=test-api-key";
    let expired = Auth { expires_at: 0, ..auth() };
    let err = refresh(&config(), &Fake::default().status(URL, 400), &expired, 1000).unwrap_err();
    assert!(err.contains("expiré"), "{err}");
    for status in [429, 503] {
        let err = refresh(&config(), &Fake::default().status(URL, status), &expired, 1000).unwrap_err();
        assert!(!err.contains("expiré") && err.contains(&status.to_string()), "{err}");
    }
}

#[test]
fn empty_historical_collections_are_not_offered_as_a_second_history() {
    let legacy = json!({ "exercises": [], "records": [], "goals": [] });
    let data = json!({ "exercises": [exercise()], "records": [record()], "goals": [] });
    let fake = versioned(&data, &legacy, json!({ "fingerprint_v2": fp(&data, 2), "fingerprint": fp(&data, 1) }), "v2");
    assert!(fresh(read(&fake)).alternative.is_none());
}

#[test]
fn a_malformed_historical_document_does_not_block_the_verified_backup() {
    let mut bad = record();
    bad["date"] = json!("2023-11-14T22:13:20Z");
    let legacy = json!({ "exercises": [exercise()], "records": [bad], "goals": [] });
    let data = json!({ "exercises": [exercise()], "records": [record()], "goals": [] });
    let fake = versioned(&data, &legacy, json!({ "fingerprint_v2": fp(&data, 2), "fingerprint": fp(&data, 1) }), "v2");
    let result = fresh(read(&fake));
    assert_eq!(result.data.records.as_ref().unwrap()[0].weight.num(), Some(40.0));
    // Conservé à part : la série invalide sera exclue (et comptée) à la normalisation.
    let alt = track_desktop::data::normalize(&result.alternative.unwrap()).unwrap();
    assert_eq!((alt.records.len(), alt.rejected), (0, 1));
}

#[test]
fn an_unchanged_backup_is_not_read_again() {
    let root = fields(&json!({ "active_backup": "v3", "last_sync": 1_700_000_000_000i64 }));
    let fake = Fake::default().route(ROOT, root.clone());
    let previous = Previous { uid: "user".into(), active: Some("v3".into()), last_sync: Some(1_700_000_000_000.0) };
    assert!(matches!(read_cloud(&config(), &fake, &auth(), Some(&previous)), Ok(CloudRead::Unchanged)));
    assert_eq!(fake.calls().len(), 1);
    // Une autre synchro, un autre pointeur ou un autre compte relisent tout.
    for other in [
        Previous { last_sync: Some(1.0), ..previous.clone() },
        Previous { active: Some("v2".into()), ..previous.clone() },
        Previous { uid: "other".into(), ..previous.clone() },
    ] {
        let fake = Fake::default().route(ROOT, root.clone());
        let err = read_cloud(&config(), &fake, &auth(), Some(&other)).err().unwrap();
        assert!(err.contains("Unexpected request"), "{err}");
    }
}

fn http(addr: &str, request: &str) -> (u16, String) {
    let mut s = TcpStream::connect(addr).unwrap();
    s.write_all(request.as_bytes()).unwrap();
    let mut out = String::new();
    s.read_to_string(&mut out).unwrap();
    let status = out.split_whitespace().nth(1).unwrap().parse().unwrap();
    (status, out)
}

struct Verifier;
impl Http for Verifier {
    fn get(&self, _: &str, _: &str) -> Result<HttpResponse, String> {
        Err("inattendu".into())
    }
    fn post(&self, url: &str, _: &str, body: &[u8]) -> Result<HttpResponse, String> {
        assert!(url.starts_with("https://identitytoolkit.googleapis.com/v1/accounts:lookup?key="));
        assert!(String::from_utf8_lossy(body).contains("verified-token"));
        let users =
            json!({ "users": [{ "localId": "owner", "email": "test@example.invalid", "providerUserInfo": [{ "providerId": "google.com" }] }] });
        Ok(HttpResponse { status: 200, body: users.to_string().into_bytes() })
    }
}

#[test]
fn loopback_login_serves_only_the_nonce_page_and_verifies_google_tokens() {
    let (tx, rx) = mpsc::channel::<String>();
    let cancel = Arc::new(AtomicBool::new(false));
    let c = cancel.clone();
    let pending = std::thread::spawn(move || {
        track_desktop::login::login(
            &config(),
            Arc::new(Verifier),
            &|url: &str| {
                tx.send(url.to_owned()).unwrap();
                Ok(())
            },
            &c,
        )
    });
    let url = rx.recv().unwrap();
    let rest = url.strip_prefix("http://localhost:").unwrap();
    let (port, nonce) = rest.split_once('/').unwrap();
    let addr = format!("127.0.0.1:{port}");
    let host = format!("Host: localhost:{port}\r\n");
    let (status, page) = http(&addr, &format!("GET /{nonce} HTTP/1.1\r\n{host}\r\n"));
    assert_eq!(status, 200);
    assert!(page.contains("Continuer avec Google"));
    assert!(page.contains("Content-Security-Policy"));
    assert!(page.contains("test-api-key"));
    assert_eq!(http(&addr, &format!("GET /firebase-auth-compat.js HTTP/1.1\r\n{host}\r\n")).0, 200);
    assert_eq!(http(&addr, &format!("GET /wrong HTTP/1.1\r\n{host}\r\n")).0, 404);
    assert_eq!(http(&addr, &format!("GET /{nonce} HTTP/1.1\r\nHost: evil.invalid\r\n\r\n")).0, 403);
    let body = r#"{"idToken":"verified-token","refreshToken":"refresh"}"#;
    let post = |origin: &str| {
        format!(
            "POST /complete/{nonce} HTTP/1.1\r\n{host}Origin: {origin}\r\nContent-Type: application/json\r\nContent-Length: {}\r\n\r\n{body}",
            body.len()
        )
    };
    assert_eq!(http(&addr, &post("http://untrusted.invalid")).0, 404);
    assert_eq!(http(&addr, &post(&format!("http://localhost:{port}"))).0, 200);
    let result = pending.join().unwrap().unwrap();
    assert_eq!(result.uid, "owner");
    assert_eq!(result.id_token, "verified-token");
}

#[test]
fn login_can_be_cancelled() {
    let cancel = Arc::new(AtomicBool::new(false));
    let c = cancel.clone();
    let pending = std::thread::spawn(move || track_desktop::login::login(&config(), Arc::new(Verifier), &|_: &str| Ok(()), &c));
    std::thread::sleep(std::time::Duration::from_millis(100));
    cancel.store(true, std::sync::atomic::Ordering::SeqCst);
    assert_eq!(pending.join().unwrap().unwrap_err(), "Connexion annulée.");
}

#[test]
fn missing_configuration_is_explained() {
    let err = read_cloud(&CloudConfig::default(), &Fake::default(), &auth(), None).err().unwrap();
    assert!(err.contains("firebase-config.json"));
}

#[test]
fn backend_sync_saves_then_skips_an_unchanged_backup_and_logout_clears_it() {
    use track_desktop::backend::Backend;
    use track_desktop::storage::{MemoryKeyring, Source, Storage};
    let dir = std::env::temp_dir().join(format!("track-backend-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    let storage = Storage::new(dir.clone(), Box::new(MemoryKeyring::default()));
    storage.save_account(&auth()).unwrap();
    let data = json!({ "exercises": [exercise()], "records": [record()], "goals": [] });
    let fake = Arc::new(versioned(&data, &data, json!({ "fingerprint": fp(&data, 1) }), "v1"));
    let backend = Backend::new(storage, config(), fake.clone(), Box::new(|_| Err("pas de navigateur".into())));
    let restored = backend.restore();
    assert_eq!(restored.account.as_deref(), Some("test@example.invalid"));
    assert!(restored.payload.is_none());
    assert!(restored.can_remember);

    let first = backend.sync().unwrap();
    assert_eq!(first.source, Source::Cloud);
    assert_eq!(first.uid.as_deref(), Some("user"));
    assert_eq!(first.data.records.len(), 1);
    assert!(dir.join("snapshot.dat").exists());
    let calls = fake.calls().len();
    let again = backend.sync().unwrap();
    assert!(Arc::ptr_eq(&first, &again), "sauvegarde inchangée relue");
    assert!(fake.calls().len() - calls <= 2);
    assert!(fake.calls().iter().all(|c| c.0 == "GET"));

    backend.logout().unwrap();
    assert!(backend.last().is_none());
    assert!(backend.account().is_none());
    assert!(!dir.join("snapshot.dat").exists());
    assert!(!dir.join("account.dat").exists());
    assert_eq!(backend.sync().unwrap_err(), "Connecte ton compte Google pour lire la sauvegarde Track.");
    let _ = std::fs::remove_dir_all(dir);
}

#[test]
fn google_services_json_of_the_android_app_is_accepted_as_configuration() {
    let c = CloudConfig::parse(
        r#"{"project_info":{"project_number":"1","project_id":"demo-track"},
            "client":[{"client_info":{},"api_key":[]},{"api_key":[{"current_key":"AIza-test_key"}]}]}"#,
    );
    assert_eq!(c.api_key, "AIza-test_key");
    assert_eq!(c.project_id, "demo-track");
    assert_eq!(c.auth_domain, "demo-track.firebaseapp.com");
    assert!(c.require().is_ok());
    assert_eq!(CloudConfig::parse(&c.to_json()), c, "format firebase-config.json relu à l'identique");

    // Valeurs inattendues (insérées dans des adresses et l'en-tête CSP) : refusées.
    let bad = CloudConfig::parse(r#"{"apiKey":"k; script-src *","projectId":"demo-track"}"#);
    assert_eq!(bad.require().unwrap_err(), "Configuration Firebase invalide.");
    assert!(CloudConfig::parse(r#"{"project_info":{}}"#).require().is_err());
    assert!(CloudConfig::parse("pas du json").require().is_err());
}

#[test]
fn configuration_chosen_in_the_app_is_saved_in_the_profile_and_reused() {
    use track_desktop::backend::Backend;
    use track_desktop::storage::{MemoryKeyring, Storage};
    let dir = std::env::temp_dir().join(format!("track-config-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();
    let backend = Backend::new(
        Storage::new(dir.join("profil"), Box::new(MemoryKeyring::default())),
        CloudConfig::default(),
        Arc::new(Fake::default()),
        Box::new(|_| Err("pas de navigateur".into())),
    );
    assert!(!backend.has_config());

    let wrong = dir.join("autre.json");
    std::fs::write(&wrong, r#"{"exercises":[]}"#).unwrap();
    assert!(backend.configure(&wrong).is_err());
    assert!(!backend.has_config());

    let file = dir.join("google-services.json");
    std::fs::write(&file, r#"{"project_info":{"project_id":"demo-track"},"client":[{"api_key":[{"current_key":"test-api-key"}]}]}"#).unwrap();
    backend.configure(&file).unwrap();
    assert!(backend.has_config());
    let saved = CloudConfig::load(Some(&dir.join("profil")));
    assert_eq!(saved.project_id, "demo-track");
    assert_eq!(saved.api_key, "test-api-key");
    // La connexion part bien avec cette configuration (ici, sans navigateur disponible).
    assert_eq!(backend.login().unwrap_err(), "pas de navigateur");
    let _ = std::fs::remove_dir_all(dir);
}
