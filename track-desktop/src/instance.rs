//! Instance unique : une seule fenêtre écrit dans le profil (compte et copie locale).
//!
//! Le verrou est un verrou de fichier exclusif du système, libéré automatiquement à la fin du
//! processus, même après un arrêt brutal. Une deuxième instance demande à la première, par une
//! connexion locale authentifiée par un jeton aléatoire, de revenir au premier plan (et d'ouvrir
//! le fichier qu'on lui a donné, le cas échéant) puis se ferme (`second-instance` de la version
//! Electron).

use std::fs::{self, File, OpenOptions};
use std::io::{Read, Write};
use std::net::{Ipv4Addr, SocketAddr, TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::time::Duration;

const LOCK: &str = "instance.lock";
const PORT: &str = "instance.port";
/// Taille maximale d'une demande (un chemin de fichier encodé en hexadécimal compris).
const MAX_REQUEST: usize = 16 * 1024;

pub enum Instance {
    /// Première instance : garder la valeur pour conserver le verrou.
    Primary(Primary),
    /// Une autre instance est ouverte (et a été prévenue si possible).
    Secondary,
}

pub struct Primary {
    _lock: Option<File>,
    listener: Option<TcpListener>,
    token: String,
}

/// Prend le verrou du profil, ou prévient l'instance déjà ouverte (en lui passant `open`).
pub fn acquire(dir: &Path, open: Option<&Path>) -> Instance {
    let _ = fs::create_dir_all(dir);
    let lock = match OpenOptions::new().read(true).write(true).create(true).truncate(false).open(dir.join(LOCK)) {
        Ok(f) => f,
        // Profil inaccessible : l'application reste utilisable sans garantie d'unicité.
        Err(_) => return unlocked(),
    };
    match lock.try_lock() {
        Ok(()) => {}
        Err(fs::TryLockError::WouldBlock) => {
            notify(dir, open);
            return Instance::Secondary;
        }
        // Système de fichiers sans verrous : pas de garantie d'unicité.
        Err(fs::TryLockError::Error(_)) => return unlocked(),
    }
    let mut token = [0u8; 16];
    let _ = getrandom::fill(&mut token);
    let token: String = token.iter().map(|b| format!("{b:02x}")).collect();
    let listener = TcpListener::bind(SocketAddr::from((Ipv4Addr::LOCALHOST, 0))).ok();
    if let Some(l) = &listener
        && let Ok(addr) = l.local_addr()
    {
        let _ = crate::storage::atomic_write(&dir.join(PORT), format!("{} {token}", addr.port()).as_bytes());
    }
    Instance::Primary(Primary { _lock: Some(lock), listener, token })
}

fn unlocked() -> Instance {
    Instance::Primary(Primary { _lock: None, listener: None, token: String::new() })
}

/// Demande à l'instance ouverte de revenir au premier plan, et d'ouvrir `open`.
fn notify(dir: &Path, open: Option<&Path>) {
    let Ok(text) = fs::read_to_string(dir.join(PORT)) else { return };
    let Some((port, token)) = text.trim().split_once(' ') else { return };
    let Ok(port) = port.parse::<u16>() else { return };
    let addr = SocketAddr::from((Ipv4Addr::LOCALHOST, port));
    if let Ok(mut s) = TcpStream::connect_timeout(&addr, Duration::from_secs(2)) {
        let _ = s.set_write_timeout(Some(Duration::from_secs(2)));
        let _ = s.write_all(request(token, open).as_bytes());
    }
}

/// « focus <jeton> » ou « open <jeton> <chemin en hexadécimal> », sur une ligne. Un chemin qui
/// n'est pas de l'Unicode valide ne peut pas être transmis : la fenêtre est seulement réveillée.
fn request(token: &str, open: Option<&Path>) -> String {
    match open.and_then(Path::to_str) {
        Some(path) if path.len() * 2 + token.len() + 7 <= MAX_REQUEST => {
            let hex: String = path.bytes().map(|b| format!("{b:02x}")).collect();
            format!("open {token} {hex}\n")
        }
        _ => format!("focus {token}\n"),
    }
}

/// Lit une demande : `None` si le jeton est faux, sinon le fichier éventuel à ouvrir.
fn parse(line: &[u8], token: &str) -> Option<Option<PathBuf>> {
    let line = std::str::from_utf8(line).ok()?.strip_suffix('\n')?;
    let mut parts = line.split(' ');
    let (kind, given) = (parts.next()?, parts.next()?);
    if !constant_eq(given.as_bytes(), token.as_bytes()) {
        return None;
    }
    match (kind, parts.next(), parts.next()) {
        ("focus", None, None) => Some(None),
        ("open", Some(hex), None) if hex.len() % 2 == 0 => {
            let bytes: Option<Vec<u8>> = (0..hex.len()).step_by(2).map(|i| u8::from_str_radix(hex.get(i..i + 2)?, 16).ok()).collect();
            Some(Some(PathBuf::from(String::from_utf8(bytes?).ok()?)))
        }
        _ => None,
    }
}

impl Primary {
    /// Écoute les demandes des instances suivantes ; `focus` est appelé pour chacune, avec le
    /// fichier qu'elle a reçu au lancement.
    pub fn serve(&mut self, focus: impl Fn(Option<PathBuf>) + Send + 'static) {
        let Some(listener) = self.listener.take() else { return };
        let token = self.token.clone();
        let _ = std::thread::Builder::new().name("instance".into()).spawn(move || {
            for stream in listener.incoming() {
                let Ok(mut stream) = stream else { continue };
                let _ = stream.set_read_timeout(Some(Duration::from_secs(2)));
                let mut buf = vec![0u8; MAX_REQUEST];
                let mut len = 0;
                while len < buf.len() {
                    match stream.read(&mut buf[len..]) {
                        Ok(0) | Err(_) => break,
                        Ok(n) => len += n,
                    }
                    if buf[..len].contains(&b'\n') {
                        break;
                    }
                }
                if let Some(open) = parse(&buf[..len], &token) {
                    focus(open);
                }
            }
        });
    }
}

fn constant_eq(a: &[u8], b: &[u8]) -> bool {
    a.len() == b.len() && a.iter().zip(b).fold(0u8, |acc, (x, y)| acc | (x ^ y)) == 0
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicUsize, Ordering};
    use std::sync::{Arc, Mutex};

    #[test]
    fn second_instance_focuses_first() {
        let dir = std::env::temp_dir().join(format!("track-instance-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let Instance::Primary(mut first) = acquire(&dir, None) else { panic!("première instance refusée") };
        let hits = Arc::new(AtomicUsize::new(0));
        let opened = Arc::new(Mutex::new(Vec::new()));
        let (h, o) = (hits.clone(), opened.clone());
        first.serve(move |open| {
            if let Some(p) = open {
                o.lock().unwrap().push(p);
            }
            h.fetch_add(1, Ordering::SeqCst);
        });
        assert!(matches!(acquire(&dir, None), Instance::Secondary));
        for _ in 0..100 {
            if hits.load(Ordering::SeqCst) == 1 {
                break;
            }
            std::thread::sleep(Duration::from_millis(20));
        }
        assert_eq!(hits.load(Ordering::SeqCst), 1);
        // Une seconde instance lancée avec un fichier le transmet à la première.
        let export = dir.join("export été.json");
        assert!(matches!(acquire(&dir, Some(&export)), Instance::Secondary));
        for _ in 0..100 {
            if hits.load(Ordering::SeqCst) == 2 {
                break;
            }
            std::thread::sleep(Duration::from_millis(20));
        }
        assert_eq!(*opened.lock().unwrap(), vec![export]);
        // Un message sans le bon jeton est ignoré.
        let text = fs::read_to_string(dir.join(PORT)).unwrap();
        let port: u16 = text.split(' ').next().unwrap().parse().unwrap();
        let mut s = TcpStream::connect((Ipv4Addr::LOCALHOST, port)).unwrap();
        s.write_all(b"focus 0000\n").unwrap();
        drop(s);
        std::thread::sleep(Duration::from_millis(100));
        assert_eq!(hits.load(Ordering::SeqCst), 2);
        drop(first);
        assert!(matches!(acquire(&dir, None), Instance::Primary(_)));
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn requests_round_trip_and_reject_bad_tokens() {
        let path = Path::new("/tmp/données été.json");
        assert_eq!(parse(request("abcd", Some(path)).as_bytes(), "abcd"), Some(Some(path.to_path_buf())));
        assert_eq!(parse(request("abcd", None).as_bytes(), "abcd"), Some(None));
        assert_eq!(parse(request("abcd", Some(path)).as_bytes(), "abce"), None);
        assert_eq!(parse(b"open abcd zz\n", "abcd"), None);
        assert_eq!(parse(b"open abcd 616\n", "abcd"), None);
        assert_eq!(parse(b"focus abcd extra\n", "abcd"), None);
        assert_eq!(parse(b"focus abcd", "abcd"), None);
        // Un chemin trop long pour une demande : la fenêtre est seulement réveillée.
        let long = PathBuf::from("a".repeat(MAX_REQUEST));
        assert_eq!(parse(request("abcd", Some(&long)).as_bytes(), "abcd"), Some(None));
    }
}
