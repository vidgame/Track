//! Fenêtre de l'application (interface native egui).

mod blocks;
mod charts;
pub mod icons;
pub mod smoke;
mod theme;
mod widgets;

use crate::backend::{Backend, Restored};
use crate::data::Dataset;
use crate::export::{self, Kind as ExportKind};
use crate::page::{AnalysisCache, Builder, History, Page, PageId, Period, Place, SourceInfo, ViewState};
use crate::storage::{Payload, Source};
use crate::time;
use eframe::egui::{self, Align, Align2, Color32, CornerRadius, Id, Layout, Margin, Rect, Sense, Stroke, StrokeKind, Ui, Vec2, pos2};
use std::path::PathBuf;
use std::sync::Arc;
use std::sync::mpsc::{self, Receiver, Sender};
use theme::*;
use widgets::{Kind, Tip};

/// Boîtes de dialogue de fichiers (remplaçables pour le test de fumée).
pub trait FileDialogs {
    fn open(&self, frame: &eframe::Frame) -> Option<PathBuf>;
    fn save(&self, frame: &eframe::Frame, kind: ExportKind, default_name: &str) -> Option<PathBuf>;
    /// Configuration Firebase (`google-services.json` de l'app Android ou `firebase-config.json`).
    fn open_config(&self, _frame: &eframe::Frame) -> Option<PathBuf> {
        None
    }
}

/// Boîtes de dialogue natives du système.
pub struct NativeDialogs;

impl FileDialogs for NativeDialogs {
    fn open(&self, frame: &eframe::Frame) -> Option<PathBuf> {
        rfd::FileDialog::new().set_title("Ouvrir les données Track").add_filter("Export Track", &["json", "txt"]).set_parent(frame).pick_file()
    }

    fn save(&self, frame: &eframe::Frame, kind: ExportKind, default_name: &str) -> Option<PathBuf> {
        rfd::FileDialog::new().set_file_name(default_name).add_filter(kind.filter_name(), &[kind.extension()]).set_parent(frame).save_file()
    }

    fn open_config(&self, frame: &eframe::Frame) -> Option<PathBuf> {
        rfd::FileDialog::new()
            .set_title("Configuration Firebase de Track (google-services.json)")
            .add_filter("Configuration Firebase", &["json"])
            .set_parent(frame)
            .pick_file()
    }
}

enum Msg {
    Restored(Restored),
    Account(String),
    Loaded(Arc<Payload>, &'static str),
    LoggedOut,
    Forgotten,
    Toast(String, bool),
    Idle,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Dialog {
    Source,
    Export,
    Shortcuts,
}

/// Raccourcis clavier (affichés dans l'aide F1 et les infobulles).
const SHORTCUTS: [(&str, &str); 12] = [
    ("Ctrl+1 … Ctrl+9", "Aller à une page (dans l’ordre du menu)"),
    ("Ctrl+Pg. suiv. / Pg. préc.", "Page suivante / précédente"),
    ("Alt+← / Alt+→", "Revenir à la page précédente / Avancer (aussi les boutons latéraux de la souris)"),
    ("Ctrl+O", "Importer un export Track"),
    ("Glisser-déposer", "Importer un export Track lâché sur la fenêtre"),
    ("Ctrl+E", "Exporter (puis 1 à 4 pour choisir le format)"),
    ("Ctrl+P", "Rapport PDF de la page, à imprimer ou partager"),
    ("F5", "Relire la sauvegarde cloud"),
    ("Ctrl+F", "Rechercher (exercices, journal)"),
    ("Tab / Maj+Tab, Entrée, Espace", "Parcourir et activer les contrôles"),
    ("Ctrl+plus / Ctrl+moins / Ctrl+0", "Agrandir, réduire ou rétablir la taille de l’affichage (gardée au lancement suivant)"),
    ("Échap · F1", "Fermer une fenêtre · Afficher cette aide"),
];

struct Toast {
    text: String,
    error: bool,
    until: f64,
}

pub struct App {
    backend: Arc<Backend>,
    dialogs: Box<dyn FileDialogs>,
    payload: Option<Arc<Payload>>,
    alternative: bool,
    data_id: u64,
    categories: Vec<String>,
    account: Option<String>,
    can_remember: bool,
    state: ViewState,
    /// Pages visitées (Retour, Avancer).
    history: History,
    cache: AnalysisCache,
    page: Option<Page>,
    notices: Vec<String>,
    dirty: bool,
    busy: bool,
    logging_in: bool,
    dialog: Option<Dialog>,
    toast: Option<Toast>,
    tx: Sender<Msg>,
    rx: Receiver<Msg>,
    scroll_top: bool,
    /// Ctrl+F : donner le focus au champ de recherche de la page.
    focus_search: bool,
    /// Jour civil courant dans le fuseau affiché : les périodes glissantes suivent le passage de
    /// minuit même si la fenêtre reste ouverte.
    today: i32,
    smoke: Option<smoke::Smoke>,
    /// Fichier donné au lancement (« Ouvrir avec », ou déposé sur l'icône) : importé dès que la
    /// restauration du profil est terminée.
    pending_open: Option<PathBuf>,
    /// Fichiers transmis par une seconde instance lancée avec un fichier pendant que la fenêtre
    /// est ouverte.
    opened_files: Option<std::sync::mpsc::Receiver<PathBuf>>,
    /// Préférences d'affichage telles qu'enregistrées dans le profil.
    saved_prefs: crate::prefs::Preferences,
    /// Taille et état de la fenêtre vus à la dernière image : enregistrés à la fermeture.
    window: Option<crate::prefs::WindowState>,
    /// Aucune taille enregistrée : la fenêtre est agrandie si l'écran est trop petit pour elle.
    fit_window: bool,
    /// Taille d'affichage voulue (Ctrl + / Ctrl −), enregistrée à la fermeture ; celle appliquée
    /// peut être plus petite tant que la fenêtre ne peut pas l'afficher.
    zoom: f32,
    /// Zoom appliqué à la dernière image : un autre zoom vient des touches d'egui.
    zoom_applied: f32,
    /// Zoom lu à l'image précédente : celui avec lequel egui a converti la taille de la fenêtre
    /// de cette image (un nouveau zoom ne prend effet qu'après cette conversion).
    zoom_seen: f32,
}

impl App {
    pub fn new(cc: &eframe::CreationContext, backend: Arc<Backend>, dialogs: Box<dyn FileDialogs>, smoke: Option<smoke::Smoke>) -> App {
        install_fonts(&cc.egui_ctx);
        apply_style(&cc.egui_ctx);
        let (tx, rx) = mpsc::channel();
        let mut app = App {
            backend,
            dialogs,
            payload: None,
            alternative: false,
            data_id: 0,
            categories: Vec::new(),
            account: None,
            can_remember: true,
            state: ViewState::default(),
            history: History::default(),
            cache: AnalysisCache::default(),
            page: None,
            notices: Vec::new(),
            dirty: true,
            busy: false,
            logging_in: false,
            dialog: None,
            toast: None,
            tx,
            rx,
            scroll_top: false,
            focus_search: false,
            today: 0,
            smoke,
            pending_open: None,
            opened_files: None,
            saved_prefs: crate::prefs::Preferences::default(),
            window: None,
            fit_window: false,
            zoom: 1.0,
            zoom_applied: 1.0,
            zoom_seen: 1.0,
        };
        // Page, période et filtres du dernier lancement (sauf pour le test de fumée, qui part des
        // réglages par défaut).
        if app.smoke.is_none() {
            app.saved_prefs = crate::prefs::Preferences::load(app.backend.storage().dir());
            app.saved_prefs.apply(&mut app.state);
        }
        app.state.set_dates(None, time::now_ms());
        app.today = app.current_day();
        app.task(&cc.egui_ctx, |b, tx| {
            let _ = tx.send(Msg::Restored(b.restore()));
            Ok(())
        });
        app
    }

    pub fn data(&self) -> Option<&Dataset> {
        Some(dataset(self.payload.as_deref()?, self.alternative))
    }

    /// Action longue sur le fil de travail (une seule à la fois, comme `task` en Electron).
    fn task(&mut self, ctx: &egui::Context, f: impl FnOnce(&Backend, &Sender<Msg>) -> Result<(), String> + Send + 'static) {
        if self.busy {
            // Action refusée : le dire plutôt que d'ignorer le clic.
            self.show_toast("Une action est déjà en cours. Réessaie quand elle sera terminée.".into(), true);
            return;
        }
        self.busy = true;
        let (backend, tx, ctx) = (self.backend.clone(), self.tx.clone(), ctx.clone());
        let spawned = std::thread::Builder::new().name("track-travail".into()).spawn(move || {
            if let Err(e) = f(&backend, &tx) {
                let _ = tx.send(Msg::Toast(e, true));
            }
            let _ = tx.send(Msg::Idle);
            ctx.request_repaint();
        });
        if spawned.is_err() {
            self.busy = false;
            self.show_toast("Action impossible.".into(), true);
        }
    }

    fn show_toast(&mut self, text: String, error: bool) {
        let now = time::now_ms() as f64 / 1000.0;
        self.toast = Some(Toast { text, error, until: now + if error { 12.0 } else { 4.5 } });
    }

    /// Nouvelle source affichée (`accept`).
    pub fn accept(&mut self, payload: Arc<Payload>) {
        self.payload = Some(payload);
        self.alternative = false;
        self.history.clear();
        self.state.exercise = None;
        self.state.record_page = 0;
        self.switch_data();
        self.refresh_dates();
    }

    /// Bornes de la période et périodes de comparaison recalculées pour le jeu affiché.
    fn refresh_dates(&mut self) {
        let payload = self.payload.clone();
        let data = payload.as_deref().map(|p| dataset(p, self.alternative));
        self.state.set_dates(data, time::now_ms());
        self.state.compare_a = None;
        self.state.compare_b = None;
        self.today = self.current_day();
        self.dirty = true;
    }

    /// Jour civil actuel dans le fuseau des données affichées (sinon celui du système).
    pub(crate) fn current_day(&self) -> i32 {
        let now = time::now_ms();
        self.data().map_or_else(|| crate::format::system_zone().day(now), |d| d.zone().day(now))
    }

    /// Passage de minuit : les périodes prédéfinies avancent d'un jour.
    fn roll_day(&mut self, ctx: &egui::Context) {
        let today = self.current_day();
        if today != self.today {
            self.today = today;
            if self.state.period != Period::Custom {
                let payload = self.payload.clone();
                let data = payload.as_deref().map(|p| dataset(p, self.alternative));
                self.state.set_dates(data, time::now_ms());
                self.dirty = true;
            }
        }
        if self.payload.is_some() {
            ctx.request_repaint_after(std::time::Duration::from_secs(60));
        }
    }

    fn switch_data(&mut self) {
        self.data_id += 1;
        self.cache.clear();
        let mut cats: Vec<String> = self.data().map(|d| d.exercises.iter().map(|e| e.category.to_string()).collect()).unwrap_or_default();
        cats.sort();
        cats.dedup();
        if !cats.contains(&self.state.category) {
            self.state.category.clear();
        }
        self.categories = cats;
        self.dirty = true;
    }

    fn clear_data(&mut self) {
        self.payload = None;
        self.page = None;
        self.switch_data();
    }

    fn poll(&mut self, ctx: &egui::Context) {
        while let Ok(msg) = self.rx.try_recv() {
            match msg {
                Msg::Restored(r) => {
                    self.account = r.account;
                    self.can_remember = r.can_remember;
                    self.dirty = true;
                    // Une source choisie pendant la restauration (démonstration) n'est pas remplacée.
                    if let Some(p) = r.payload
                        && self.payload.is_none()
                    {
                        self.accept(p);
                    }
                }
                Msg::Account(email) => self.account = Some(email),
                Msg::Loaded(p, message) => {
                    self.accept(p);
                    self.dialog = None;
                    self.show_toast(message.into(), false);
                }
                Msg::LoggedOut => {
                    self.account = None;
                    if self.payload.as_ref().is_some_and(|p| p.source == Source::Cloud) {
                        self.clear_data();
                    }
                }
                Msg::Forgotten => {
                    self.clear_data();
                    self.show_toast("Copie locale effacée.".into(), false);
                }
                Msg::Toast(text, error) => self.show_toast(text, error),
                Msg::Idle => {
                    self.busy = false;
                    self.logging_in = false;
                }
            }
            ctx.request_repaint();
        }
    }

    fn rebuild(&mut self) {
        self.dirty = false;
        let Some(payload) = self.payload.clone() else {
            self.page = None;
            self.notices.clear();
            return;
        };
        let data = dataset(&payload, self.alternative);
        let name = payload.source_name();
        let mut builder =
            Builder { data, data_id: self.data_id, source: SourceInfo { name: &name, encrypted: self.can_remember }, cache: &mut self.cache };
        self.page = Some(builder.build(&mut self.state));
        self.notices = notices(&payload, data);
    }

    // ── Actions ─────────────────────────────────────────────────────────────────────────────

    fn import(&mut self, ctx: &egui::Context, frame: &eframe::Frame) {
        if self.busy {
            return;
        }
        let Some(path) = self.dialogs.open(frame) else { return };
        self.import_path(ctx, path);
    }

    fn import_path(&mut self, ctx: &egui::Context, path: PathBuf) {
        self.task(ctx, move |b, tx| {
            let p = b.import(&path)?;
            let _ = tx.send(Msg::Loaded(p, "Historique Track importé. Les analyses sont prêtes."));
            Ok(())
        });
    }

    /// Fichier à importer au lancement (argument de la ligne de commande).
    pub fn open_on_start(&mut self, path: PathBuf) {
        self.pending_open = Some(path);
    }

    /// Fichiers que les instances suivantes demandent d'ouvrir (voir `instance`).
    pub fn receive_files(&mut self, files: std::sync::mpsc::Receiver<PathBuf>) {
        self.opened_files = Some(files);
    }

    /// Glisser-déposer d'un export Track sur la fenêtre : un voile l'annonce pendant le survol,
    /// le fichier lâché est importé comme avec « Importer Track ».
    fn file_drop(&mut self, ctx: &egui::Context) {
        // Le dernier fichier demandé l'emporte sur un éventuel fichier encore en attente.
        if let Some(path) = self.opened_files.as_ref().and_then(|rx| rx.try_iter().last()) {
            self.dialog = None;
            self.pending_open = Some(path);
        }
        if let Some(path) = self.pending_open.take() {
            if self.busy {
                self.pending_open = Some(path);
            } else {
                self.import_path(ctx, path);
            }
        }
        let (hovering, dropped) =
            ctx.input(|i| (!i.raw.hovered_files.is_empty(), i.raw.dropped_files.iter().map(|f| f.path().to_path_buf()).collect::<Vec<_>>()));
        if hovering {
            let screen = ctx.content_rect();
            let painter = ctx.layer_painter(egui::LayerId::new(egui::Order::Foreground, egui::Id::unique("depot")));
            painter.rect_filled(screen, CornerRadius::ZERO, Color32::from_black_alpha(190));
            let zone = screen.shrink(28.0);
            painter.rect_stroke(zone, CornerRadius::same(24), Stroke::new(2.0, LIME), egui::StrokeKind::Inside);
            painter.text(zone.center() - Vec2::new(0.0, 14.0), egui::Align2::CENTER_CENTER, "Dépose ton export Track", strong(24.0), TEXT);
            painter.text(
                zone.center() + Vec2::new(0.0, 22.0),
                egui::Align2::CENTER_CENTER,
                "Fichier JSON de l’app (Profil → Exporter mes données) ou export « Analyser avec une IA »",
                regular(14.0),
                MUTED,
            );
        }
        let Some(path) = dropped_import(&dropped) else {
            if !dropped.is_empty() {
                self.show_toast("Ce fichier ne peut pas être lu ici : dépose-le depuis l’explorateur de fichiers.".into(), true);
            }
            return;
        };
        if dropped.len() > 1 {
            self.show_toast("Un seul fichier à la fois : seul le premier est importé.".into(), false);
        }
        if self.dialog.is_some() {
            self.dialog = None;
        }
        self.import_path(ctx, path);
    }

    fn sync(&mut self, ctx: &egui::Context) {
        self.task(ctx, |b, tx| {
            let p = b.sync()?;
            let _ = tx.send(Msg::Loaded(p, "Dernière sauvegarde Track chargée."));
            Ok(())
        });
    }

    fn login(&mut self, ctx: &egui::Context, frame: &eframe::Frame) {
        if self.busy {
            return;
        }
        // Sans configuration Firebase intégrée : on demande le google-services.json de l'app Android.
        let config = if self.backend.has_config() {
            None
        } else {
            match self.dialogs.open_config(frame) {
                Some(path) => Some(path),
                None => return,
            }
        };
        self.task(ctx, move |b, tx| {
            if let Some(path) = config {
                b.configure(&path)?;
            }
            let email = b.login()?;
            let _ = tx.send(Msg::Account(email));
            let p = b.sync()?;
            let _ = tx.send(Msg::Loaded(p, "Compte connecté et sauvegarde Track chargée."));
            Ok(())
        });
        self.logging_in = true;
    }

    fn logout(&mut self, ctx: &egui::Context) {
        self.task(ctx, |b, tx| {
            b.logout()?;
            let _ = tx.send(Msg::LoggedOut);
            Ok(())
        });
    }

    fn forget(&mut self, ctx: &egui::Context) {
        self.task(ctx, |b, tx| {
            b.forget()?;
            let _ = tx.send(Msg::Forgotten);
            Ok(())
        });
    }

    fn demo(&mut self) {
        self.accept(Arc::new(Payload::demo()));
        self.dialog = None;
    }

    /// Exporte la sélection : la boîte d'enregistrement s'ouvre ici, le fichier est produit et
    /// écrit sur le fil de travail.
    fn export(&mut self, ctx: &egui::Context, frame: &eframe::Frame, kind: ExportKind) {
        self.dialog = None;
        if self.busy {
            return;
        }
        let (Some(payload), Some(page)) = (self.payload.clone(), self.page.clone()) else { return };
        let Some(path) = self.dialogs.save(frame, kind, &kind.default_name(time::now_ms())) else { return };
        let alternative = self.alternative;
        let data_ref = dataset(&payload, alternative);
        let analysis = self.cache.get(data_ref, self.data_id, &self.state, self.state.from, self.state.to);
        let (from, to) = (time::day_key(self.state.from), time::day_key(self.state.to));
        let (category, gap) = (self.state.category.clone(), self.state.gap);
        let notices = self.notices.clone();
        let footer = self.footer_meta();
        self.task(ctx, move |_, tx| {
            let data = dataset(&payload, alternative);
            let name = payload.source_name();
            let bytes = match kind {
                ExportKind::Csv => export::file_bytes(kind, export::csv(data, &analysis)),
                ExportKind::Json => export::file_bytes(kind, export::json(data, &name)),
                ExportKind::Markdown => {
                    let cx = export::Context {
                        data,
                        source_name: &name,
                        demo: payload.source == Source::Demo,
                        from: &from,
                        to: &to,
                        category: &category,
                        gap_minutes: gap,
                    };
                    export::file_bytes(kind, export::markdown(&cx, &analysis))
                }
                ExportKind::Pdf => crate::pdf::render(&crate::pdf::Report { page, notices, footer })?,
            };
            Backend::write_export(&path, &bytes)?;
            let _ = tx.send(Msg::Toast("Export enregistré.".into(), false));
            Ok(())
        });
    }

    fn source_label(&self) -> Option<String> {
        self.payload.as_ref().map(|p| p.source_name())
    }

    // ── Affichage ───────────────────────────────────────────────────────────────────────────

    /// Retour (`back`) ou Avancer dans les pages visitées.
    fn walk(&mut self, back: bool) {
        let place = if back { self.history.back() } else { self.history.forward() };
        let Some(place) = place else { return };
        self.state.page = place.page;
        if place.page == PageId::Exercises {
            self.state.exercise = place.exercise;
            self.state.query.clear();
        }
        self.dirty = true;
        self.scroll_top = true;
    }

    fn go(&mut self, page: PageId) {
        if self.state.page != page {
            self.state.page = page;
            self.dirty = true;
            self.scroll_top = true;
        }
    }

    /// Raccourcis clavier globaux. Inactifs pendant qu'une fenêtre de dialogue est ouverte
    /// (sauf les touches 1 à 4 de l'export).
    fn shortcuts(&mut self, ctx: &egui::Context, frame: &eframe::Frame) {
        use egui::{Key, KeyboardShortcut as Ks, Modifiers as M};
        let pressed = |ks: Ks| ctx.input_mut(|i| i.consume_shortcut(&ks));
        if self.dialog == Some(Dialog::Export) {
            for (n, kind) in
                [(Key::Num1, ExportKind::Pdf), (Key::Num2, ExportKind::Csv), (Key::Num3, ExportKind::Markdown), (Key::Num4, ExportKind::Json)]
            {
                if pressed(Ks::new(M::NONE, n)) {
                    self.export(ctx, frame, kind);
                }
            }
            return;
        }
        if pressed(Ks::new(M::NONE, Key::F1)) {
            self.dialog = if self.dialog == Some(Dialog::Shortcuts) { None } else { Some(Dialog::Shortcuts) };
        }
        if self.dialog.is_some() {
            return;
        }
        // Retour et Avancer : Alt+flèches (sauf dans un champ de saisie, où elles déplacent le
        // curseur) et boutons latéraux de la souris.
        if self.payload.is_some() {
            let typing = ctx.egui_wants_keyboard_input();
            let mouse = |b| ctx.input(|i| i.pointer.button_pressed(b));
            if (!typing && pressed(Ks::new(M::ALT, Key::ArrowLeft))) || mouse(egui::PointerButton::Extra1) {
                self.walk(true);
            }
            if (!typing && pressed(Ks::new(M::ALT, Key::ArrowRight))) || mouse(egui::PointerButton::Extra2) {
                self.walk(false);
            }
        }
        // Ctrl+0 reste à egui (taille d'affichage normale).
        const DIGITS: [egui::Key; 9] = [Key::Num1, Key::Num2, Key::Num3, Key::Num4, Key::Num5, Key::Num6, Key::Num7, Key::Num8, Key::Num9];
        for (i, key) in DIGITS.into_iter().enumerate() {
            if pressed(Ks::new(M::COMMAND, key)) {
                self.go(PageId::NAV[i]);
            }
        }
        let current = PageId::NAV.iter().position(|p| *p == self.state.page).unwrap_or(0);
        if pressed(Ks::new(M::COMMAND, Key::PageDown)) {
            self.go(PageId::NAV[(current + 1) % PageId::NAV.len()]);
        }
        if pressed(Ks::new(M::COMMAND, Key::PageUp)) {
            self.go(PageId::NAV[(current + PageId::NAV.len() - 1) % PageId::NAV.len()]);
        }
        if pressed(Ks::new(M::COMMAND, Key::O)) {
            self.import(ctx, frame);
        }
        if pressed(Ks::new(M::COMMAND, Key::E)) && self.payload.is_some() {
            self.dialog = Some(Dialog::Export);
        }
        // Le raccourci d'impression habituel : le rapport PDF de la page, prêt à imprimer.
        if pressed(Ks::new(M::COMMAND, Key::P)) && self.payload.is_some() {
            self.export(ctx, frame, ExportKind::Pdf);
        }
        if pressed(Ks::new(M::NONE, Key::F5)) && self.account.is_some() {
            self.sync(ctx);
        }
        if pressed(Ks::new(M::COMMAND, Key::F)) && matches!(self.state.page, PageId::Exercises | PageId::Records) {
            self.focus_search = true;
        }
    }

    fn sidebar(&mut self, ui: &mut Ui, narrow: bool) {
        let rect = ui.max_rect();
        ui.painter().rect_filled(rect, CornerRadius::ZERO, SIDEBAR);
        // Lueur d'ambiance derrière la marque.
        let orb = Rect::from_center_size(rect.left_top() + Vec2::new(40.0, 30.0), Vec2::splat(360.0));
        ui.painter().add(textured(orb, 0, orb_texture(ui.ctx()), widgets::fade(LIME, 0.07)));
        ui.painter().line_segment([rect.right_top(), rect.right_bottom()], Stroke::new(1.0, HAIRLINE));
        let pad = if narrow { 10.0 } else { 14.0 };
        let inner = rect.shrink2(Vec2::new(pad, 20.0));
        ui.scope_builder(egui::UiBuilder::new().max_rect(inner), |ui| {
            ui.spacing_mut().item_spacing.y = 0.0;
            // Marque (décorative : la navigation commence juste après).
            let (brand, _) = ui.allocate_exact_size(Vec2::new(inner.width(), 36.0), Sense::hover());
            let icon = Rect::from_min_size(brand.left_top() + Vec2::new(10.0, 2.0), Vec2::splat(32.0));
            ui.painter().add(textured(
                Rect::from_center_size(icon.center(), Vec2::splat(110.0)),
                0,
                orb_texture(ui.ctx()),
                widgets::fade(LIME, 0.12),
            ));
            // Logo de l'app mobile (poing et haltère sur fond gris clair)…
            ui.painter().rect_filled(icon, CornerRadius::same(9), hex(0xd6d7db));
            if let Some((tex, size)) = brand_texture(ui.ctx()) {
                let w = icon.width() * 0.86;
                let art = Rect::from_center_size(icon.center(), Vec2::new(w, w * size.y / size.x));
                ui.painter().image(tex, art, Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)), Color32::WHITE);
            }
            // … et rappel discret de la version PC : un petit écran en coin.
            let badge = icon.right_bottom() - Vec2::splat(3.5);
            ui.painter().circle_filled(badge, 8.0, SIDEBAR);
            ui.painter().circle_filled(badge, 6.0, PANEL2);
            icons::glyph(ui.painter(), Rect::from_center_size(badge, Vec2::splat(7.5)), icons::Glyph::Monitor, LIME);
            let mut job = egui::text::LayoutJob::default();
            job.append("Track", 0.0, egui::TextFormat { font_id: strong(17.0), color: TEXT, extra_letter_spacing: -0.4, ..Default::default() });
            job.append(
                " Analytics",
                0.0,
                egui::TextFormat { font_id: regular(17.0), color: MUTED, extra_letter_spacing: -0.4, ..Default::default() },
            );
            let g = ui.painter().layout_job(job);
            let gw = g.size().x;
            ui.painter().galley(pos2(icon.right() + 12.0, icon.center().y - g.size().y / 2.0), g, TEXT);
            // Pastille « Bêta » : à côté du nom si la place le permet, sinon sous le logo.
            let badge_x = icon.right() + 12.0 + gw + 8.0;
            if !narrow {
                widgets::stage_badge(ui.painter(), pos2(badge_x, icon.center().y));
            } else {
                widgets::stage_badge(ui.painter(), pos2(icon.right() + 12.0, icon.bottom() + 12.0));
            }
            ui.add_space(34.0);
            for (i, page) in PageId::NAV.into_iter().enumerate() {
                if i == 8 {
                    ui.add_space(12.0);
                    let (r, _) = ui.allocate_exact_size(Vec2::new(inner.width(), 1.0), Sense::hover());
                    ui.painter()
                        .line_segment([r.left_center() + Vec2::new(12.0, 0.0), r.right_center() - Vec2::new(12.0, 0.0)], Stroke::new(1.0, HAIRLINE));
                    ui.add_space(12.0);
                }
                let active = self.state.page == page;
                let color = if active { TEXT } else { INPUT_TEXT };
                let key = if i < 9 { (i + 1).to_string() } else { String::new() };
                let text_width = inner.width() - 12.0 - 18.0 - 12.0 - 10.0;
                let galley = ui.painter().layout(page.title().to_owned(), if active { strong(13.0) } else { regular(13.0) }, color, text_width);
                let height = (galley.size().y + 20.0).max(40.0);
                let (r, resp) = ui.allocate_exact_size(Vec2::new(inner.width(), height), Sense::click());
                let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
                let resp = if key.is_empty() { resp } else { resp.tip(format!("Ctrl+{key}")) };
                if active {
                    ui.painter().rect_filled(r, CornerRadius::same(10), hex(0x161d17));
                    ui.painter().add(textured(r, 10, glow_texture(ui.ctx()), widgets::fade(LIME, 0.08)));
                    // Repère non coloré seulement : une barre, en plus de la couleur et de la graisse.
                    let bar = Rect::from_min_size(pos2(r.left() + 1.0, r.top() + 10.0), Vec2::new(3.0, r.height() - 20.0));
                    ui.painter().rect_filled(bar, CornerRadius::same(2), LIME);
                } else if resp.hovered() {
                    ui.painter().rect_filled(r, CornerRadius::same(10), widgets::fade(PANEL2, 0.8));
                }
                let icon = Rect::from_min_size(pos2(r.left() + 12.0, r.center().y - 9.0), Vec2::splat(18.0));
                icons::paint(ui.painter(), icon, page, if active { LIME } else { MUTED });
                ui.painter().galley(pos2(icon.right() + 12.0, r.center().y - galley.size().y / 2.0), galley, color);
                widgets::focus_ring(ui, r, &resp, 10);
                resp.widget_info(|| egui::WidgetInfo::selected(egui::Role::Tab, true, active, page.title()));
                if resp.clicked() {
                    self.go(page);
                }
                ui.add_space(2.0);
            }
            // Source des données, en bas.
            let bottom = Rect::from_min_max(pos2(inner.left(), inner.bottom() - 60.0), inner.max);
            ui.scope_builder(egui::UiBuilder::new().max_rect(bottom), |ui| {
                let (r, resp) = ui.allocate_exact_size(Vec2::new(bottom.width(), 60.0), Sense::click());
                let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
                ui.painter().add(surface(ui.ctx(), r, 14, if resp.hovered() { PANEL2 } else { PANEL }, None));
                let (title, detail, live) = match (&self.payload, &self.account) {
                    (Some(_), _) => ("Source", self.source_label().unwrap_or_default(), true),
                    (None, Some(email)) => ("Connecté", email.clone(), true),
                    (None, None) => ("Aucune donnée", "Choisir une source…".to_owned(), false),
                };
                // Pastille d'état : pleine quand une source est chargée.
                let av = pos2(r.left() + 26.0, r.center().y);
                ui.painter().circle_filled(av, 15.0, if live { hex(0x1f2a1c) } else { PANEL2 });
                let glyph = if self.payload.as_ref().is_some_and(|p| p.source == Source::Cloud) || (self.payload.is_none() && live) {
                    icons::Glyph::Cloud
                } else if live {
                    icons::Glyph::File
                } else {
                    icons::Glyph::Upload
                };
                icons::glyph(ui.painter(), Rect::from_center_size(av, Vec2::splat(16.0)), glyph, if live { LIME } else { MUTED });
                let x = av.x + 24.0;
                ui.painter().text(pos2(x, r.top() + 13.0), Align2::LEFT_TOP, title, regular(11.0), NOTE);
                let g = ui.painter().layout_job(ellipsis(&detail, strong(12.5), TEXT, r.right() - x - 12.0));
                ui.painter().galley(pos2(x, r.top() + 30.0), g, TEXT);
                widgets::focus_ring(ui, r, &resp, 14);
                widgets::describe(&resp, egui::Role::Button, true, &format!("{title} : {detail}. Changer de source"));
                if resp.clicked() {
                    self.dialog = Some(Dialog::Source);
                }
            });
        });
    }

    /// En-tête : titre et but de la page à gauche, actions à droite.
    fn topbar(&mut self, ui: &mut Ui, frame: &eframe::Frame, narrow: bool) {
        let rect = ui.max_rect();
        ui.painter().line_segment([rect.left_bottom(), rect.right_bottom()], Stroke::new(1.0, HAIRLINE));
        let inner = rect.shrink2(Vec2::new(if narrow { 20.0 } else { 32.0 }, 0.0));
        ui.scope_builder(egui::UiBuilder::new().max_rect(inner).layout(Layout::left_to_right(Align::Center)), |ui| {
            let page = self.state.page;
            // Fil d'Ariane discret : le grand titre est en tête de page.
            let (section, title) = if self.payload.is_some() {
                (if PageId::NAV.iter().position(|p| *p == page).unwrap_or(0) >= 8 { "Données" } else { "Analyses" }, page.title())
            } else {
                ("Track Analytics", "Accueil")
            };
            let page_icon = self.payload.is_some().then_some(page);
            let actions_w = if narrow { 330.0 } else { 400.0 };
            let text_w = (inner.width() - actions_w).max(160.0);
            ui.allocate_ui_with_layout(Vec2::new(text_w, inner.height()), Layout::left_to_right(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.x = 10.0;
                if self.payload.is_some()
                    && self.history.can_go_back()
                    && widgets::icon_button(ui, icons::Glyph::ArrowLeft, true, "Retour (Alt+←)").clicked()
                {
                    self.walk(true);
                }
                let (r, _) = ui.allocate_exact_size(Vec2::splat(16.0), Sense::hover());
                match page_icon {
                    Some(page) => icons::paint(ui.painter(), r, page, LIME),
                    None => icons::glyph(ui.painter(), r, icons::Glyph::Sparkle, LIME),
                }
                widgets::label_nowrap(ui, section, regular(12.5), NOTE);
                widgets::label_nowrap(ui, "/", regular(12.5), hex(0x3a4250));
                ui.add(egui::Label::new(egui::RichText::new(title).font(strong(12.5)).color(TEXT)).truncate());
            });
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                let ctx = ui.ctx().clone();
                use icons::Glyph;
                if widgets::icon_button(ui, Glyph::Help, true, "Raccourcis clavier (F1)").clicked() {
                    self.dialog = Some(Dialog::Shortcuts);
                }
                if widgets::icon_text_button(ui, Some(Glyph::Download), "Exporter", Kind::Normal, self.payload.is_some()).tip("Ctrl+E").clicked() {
                    self.dialog = Some(Dialog::Export);
                }
                if widgets::icon_text_button(ui, Some(Glyph::Upload), "Importer", Kind::Primary, !self.busy).tip("Ctrl+O").clicked() {
                    self.import(&ctx, frame);
                }
                if self.account.is_some() && widgets::icon_button(ui, Glyph::Refresh, !self.busy, "Relire la sauvegarde cloud (F5)").clicked() {
                    self.sync(&ctx);
                }
            });
        });
    }

    fn filterbar(&mut self, ui: &mut Ui) {
        let ctx = ui.ctx().clone();
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing = Vec2::new(8.0, 8.0);
            let selected = (self.state.period != Period::Custom).then_some(self.state.period);
            if let Some(p) = widgets::segmented(ui, &Period::PRESETS, selected) {
                self.state.period = p;
                self.state.record_page = 0;
                let data = self.payload.clone();
                let d = data.as_deref().map(|p| dataset(p, self.alternative));
                self.state.set_dates(d, time::now_ms());
                self.dirty = true;
            }
            // Dates et groupe à droite ; à la ligne quand la fenêtre est trop étroite pour les
            // poser à côté des périodes (sinon ils les recouvrent). Largeur mesurée à l'image
            // précédente.
            let right_id = Id::unique("filterbar-right");
            let right_width = ctx.data(|d| d.get_temp::<f32>(right_id)).unwrap_or(520.0);
            if ui.available_size_before_wrap().x < right_width + 16.0 {
                ui.end_row();
            }
            let right = ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.x = 6.0;
                if let Some(d) = widgets::date_field(ui, "filter-to", "Fin de la période", self.state.to, 124.0, self.today) {
                    self.set_date(&ctx, false, d);
                }
                widgets::label_nowrap(ui, "→", regular(13.0), NOTE);
                if let Some(d) = widgets::date_field(ui, "filter-from", "Début de la période", self.state.from, 124.0, self.today) {
                    self.set_date(&ctx, true, d);
                }
                glyph_label(ui, icons::Glyph::Calendar, "Période");
                ui.add_space(14.0);
                let mut opts: Vec<(usize, String)> = vec![(0, "Tous les groupes".into())];
                opts.extend(self.categories.iter().enumerate().map(|(i, c)| (i + 1, c.clone())));
                let current = self.categories.iter().position(|c| *c == self.state.category).map_or(0, |i| i + 1);
                if let Some(v) = widgets::combo(ui, "category", &opts[current].1, 160.0, &opts, current) {
                    self.state.category = if v == 0 { String::new() } else { self.categories[v - 1].clone() };
                    self.state.exercise = None;
                    self.state.record_page = 0;
                    self.dirty = true;
                }
                glyph_label(ui, icons::Glyph::Filter, "Groupe musculaire");
                ui.min_rect().width()
            });
            ctx.data_mut(|d| d.insert_temp(right_id, right.inner));
        });
        ui.add_space(20.0);
    }

    fn set_date(&mut self, _ctx: &egui::Context, from: bool, day: i32) {
        if (from && day > self.state.to) || (!from && day < self.state.from) {
            self.show_toast("La date de début doit précéder la date de fin.".into(), true);
            return;
        }
        if from {
            self.state.from = day;
        } else {
            self.state.to = day;
        }
        self.state.period = Period::Custom;
        self.state.record_page = 0;
        self.dirty = true;
    }

    fn notice(&mut self, ui: &mut Ui) {
        if self.notices.is_empty() && self.payload.as_ref().is_none_or(|p| p.alternative.is_none()) {
            return;
        }
        let alt = self.payload.as_ref().is_some_and(|p| p.alternative.is_some());
        let mut toggle = false;
        let amber = hex(0xe9cf8f);
        // Une seule ligne : premier avertissement, nombre des autres, actions. « Détails » déplie la liste.
        let open_id = Id::unique("notices-open");
        let mut open: bool = ui.data(|d| d.get_temp(open_id)).unwrap_or(false);
        let split = |line: &str| -> (Option<String>, String) {
            match line.split_once(" · ") {
                Some((t, rest)) if t.chars().all(|c| c.is_uppercase() || !c.is_alphabetic()) => (Some(t.to_owned()), rest.to_owned()),
                _ => (None, line.to_owned()),
            }
        };
        let count = self.notices.len();
        egui::Frame::new()
            .fill(hex(0x15140e))
            .stroke(Stroke::new(1.0, hex(0x37321f)))
            .corner_radius(CornerRadius::same(12))
            .inner_margin(Margin::symmetric(14, 0))
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.spacing_mut().item_spacing.y = 0.0;
                let (row, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 40.0), Sense::hover());
                ui.scope_builder(egui::UiBuilder::new().max_rect(row).layout(Layout::left_to_right(Align::Center)), |ui| {
                    ui.spacing_mut().item_spacing.x = 10.0;
                    let first = self.notices.first().map(|l| split(l));
                    match first.as_ref().and_then(|f| f.0.as_deref()) {
                        Some(t) => blocks::chip(ui, t, ORANGE),
                        None => {
                            let (r, _) = ui.allocate_exact_size(Vec2::new(16.0, 20.0), Sense::hover());
                            icons::glyph(ui.painter(), Rect::from_center_size(r.center(), Vec2::splat(15.0)), icons::Glyph::Alert, ORANGE);
                        }
                    }
                    // Actions à droite, texte tronqué dans la place restante.
                    let actions_w = if count > 1 { 96.0 } else { 0.0 } + if alt { 190.0 } else { 0.0 } + if count > 1 { 40.0 } else { 0.0 };
                    let text_w = (ui.available_width() - actions_w).max(80.0);
                    if let Some((_, text)) = &first {
                        let shown = if open { String::new() } else { text.clone() };
                        let g = ui.painter().layout_job(ellipsis(&shown, regular(12.5), amber, text_w));
                        let (r, resp) = ui.allocate_exact_size(Vec2::new(g.size().x.min(text_w), 20.0), Sense::hover());
                        ui.painter().galley(pos2(r.left(), r.center().y - g.size().y / 2.0), g, amber);
                        if !open {
                            resp.tip(text.as_str());
                        }
                    }
                    if open {
                        widgets::label_nowrap(ui, &format!("{count} avertissements"), strong(12.5), amber);
                    } else if count > 1 {
                        blocks::chip(ui, &format!("+{}", count - 1), ORANGE);
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        ui.spacing_mut().item_spacing.x = 14.0;
                        if count > 1 {
                            let label = if open { "Masquer" } else { "Détails" };
                            if widgets::text_button(ui, label, amber, true).clicked() {
                                open = !open;
                            }
                        }
                        if alt {
                            let label = if self.alternative { "Voir la sauvegarde active" } else { "Voir l’autre historique" };
                            if widgets::text_button(ui, label, LIME, true).clicked() {
                                toggle = true;
                            }
                        }
                    });
                });
                if open {
                    // Liste dépliée : une ligne par avertissement.
                    ui.add_space(2.0);
                    for line in &self.notices {
                        let (tag, text) = split(line);
                        ui.horizontal_wrapped(|ui| {
                            ui.spacing_mut().item_spacing.x = 10.0;
                            ui.add_space(4.0);
                            let (r, _) = ui.allocate_exact_size(Vec2::new(8.0, 18.0), Sense::hover());
                            ui.painter().circle_filled(r.center(), 2.5, ORANGE);
                            if let Some(t) = tag {
                                widgets::label_nowrap(ui, &t, strong(12.0), amber);
                            }
                            widgets::label(ui, &text, regular(12.0), amber);
                        });
                        ui.add_space(2.0);
                    }
                    ui.add_space(10.0);
                }
            });
        ui.data_mut(|d| d.insert_temp(open_id, open));
        ui.add_space(18.0);
        if toggle {
            self.alternative = !self.alternative;
            self.state.exercise = None;
            self.switch_data();
            self.refresh_dates();
        }
    }

    /// Accueil sans données : trois façons de commencer, la plus courante en premier.
    /// Écran de connexion plein écran (aucune donnée chargée) : vitrine à gauche, connexion à droite.
    fn login_screen(&mut self, ui: &mut Ui, frame: &eframe::Frame) {
        let ctx = ui.ctx().clone();
        let full = ui.max_rect();
        let show_case = full.width() >= 1000.0;
        let split = if show_case { full.left() + full.width() * 0.52 } else { full.left() };
        if show_case {
            showcase(ui, Rect::from_min_max(full.min, pos2(split, full.bottom())));
        }
        // Colonne de connexion, centrée dans la partie droite.
        let right = Rect::from_min_max(pos2(split, full.top()), full.max);
        let w = 380f32.min(right.width() - 48.0);
        let h = 640.0;
        let top = (right.center().y - h / 2.0).max(right.top() + 32.0);
        let col = Rect::from_min_size(pos2(right.center().x - w / 2.0, top), Vec2::new(w, h));
        ui.scope_builder(egui::UiBuilder::new().max_rect(col).layout(Layout::top_down(Align::Center)), |ui| {
            ui.spacing_mut().item_spacing.y = 0.0;
            self.login_card(ui, &ctx, frame, false);
        });
        // Pied de page.
        let foot = pos2(right.center().x, full.bottom() - 30.0);
        let g = ui.painter().layout_no_wrap("Tout reste sur ce PC · Aucune modification envoyée à Track".into(), regular(11.0), NOTE);
        let x = foot.x - (g.size().x + 20.0) / 2.0;
        icons::glyph(ui.painter(), Rect::from_min_size(pos2(x, foot.y - 7.0), Vec2::splat(14.0)), icons::Glyph::Lock, NOTE);
        ui.painter().galley(pos2(x + 20.0, foot.y - g.size().y / 2.0), g, NOTE);
    }

    /// Bloc de connexion, commun à l'écran d'accueil et à la fenêtre « Source ».
    fn login_card(&mut self, ui: &mut Ui, ctx: &egui::Context, frame: &eframe::Frame, in_dialog: bool) {
        use icons::Glyph;
        if !in_dialog {
            let (r, _) = ui.allocate_exact_size(Vec2::splat(56.0), Sense::hover());
            ui.painter().add(textured(Rect::from_center_size(r.center(), Vec2::splat(220.0)), 0, orb_texture(ctx), widgets::fade(LIME, 0.18)));
            ui.painter().rect_filled(r, CornerRadius::same(17), LIME);
            ui.painter().add(textured(r.with_max_y(r.center().y), 17, fade_texture(ctx), Color32::from_white_alpha(70)));
            ui.painter().text(r.center(), Align2::CENTER_CENTER, "↗", strong(30.0), ON_LIME);
            ui.add_space(26.0);
        }
        let (title, sub) = if self.logging_in {
            ("Connexion…", "Termine la connexion dans la fenêtre de ton navigateur.")
        } else if self.account.is_some() {
            ("Bon retour", "Lis la dernière sauvegarde de ton téléphone.")
        } else {
            ("Se connecter", "Avec ton compte Google ou un export Track.")
        };
        ui.add(egui::Label::new(egui::RichText::new(title).font(strong(28.0)).color(TEXT).extra_letter_spacing(-0.7)));
        ui.add_space(10.0);
        ui.add(egui::Label::new(egui::RichText::new(sub).font(regular(13.5)).color(MUTED)).wrap());
        ui.add_space(30.0);

        if self.logging_in {
            egui::Frame::new()
                .fill(hex(0x141a23))
                .stroke(Stroke::new(1.0, HAIRLINE))
                .corner_radius(CornerRadius::same(14))
                .inner_margin(Margin::same(22))
                .show(ui, |ui| {
                    ui.set_width(ui.available_width());
                    ui.vertical_centered(|ui| {
                        ui.add(egui::Spinner::new().size(26.0).color(LIME));
                        ui.add_space(12.0);
                        widgets::label(ui, "En attente de Google", strong(13.0), TEXT);
                    });
                });
            ui.add_space(14.0);
            if widgets::icon_text_button_full(ui, None, "Annuler", Kind::Subtle, true).clicked() {
                self.backend.cancel_login();
            }
            return;
        }
        if let Some(email) = self.account.clone() {
            // Compte mémorisé : pastille au style « choisir un compte ».
            let (r, resp) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 64.0), Sense::click());
            let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
            ui.painter().rect(
                r,
                CornerRadius::same(14),
                if resp.hovered() { PANEL2 } else { hex(0x141a23) },
                Stroke::new(1.0, if resp.hovered() { BORDER } else { HAIRLINE }),
                StrokeKind::Inside,
            );
            let av = pos2(r.left() + 32.0, r.center().y);
            ui.painter().circle_filled(av, 18.0, hex(0x2a3a24));
            let initial = email.chars().next().map(|c| c.to_uppercase().to_string()).unwrap_or_default();
            ui.painter().text(av, Align2::CENTER_CENTER, initial, strong(15.0), LIME);
            let x = av.x + 30.0;
            ui.painter().text(pos2(x, r.top() + 14.0), Align2::LEFT_TOP, "Compte Google", regular(11.0), NOTE);
            let g = ui.painter().layout_job(ellipsis(&email, strong(13.0), TEXT, r.right() - x - 40.0));
            ui.painter().galley(pos2(x, r.top() + 31.0), g, TEXT);
            icons::glyph(ui.painter(), Rect::from_center_size(pos2(r.right() - 22.0, r.center().y), Vec2::splat(16.0)), Glyph::Refresh, MUTED);
            widgets::focus_ring(ui, r, &resp, 14);
            widgets::describe(&resp, egui::Role::Button, !self.busy, &format!("Lire la sauvegarde de {email}"));
            if resp.clicked() && !self.busy {
                self.sync(ctx);
            }
            if !self.can_remember {
                ui.add_space(8.0);
                widgets::label(ui, "La connexion ne sera pas mémorisée après fermeture.", regular(11.5), NOTE);
            }
            ui.add_space(14.0);
            let label = if self.busy { "Lecture en cours…" } else { "Continuer" };
            if widgets::icon_text_button_full(ui, None, label, Kind::Primary, !self.busy).tip("F5").clicked() {
                self.sync(ctx);
            }
            ui.add_space(4.0);
            if widgets::text_button(ui, "Utiliser un autre compte", MUTED, !self.busy).clicked() {
                self.logout(ctx);
            }
        } else {
            let label = if self.busy { "Ouverture…" } else { "Continuer avec Google" };
            if widgets::google_button(ui, label, !self.busy).clicked() {
                self.login(ctx, frame);
            }
            if !self.backend.has_config() {
                ui.add_space(8.0);
                widgets::label(
                    ui,
                    "Première connexion : choisis le fichier google-services.json de l’app Android Track (configuration Firebase publique).",
                    regular(11.5),
                    NOTE,
                );
            }
        }
        divider(ui, "ou");
        if widgets::icon_text_button_full(ui, Some(Glyph::Upload), "Ouvrir un fichier Track", Kind::Normal, !self.busy)
            .tip("Ctrl+O, fichier .json ou .txt")
            .clicked()
        {
            self.import(ctx, frame);
        }
        ui.add_space(18.0);
        if widgets::text_button(ui, "Explorer avec des données de démonstration", LIME, true).clicked() {
            self.demo();
        }
        ui.add_space(26.0);
        // Second encadré, comme « Pas de compte ? » : où trouver le fichier.
        egui::Frame::new().stroke(Stroke::new(1.0, HAIRLINE)).corner_radius(CornerRadius::same(14)).inner_margin(Margin::symmetric(18, 16)).show(
            ui,
            |ui| {
                ui.set_width(ui.available_width());
                ui.vertical_centered(|ui| {
                    ui.spacing_mut().item_spacing.y = 4.0;
                    widgets::label(ui, "Où trouver ton fichier ?", strong(12.5), TEXT);
                    ui.add(
                        egui::Label::new(
                            egui::RichText::new("Sur le téléphone : Profil → Exporter les données. Ensuite, glisse-le sur cette fenêtre.")
                                .font(regular(12.0))
                                .color(MUTED),
                        )
                        .wrap(),
                    );
                });
            },
        );
        if in_dialog && self.payload.as_ref().is_some_and(|p| p.source != Source::Demo) {
            ui.add_space(14.0);
            if widgets::text_button(ui, "Effacer la copie locale des données", RED, !self.busy).clicked() {
                self.forget(ctx);
            }
        }
    }

    /// Pied de page (texte repris dans le PDF).
    fn footer_meta(&self) -> String {
        match self.data() {
            Some(d) => format!("{} · {} — {}", d.zone().name(), time::day_key(self.state.from), time::day_key(self.state.to)),
            None => "LOCAL · PRIVÉ · PERSONNEL".into(),
        }
    }

    fn content(&mut self, ui: &mut Ui, narrow: bool) {
        // Lueurs d'ambiance fixes, derrière le contenu.
        let area = ui.max_rect();
        let ctx = ui.ctx().clone();
        let lime = Rect::from_center_size(pos2(area.right() - 120.0, area.top() - 40.0), Vec2::new(1100.0, 700.0));
        ui.painter().add(textured(lime, 0, orb_texture(&ctx), widgets::fade(LIME, 0.045)));
        let cyan = Rect::from_center_size(pos2(area.left() + 200.0, area.bottom() + 100.0), Vec2::new(1000.0, 700.0));
        ui.painter().add(textured(cyan, 0, orb_texture(&ctx), widgets::fade(CYAN, 0.03)));
        let mut scroll = egui::ScrollArea::vertical().id_salt("page").auto_shrink([false, false]);
        if std::mem::take(&mut self.scroll_top) {
            scroll = scroll.vertical_scroll_offset(0.0);
        }
        scroll.show(ui, |ui| {
            let pad = if narrow { 20.0 } else { 32.0 };
            let full = ui.available_width();
            let width = (full - 2.0 * pad).min(1600.0);
            let left = ui.cursor().left() + (full - width) / 2.0;
            let top = ui.cursor().top() + 20.0;
            let rect = Rect::from_min_size(pos2(left, top), Vec2::new(width, 1_000_000.0));
            let r = ui.scope_builder(egui::UiBuilder::new().max_rect(rect), |ui| {
                ui.set_width(width);
                ui.spacing_mut().item_spacing.y = 0.0;
                self.notice(ui);
                if self.payload.is_some() {
                    let page = self.state.page;
                    ui.add_space(if self.notices.is_empty() { 14.0 } else { 26.0 });
                    hero(ui, Some(page.kicker()), page.title(), page.description(), if narrow { 34.0 } else { 44.0 });
                    ui.add_space(30.0);
                }
                if self.payload.is_some() && self.state.page.has_filters() {
                    self.filterbar(ui);
                }
                if self.dirty {
                    self.rebuild();
                }
                if let (Some(page), Some(payload)) = (self.page.take(), self.payload.clone()) {
                    let data = dataset(&payload, self.alternative);
                    let focus_search = std::mem::take(&mut self.focus_search);
                    let mut cx = blocks::Cx { state: &mut self.state, data, dirty: false, scroll_top: false, narrow, focus_search };
                    blocks::page(ui, &page, &mut cx);
                    let (dirty, top) = (cx.dirty, cx.scroll_top);
                    self.page = Some(page);
                    if dirty {
                        self.dirty = true;
                        ui.ctx().request_repaint();
                    }
                    if top {
                        self.scroll_top = true;
                    }
                }
            });
            ui.allocate_space(Vec2::new(full, r.response.rect.height() + 48.0));
        });
    }

    fn source_dialog(&mut self, ctx: &egui::Context, frame: &eframe::Frame) {
        let mut close = false;
        let modal =
            egui::Modal::new(Id::unique("source-dialog")).frame(dialog_frame()).backdrop_color(Color32::from_rgba_unmultiplied(3, 7, 11, 189));
        let resp = modal.show(ctx, |ui| {
            ui.set_width(400.0);
            ui.spacing_mut().item_spacing.y = 0.0;
            ui.with_layout(Layout::right_to_left(Align::Min), |ui| {
                close = widgets::icon_button(ui, icons::Glyph::Close, true, "Fermer (Échap)").clicked();
            });
            ui.with_layout(Layout::top_down(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.y = 0.0;
                self.login_card(ui, ctx, frame, true);
            });
        });
        if close || resp.should_close() {
            self.dialog = None;
        }
    }

    fn export_dialog(&mut self, ctx: &egui::Context, frame: &eframe::Frame) {
        let mut close = false;
        let mut chosen = None;
        let modal =
            egui::Modal::new(Id::unique("export-dialog")).frame(dialog_frame()).backdrop_color(Color32::from_rgba_unmultiplied(3, 7, 11, 189));
        let resp = modal.show(ctx, |ui| {
            ui.set_width(520.0);
            ui.spacing_mut().item_spacing.y = 0.0;
            close |= dialog_head(
                ui,
                "Partager tes analyses",
                "Exporter",
                Some("Les exports respectent la période et le groupe sélectionnés. Touches 1 à 4 pour choisir."),
            );
            ui.add_space(26.0);
            for (n, (kind, title, detail)) in [
                (ExportKind::Pdf, "Rapport PDF", "La page actuelle, prête à partager"),
                (ExportKind::Csv, "Séries en CSV", "Données filtrées, pour Excel ou un tableur"),
                (ExportKind::Markdown, "Synthèse en Markdown", "Indicateurs, observations et méthodes"),
                (ExportKind::Json, "Données Track en JSON", "Historique complet de la source active"),
            ]
            .into_iter()
            .enumerate()
            {
                let (r, resp) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 64.0), Sense::click());
                let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
                let p = ui.painter();
                p.rect(
                    r,
                    CornerRadius::same(14),
                    if resp.hovered() { widgets::bright(PANEL2, 1.2) } else { PANEL2 },
                    Stroke::new(1.0, BORDER),
                    StrokeKind::Inside,
                );
                let tile = Rect::from_min_size(pos2(r.left() + 12.0, r.center().y - 18.0), Vec2::splat(36.0));
                p.rect_filled(tile, CornerRadius::same(10), hex(0x1a2318));
                let glyph = match kind {
                    ExportKind::Pdf => icons::Glyph::File,
                    ExportKind::Csv => icons::Glyph::Table,
                    ExportKind::Markdown => icons::Glyph::Sparkle,
                    ExportKind::Json => icons::Glyph::Download,
                };
                icons::glyph(p, tile.shrink(9.0), glyph, LIME);
                // Touche de raccourci, discrète à droite.
                let key = Rect::from_min_size(pos2(r.right() - 38.0, r.center().y - 12.0), Vec2::splat(24.0));
                p.rect(key, CornerRadius::same(6), Color32::TRANSPARENT, Stroke::new(1.0, BORDER), StrokeKind::Inside);
                p.text(key.center(), Align2::CENTER_CENTER, (n + 1).to_string(), regular(11.0), NOTE);
                p.text(pos2(r.left() + 62.0, r.top() + 13.0), Align2::LEFT_TOP, title, strong(14.0), TEXT);
                p.text(pos2(r.left() + 62.0, r.top() + 35.0), Align2::LEFT_TOP, detail, regular(12.0), MUTED);
                widgets::focus_ring(ui, r, &resp, 14);
                widgets::describe(&resp, egui::Role::Button, !self.busy, &format!("{title} : {detail}"));
                if resp.clicked() && !self.busy {
                    chosen = Some(kind);
                }
                ui.add_space(10.0);
            }
        });
        if let Some(kind) = chosen {
            self.export(ctx, frame, kind);
        } else if close || resp.should_close() {
            self.dialog = None;
        }
    }

    fn shortcuts_dialog(&mut self, ctx: &egui::Context) {
        let modal =
            egui::Modal::new(Id::unique("shortcuts-dialog")).frame(dialog_frame()).backdrop_color(Color32::from_rgba_unmultiplied(3, 7, 11, 189));
        let mut close = false;
        let resp = modal.show(ctx, |ui| {
            ui.set_width(520.0);
            ui.spacing_mut().item_spacing.y = 0.0;
            close |= dialog_head(ui, "Aller plus vite", "Raccourcis clavier", None);
            ui.add_space(24.0);
            // Fenêtre minimale (700 px) ou affichage agrandi : la liste défile plutôt que de sortir de l'écran.
            let room = (ui.ctx().content_rect().height() - 260.0).max(120.0);
            egui::ScrollArea::vertical().max_height(room).show(ui, |ui| {
                // Place de la barre de défilement, pour qu'elle ne recouvre pas la fin des lignes.
                ui.set_max_width(ui.available_width() - 16.0);
                egui::Grid::new("shortcuts-grid").num_columns(2).spacing(Vec2::new(18.0, 9.0)).show(ui, |ui| {
                    for (keys, what) in SHORTCUTS {
                        widgets::label_nowrap(ui, keys, strong(12.0), LIME);
                        widgets::label(ui, what, regular(12.0), TEXT);
                        ui.end_row();
                    }
                });
            });
            ui.add_space(22.0);
            widgets::label(ui, &format!("Track Analytics {}", version_label(env!("CARGO_PKG_VERSION"))), regular(11.0), MUTED);
        });
        if close || resp.should_close() {
            self.dialog = None;
        }
    }

    fn toast_ui(&mut self, ctx: &egui::Context, sidebar: f32) {
        let now = time::now_ms() as f64 / 1000.0;
        let Some(t) = &self.toast else { return };
        if now >= t.until {
            self.toast = None;
            return;
        }
        ctx.request_repaint_after(std::time::Duration::from_secs_f64((t.until - now).max(0.05)));
        let screen = ctx.content_rect();
        let center_x = screen.center().x + sidebar / 2.0;
        let (fill, stroke) = if t.error { (hex(0x332225), hex(0x674243)) } else { (hex(0x202c20), hex(0x425238)) };
        egui::Area::new(Id::unique("toast"))
            .order(egui::Order::Tooltip)
            .pivot(Align2::CENTER_BOTTOM)
            .fixed_pos(pos2(center_x, screen.bottom() - 25.0))
            .interactable(false)
            .show(ctx, |ui| {
                egui::Frame::new()
                    .fill(fill)
                    .stroke(Stroke::new(1.0, stroke))
                    .corner_radius(CornerRadius::same(10))
                    .inner_margin(Margin::symmetric(24, 16))
                    .shadow(egui::Shadow { offset: [0, 8], blur: 40, spread: 0, color: Color32::from_black_alpha(110) })
                    .show(ui, |ui| {
                        ui.set_max_width(592.0);
                        blocks::text_block(ui, &t.text, 13.0, TEXT, 1.6);
                    });
            });
    }
}

/// Notices au-dessus de la page.
/// Jeu affiché : principal, ou alternatif s'il est choisi et présent.
fn dataset(payload: &Payload, alternative: bool) -> &Dataset {
    match &payload.alternative {
        Some(alt) if alternative => alt,
        _ => &payload.data,
    }
}

fn notices(payload: &Payload, data: &Dataset) -> Vec<String> {
    let mut out = Vec::new();
    if payload.source == Source::Demo {
        out.push("DÉMONSTRATION · Ces données sont fictives. Importe tes données Track pour afficher ta progression réelle.".into());
    }
    if payload.source == Source::Cloud {
        out.push(format!(
            "Sauvegarde cloud du {}. Synchronise d’abord sur le téléphone pour lire ses dernières séries.",
            payload.last_sync.filter(|v| *v != 0.0).map_or_else(|| "jour non renseigné".to_owned(), |v| crate::format::date_time(v as i64))
        ));
    }
    if !data.timezone_from_data() && payload.source != Source::Demo {
        out.push(format!(
            "Fuseau horaire non précisé par la sauvegarde : celui de ce PC ({}) sert à rattacher les séries aux jours.",
            data.zone().name()
        ));
    }
    if payload.alternative.is_some() {
        out.push(format!(
            "Deux historiques cloud différents existent. Source affichée : {}.",
            if std::ptr::eq(data, &payload.data) { "sauvegarde active" } else { "collections historiques" }
        ));
    }
    if data.records.is_empty() && payload.source != Source::Demo {
        // Sinon, des pages de zéros sans explication.
        out.push("Cette sauvegarde ne contient aucune série : enregistre une séance dans Track, puis exporte de nouveau.".into());
    }
    let warnings = data.warnings();
    if !warnings.is_empty() {
        out.push(warnings.join(" "));
    }
    out
}

/// Icône posée à la place d'un libellé ; le libellé reste en infobulle et pour les lecteurs d'écran.
fn glyph_label(ui: &mut Ui, glyph: icons::Glyph, label: &str) {
    let (r, resp) = ui.allocate_exact_size(Vec2::new(18.0, 36.0), Sense::hover());
    icons::glyph(ui.painter(), Rect::from_center_size(r.center(), Vec2::splat(16.0)), glyph, NOTE);
    widgets::describe(&resp, egui::Role::Label, true, label);
    resp.tip(label);
}

fn ellipsis(text: &str, font: egui::FontId, color: Color32, max_width: f32) -> egui::text::LayoutJob {
    let mut job = egui::text::LayoutJob::single_section(text.to_owned(), egui::TextFormat { font_id: font, color, ..Default::default() });
    job.wrap = egui::text::TextWrapping::truncate_at_width(max_width);
    job
}

fn dialog_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(DIALOG)
        .stroke(Stroke::new(1.0, hex(0x2a3240)))
        .corner_radius(CornerRadius::same(22))
        .inner_margin(Margin::same(38))
        .shadow(egui::Shadow { offset: [0, 20], blur: 100, spread: 0, color: Color32::from_black_alpha(136) })
}

/// Vitrine de l'écran de connexion : accroche et aperçu de l'application.
fn showcase(ui: &mut Ui, area: Rect) {
    let ctx = ui.ctx().clone();
    let p = ui.painter_at(area);
    p.rect_filled(area, CornerRadius::ZERO, hex(0x0b0e13));
    p.add(textured(
        Rect::from_center_size(area.left_top() + Vec2::new(area.width() * 0.7, area.height() * 0.25), Vec2::splat(area.width() * 1.3)),
        0,
        orb_texture(&ctx),
        widgets::fade(LIME, 0.13),
    ));
    p.add(textured(
        Rect::from_center_size(area.left_bottom() + Vec2::new(area.width() * 0.15, 0.0), Vec2::splat(area.width() * 1.1)),
        0,
        orb_texture(&ctx),
        widgets::fade(CYAN, 0.08),
    ));
    p.line_segment([area.right_top(), area.right_bottom()], Stroke::new(1.0, HAIRLINE));
    let pad = 56.0;
    // Marque.
    let logo = Rect::from_min_size(area.min + Vec2::splat(pad - 8.0), Vec2::splat(32.0));
    p.rect_filled(logo, CornerRadius::same(10), LIME);
    p.text(logo.center(), Align2::CENTER_CENTER, "↗", strong(18.0), ON_LIME);
    let mut job = egui::text::LayoutJob::default();
    job.append("Track", 0.0, egui::TextFormat { font_id: strong(16.0), color: TEXT, ..Default::default() });
    job.append(" Analytics", 0.0, egui::TextFormat { font_id: regular(16.0), color: MUTED, ..Default::default() });
    let g = p.layout_job(job);
    let gw = g.size().x;
    p.galley(pos2(logo.right() + 12.0, logo.center().y - g.size().y / 2.0), g, TEXT);
    widgets::stage_badge(&p, pos2(logo.right() + 12.0 + gw + 10.0, logo.center().y));
    // Accroche.
    let x = area.left() + pad;
    let text_w = (area.width() - 2.0 * pad).min(520.0);
    // Bloc vertical centré (accroche et aperçu, environ 520 px).
    let mut y = (area.center().y - 270.0).max(area.top() + 130.0);
    let k = p.layout_job(eyebrow("Pour Track, sur PC", 11.0, LIME));
    p.galley(pos2(x, y), k, LIME);
    y += 30.0;
    let mut job = egui::text::LayoutJob::default();
    job.wrap.max_width = text_w;
    let f = |c| egui::TextFormat { font_id: strong(46.0), color: c, extra_letter_spacing: -1.4, line_height: Some(54.0), ..Default::default() };
    job.append("Ta progression, vue de plus loin", 0.0, f(TEXT));
    job.append(".", 0.0, f(LIME));
    let g = p.layout_job(job);
    let gh = g.size().y;
    p.galley(pos2(x, y), g, TEXT);
    y += gh + 16.0;
    let mut job = egui::text::LayoutJob::default();
    job.wrap.max_width = text_w.min(440.0);
    job.append(
        "Records, régularité, volume et tendances : tes séances Track en grand, sur ton ordinateur.",
        0.0,
        egui::TextFormat { font_id: regular(15.0), color: MUTED, line_height: Some(24.0), ..Default::default() },
    );
    let g = p.layout_job(job);
    let gh = g.size().y;
    p.galley(pos2(x, y), g, MUTED);
    y += gh + 84.0;
    // Aperçu : trois cartes qui se chevauchent.
    let card_w = text_w.min(440.0);
    let chart = Rect::from_min_size(pos2(x, y), Vec2::new(card_w, 170.0));
    if chart.bottom() > area.bottom() - 40.0 {
        return;
    }
    p.add(surface(&ctx, chart, 18, PANEL, None));
    p.text(chart.min + Vec2::new(20.0, 18.0), Align2::LEFT_TOP, "Volume par semaine", strong(12.5), TEXT);
    let vals = [0.30, 0.42, 0.38, 0.55, 0.50, 0.62, 0.58, 0.71, 0.66, 0.80, 0.77, 0.92];
    let plot = Rect::from_min_max(chart.min + Vec2::new(20.0, 52.0), chart.max - Vec2::new(20.0, 22.0));
    let pts: Vec<egui::Pos2> = vals
        .iter()
        .enumerate()
        .map(|(i, v)| pos2(plot.left() + plot.width() * i as f32 / (vals.len() - 1) as f32, plot.bottom() - plot.height() * v))
        .collect();
    for w in pts.windows(2) {
        let quad = vec![w[0], w[1], pos2(w[1].x, plot.bottom()), pos2(w[0].x, plot.bottom())];
        p.add(egui::Shape::convex_polygon(quad, widgets::fade(LIME, 0.10), Stroke::NONE));
    }
    p.add(egui::Shape::line(pts.clone(), Stroke::new(2.5, LIME)));
    if let Some(last) = pts.last() {
        p.circle_filled(*last, 6.0, widgets::fade(LIME, 0.25));
        p.circle_filled(*last, 3.5, LIME);
    }
    // Carte chiffrée.
    let metric = Rect::from_min_size(pos2(chart.right() - 110.0, chart.top() - 46.0), Vec2::new(168.0, 92.0));
    p.add(surface(&ctx, metric, 16, PANEL2, Some(widgets::fade(LIME, 0.12))));
    let tile = Rect::from_min_size(metric.min + Vec2::splat(16.0), Vec2::splat(26.0));
    p.rect_filled(tile, CornerRadius::same(8), widgets::fade(LIME, 0.16));
    icons::glyph(&p, tile.shrink(6.0), icons::Glyph::Calendar, LIME);
    p.text(pos2(tile.right() + 10.0, tile.center().y), Align2::LEFT_CENTER, "Régularité", regular(11.0), MUTED);
    p.text(pos2(metric.left() + 16.0, metric.bottom() - 14.0), Align2::LEFT_BOTTOM, "4 j / sem.", strong(22.0), TEXT);
    // Pastille record.
    let rec = Rect::from_min_size(pos2(chart.left() + 28.0, chart.bottom() - 18.0), Vec2::new(250.0, 48.0));
    p.add(surface(&ctx, rec, 24, PANEL2, None));
    let c = pos2(rec.left() + 24.0, rec.center().y);
    p.circle_filled(c, 14.0, hex(0x2b2616));
    icons::glyph(&p, Rect::from_center_size(c, Vec2::splat(15.0)), icons::Glyph::Trophy, hex(0xf0c46a));
    p.text(pos2(c.x + 24.0, rec.center().y), Align2::LEFT_CENTER, "Nouveau record · 100 kg", strong(12.5), TEXT);
}

/// Surtitre vert, grand titre ponctué d'un point vert, chapeau.
fn hero(ui: &mut Ui, kicker: Option<&str>, title: &str, lede: &str, size: f32) {
    if let Some(k) = kicker {
        let g = ui.painter().layout_job(eyebrow(k, 11.0, LIME));
        let (r, resp) = ui.allocate_exact_size(g.size(), Sense::hover());
        ui.painter().galley(r.min, g, LIME);
        widgets::describe(&resp, egui::Role::Label, true, k);
        ui.add_space(14.0);
    }
    hero_title(ui, title, size);
    if !lede.is_empty() {
        ui.add_space(12.0);
        blocks::text_block(ui, lede, 14.0, MUTED, 1.75);
    }
}

fn hero_title(ui: &mut Ui, title: &str, size: f32) {
    let mut job = egui::text::LayoutJob::default();
    let spacing = -size * 0.028;
    job.append(title, 0.0, egui::TextFormat { font_id: strong(size), color: TEXT, extra_letter_spacing: spacing, ..Default::default() });
    job.append(".", 0.0, egui::TextFormat { font_id: strong(size), color: LIME, ..Default::default() });
    job.wrap.max_width = ui.available_width();
    let g = ui.painter().layout_job(job);
    let (r, resp) = ui.allocate_exact_size(g.size(), Sense::hover());
    ui.painter().galley(r.min, g, TEXT);
    resp.widget_info(|| egui::WidgetInfo::labeled(egui::Role::Label, true, title));
}

/// En-tête de dialogue : surtitre et croix, puis grand titre et chapeau ; renvoie `true` si la croix est cliquée.
fn dialog_head(ui: &mut Ui, kicker: &str, title: &str, lede: Option<&str>) -> bool {
    let mut close = false;
    ui.horizontal(|ui| {
        let g = ui.painter().layout_job(eyebrow(kicker, 11.0, LIME));
        let (r, _) = ui.allocate_exact_size(Vec2::new(g.size().x, 36.0), Sense::hover());
        ui.painter().galley(pos2(r.left(), r.center().y - g.size().y / 2.0), g, LIME);
        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            close = widgets::icon_button(ui, icons::Glyph::Close, true, "Fermer (Échap)").clicked();
        });
    });
    ui.add_space(14.0);
    hero(ui, None, title, lede.unwrap_or_default(), 30.0);
    close
}

fn divider(ui: &mut Ui, text: &str) {
    ui.add_space(24.0);
    let (r, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 12.0), Sense::hover());
    let g = ui.painter().layout_job(eyebrow(text, 10.0, NOTE));
    let w = g.size().x;
    let c = r.center();
    ui.painter().galley(pos2(c.x - w / 2.0, c.y - g.size().y / 2.0), g, NOTE);
    ui.painter().line_segment([r.left_center(), pos2(c.x - w / 2.0 - 14.0, c.y)], Stroke::new(1.0, HAIRLINE));
    ui.painter().line_segment([pos2(c.x + w / 2.0 + 14.0, c.y), r.right_center()], Stroke::new(1.0, HAIRLINE));
    ui.add_space(24.0);
}

impl eframe::App for App {
    fn clear_color(&self, _: &egui::Visuals) -> [f32; 4] {
        BG.to_normalized_gamma_f32()
    }

    fn ui(&mut self, ui: &mut Ui, frame: &mut eframe::Frame) {
        let ctx = ui.ctx().clone();
        self.poll(&ctx);
        self.roll_day(&ctx);
        if let Some(mut smoke) = self.smoke.take() {
            smoke.step(self, &ctx, frame);
            self.smoke = Some(smoke);
        }
        self.shortcuts(&ctx, frame);
        self.file_drop(&ctx);
        self.fit_zoom(&ctx);
        let width = ctx.content_rect().width();
        let narrow = width < 1200.0;
        let sidebar = if narrow { 200.0 } else { 236.0 };
        if self.payload.is_none() {
            // Pas encore de données : écran de connexion seul, sans menu.
            egui::CentralPanel::default().frame(egui::Frame::NONE.fill(BG)).show(ui, |ui| self.login_screen(ui, frame));
        } else {
            egui::Panel::left("sidebar").exact_size(sidebar).resizable(false).frame(egui::Frame::NONE).show(ui, |ui| self.sidebar(ui, narrow));
            egui::Panel::top("topbar").exact_size(64.0).resizable(false).frame(egui::Frame::NONE).show(ui, |ui| self.topbar(ui, frame, narrow));
            egui::CentralPanel::default().frame(egui::Frame::NONE.fill(BG)).show(ui, |ui| self.content(ui, narrow));
            self.history.visit(Place::of(&self.state));
        }
        match self.dialog {
            Some(Dialog::Source) => self.source_dialog(&ctx, frame),
            Some(Dialog::Export) => self.export_dialog(&ctx, frame),
            Some(Dialog::Shortcuts) => self.shortcuts_dialog(&ctx),
            None => {}
        }
        self.toast_ui(&ctx, sidebar);
        self.save_prefs();
        self.watch_window(&ctx);
    }

    fn on_exit(&mut self, _gl: Option<&eframe::glow::Context>) {
        if self.smoke.is_none()
            && let Some(window) = self.window
        {
            let _ = window.save(self.backend.storage().dir());
        }
    }
}

impl App {
    /// Premier lancement sans taille enregistrée (voir `main`) : la fenêtre s'adapte à l'écran.
    pub fn fit_window_to_screen(&mut self) {
        self.fit_window = true;
    }

    /// Taille d'affichage du dernier lancement, appliquée dès que la fenêtre peut la recevoir.
    pub fn restore_zoom(&mut self, zoom: f32) {
        self.zoom = zoom;
    }

    /// Tient le zoom dans ce que la fenêtre peut afficher : au-delà, le menu, l'en-tête et les
    /// fenêtres de dialogue se chevauchent. Le zoom voulu revient quand la fenêtre s'agrandit.
    fn fit_zoom(&mut self, ctx: &egui::Context) {
        let current = ctx.zoom_factor();
        let seen = std::mem::replace(&mut self.zoom_seen, current);
        let Some(inner) = ctx.input(|i| i.viewport().inner_rect) else { return };
        let limit = crate::prefs::WindowState::zoom_limit([inner.width() * seen, inner.height() * seen]);
        if (current - self.zoom_applied).abs() > 1e-3 {
            // Ctrl + / Ctrl − / Ctrl 0 depuis l'image précédente.
            if current > limit + 1e-3 {
                self.show_toast(
                    format!(
                        "Affichage déjà au plus grand pour cette fenêtre ({} %) : agrandis la fenêtre pour zoomer davantage.",
                        (limit * 100.0).round()
                    ),
                    false,
                );
            }
            self.zoom = current.min(limit);
        }
        let target = self.zoom.min(limit);
        if (target - current).abs() > 1e-3 {
            ctx.set_zoom_factor(target);
        }
        self.zoom_applied = target;
    }

    /// Note la taille de la fenêtre (enregistrée à la fermeture). Une fenêtre agrandie garde la
    /// taille qu'elle avait avant, pour la retrouver en sortant de l'agrandissement.
    fn watch_window(&mut self, ctx: &egui::Context) {
        let (inner, maximized, monitor) = ctx.input(|i| {
            let v = i.viewport();
            (v.inner_rect, v.maximized.unwrap_or(false), v.monitor_size)
        });
        if self.fit_window
            && let Some(monitor) = monitor
        {
            self.fit_window = false;
            if crate::prefs::WindowState::first_launch([monitor.x, monitor.y]) {
                ctx.send_viewport_cmd(egui::ViewportCommand::Maximized(true));
            }
        }
        let size = match (maximized, self.window, inner) {
            (true, Some(previous), _) => previous.size,
            (_, _, Some(rect)) => [rect.width(), rect.height()],
            _ => return,
        };
        self.window = Some(crate::prefs::WindowState { size, maximized, zoom: self.zoom });
    }

    /// Enregistre les préférences d'affichage quand elles ont changé (pas à chaque image).
    fn save_prefs(&mut self) {
        if self.smoke.is_some() {
            return;
        }
        let now = crate::prefs::Preferences::of(&self.state);
        if now != self.saved_prefs {
            // Un profil en lecture seule ne doit pas empêcher d'utiliser l'application.
            let _ = now.save(self.backend.storage().dir());
            self.saved_prefs = now;
        }
    }
}

/// Accès réservés au test de fumée.
impl App {
    pub(crate) fn state_mut(&mut self) -> &mut ViewState {
        &mut self.state
    }
    pub(crate) fn mark_dirty(&mut self) {
        self.dirty = true;
        self.scroll_top = true;
    }
    pub(crate) fn current_page(&mut self) -> Option<&Page> {
        if self.dirty {
            self.rebuild();
        }
        self.page.as_ref()
    }
    pub(crate) fn backend(&self) -> &Arc<Backend> {
        &self.backend
    }
    pub(crate) fn is_busy(&self) -> bool {
        self.busy
    }
    pub(crate) fn payload(&self) -> Option<&Arc<Payload>> {
        self.payload.as_ref()
    }
    pub(crate) fn run_export(&mut self, ctx: &egui::Context, frame: &eframe::Frame, kind: ExportKind) {
        self.export(ctx, frame, kind);
    }
    pub(crate) fn run_import(&mut self, ctx: &egui::Context, frame: &eframe::Frame) {
        self.import(ctx, frame);
    }
    pub(crate) fn run_forget(&mut self, ctx: &egui::Context) {
        self.forget(ctx);
    }
    pub(crate) fn run_demo(&mut self) {
        self.demo();
    }
    /// Message d'erreur affiché, retiré.
    pub(crate) fn take_error(&mut self) -> Option<String> {
        match self.toast.take() {
            Some(t) if t.error => Some(t.text),
            other => {
                self.toast = other;
                None
            }
        }
    }
    /// `Some(true)` : choix de la source ; `Some(false)` : export.
    pub(crate) fn set_dialog(&mut self, dialog: Option<bool>) {
        self.dialog = dialog.map(|source| if source { Dialog::Source } else { Dialog::Export });
    }
    pub(crate) fn clear_toast(&mut self) {
        self.toast = None;
    }
    pub(crate) fn footer_text(&self) -> String {
        self.footer_meta()
    }
    pub(crate) fn notice_texts(&mut self) -> Vec<String> {
        if self.dirty {
            self.rebuild();
        }
        self.notices.clone()
    }
}

/// Premier fichier déposé qui a un vrai chemin sur le disque (un chemin relatif réduit au nom
/// du fichier ne permet pas de le relire : il n'est pas importé).
pub fn dropped_import(files: &[PathBuf]) -> Option<PathBuf> {
    files.iter().find(|p| p.is_absolute()).cloned()
}

/// « 2.0.0-rc.1 » → « 2.0 RC 1 », « 2.0.0 » → « 2.0 » (même règle que les sites web).
pub fn version_label(version: &str) -> String {
    let (core, pre) = version.split_once('-').map_or((version, None), |(c, p)| (c, Some(p)));
    let core = core.strip_suffix(".0").unwrap_or(core);
    match pre.and_then(|p| p.split_once('.')) {
        Some(("rc", n)) => format!("{core} RC {n}"),
        Some(("beta", n)) => format!("{core} bêta {n}"),
        _ => core.to_owned(),
    }
}

/// Stade affiché par la pastille à côté du nom. Comme sur Track web, une version candidate
/// garde « Bêta » (plus parlant que « RC ») ; la pastille disparaît avec la version finale.
pub fn stage_label(version: &str) -> Option<&'static str> {
    let pre = version.split_once('-')?.1;
    match pre.split('.').next() {
        Some("alpha") => Some("Alpha"),
        Some("beta" | "rc") => Some("Bêta"),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_badge_follows_the_version() {
        assert_eq!(stage_label("2.0.0-rc.1"), Some("Bêta"));
        assert_eq!(stage_label("2.0.0-beta.2"), Some("Bêta"));
        assert_eq!(stage_label("2.0.0-alpha"), Some("Alpha"));
        assert_eq!(stage_label("2.0.0"), None);
    }

    #[test]
    fn version_labels() {
        assert_eq!(version_label("2.0.0-rc.1"), "2.0 RC 1");
        assert_eq!(version_label("2.0.0"), "2.0");
        assert_eq!(version_label("2.1.3"), "2.1.3");
        assert_eq!(version_label("2.0.0-beta.2"), "2.0 bêta 2");
    }

    #[test]
    fn an_export_without_sets_says_so() {
        let raw = serde_json::json!({ "exercises": [{ "id": 1, "name": "Squat" }], "records": [], "timezone": "Europe/Brussels" });
        let data = crate::data::normalize(&crate::raw::RawExport::from_value(&raw)).unwrap();
        let payload = Payload {
            source: Source::File,
            filename: Some("track.json".into()),
            email: None,
            uid: None,
            imported_at: 0,
            last_sync: None,
            active: None,
            data: data.clone(),
            alternative: None,
        };
        assert!(super::notices(&payload, &data).iter().any(|n| n.starts_with("Cette sauvegarde ne contient aucune série")));
        let demo = crate::demo::demo_data();
        let payload = Payload { source: Source::File, data: demo.clone(), ..payload };
        assert!(!super::notices(&payload, &demo).iter().any(|n| n.contains("aucune série")));
    }

    #[test]
    fn only_dropped_files_with_a_path_are_imported() {
        let root = std::env::temp_dir();
        let (a, b) = (root.join("a.json"), root.join("b.json"));
        assert_eq!(dropped_import(&[]), None);
        assert_eq!(dropped_import(&[PathBuf::from("x.json")]), None);
        assert_eq!(dropped_import(&[PathBuf::from("x.json"), a.clone(), b]), Some(a));
    }
}
