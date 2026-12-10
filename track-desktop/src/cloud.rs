//! Lecture de la sauvegarde Track dans Firestore (REST, lecture seule) avec le compte Google du
//! propriétaire. Aucune requête d'écriture n'est émise.

use crate::integrity::{fingerprint, verify_snapshot};
use crate::raw::{RawExercise, RawExport, RawRecord, Scalar};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::time::Duration;

/// Nom du fichier de configuration dans le dossier de profil.
pub const CONFIG_FILE: &str = "firebase-config.json";

/// Configuration cliente Firebase (publique, pas une clé d'administration).
#[derive(Clone, Debug, Default, Deserialize, Serialize, PartialEq)]
#[serde(rename_all = "camelCase", default)]
pub struct CloudConfig {
    pub api_key: String,
    pub project_id: String,
    pub auth_domain: String,
}

impl CloudConfig {
    /// Lit `firebase-config.json` (`apiKey`, `projectId`, `authDomain`) ou directement le
    /// `google-services.json` de l'application Android (`project_info`, `client[].api_key`).
    pub fn parse(json: &str) -> CloudConfig {
        let value: Value = serde_json::from_str(json).unwrap_or(Value::Null);
        let mut c = match value.get("project_info") {
            Some(info) => CloudConfig {
                project_id: info.get("project_id").and_then(Value::as_str).unwrap_or_default().to_owned(),
                api_key: value
                    .get("client")
                    .and_then(Value::as_array)
                    .into_iter()
                    .flatten()
                    .filter_map(|c| c.get("api_key")?.as_array()?.iter().find_map(|k| k.get("current_key")?.as_str()))
                    .find(|k| !k.is_empty())
                    .unwrap_or_default()
                    .to_owned(),
                auth_domain: String::new(),
            },
            None => serde_json::from_value(value).unwrap_or_default(),
        };
        c.api_key = c.api_key.trim().to_owned();
        c.project_id = c.project_id.trim().to_owned();
        c.auth_domain = c.auth_domain.trim().to_owned();
        if c.auth_domain.is_empty() && !c.project_id.is_empty() {
            c.auth_domain = format!("{}.firebaseapp.com", c.project_id);
        }
        c
    }

    /// Configuration complète et plausible : identifiants Firebase sans caractère inattendu (ils sont
    /// insérés dans des adresses et dans l'en-tête CSP de la page de connexion).
    pub fn is_valid(&self) -> bool {
        let ok = |s: &str, extra: &[char]| !s.is_empty() && s.len() <= 200 && s.chars().all(|c| c.is_ascii_alphanumeric() || extra.contains(&c));
        ok(&self.api_key, &['-', '_']) && ok(&self.project_id, &['-']) && ok(&self.auth_domain, &['-', '.'])
    }

    /// Configuration au format `firebase-config.json`.
    pub fn to_json(&self) -> String {
        serde_json::to_string_pretty(self).unwrap_or_default()
    }

    /// Configuration intégrée à la compilation, remplaçable par un `firebase-config.json` placé dans le
    /// dossier de profil. Pas à côté de l'exécutable : un fichier déposé dans le même dossier (par
    /// exemple Téléchargements) pourrait sinon envoyer la connexion vers un autre projet Firebase.
    pub fn load(profile_dir: Option<&std::path::Path>) -> CloudConfig {
        if let Some(dir) = profile_dir
            && let Ok(text) = std::fs::read_to_string(dir.join(CONFIG_FILE))
        {
            let c = CloudConfig::parse(&text);
            if c.require().is_ok() {
                return c;
            }
        }
        CloudConfig::parse(include_str!(concat!(env!("OUT_DIR"), "/firebase-config.json")))
    }

    pub fn require(&self) -> Result<(), String> {
        if self.api_key.is_empty() || self.project_id.is_empty() {
            return Err("Configuration Firebase manquante : choisis le fichier google-services.json de Track (ou un firebase-config.json).".into());
        }
        if !self.is_valid() {
            return Err("Configuration Firebase invalide.".into());
        }
        Ok(())
    }
}

/// Jetons du compte Google connecté.
#[derive(Clone, Debug, Deserialize, Serialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Auth {
    pub id_token: String,
    pub refresh_token: String,
    pub uid: String,
    pub email: String,
    pub expires_at: i64,
}

pub struct HttpResponse {
    pub status: u16,
    pub body: Vec<u8>,
}

impl HttpResponse {
    pub fn ok(&self) -> bool {
        (200..300).contains(&self.status)
    }
    pub fn json(&self) -> Result<Value, String> {
        serde_json::from_slice(&self.body).map_err(|_| "Réponse du serveur illisible.".to_owned())
    }
}

/// Accès réseau, remplaçable dans les tests.
pub trait Http: Send + Sync {
    fn get(&self, url: &str, bearer: &str) -> Result<HttpResponse, String>;
    fn post(&self, url: &str, content_type: &str, body: &[u8]) -> Result<HttpResponse, String>;
}

/// Client HTTPS réel : rustls + magasin de certificats du système, délais bornés.
pub struct NetHttp {
    agent: ureq::Agent,
}

impl NetHttp {
    pub fn new() -> NetHttp {
        let tls = ureq::tls::TlsConfig::builder().provider(ureq::tls::TlsProvider::Rustls).root_certs(ureq::tls::RootCerts::PlatformVerifier).build();
        let agent = ureq::Agent::config_builder()
            .tls_config(tls)
            .http_status_as_error(false)
            .timeout_global(Some(Duration::from_secs(30)))
            .user_agent("TrackAnalytics/2")
            .build()
            .new_agent();
        NetHttp { agent }
    }

    fn finish(r: Result<ureq::http::Response<ureq::Body>, ureq::Error>) -> Result<HttpResponse, String> {
        let mut r = r.map_err(|e| match e {
            ureq::Error::Timeout(_) => "Délai réseau dépassé.".to_owned(),
            ureq::Error::Io(_) | ureq::Error::HostNotFound | ureq::Error::ConnectionFailed => "Connexion réseau impossible.".to_owned(),
            other => format!("Erreur réseau : {other}"),
        })?;
        let status = r.status().as_u16();
        let body = r.body_mut().with_config().limit(256 * 1024 * 1024).read_to_vec().map_err(|e| format!("Erreur réseau : {e}"))?;
        Ok(HttpResponse { status, body })
    }
}

impl Default for NetHttp {
    fn default() -> Self {
        NetHttp::new()
    }
}

impl Http for NetHttp {
    fn get(&self, url: &str, bearer: &str) -> Result<HttpResponse, String> {
        NetHttp::finish(self.agent.get(url).header("Authorization", &format!("Bearer {bearer}")).call())
    }
    fn post(&self, url: &str, content_type: &str, body: &[u8]) -> Result<HttpResponse, String> {
        NetHttp::finish(
            self.agent.post(url).header("Content-Type", content_type).config().timeout_global(Some(Duration::from_secs(20))).build().send(body),
        )
    }
}

/// Encodage `encodeURIComponent`.
pub fn encode_component(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || b"-_.!~*'()".contains(&b) {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{b:02X}"));
        }
    }
    out
}

/// Encodage `application/x-www-form-urlencoded` (`URLSearchParams`).
pub fn encode_form(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for b in s.bytes() {
        match b {
            b' ' => out.push('+'),
            b'*' | b'-' | b'.' | b'_' => out.push(b as char),
            _ if b.is_ascii_alphanumeric() => out.push(b as char),
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

/// Renouvelle le jeton d'identité s'il expire dans moins d'une minute.
pub fn refresh(config: &CloudConfig, http: &dyn Http, auth: &Auth, now: i64) -> Result<Auth, String> {
    config.require()?;
    if auth.expires_at > now + 60_000 {
        return Ok(auth.clone());
    }
    let body = format!("grant_type=refresh_token&refresh_token={}", encode_form(&auth.refresh_token));
    let r = http.post(
        &format!("https://securetoken.googleapis.com/v1/token?key={}", config.api_key),
        "application/x-www-form-urlencoded",
        body.as_bytes(),
    )?;
    let expired = || "La connexion a expiré. Reconnecte ton compte Google.".to_owned();
    if !r.ok() {
        // 400/401/403 : jeton refusé. Autres statuts (429, 5xx…) : incident passager du service,
        // le compte reste valide.
        return Err(if matches!(r.status, 400 | 401 | 403) {
            expired()
        } else {
            format!("Renouvellement de la connexion impossible pour le moment ({}). Réessaie dans un instant.", r.status)
        });
    }
    let j = r.json()?;
    let text = |k: &str| j.get(k).and_then(Value::as_str).map(str::to_owned).ok_or_else(expired);
    let expires_in = j.get("expires_in").map(|v| Scalar::from_value(v).to_number()).unwrap_or(f64::NAN);
    Ok(Auth {
        id_token: text("id_token")?,
        refresh_token: text("refresh_token")?,
        expires_at: now + if expires_in.is_finite() { (expires_in * 1000.0) as i64 } else { 0 },
        ..auth.clone()
    })
}

/// Valeur Firestore → JSON (même conversion que la version Electron).
pub fn decode(v: &Value) -> Value {
    let Some(o) = v.as_object() else { return Value::Null };
    if o.contains_key("nullValue") {
        return Value::Null;
    }
    if let Some(s) = o.get("stringValue") {
        return s.clone();
    }
    if let Some(b) = o.get("booleanValue") {
        return b.clone();
    }
    if let Some(i) = o.get("integerValue") {
        let n = Scalar::from_value(i).to_number();
        return serde_json::Number::from_f64(n).map_or(Value::Null, Value::Number);
    }
    if let Some(d) = o.get("doubleValue") {
        return d.clone();
    }
    if let Some(t) = o.get("timestampValue") {
        return t.clone();
    }
    if let Some(a) = o.get("arrayValue") {
        let values = a.get("values").and_then(Value::as_array);
        return Value::Array(values.map(|v| v.iter().map(decode).collect()).unwrap_or_default());
    }
    if let Some(m) = o.get("mapValue") {
        return Value::Object(fields(m));
    }
    Value::Null
}

fn fields(d: &Value) -> Map<String, Value> {
    d.get("fields").and_then(Value::as_object).map(|f| f.iter().map(|(k, v)| (k.clone(), decode(v))).collect()).unwrap_or_default()
}

/// Dernière lecture cloud, pour éviter de tout relire si la sauvegarde n'a pas changé.
#[derive(Clone, Debug, PartialEq)]
pub struct Previous {
    pub uid: String,
    pub last_sync: Option<f64>,
    pub active: Option<String>,
}

#[derive(Debug)]
pub struct CloudSnapshot {
    pub data: RawExport,
    pub alternative: Option<RawExport>,
    pub last_sync: Option<f64>,
    pub active: Option<String>,
}

#[derive(Debug)]
pub enum CloudRead {
    Unchanged,
    Fresh(Box<CloudSnapshot>),
}

const COLLECTIONS: [&str; 3] = ["exercises", "records", "goals"];
const MAX_DOCUMENTS: usize = 500_000;

struct Reader<'a> {
    http: &'a dyn Http,
    token: &'a str,
}

impl Reader<'_> {
    fn get(&self, url: &str, optional: bool) -> Result<Value, String> {
        let r = self.http.get(url, self.token)?;
        if optional && r.status == 404 {
            return Ok(Value::Object(Map::new()));
        }
        if !r.ok() {
            return Err(if r.status == 403 {
                "Accès refusé. Utilise le même compte Google que dans Track et vérifie les règles Firestore.".into()
            } else {
                format!("Lecture cloud impossible ({}).", r.status)
            });
        }
        r.json()
    }

    /// Documents d'une collection, page par page, convertis au fil de l'eau.
    fn rows(&self, parent: &str, name: &str) -> Result<Vec<Value>, String> {
        let mut out = Vec::new();
        let mut token: Option<String> = None;
        loop {
            let mut q = String::from("pageSize=1000");
            if let Some(t) = &token {
                q.push_str("&pageToken=");
                q.push_str(&encode_form(t));
            }
            let page = self.get(&format!("{parent}/{name}?{q}"), false)?;
            for d in page.get("documents").and_then(Value::as_array).into_iter().flatten() {
                let mut x = fields(d);
                if x.get("id").is_none_or(Value::is_null) {
                    let id = d.get("name").and_then(Value::as_str).and_then(|n| n.rsplit('/').next()).unwrap_or("");
                    let value = if name == "goals" {
                        Value::String(id.to_owned())
                    } else {
                        serde_json::Number::from_f64(crate::raw::string_to_number(id)).map_or(Value::Null, Value::Number)
                    };
                    x.insert("id".into(), value);
                }
                out.push(Value::Object(x));
            }
            token = page.get("nextPageToken").and_then(Value::as_str).map(str::to_owned);
            if out.len() > MAX_DOCUMENTS {
                return Err("Sauvegarde trop volumineuse.".into());
            }
            if token.is_none() {
                return Ok(out);
            }
        }
    }

    /// Exercices, séries et objectifs lus en parallèle.
    fn snapshot(&self, parent: &str) -> Result<RawExport, String> {
        let [exercises, records, goals] = std::thread::scope(|s| {
            let handles = COLLECTIONS.map(|name| s.spawn(move || self.rows(parent, name)));
            handles.map(|h| h.join().unwrap_or_else(|_| Err("Lecture cloud interrompue.".into())))
        });
        let (exercises, records, goals) = (exercises?, records?, goals?);
        Ok(RawExport {
            is_object: true,
            exercises: Some(exercises.iter().map(|v| RawExercise::deserialize(v).unwrap_or_default()).collect()),
            records: Some(records.iter().map(|v| RawRecord::deserialize(v).unwrap_or_default()).collect()),
            goals: Some(goals),
            ..RawExport::default()
        })
    }
}

/// Fuseau publié par l'application Android, s'il est valide.
fn valid_zone(v: Option<&Value>) -> Option<String> {
    let z = v?.as_str()?;
    crate::time::Zone::get(z).map(|_| z.to_owned())
}

fn truthy(v: Option<&Value>) -> bool {
    crate::raw::value_truthy(v)
}

/// Lit la dernière sauvegarde du compte. `previous` : dernière lecture cloud de ce compte ; si le
/// pointeur et la date de synchronisation n'ont pas changé, une seule lecture suffit.
pub fn read_cloud(config: &CloudConfig, http: &dyn Http, auth: &Auth, previous: Option<&Previous>) -> Result<CloudRead, String> {
    config.require()?;
    let base = format!(
        "https://firestore.googleapis.com/v1/projects/{}/databases/(default)/documents/users/{}",
        config.project_id,
        encode_component(&auth.uid)
    );
    let reader = Reader { http, token: &auth.id_token };
    let root = fields(&reader.get(&base, true)?);
    let active = root.get("active_backup").filter(|v| truthy(Some(v))).cloned();
    let active_name = active.as_ref().map(|v| Scalar::from_value(v).to_js_string());
    let last_sync = root.get("last_sync").filter(|v| !v.is_null()).cloned();
    let last_sync_ms = last_sync.as_ref().and_then(|v| match v {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => crate::time::parse_iso(s).map(|t| t as f64),
        _ => None,
    });
    if let Some(p) = previous
        && p.uid == auth.uid
        && last_sync_ms.is_some()
        && p.last_sync == last_sync_ms
        && p.active == active_name
    {
        return Ok(CloudRead::Unchanged);
    }
    let legacy = reader.snapshot(&base)?;
    let (mut data, alternative) = match &active_name {
        None => (legacy, None),
        Some(active) => {
            let parent = format!("{base}/backups/{}", encode_component(active));
            let metadata = Value::Object(fields(&reader.get(&parent, false)?));
            if !truthy(metadata.get("fingerprint")) {
                return Err("Sauvegarde cloud incomplète. Relance la synchronisation sur le téléphone.".into());
            }
            let mut snap = reader.snapshot(&parent)?;
            if let Some(w) = metadata.get("currentBodyweightKg").filter(|v| !v.is_null()) {
                snap.current_bodyweight_kg = Scalar::from_value(w);
            }
            verify_snapshot(&snap, &metadata)?;
            // Favoris publiés par l'app Android (hors des empreintes v2/v3 vérifiées ci-dessus).
            if let Some(ids) = metadata.get("favorite_record_ids").and_then(Value::as_array) {
                let known: std::collections::HashSet<i64> = snap.records.iter().flatten().filter_map(|r| r.id.safe_integer()).collect();
                snap.favorite_record_ids =
                    Some(ids.iter().map(Scalar::from_value).filter(|s| s.safe_integer().is_some_and(|id| known.contains(&id))).collect());
            }
            if let Some(counts) = root.get("counts").filter(|c| truthy(Some(c))) {
                let lens =
                    [snap.exercises.as_ref().map_or(0, Vec::len), snap.records.as_ref().map_or(0, Vec::len), snap.goals.as_ref().map_or(0, Vec::len)];
                let mismatch = COLLECTIONS.iter().zip(lens).any(|(k, n)| crate::raw::value_to_number(counts.get(*k)) != n as f64);
                if mismatch {
                    return Err("La sauvegarde cloud est incomplète. Synchronise à nouveau sur le téléphone.".into());
                }
            }
            // Les collections historiques ne contenaient jamais les métadonnées du profil : seules
            // les séances sont comparées. Deux historiques différents sont conservés tous les deux.
            // Collections historiques vides (compte récent ou migré) : rien à proposer. Une collection
            // historique illisible ne bloque pas la sauvegarde active, déjà vérifiée : elle est
            // conservée comme historique distinct et validée à part.
            let differs = !legacy.is_empty()
                && match fingerprint(&legacy, 2, true) {
                    Ok(old) => fingerprint(&snap, 2, false)? != old,
                    Err(_) => true,
                };
            (snap, differs.then_some(legacy))
        }
    };
    let latest = fields(&reader.get(&base, true)?);
    if latest.get("active_backup") != root.get("active_backup") || latest.get("last_sync") != root.get("last_sync") {
        return Err("La sauvegarde a changé pendant la lecture. Actualise à nouveau.".into());
    }
    if truthy(last_sync.as_ref()) {
        let ms = last_sync_ms.ok_or("Date de synchronisation invalide.")?;
        data.exported_at = Scalar::Str(crate::time::iso_utc(ms as i64).into());
    }
    if let Some(zone) = valid_zone(root.get("timezone")) {
        data.timezone = Scalar::Str(zone.into());
    }
    Ok(CloudRead::Fresh(Box::new(CloudSnapshot { data, alternative, last_sync: last_sync_ms.filter(|v| *v != 0.0), active: active_name })))
}
