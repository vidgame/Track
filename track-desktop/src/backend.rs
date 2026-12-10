//! Actions de l'application, hors interface : restauration, import, connexion Google, lecture du
//! cloud, déconnexion, effacement et écriture des exports (`ipcMain` de la version Electron).
//!
//! Les actions longues s'exécutent sur un fil de travail ; un numéro de génération invalide le
//! résultat d'une action annulée ou dépassée (connexion annulée, données effacées entre-temps).

use crate::cloud::{self, Auth, CloudConfig, CloudRead, Http, Previous};
use crate::data;
use crate::login;
use crate::storage::{self, Payload, Source, Storage};
use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};

pub type Opener = dyn Fn(&str) -> Result<(), String> + Send + Sync;

pub struct Backend {
    storage: Storage,
    config: Mutex<CloudConfig>,
    http: Arc<dyn Http>,
    open: Box<Opener>,
    auth: Mutex<Option<Auth>>,
    /// Dernière copie enregistrée ou relue (`lastData`).
    last: Mutex<Option<Arc<Payload>>>,
    generation: AtomicU64,
    cancel: Mutex<Arc<AtomicBool>>,
}

/// État relu au démarrage.
pub struct Restored {
    pub payload: Option<Arc<Payload>>,
    pub account: Option<String>,
    pub can_remember: bool,
}

impl Backend {
    pub fn new(storage: Storage, config: CloudConfig, http: Arc<dyn Http>, open: Box<Opener>) -> Backend {
        Backend {
            storage,
            config: Mutex::new(config),
            http,
            open,
            auth: Mutex::new(None),
            last: Mutex::new(None),
            generation: AtomicU64::new(0),
            cancel: Mutex::new(Arc::new(AtomicBool::new(false))),
        }
    }

    pub fn storage(&self) -> &Storage {
        &self.storage
    }

    /// Compte mémorisé et copie locale.
    pub fn restore(&self) -> Restored {
        let auth = self.storage.load_account();
        let account = auth.as_ref().map(|a| a.email.clone());
        *self.auth.lock().unwrap() = auth;
        let payload = self.storage.load_snapshot().map(Arc::new);
        *self.last.lock().unwrap() = payload.clone();
        Restored { payload, account, can_remember: self.storage.can_remember() }
    }

    fn config(&self) -> CloudConfig {
        self.config.lock().unwrap().clone()
    }

    /// Une configuration Firebase est disponible (sinon la connexion Google la demande d'abord).
    pub fn has_config(&self) -> bool {
        self.config().require().is_ok()
    }

    /// Enregistre la configuration Firebase choisie par l'utilisateur : `google-services.json` de
    /// l'application Android ou `firebase-config.json`. Elle est copiée dans le dossier de profil et
    /// utilisée sans recompiler.
    pub fn configure(&self, path: &Path) -> Result<(), String> {
        let meta = std::fs::metadata(path).map_err(|e| format!("Lecture impossible : {e}"))?;
        if meta.len() > 1_000_000 {
            return Err("Fichier de configuration trop volumineux.".into());
        }
        let text = std::fs::read_to_string(path).map_err(|e| format!("Lecture impossible : {e}"))?;
        let config = CloudConfig::parse(&text);
        if config.require().is_err() {
            return Err("Ce fichier ne contient pas de configuration Firebase (google-services.json ou firebase-config.json attendu).".into());
        }
        self.storage.save_config(&config.to_json())?;
        *self.config.lock().unwrap() = config;
        Ok(())
    }

    pub fn account(&self) -> Option<String> {
        self.auth.lock().unwrap().as_ref().map(|a| a.email.clone())
    }

    fn save(&self, payload: Payload) -> Result<Arc<Payload>, String> {
        self.storage.save_snapshot(&payload)?;
        let payload = Arc::new(payload);
        *self.last.lock().unwrap() = Some(payload.clone());
        Ok(payload)
    }

    /// Fichier choisi dans la boîte de dialogue.
    pub fn import(&self, path: &Path) -> Result<Arc<Payload>, String> {
        let payload = storage::import_file(path)?;
        self.generation.fetch_add(1, Ordering::SeqCst);
        self.save(payload)
    }

    /// Connexion Google dans le navigateur ; renvoie l'adresse du compte.
    pub fn login(&self) -> Result<String, String> {
        let ticket = self.generation.fetch_add(1, Ordering::SeqCst) + 1;
        let cancel = Arc::new(AtomicBool::new(false));
        *self.cancel.lock().unwrap() = cancel.clone();
        let next = login::login(&self.config(), self.http.clone(), &*self.open, &cancel)?;
        if ticket != self.generation.load(Ordering::SeqCst) {
            return Err("Connexion annulée.".into());
        }
        let email = next.email.clone();
        self.storage.save_account(&next)?;
        *self.auth.lock().unwrap() = Some(next);
        Ok(email)
    }

    pub fn cancel_login(&self) {
        self.generation.fetch_add(1, Ordering::SeqCst);
        self.cancel.lock().unwrap().store(true, Ordering::SeqCst);
    }

    /// Lit la dernière sauvegarde cloud (la copie locale est conservée si elle est à jour).
    pub fn sync(&self) -> Result<Arc<Payload>, String> {
        let auth = self.auth.lock().unwrap().clone().ok_or("Connecte ton compte Google pour lire la sauvegarde Track.")?;
        let ticket = self.generation.load(Ordering::SeqCst);
        let cancelled = || Err("Lecture annulée.".to_owned());
        let next = cloud::refresh(&self.config(), &*self.http, &auth, crate::time::now_ms())?;
        if ticket != self.generation.load(Ordering::SeqCst) {
            return cancelled();
        }
        if next != auth {
            self.storage.save_account(&next)?;
        }
        *self.auth.lock().unwrap() = Some(next.clone());
        let last = self.last.lock().unwrap().clone();
        let previous = last.filter(|p| p.source == Source::Cloud && p.uid.as_deref() == Some(next.uid.as_str()));
        let pointer = previous.as_ref().map(|p| Previous { uid: next.uid.clone(), last_sync: p.last_sync, active: p.active.clone() });
        let result = cloud::read_cloud(&self.config(), &*self.http, &next, pointer.as_ref())?;
        if ticket != self.generation.load(Ordering::SeqCst) {
            return cancelled();
        }
        match result {
            CloudRead::Unchanged => previous.ok_or_else(|| "Sauvegarde cloud illisible.".to_owned()),
            CloudRead::Fresh(snapshot) => {
                let data = data::normalize(&snapshot.data)?;
                // L'historique distinct est facultatif : s'il est invalide, la sauvegarde active reste lue.
                let alternative = snapshot.alternative.as_ref().and_then(|alt| data::normalize(alt).ok());
                drop(snapshot.data);
                self.save(Payload {
                    source: Source::Cloud,
                    filename: None,
                    email: Some(next.email.clone()),
                    uid: Some(next.uid.clone()),
                    imported_at: crate::time::now_ms(),
                    last_sync: snapshot.last_sync,
                    active: snapshot.active,
                    data,
                    alternative,
                })
            }
        }
    }

    /// Déconnecte le compte ; une copie issue du cloud est effacée avec lui.
    pub fn logout(&self) -> Result<(), String> {
        self.cancel_login();
        *self.auth.lock().unwrap() = None;
        self.storage.remove_account()?;
        let mut last = self.last.lock().unwrap();
        if last.as_ref().is_some_and(|p| p.source == Source::Cloud) {
            *last = None;
            self.storage.remove_snapshot()?;
        }
        Ok(())
    }

    /// Efface la copie locale des données.
    pub fn forget(&self) -> Result<(), String> {
        self.generation.fetch_add(1, Ordering::SeqCst);
        *self.last.lock().unwrap() = None;
        self.storage.remove_snapshot()
    }

    /// Dernière copie enregistrée (tests et contrôle de persistance).
    pub fn last(&self) -> Option<Arc<Payload>> {
        self.last.lock().unwrap().clone()
    }

    /// Écrit un export choisi par l'utilisateur (100 Mo au maximum, comme la version Electron).
    pub fn write_export(path: &Path, bytes: &[u8]) -> Result<(), String> {
        if bytes.len() > storage::MAX_IMPORT_BYTES as usize + 3 {
            return Err("Export invalide.".into());
        }
        std::fs::write(path, bytes).map_err(|e| format!("Écriture impossible : {e}"))
    }
}
