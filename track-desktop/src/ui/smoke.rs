//! Test de fumée intégré (`--smoke-test`, builds de développement uniquement), équivalent de
//! celui de l'application Electron : pages, recherche, import, persistance, exports, effacement
//! de la copie locale, puis capture PNG de chaque page et rapport PDF.

use super::{App, FileDialogs};
use crate::data::normalize;
use crate::export::Kind;
use crate::page::{Block, ChartMetric, Item, Page, PageId, Period, page_text};
use crate::raw::RawExport;
use crate::time;
use eframe::egui::{self, ColorImage};
use serde_json::{Value, json};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicI32, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

/// Code de sortie du processus, lu par `main` à la fermeture de la fenêtre.
pub static EXIT_CODE: AtomicI32 = AtomicI32::new(0);

const TIMEOUT: Duration = Duration::from_secs(180);
const EXPORTS: [Kind; 4] = [Kind::Csv, Kind::Markdown, Kind::Json, Kind::Pdf];
/// Ordre des captures (celui du test Electron).
const SHOTS: [PageId; 10] = [
    PageId::Overview,
    PageId::Exercises,
    PageId::Sessions,
    PageId::Volume,
    PageId::Activity,
    PageId::Compare,
    PageId::Goals,
    PageId::Records,
    PageId::Methods,
    PageId::Lab,
];

/// Captures des boîtes de dialogue, après celles des pages.
const DIALOGS: [&str; 2] = ["dialog-source", "dialog-export"];

fn shot_name(i: usize) -> &'static str {
    SHOTS.get(i).map_or_else(|| DIALOGS[i - SHOTS.len()], |p| p.key())
}

/// Boîtes de dialogue simulées : ouvrent `fixture.json`, enregistrent dans le dossier du test.
pub struct Dialogs {
    dir: PathBuf,
    saved: Arc<Mutex<Vec<(Kind, PathBuf)>>>,
}

impl FileDialogs for Dialogs {
    fn open(&self, _: &eframe::Frame) -> Option<PathBuf> {
        Some(self.dir.join("fixture.json"))
    }

    fn save(&self, _: &eframe::Frame, kind: Kind, default_name: &str) -> Option<PathBuf> {
        let path = self.dir.join(default_name);
        self.saved.lock().ok()?.push((kind, path.clone()));
        Some(path)
    }
}

#[derive(Clone, Copy)]
enum Stage {
    Restore,
    Welcome(u32),
    WelcomeCapture,
    Checks,
    Import,
    Imported,
    Export(usize),
    Exported(usize),
    Forget,
    Forgotten,
    Shot(usize),
    Wait(usize, u32),
    Capture(usize),
    Finish,
    Closed,
}

pub struct Smoke {
    dir: PathBuf,
    stage: Stage,
    started: Instant,
    errors: Vec<String>,
    pages: serde_json::Map<String, Value>,
    exports: Vec<&'static str>,
    saved: Arc<Mutex<Vec<(Kind, PathBuf)>>>,
    shot: Arc<Mutex<Option<Arc<ColorImage>>>>,
    timezone: String,
}

impl Smoke {
    /// Prépare le dossier du test (fichier à importer) et les dialogues simulés.
    pub fn new(dir: &Path) -> Result<(Smoke, Dialogs), String> {
        std::fs::create_dir_all(dir).map_err(|e| e.to_string())?;
        let fixture = serde_json::to_vec(&crate::demo::demo_export()).map_err(|e| e.to_string())?;
        std::fs::write(dir.join("fixture.json"), fixture).map_err(|e| e.to_string())?;
        let saved = Arc::new(Mutex::new(Vec::new()));
        let smoke = Smoke {
            dir: dir.to_path_buf(),
            stage: Stage::Restore,
            started: Instant::now(),
            errors: Vec::new(),
            pages: serde_json::Map::new(),
            exports: Vec::new(),
            saved: saved.clone(),
            shot: Arc::new(Mutex::new(None)),
            timezone: String::new(),
        };
        Ok((smoke, Dialogs { dir: dir.to_path_buf(), saved }))
    }

    /// Avance d'une étape ; appelé à chaque image avant l'affichage.
    pub fn step(&mut self, app: &mut App, ctx: &egui::Context, frame: &eframe::Frame) {
        ctx.request_repaint();
        if matches!(self.stage, Stage::Closed) {
            return;
        }
        if self.started.elapsed() > TIMEOUT {
            self.errors.push(format!("Délai dépassé ({:?}).", self.stage_name()));
            self.stage = Stage::Finish;
        }
        if app.is_busy() && !matches!(self.stage, Stage::Finish) {
            return;
        }
        self.stage = match self.stage {
            // Écran d'accueil (aucune donnée au démarrage).
            Stage::Restore => Stage::Welcome(0),
            Stage::Welcome(n) if n < 4 => Stage::Welcome(n + 1),
            Stage::Welcome(_) => {
                self.request_shot(ctx);
                Stage::WelcomeCapture
            }
            Stage::WelcomeCapture => match self.take_shot() {
                Some(img) => {
                    self.save_png("welcome", &img);
                    Stage::Checks
                }
                None => Stage::WelcomeCapture,
            },
            Stage::Checks => {
                self.memory_checks(app);
                Stage::Import
            }
            Stage::Import => {
                app.run_import(ctx, frame);
                Stage::Imported
            }
            Stage::Imported => {
                if let Some(e) = app.take_error() {
                    self.errors.push(format!("Import/persistance : {e}"));
                }
                if app.payload().is_none_or(|p| p.data.records.is_empty()) {
                    self.errors.push("Import : séries manquantes".into());
                }
                let restored = app.backend().storage().load_snapshot();
                if restored.and_then(|p| p.filename).as_deref() != Some("fixture.json") {
                    self.errors.push("Persistance : fichier manquant".into());
                }
                Stage::Export(0)
            }
            Stage::Export(i) => {
                // Page à jour avant l'export (comme l'interface).
                let _ = app.current_page();
                app.run_export(ctx, frame, EXPORTS[i]);
                Stage::Exported(i)
            }
            Stage::Exported(i) => {
                let kind = EXPORTS[i];
                match app.take_error() {
                    Some(e) => self.errors.push(format!("Export {} : {e}", kind.extension())),
                    None => self.exports.push(kind.extension()),
                }
                if i + 1 < EXPORTS.len() { Stage::Export(i + 1) } else { Stage::Forget }
            }
            Stage::Forget => {
                app.run_forget(ctx);
                Stage::Forgotten
            }
            Stage::Forgotten => {
                if let Some(e) = app.take_error() {
                    self.errors.push(format!("Effacement : {e}"));
                }
                if app.backend().storage().load_snapshot().is_some() {
                    self.errors.push("Effacement de la copie locale échoué".into());
                }
                self.check_exports();
                self.write_result();
                app.run_demo();
                app.clear_toast();
                let state = app.state_mut();
                state.period = Period::Days84;
                Stage::Shot(0)
            }
            Stage::Shot(i) => {
                match i.checked_sub(SHOTS.len()) {
                    None => {
                        app.set_dialog(None);
                        app.state_mut().page = SHOTS[i];
                    }
                    // Boîtes de dialogue, sur la vue d'ensemble.
                    Some(d) => {
                        app.state_mut().page = PageId::Overview;
                        app.set_dialog(Some(d == 0));
                    }
                }
                app.mark_dirty();
                Stage::Wait(i, 0)
            }
            // Quelques images pour que la mise en page (hauteurs mesurées) se stabilise.
            Stage::Wait(i, n) if n < 4 => Stage::Wait(i, n + 1),
            Stage::Wait(i, _) => {
                self.request_shot(ctx);
                Stage::Capture(i)
            }
            Stage::Capture(i) => match self.take_shot() {
                Some(img) => {
                    self.save_png(shot_name(i), &img);
                    if i + 1 < SHOTS.len() + DIALOGS.len() {
                        Stage::Shot(i + 1)
                    } else {
                        app.set_dialog(None);
                        Stage::Finish
                    }
                }
                None => Stage::Capture(i),
            },
            Stage::Finish => {
                self.report_pdf(app);
                self.write_result();
                let result = self.result();
                println!("{result}");
                EXIT_CODE.store(if self.errors.is_empty() { 0 } else { 1 }, Ordering::SeqCst);
                ctx.send_viewport_cmd(egui::ViewportCommand::Close);
                Stage::Closed
            }
            Stage::Closed => Stage::Closed,
        };
    }

    fn request_shot(&self, ctx: &egui::Context) {
        let slot = self.shot.clone();
        let ctx2 = ctx.clone();
        ctx.send_viewport_cmd(egui::ViewportCommand::Screenshot(egui::ScreenshotCallback::new(move |img| {
            if let Ok(mut s) = slot.lock() {
                *s = Some(img);
            }
            ctx2.request_repaint();
        })));
    }

    fn take_shot(&self) -> Option<Arc<ColorImage>> {
        self.shot.lock().ok().and_then(|mut s| s.take())
    }

    fn save_png(&mut self, name: &str, img: &ColorImage) {
        if let Err(e) = std::fs::write(self.dir.join(format!("{name}.png")), png(img)) {
            self.errors.push(format!("Capture {name} : {e}"));
        }
    }

    fn stage_name(&self) -> &'static str {
        match self.stage {
            Stage::Restore | Stage::Welcome(_) | Stage::WelcomeCapture | Stage::Checks => "accueil",
            Stage::Import | Stage::Imported => "import",
            Stage::Export(_) | Stage::Exported(_) => "export",
            Stage::Forget | Stage::Forgotten => "effacement",
            Stage::Shot(_) | Stage::Wait(..) | Stage::Capture(_) => "captures",
            Stage::Finish | Stage::Closed => "fin",
        }
    }

    /// Équivalent de `runSmokeTest` : toutes les pages, métrique, recherche, texte non interprété.
    fn memory_checks(&mut self, app: &mut App) {
        app.run_demo();
        self.timezone = app.data().map(|d| d.zone().name().to_string()).unwrap_or_default();
        for id in PageId::NAV {
            app.state_mut().page = id;
            app.mark_dirty();
            match app.current_page() {
                Some(page) => {
                    let text = page_text(page);
                    let length = text.chars().count();
                    if length < 100 {
                        self.errors.push(format!("{}: contenu manquant", id.key()));
                    }
                    if let Some(bad) = invalid_token(&text) {
                        self.errors.push(format!("{}: valeur invalide ({bad})", id.key()));
                    }
                    self.pages.insert(id.key().into(), json!({ "textLength": length, "charts": charts(page) }));
                }
                None => self.errors.push(format!("{}: page absente", id.key())),
            }
        }
        // Changement de métrique sur la fiche d'un exercice.
        let state = app.state_mut();
        state.page = PageId::Exercises;
        state.exercise = Some(3);
        state.metric = ChartMetric::Best;
        app.mark_dirty();
        let before = app.current_page().map(page_text).unwrap_or_default();
        app.state_mut().metric = ChartMetric::Volume;
        app.mark_dirty();
        let after = app.current_page().map(page_text).unwrap_or_default();
        if before == after || !after.contains("Volume") {
            self.errors.push("Changement de métrique échoué".into());
        }
        // Recherche dans le journal.
        let state = app.state_mut();
        state.page = PageId::Records;
        state.record_query = "technique".into();
        app.mark_dirty();
        if !app.current_page().map(page_text).is_some_and(|t| t.contains("technique")) {
            self.errors.push("Recherche journal échouée".into());
        }
        // Les textes des données sont affichés tels quels, jamais interprétés.
        let hostile = "<img src=x onerror=alert(1)>";
        let raw = json!({
            "exercises": [{ "id": 1, "name": hostile, "category": "Test" }],
            "records": [{ "id": 1, "exerciseId": 1, "date": time::now_ms(), "weight": 20, "reps": 5, "note": "<script>evil()</script>" }],
        });
        match normalize(&RawExport::from_value(&raw)) {
            Ok(data) => {
                let payload = crate::storage::Payload {
                    source: crate::storage::Source::File,
                    filename: Some("hostile.json".into()),
                    email: None,
                    uid: None,
                    imported_at: time::now_ms(),
                    last_sync: None,
                    active: None,
                    data,
                    alternative: None,
                };
                app.accept(Arc::new(payload));
                let state = app.state_mut();
                state.page = PageId::Records;
                state.record_query.clear();
                app.mark_dirty();
                if !app.current_page().map(page_text).is_some_and(|t| t.contains(hostile)) {
                    self.errors.push("Affichage littéral des textes échoué".into());
                }
            }
            Err(e) => self.errors.push(format!("Normalisation : {e}")),
        }
        app.run_demo();
        let state = app.state_mut();
        state.page = PageId::Overview;
        state.period = Period::Days84;
        app.mark_dirty();
    }

    fn check_exports(&mut self) {
        let saved = self.saved.lock().map(|s| s.clone()).unwrap_or_default();
        let read = |kind: Kind| saved.iter().rev().find(|(k, _)| *k == kind).and_then(|(_, p)| std::fs::read(p).ok());
        let csv = read(Kind::Csv).map(|b| String::from_utf8_lossy(&b).into_owned()).unwrap_or_default();
        let md = read(Kind::Markdown).map(|b| String::from_utf8_lossy(&b).into_owned()).unwrap_or_default();
        let records = read(Kind::Json)
            .and_then(|b| serde_json::from_slice::<Value>(&b).ok())
            .and_then(|v| v.get("records").and_then(Value::as_array).map(Vec::len))
            .unwrap_or(0);
        let pdf = read(Kind::Pdf).unwrap_or_default();
        if !csv.contains("Développé couché") || records < 1000 || !md.contains("## Méthodes") || !pdf.starts_with(b"%PDF") {
            self.errors.push("Contenu des exports incorrect.".into());
        }
    }

    fn report_pdf(&mut self, app: &mut App) {
        app.state_mut().page = PageId::Overview;
        app.mark_dirty();
        let footer = app.footer_text();
        let notices = app.notice_texts();
        let Some(page) = app.current_page().cloned() else {
            self.errors.push("Rapport PDF : page absente".into());
            return;
        };
        match crate::pdf::render(&crate::pdf::Report { page, notices, footer }) {
            Ok(bytes) => {
                if let Err(e) = std::fs::write(self.dir.join("report.pdf"), bytes) {
                    self.errors.push(format!("Rapport PDF : {e}"));
                }
            }
            Err(e) => self.errors.push(format!("Rapport PDF : {e}")),
        }
    }

    fn result(&self) -> Value {
        json!({
            "errors": self.errors,
            "pages": self.pages,
            "exports": self.exports,
            "timezone": self.timezone,
            "title": "Track Analytics",
        })
    }

    fn write_result(&mut self) {
        let text = serde_json::to_string_pretty(&self.result()).unwrap_or_default();
        if let Err(e) = std::fs::write(self.dir.join("result.json"), text) {
            self.errors.push(format!("result.json : {e}"));
        }
    }
}

/// Valeur non numérique ou non définie apparue dans le texte d'une page.
fn invalid_token(text: &str) -> Option<&str> {
    text.split(|c: char| !c.is_alphanumeric()).find(|t| matches!(*t, "NaN" | "undefined" | "null" | "inf" | "Infinity"))
}

fn charts(page: &Page) -> usize {
    let items = |body: &[Item]| {
        body.iter().filter(|i| matches!(i, Item::Line(_) | Item::Scatter(_) | Item::Bars(_) | Item::Calendar(_) | Item::Heat(_))).count()
    };
    page.blocks
        .iter()
        .map(|b| match b {
            Block::Card(c) => items(&c.body),
            Block::Grid(_, cards) => cards.iter().map(|c| items(&c.body)).sum(),
            _ => 0,
        })
        .sum()
}

/// Encodage PNG (RGBA 8 bits, filtre nul, zlib).
pub fn png(img: &ColorImage) -> Vec<u8> {
    let (w, h) = (img.width(), img.height());
    let mut raw = Vec::with_capacity((w * 4 + 1) * h);
    for row in img.pixels().chunks(w.max(1)) {
        raw.push(0);
        for p in row {
            raw.extend_from_slice(&p.to_srgba_unmultiplied());
        }
    }
    let mut out = b"\x89PNG\r\n\x1a\n".to_vec();
    let mut ihdr = Vec::with_capacity(13);
    ihdr.extend_from_slice(&(w as u32).to_be_bytes());
    ihdr.extend_from_slice(&(h as u32).to_be_bytes());
    ihdr.extend_from_slice(&[8, 6, 0, 0, 0]);
    chunk(&mut out, b"IHDR", &ihdr);
    chunk(&mut out, b"IDAT", &miniz_oxide::deflate::compress_to_vec_zlib(&raw, 6));
    chunk(&mut out, b"IEND", &[]);
    out
}

fn chunk(out: &mut Vec<u8>, kind: &[u8; 4], data: &[u8]) {
    out.extend_from_slice(&(data.len() as u32).to_be_bytes());
    out.extend_from_slice(kind);
    out.extend_from_slice(data);
    let mut crc = !0u32;
    for &b in kind.iter().chain(data) {
        crc ^= u32::from(b);
        for _ in 0..8 {
            crc = if crc & 1 != 0 { 0xEDB8_8320 ^ (crc >> 1) } else { crc >> 1 };
        }
    }
    out.extend_from_slice(&(!crc).to_be_bytes());
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn png_crc_matches_reference() {
        // CRC du bloc IEND, constant dans tout PNG.
        let mut out = Vec::new();
        chunk(&mut out, b"IEND", &[]);
        assert_eq!(&out[8..], &[0xAE, 0x42, 0x60, 0x82]);
        let img = ColorImage::new([2, 2], vec![egui::Color32::RED; 4]);
        assert!(png(&img).starts_with(b"\x89PNG"));
    }

    #[test]
    fn invalid_tokens_ignore_french_words() {
        assert_eq!(invalid_token("1RM inféré · nul"), None);
        assert_eq!(invalid_token("Charge NaN kg"), Some("NaN"));
    }
}
