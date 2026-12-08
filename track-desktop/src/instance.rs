//! Instance unique : une seule fenêtre écrit dans le profil (compte et copie locale).
//!
//! Le verrou est un verrou de fichier exclusif du système, libéré automatiquement à la fin du
//! processus, même après un arrêt brutal. Une deuxième instance demande à la première, par une
//! connexion locale authentifiée par un jeton aléatoire, de revenir au premier plan puis se
//! ferme (`second-instance` de la version Electron).

use std::fs::{self, File, OpenOptions};
use std::io::{Read, Write};
use std::net::{Ipv4Addr, SocketAddr, TcpListener, TcpStream};
use std::path::Path;
use std::time::Duration;

const LOCK: &str = "instance.lock";
const PORT: &str = "instance.port";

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

/// Prend le verrou du profil, ou prévient l'instance déjà ouverte.
pub fn acquire(dir: &Path) -> Instance {
    let _ = fs::create_dir_all(dir);
    let lock = match OpenOptions::new().read(true).write(true).create(true).truncate(false).open(dir.join(LOCK)) {
        Ok(f) => f,
        // Profil inaccessible : l'application reste utilisable sans garantie d'unicité.
        Err(_) => return unlocked(),
    };
    match lock.try_lock() {
        Ok(()) => {}
        Err(fs::TryLockError::WouldBlock) => {
            notify(dir);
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

/// Demande à l'instance ouverte de revenir au premier plan.
fn notify(dir: &Path) {
    let Ok(text) = fs::read_to_string(dir.join(PORT)) else { return };
    let Some((port, token)) = text.trim().split_once(' ') else { return };
    let Ok(port) = port.parse::<u16>() else { return };
    let addr = SocketAddr::from((Ipv4Addr::LOCALHOST, port));
    if let Ok(mut s) = TcpStream::connect_timeout(&addr, Duration::from_secs(2)) {
        let _ = s.set_write_timeout(Some(Duration::from_secs(2)));
        let _ = s.write_all(format!("focus {token}\n").as_bytes());
    }
}

impl Primary {
    /// Écoute les demandes des instances suivantes ; `focus` est appelé pour chacune.
    pub fn serve(&mut self, focus: impl Fn() + Send + 'static) {
        let Some(listener) = self.listener.take() else { return };
        let expected = format!("focus {}\n", self.token);
        let _ = std::thread::Builder::new().name("instance".into()).spawn(move || {
            for stream in listener.incoming() {
                let Ok(mut stream) = stream else { continue };
                let _ = stream.set_read_timeout(Some(Duration::from_secs(2)));
                let mut buf = [0u8; 64];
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
                if constant_eq(&buf[..len], expected.as_bytes()) {
                    focus();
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
    use std::sync::Arc;
    use std::sync::atomic::{AtomicUsize, Ordering};

    #[test]
    fn second_instance_focuses_first() {
        let dir = std::env::temp_dir().join(format!("track-instance-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let Instance::Primary(mut first) = acquire(&dir) else { panic!("première instance refusée") };
        let hits = Arc::new(AtomicUsize::new(0));
        let h = hits.clone();
        first.serve(move || {
            h.fetch_add(1, Ordering::SeqCst);
        });
        assert!(matches!(acquire(&dir), Instance::Secondary));
        for _ in 0..100 {
            if hits.load(Ordering::SeqCst) == 1 {
                break;
            }
            std::thread::sleep(Duration::from_millis(20));
        }
        assert_eq!(hits.load(Ordering::SeqCst), 1);
        // Un message sans le bon jeton est ignoré.
        let text = fs::read_to_string(dir.join(PORT)).unwrap();
        let port: u16 = text.split(' ').next().unwrap().parse().unwrap();
        let mut s = TcpStream::connect((Ipv4Addr::LOCALHOST, port)).unwrap();
        s.write_all(b"focus 0000\n").unwrap();
        drop(s);
        std::thread::sleep(Duration::from_millis(100));
        assert_eq!(hits.load(Ordering::SeqCst), 1);
        drop(first);
        assert!(matches!(acquire(&dir), Instance::Primary(_)));
        let _ = fs::remove_dir_all(&dir);
    }
}
