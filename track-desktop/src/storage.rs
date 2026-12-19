//! Profil local : copie de l'historique pour la réouverture hors ligne et jetons du compte.
//!
//! Les fichiers sont chiffrés (ChaCha20-Poly1305) avec une clé aléatoire de 256 bits conservée dans
//! le trousseau du système (Gestionnaire d'identification Windows, Trousseau macOS, Secret Service
//! sous Linux). Sans trousseau, comme la version Electron sans `safeStorage` : la copie de
//! l'historique reste lisible sur le disque (avec une somme de contrôle) et le compte n'est gardé
//! qu'en mémoire.
//!
//! L'historique est stocké déjà validé, au format binaire compact `postcard` : la réouverture
//! évite l'analyse JSON et la normalisation complètes de la version Electron.

use crate::cloud::Auth;
use crate::data::{self, Dataset};
use crate::raw::RawExport;
use chacha20poly1305::aead::{Aead, KeyInit, Payload as AeadPayload};
use chacha20poly1305::{ChaCha20Poly1305, Key, Nonce};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::fs;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

/// Nom du dossier de profil : le même que celui de la version Electron (`userData`).
pub const APP_DIR: &str = "Track Analytics";
pub const MAX_IMPORT_BYTES: u64 = 100 * 1024 * 1024;

const SNAPSHOT: &str = "snapshot.dat";
const ACCOUNT: &str = "account.dat";
/// Fichiers de la version Electron.
const LEGACY_SNAPSHOT_JSON: &str = "snapshot.json";
const LEGACY_SNAPSHOT_BIN: &str = "snapshot.bin";
const LEGACY_ACCOUNT_BIN: &str = "account.bin";

const MAGIC_SEALED: &[u8; 4] = b"TRK\x01";
const MAGIC_PLAIN: &[u8; 4] = b"TRP\x01";
/// 2 : RIR et RPE d'origine conservés (la version 1 ne gardait que la réserve calculée).
const FORMAT_VERSION: u8 = 2;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum Source {
    File,
    Cloud,
    Demo,
}

/// Source chargée : l'historique validé et son origine.
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Payload {
    pub source: Source,
    pub filename: Option<String>,
    pub email: Option<String>,
    pub uid: Option<String>,
    pub imported_at: i64,
    /// Date de la sauvegarde cloud (ms).
    pub last_sync: Option<f64>,
    /// Pointeur de sauvegarde active lu dans le cloud.
    pub active: Option<String>,
    pub data: Dataset,
    /// Collections historiques, lorsqu'elles diffèrent de la sauvegarde active.
    pub alternative: Option<Dataset>,
}

impl Payload {
    pub fn demo() -> Payload {
        Payload {
            source: Source::Demo,
            filename: None,
            email: None,
            uid: None,
            imported_at: crate::time::now_ms(),
            last_sync: None,
            active: None,
            data: crate::demo::demo_data(),
            alternative: None,
        }
    }

    /// Libellé de la source (`sourceName` de la version Electron).
    pub fn source_name(&self) -> String {
        match self.source {
            Source::Demo => "Démonstration · données fictives".into(),
            Source::Cloud => format!("Cloud · {}", self.email.as_deref().filter(|e| !e.is_empty()).unwrap_or("compte Google")),
            Source::File => self.filename.clone().filter(|f| !f.is_empty()).unwrap_or_else(|| "Fichier Track".into()),
        }
    }

    fn finish(&mut self) -> Result<(), String> {
        self.data.finish()?;
        self.data.check()?;
        if let Some(alt) = &mut self.alternative {
            alt.finish()?;
            alt.check()?;
        }
        Ok(())
    }
}

/// Fichier choisi par l'utilisateur : export Track (`.json` ou `.txt`), 100 Mo au maximum.
pub fn import_file(path: &Path) -> Result<Payload, String> {
    let meta = fs::metadata(path).map_err(|e| format!("Fichier illisible : {e}"))?;
    if meta.len() > MAX_IMPORT_BYTES {
        return Err("Fichier trop volumineux (100 Mo maximum).".into());
    }
    let bytes = fs::read(path).map_err(|e| format!("Fichier illisible : {e}"))?;
    let raw = RawExport::from_json(&bytes)?;
    drop(bytes);
    let data = data::normalize(&raw)?;
    Ok(Payload {
        source: Source::File,
        filename: path.file_name().map(|n| n.to_string_lossy().into_owned()),
        email: None,
        uid: None,
        imported_at: crate::time::now_ms(),
        last_sync: None,
        active: None,
        data,
        alternative: None,
    })
}

/// Clé de chiffrement locale.
pub trait KeyStore: Send + Sync {
    /// Clé existante ; `Err` si le trousseau est indisponible.
    fn get(&self) -> Result<Option<[u8; 32]>, String>;
    /// Enregistre une nouvelle clé.
    fn set(&self, key: &[u8; 32]) -> Result<(), String>;
}

/// Trousseau du système.
pub struct SystemKeyring;

const KEYRING_SERVICE: &str = "Track Analytics";
const KEYRING_USER: &str = "storage-key";

impl KeyStore for SystemKeyring {
    fn get(&self) -> Result<Option<[u8; 32]>, String> {
        let entry = keyring::v1::Entry::new(KEYRING_SERVICE, KEYRING_USER).map_err(|e| e.to_string())?;
        match entry.get_secret() {
            Ok(secret) => Ok(secret.as_slice().try_into().ok()),
            Err(keyring::v1::Error::NoEntry) => Ok(None),
            Err(e) => Err(e.to_string()),
        }
    }

    fn set(&self, key: &[u8; 32]) -> Result<(), String> {
        let entry = keyring::v1::Entry::new(KEYRING_SERVICE, KEYRING_USER).map_err(|e| e.to_string())?;
        entry.set_secret(key).map_err(|e| e.to_string())
    }
}

/// Aucun trousseau (tests, environnement sans service de secrets).
pub struct NoKeyring;

impl KeyStore for NoKeyring {
    fn get(&self) -> Result<Option<[u8; 32]>, String> {
        Err("Trousseau indisponible.".into())
    }
    fn set(&self, _: &[u8; 32]) -> Result<(), String> {
        Err("Trousseau indisponible.".into())
    }
}

/// Clé gardée en mémoire (tests).
#[derive(Default)]
pub struct MemoryKeyring(pub Mutex<Option<[u8; 32]>>);

impl KeyStore for MemoryKeyring {
    fn get(&self) -> Result<Option<[u8; 32]>, String> {
        Ok(*self.0.lock().unwrap())
    }
    fn set(&self, key: &[u8; 32]) -> Result<(), String> {
        *self.0.lock().unwrap() = Some(*key);
        Ok(())
    }
}

enum KeyState {
    Unknown,
    Unavailable,
    Missing,
    Ready(Box<Key>),
}

pub struct Storage {
    dir: PathBuf,
    keys: Box<dyn KeyStore>,
    key: Mutex<KeyState>,
}

impl Storage {
    /// Dossier de profil par défaut : `%APPDATA%\Track Analytics`, `~/.config/Track Analytics`,
    /// `~/Library/Application Support/Track Analytics` (identique à Electron).
    pub fn default_dir() -> Option<PathBuf> {
        directories::BaseDirs::new().map(|d| d.config_dir().join(APP_DIR))
    }

    pub fn new(dir: PathBuf, keys: Box<dyn KeyStore>) -> Storage {
        Storage { dir, keys, key: Mutex::new(KeyState::Unknown) }
    }

    pub fn dir(&self) -> &Path {
        &self.dir
    }

    fn file(&self, name: &str) -> PathBuf {
        self.dir.join(name)
    }

    /// Clé existante (`create` : en crée une si le trousseau est disponible).
    fn key(&self, create: bool) -> Option<Box<Key>> {
        let mut state = self.key.lock().unwrap();
        // Trousseau indisponible lors d'une écriture : nouvel essai (erreur passagère du service).
        if matches!(*state, KeyState::Unknown) || (create && matches!(*state, KeyState::Unavailable)) {
            *state = match self.keys.get() {
                Ok(Some(k)) => KeyState::Ready(Box::new(Key::from(k))),
                Ok(None) => KeyState::Missing,
                Err(_) => KeyState::Unavailable,
            };
        }
        if create && matches!(*state, KeyState::Missing) {
            let mut k = [0u8; 32];
            if getrandom::fill(&mut k).is_ok() && self.keys.set(&k).is_ok() {
                // Relecture : certains trousseaux refusent silencieusement l'écriture.
                *state = match self.keys.get() {
                    Ok(Some(back)) if back == k => KeyState::Ready(Box::new(Key::from(k))),
                    _ => KeyState::Unavailable,
                };
            } else {
                *state = KeyState::Unavailable;
            }
        }
        match &*state {
            KeyState::Ready(k) => Some(k.clone()),
            _ => None,
        }
    }

    /// Le compte peut être mémorisé entre deux lancements (trousseau disponible).
    pub fn can_remember(&self) -> bool {
        self.key(true).is_some()
    }

    // ── Compte ──────────────────────────────────────────────────────────────────────────────

    pub fn load_account(&self) -> Option<Auth> {
        let key = self.key(false)?;
        let bytes = fs::read(self.file(ACCOUNT)).ok()?;
        let plain = open(&key, b"account", &bytes)?;
        postcard::from_bytes(&plain).ok()
    }

    /// Enregistre les jetons si le trousseau est disponible (sinon : mémoire uniquement).
    pub fn save_account(&self, auth: &Auth) -> Result<(), String> {
        let Some(key) = self.key(true) else { return Ok(()) };
        let plain = postcard::to_stdvec(auth).map_err(|e| e.to_string())?;
        atomic_write(&self.file(ACCOUNT), &seal(&key, b"account", &plain)?)
    }

    /// Configuration Firebase choisie dans l'application (publique : enregistrée en clair).
    pub fn save_config(&self, json: &str) -> Result<(), String> {
        atomic_write(&self.file(crate::cloud::CONFIG_FILE), json.as_bytes())
    }

    pub fn remove_account(&self) -> Result<(), String> {
        remove(&self.file(ACCOUNT))?;
        remove(&self.file(LEGACY_ACCOUNT_BIN))
    }

    // ── Copie locale ────────────────────────────────────────────────────────────────────────

    /// Relit la copie locale. Une copie illisible (clé perdue, fichier altéré) est ignorée.
    pub fn load_snapshot(&self) -> Option<Payload> {
        match fs::read(self.file(SNAPSHOT)) {
            Ok(bytes) => {
                let plain = if bytes.starts_with(MAGIC_SEALED) { open(&*self.key(false)?, b"snapshot", &bytes)? } else { unwrap_plain(&bytes)? };
                let (&version, body) = plain.split_first()?;
                let mut payload: Payload = match version {
                    FORMAT_VERSION => postcard::from_bytes(body).ok()?,
                    1 => postcard::from_bytes::<v1::Payload>(body).ok()?.into(),
                    _ => return None,
                };
                payload.finish().ok()?;
                Some(payload)
            }
            Err(_) => self.migrate_electron(),
        }
    }

    /// Copie en clair de la version Electron (sans `safeStorage`) : convertie puis supprimée.
    /// La copie chiffrée par Electron (`snapshot.bin`) n'est lisible que par Electron : elle est
    /// remplacée à la prochaine lecture du cloud ou au prochain import.
    fn migrate_electron(&self) -> Option<Payload> {
        let path = self.file(LEGACY_SNAPSHOT_JSON);
        let bytes = fs::read(&path).ok()?;
        let value: serde_json::Value = serde_json::from_slice(&bytes).ok()?;
        drop(bytes);
        let source = match value.get("source").and_then(|s| s.as_str()) {
            Some("cloud") => Source::Cloud,
            Some("file") => Source::File,
            _ => return None,
        };
        let data = data::normalize(&RawExport::from_value(value.get("data")?)).ok()?;
        let alternative = match value.get("alternative").filter(|v| !v.is_null()) {
            Some(alt) => Some(data::normalize(&RawExport::from_value(alt)).ok()?),
            None => None,
        };
        let text = |k: &str| value.get(k).and_then(|v| v.as_str()).map(str::to_owned);
        let payload = Payload {
            source,
            filename: text("filename"),
            email: text("email"),
            uid: text("uid"),
            imported_at: value.get("importedAt").and_then(|v| v.as_f64()).unwrap_or(0.0) as i64,
            last_sync: value.get("lastSync").and_then(|v| v.as_f64()),
            active: text("active"),
            data,
            alternative,
        };
        if self.save_snapshot(&payload).is_ok() {
            let _ = fs::remove_file(&path);
        }
        Some(payload)
    }

    pub fn save_snapshot(&self, payload: &Payload) -> Result<(), String> {
        let plain = postcard::to_extend(payload, vec![FORMAT_VERSION]).map_err(|e| format!("Copie locale impossible : {e}"))?;
        let bytes = match self.key(true) {
            Some(key) => seal(&key, b"snapshot", &plain)?,
            // Une copie chiffrée existe mais le trousseau ne répond pas : elle n'est jamais remplacée par une
            // copie en clair. L'ancienne, périmée, est retirée ; l'historique reste en mémoire.
            None if is_sealed(&self.file(SNAPSHOT)) => return remove(&self.file(SNAPSHOT)),
            None => wrap_plain(&plain),
        };
        drop(plain);
        atomic_write(&self.file(SNAPSHOT), &bytes)?;
        remove(&self.file(LEGACY_SNAPSHOT_JSON))?;
        remove(&self.file(LEGACY_SNAPSHOT_BIN))
    }

    pub fn remove_snapshot(&self) -> Result<(), String> {
        remove(&self.file(SNAPSHOT))?;
        remove(&self.file(LEGACY_SNAPSHOT_JSON))?;
        remove(&self.file(LEGACY_SNAPSHOT_BIN))
    }
}

fn seal(key: &Key, kind: &[u8], plain: &[u8]) -> Result<Vec<u8>, String> {
    let mut nonce = [0u8; 12];
    getrandom::fill(&mut nonce).map_err(|e| e.to_string())?;
    let cipher = ChaCha20Poly1305::new(key);
    let sealed = cipher.encrypt(&Nonce::from(nonce), AeadPayload { msg: plain, aad: kind }).map_err(|_| "Chiffrement impossible.".to_owned())?;
    let mut out = Vec::with_capacity(4 + 12 + sealed.len());
    out.extend_from_slice(MAGIC_SEALED);
    out.extend_from_slice(&nonce);
    out.extend_from_slice(&sealed);
    Ok(out)
}

fn open(key: &Key, kind: &[u8], bytes: &[u8]) -> Option<Vec<u8>> {
    let rest = bytes.strip_prefix(MAGIC_SEALED)?;
    if rest.len() < 12 + 16 {
        return None;
    }
    let (nonce, sealed) = rest.split_at(12);
    ChaCha20Poly1305::new(key).decrypt(&Nonce::try_from(nonce).ok()?, AeadPayload { msg: sealed, aad: kind }).ok()
}

/// Le fichier commence par l'en-tête d'une copie chiffrée.
fn is_sealed(path: &Path) -> bool {
    let mut magic = [0u8; 4];
    fs::File::open(path).and_then(|mut f| std::io::Read::read_exact(&mut f, &mut magic)).is_ok() && magic == *MAGIC_SEALED
}

fn wrap_plain(plain: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(4 + 32 + plain.len());
    out.extend_from_slice(MAGIC_PLAIN);
    out.extend_from_slice(&Sha256::digest(plain));
    out.extend_from_slice(plain);
    out
}

fn unwrap_plain(bytes: &[u8]) -> Option<Vec<u8>> {
    let rest = bytes.strip_prefix(MAGIC_PLAIN)?;
    if rest.len() < 32 {
        return None;
    }
    let (sum, plain) = rest.split_at(32);
    (Sha256::digest(plain).as_slice() == sum).then(|| plain.to_vec())
}

/// Écriture atomique : fichier temporaire synchronisé puis renommé (droits 0600 sous Unix).
pub fn atomic_write(path: &Path, bytes: &[u8]) -> Result<(), String> {
    let err = |e: std::io::Error| format!("Écriture impossible ({}) : {e}", path.display());
    if let Some(dir) = path.parent() {
        fs::create_dir_all(dir).map_err(err)?;
    }
    let mut temp = path.as_os_str().to_owned();
    temp.push(".tmp");
    let temp = PathBuf::from(temp);
    let mut options = fs::OpenOptions::new();
    options.write(true).create(true).truncate(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::OpenOptionsExt;
        options.mode(0o600);
    }
    let result = (|| {
        let mut file = options.open(&temp)?;
        file.write_all(bytes)?;
        file.sync_all()?;
        drop(file);
        fs::rename(&temp, path)
    })();
    if result.is_err() {
        let _ = fs::remove_file(&temp);
    }
    result.map_err(err)
}

fn remove(path: &Path) -> Result<(), String> {
    match fs::remove_file(path) {
        Ok(()) => Ok(()),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(()),
        Err(e) => Err(format!("Suppression impossible ({}) : {e}", path.display())),
    }
}

/// Copie locale au format 1 : relue une fois, puis remplacée au prochain enregistrement.
mod v1 {
    use crate::data::{self, Activity, Exercise, Goal};
    use serde::Deserialize;

    #[derive(Deserialize)]
    struct Record {
        id: i64,
        date: i64,
        weight: f64,
        bodyweight_kg: f64,
        note: u32,
        ex: u32,
        reps: u16,
        reserve: f32,
    }

    #[derive(Deserialize)]
    struct Dataset {
        exercises: Vec<Exercise>,
        records: Vec<Record>,
        notes: Vec<Box<str>>,
        goals: Vec<Goal>,
        daily_activity: Vec<Activity>,
        timezone_raw: Option<String>,
        current_bodyweight_kg: Option<f64>,
        exported_at: Option<String>,
        favorite_record_ids: Vec<i64>,
        rejected: u32,
    }

    #[derive(Deserialize)]
    pub struct Payload {
        source: super::Source,
        filename: Option<String>,
        email: Option<String>,
        uid: Option<String>,
        imported_at: i64,
        last_sync: Option<f64>,
        active: Option<String>,
        data: Dataset,
        alternative: Option<Dataset>,
    }

    impl From<Record> for data::Record {
        /// Seule la réserve était gardée : un entier redevient un RIR, une demi-valeur un RPE.
        /// Une réserve nulle (RIR 0 ou RPE 10) ne se distingue pas d'une série sans saisie.
        fn from(r: Record) -> data::Record {
            let reserve = f64::from(r.reserve);
            let (rir, rpe) = if !(reserve > 0.0 && reserve <= 10.0) {
                (None, None)
            } else if reserve.fract() == 0.0 {
                (Some(reserve as u8), None)
            } else {
                (None, Some((10.0 - reserve) as f32))
            };
            data::Record {
                id: r.id,
                date: r.date,
                weight: r.weight,
                bodyweight_kg: r.bodyweight_kg,
                note: r.note,
                ex: r.ex,
                day: 0,
                reps: r.reps,
                hour: 0,
                rir,
                rpe,
            }
        }
    }

    impl From<Dataset> for data::Dataset {
        fn from(d: Dataset) -> data::Dataset {
            data::Dataset {
                exercises: d.exercises,
                records: d.records.into_iter().map(Into::into).collect(),
                notes: d.notes,
                goals: d.goals,
                daily_activity: d.daily_activity,
                timezone_raw: d.timezone_raw,
                current_bodyweight_kg: d.current_bodyweight_kg,
                exported_at: d.exported_at,
                favorite_record_ids: d.favorite_record_ids,
                rejected: d.rejected,
                zone: None,
            }
        }
    }

    impl From<Payload> for super::Payload {
        fn from(p: Payload) -> super::Payload {
            super::Payload {
                source: p.source,
                filename: p.filename,
                email: p.email,
                uid: p.uid,
                imported_at: p.imported_at,
                last_sync: p.last_sync,
                active: p.active,
                data: p.data.into(),
                alternative: p.alternative.map(Into::into),
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Une copie au format 1 (réserve seule) est relue : la réserve redevient un RIR ou un RPE.
    #[test]
    fn format_1_snapshot_is_migrated() {
        #[derive(Serialize)]
        struct R(i64, i64, f64, f64, u32, u32, u16, f32);
        #[derive(Serialize)]
        struct D(
            Vec<data::Exercise>,
            Vec<R>,
            Vec<Box<str>>,
            Vec<data::Goal>,
            Vec<data::Activity>,
            Option<String>,
            Option<f64>,
            Option<String>,
            Vec<i64>,
            u32,
        );
        #[derive(Serialize)]
        struct P(Source, Option<String>, Option<String>, Option<String>, i64, Option<f64>, Option<String>, D, Option<D>);
        let ex = data::Exercise { id: 1, name: "x".into(), category: "y".into(), is_bodyweight: false, bodyweight_kg: 0.0 };
        let records = vec![R(1, 1_000, 100.0, 0.0, 0, 0, 5, 2.0), R(2, 2_000, 100.0, 0.0, 0, 0, 5, 1.5), R(3, 3_000, 100.0, 0.0, 0, 0, 5, 0.0)];
        let d = D(vec![ex], records, vec![], vec![], vec![], Some("UTC".into()), None, None, vec![], 0);
        let p = P(Source::File, Some("a.json".into()), None, None, 0, None, None, d, None);
        let plain = postcard::to_extend(&p, vec![1u8]).unwrap();
        let dir = std::env::temp_dir().join(format!("track-v1-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        fs::write(dir.join(SNAPSHOT), wrap_plain(&plain)).unwrap();
        let payload = Storage::new(dir.clone(), Box::new(NoKeyring)).load_snapshot().expect("copie relue");
        let effort: Vec<_> = payload.data.records.iter().map(|r| (r.rir, r.rpe)).collect();
        assert_eq!(effort, [(Some(2), None), (None, Some(8.5)), (None, None)]);
        let _ = fs::remove_dir_all(&dir);
    }
}
