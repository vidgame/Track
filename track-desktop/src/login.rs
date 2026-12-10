//! Connexion Google dans le navigateur du système, via un serveur local éphémère.
//!
//! Port aléatoire lié à 127.0.0.1, page servie uniquement à l'adresse d'un nonce aléatoire,
//! contrôle de l'en-tête Host et de l'origine, corps limité, jeton vérifié auprès de Firebase
//! avant d'être accepté, expiration après 3 minutes et annulation possible.

use crate::cloud::{Auth, CloudConfig, Http};
use serde_json::{Value, json};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc;
use std::time::{Duration, Instant};

const AUTH_HTML: &str = include_str!("../auth/auth.html");
const AUTH_JS: &[u8] = include_bytes!("../auth/auth.js");
const FIREBASE_APP: &[u8] = include_bytes!("../auth/vendor/firebase-app-compat.js");
const FIREBASE_AUTH: &[u8] = include_bytes!("../auth/vendor/firebase-auth-compat.js");
const MAX_BODY: usize = 30_000;
const TIMEOUT: Duration = Duration::from_secs(180);

struct Request {
    method: String,
    path: String,
    headers: Vec<(String, String)>,
    body: Vec<u8>,
}

impl Request {
    fn header(&self, name: &str) -> Option<&str> {
        self.headers.iter().find(|(k, _)| k.eq_ignore_ascii_case(name)).map(|(_, v)| v.as_str())
    }
}

fn read_request(stream: &TcpStream) -> Result<Request, String> {
    let mut reader = BufReader::new(stream.try_clone().map_err(|e| e.to_string())?).take(64 * 1024);
    let mut line = String::new();
    reader.read_line(&mut line).map_err(|e| e.to_string())?;
    let mut parts = line.split_whitespace();
    let (method, path) = (parts.next().unwrap_or("").to_owned(), parts.next().unwrap_or("").to_owned());
    let mut headers = Vec::new();
    loop {
        let mut h = String::new();
        if reader.read_line(&mut h).map_err(|e| e.to_string())? == 0 {
            break;
        }
        let h = h.trim_end();
        if h.is_empty() {
            break;
        }
        if let Some((k, v)) = h.split_once(':') {
            headers.push((k.trim().to_owned(), v.trim().to_owned()));
        }
    }
    let mut req = Request { method, path, headers, body: Vec::new() };
    if let Some(len) = req.header("Content-Length") {
        let len: usize = len.parse().map_err(|_| "Requête invalide.".to_owned())?;
        if len > MAX_BODY {
            return Err("Réponse trop volumineuse.".into());
        }
        let mut reader = reader.into_inner();
        req.body = vec![0; len];
        reader.read_exact(&mut req.body).map_err(|e| e.to_string())?;
    }
    Ok(req)
}

fn respond(mut stream: &TcpStream, status: u16, headers: &[(&str, &str)], body: &[u8]) {
    let reason = match status {
        200 => "OK",
        400 => "Bad Request",
        403 => "Forbidden",
        _ => "Not Found",
    };
    let mut head = format!(
        "HTTP/1.1 {status} {reason}\r\nContent-Length: {}\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n",
        body.len()
    );
    for (k, v) in headers {
        head.push_str(&format!("{k}: {v}\r\n"));
    }
    head.push_str("\r\n");
    let _ = stream.write_all(head.as_bytes());
    let _ = stream.write_all(body);
    let _ = stream.flush();
}

/// Vérifie le jeton auprès de Firebase : compte Google existant du projet.
fn verify(config: &CloudConfig, http: &dyn Http, body: &[u8], now: i64) -> Result<Auth, String> {
    let payload: Value = serde_json::from_slice(body).map_err(|_| "Réponse de connexion invalide.".to_owned())?;
    let (Some(id_token), Some(refresh_token)) = (payload.get("idToken").and_then(Value::as_str), payload.get("refreshToken").and_then(Value::as_str))
    else {
        return Err("Réponse de connexion invalide.".into());
    };
    let r = http.post(
        &format!("https://identitytoolkit.googleapis.com/v1/accounts:lookup?key={}", config.api_key),
        "application/json",
        json!({ "idToken": id_token }).to_string().as_bytes(),
    )?;
    let j = r.json().unwrap_or(Value::Null);
    let user = j.get("users").and_then(|u| u.get(0));
    let google = user
        .and_then(|u| u.get("providerUserInfo"))
        .and_then(Value::as_array)
        .is_some_and(|p| p.iter().any(|x| x.get("providerId").and_then(Value::as_str) == Some("google.com")));
    // Sans identifiant, la lecture viserait `users/` : compte refusé.
    let uid = user.and_then(|u| u.get("localId")).and_then(Value::as_str).filter(|id| !id.is_empty());
    let (true, Some(user), true, Some(uid)) = (r.ok(), user, google, uid) else {
        return Err("Compte Google Track non reconnu.".into());
    };
    Ok(Auth {
        id_token: id_token.to_owned(),
        refresh_token: refresh_token.to_owned(),
        uid: uid.to_owned(),
        email: user.get("email").and_then(Value::as_str).unwrap_or_default().to_owned(),
        expires_at: now + 3_500_000,
    })
}

/// Résultat du traitement d'une connexion entrante.
enum Outcome {
    Continue,
    Done(Result<Auth, String>),
}

struct Server {
    config: CloudConfig,
    http: Arc<dyn Http>,
    nonce: String,
    port: u16,
}

impl Server {
    fn handle(&self, stream: TcpStream) -> Outcome {
        let _ = stream.set_read_timeout(Some(Duration::from_secs(15)));
        let _ = stream.set_write_timeout(Some(Duration::from_secs(15)));
        let req = match read_request(&stream) {
            Ok(r) => r,
            Err(e) => {
                respond(&stream, 400, &[], "Connexion impossible.".as_bytes());
                return if e == "Réponse trop volumineuse." { Outcome::Done(Err(e)) } else { Outcome::Continue };
            }
        };
        let origin = format!("http://localhost:{}", self.port);
        if req.header("Host") != Some(&format!("localhost:{}", self.port)) {
            respond(&stream, 403, &[], b"");
            return Outcome::Continue;
        }
        let js = [("Content-Type", "text/javascript; charset=utf-8")];
        match (req.method.as_str(), req.path.as_str()) {
            ("GET", p) if p == format!("/{}", self.nonce) => {
                let csp = format!(
                    "default-src 'none'; script-src 'self' https://apis.google.com; style-src 'unsafe-inline'; frame-src https://{} https://accounts.google.com; connect-src https://*.googleapis.com https://*.firebaseapp.com 'self'; img-src https: data:; form-action 'none'; base-uri 'none'",
                    self.config.auth_domain
                );
                let config = json!({
                    "apiKey": self.config.api_key,
                    "projectId": self.config.project_id,
                    "authDomain": self.config.auth_domain,
                })
                .to_string()
                .replace('<', "\\u003c");
                let html = AUTH_HTML.replace("__CONFIG__", &config).replace("__NONCE__", &self.nonce);
                respond(&stream, 200, &[("Content-Type", "text/html; charset=utf-8"), ("Content-Security-Policy", &csp)], html.as_bytes());
                Outcome::Continue
            }
            ("GET", "/auth.js") => {
                respond(&stream, 200, &js, AUTH_JS);
                Outcome::Continue
            }
            ("GET", "/firebase-app-compat.js") => {
                respond(&stream, 200, &js, FIREBASE_APP);
                Outcome::Continue
            }
            ("GET", "/firebase-auth-compat.js") => {
                respond(&stream, 200, &js, FIREBASE_AUTH);
                Outcome::Continue
            }
            ("POST", p) if p == format!("/complete/{}", self.nonce) && req.header("Origin") == Some(origin.as_str()) => {
                match verify(&self.config, self.http.as_ref(), &req.body, crate::time::now_ms()) {
                    Ok(auth) => {
                        respond(&stream, 200, &[("Content-Type", "application/json")], b"{}");
                        Outcome::Done(Ok(auth))
                    }
                    Err(e) => {
                        respond(&stream, 400, &[], "Connexion impossible.".as_bytes());
                        Outcome::Done(Err(e))
                    }
                }
            }
            _ => {
                respond(&stream, 404, &[], b"");
                Outcome::Continue
            }
        }
    }
}

fn random_hex(bytes: usize) -> Result<String, String> {
    let mut buf = vec![0u8; bytes];
    getrandom::fill(&mut buf).map_err(|e| e.to_string())?;
    Ok(buf.iter().map(|b| format!("{b:02x}")).collect())
}

/// Ouvre la page de connexion dans le navigateur et attend le résultat.
/// `open` reçoit l'URL à ouvrir ; `cancel` interrompt l'attente.
pub fn login(config: &CloudConfig, http: Arc<dyn Http>, open: &dyn Fn(&str) -> Result<(), String>, cancel: &AtomicBool) -> Result<Auth, String> {
    config.require()?;
    let listener = TcpListener::bind("127.0.0.1:0").map_err(|e| e.to_string())?;
    listener.set_nonblocking(true).map_err(|e| e.to_string())?;
    let port = listener.local_addr().map_err(|e| e.to_string())?.port();
    let server = Arc::new(Server { config: config.clone(), http, nonce: random_hex(32)?, port });
    open(&format!("http://localhost:{port}/{}", server.nonce))?;
    let (tx, rx) = mpsc::channel::<Result<Auth, String>>();
    let finished = Arc::new(AtomicBool::new(false));
    let deadline = Instant::now() + TIMEOUT;
    loop {
        if let Ok(result) = rx.try_recv() {
            finished.store(true, Ordering::SeqCst);
            return result;
        }
        if cancel.load(Ordering::SeqCst) {
            finished.store(true, Ordering::SeqCst);
            return Err("Connexion annulée.".into());
        }
        if Instant::now() > deadline {
            finished.store(true, Ordering::SeqCst);
            return Err("Connexion expirée après 3 minutes. Réessaie.".into());
        }
        match listener.accept() {
            Ok((stream, _)) => {
                let _ = stream.set_nonblocking(false);
                let (server, tx, finished) = (server.clone(), tx.clone(), finished.clone());
                // Une connexion lente ou muette (préconnexion du navigateur) ne bloque pas les autres.
                std::thread::spawn(move || {
                    if finished.load(Ordering::SeqCst) {
                        return;
                    }
                    if let Outcome::Done(result) = server.handle(stream) {
                        let _ = tx.send(result);
                    }
                });
            }
            Err(e) if e.kind() == std::io::ErrorKind::WouldBlock => std::thread::sleep(Duration::from_millis(40)),
            Err(e) => return Err(e.to_string()),
        }
    }
}

/// Ouvre une URL http(s) dans le navigateur par défaut.
pub fn open_in_browser(url: &str) -> Result<(), String> {
    if !(url.starts_with("http://") || url.starts_with("https://")) {
        return Err("Adresse refusée.".into());
    }
    #[cfg(windows)]
    {
        use std::os::windows::ffi::OsStrExt;
        let wide = |s: &str| std::ffi::OsStr::new(s).encode_wide().chain(Some(0)).collect::<Vec<u16>>();
        let (verb, target) = (wide("open"), wide(url));
        // SAFETY: chaînes UTF-16 terminées par zéro, valides pendant l'appel.
        let r = unsafe {
            windows_sys::Win32::UI::Shell::ShellExecuteW(
                std::ptr::null_mut(),
                verb.as_ptr(),
                target.as_ptr(),
                std::ptr::null(),
                std::ptr::null(),
                windows_sys::Win32::UI::WindowsAndMessaging::SW_SHOWNORMAL,
            )
        };
        if r as isize > 32 { Ok(()) } else { Err("Impossible d’ouvrir le navigateur.".into()) }
    }
    #[cfg(target_os = "macos")]
    {
        std::process::Command::new("open").arg(url).spawn().map(|_| ()).map_err(|_| "Impossible d’ouvrir le navigateur.".into())
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        std::process::Command::new("xdg-open").arg(url).spawn().map(|_| ()).map_err(|_| "Impossible d’ouvrir le navigateur.".into())
    }
}
