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
use crate::page::{AnalysisCache, Builder, Page, PageId, Period, SourceInfo, ViewState};
use crate::storage::{Payload, Source};
use crate::time;
use eframe::egui::{self, Align, Align2, Color32, CornerRadius, Id, Layout, Margin, Rect, Sense, Stroke, StrokeKind, Ui, Vec2, pos2};
use std::path::PathBuf;
use std::sync::Arc;
use std::sync::mpsc::{self, Receiver, Sender};
use theme::*;
use widgets::Kind;

/// Boîtes de dialogue de fichiers (remplaçables pour le test de fumée).
pub trait FileDialogs {
    fn open(&self, frame: &eframe::Frame) -> Option<PathBuf>;
    fn save(&self, frame: &eframe::Frame, kind: ExportKind, default_name: &str) -> Option<PathBuf>;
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
}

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
    smoke: Option<smoke::Smoke>,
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
            smoke,
        };
        app.state.set_dates(None, time::now_ms());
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
        self.state.exercise = None;
        self.state.record_page = 0;
        self.switch_data();
        let payload = self.payload.clone();
        let data = payload.as_deref().map(|p| dataset(p, self.alternative));
        self.state.set_dates(data, time::now_ms());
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
                    if let Some(p) = r.payload {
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
        let mut builder = Builder { data, data_id: self.data_id, source: SourceInfo { name: &name }, cache: &mut self.cache };
        self.page = Some(builder.build(&mut self.state));
        self.notices = notices(&payload, data);
    }

    // ── Actions ─────────────────────────────────────────────────────────────────────────────

    fn import(&mut self, ctx: &egui::Context, frame: &eframe::Frame) {
        if self.busy {
            return;
        }
        let Some(path) = self.dialogs.open(frame) else { return };
        self.task(ctx, move |b, tx| {
            let p = b.import(&path)?;
            let _ = tx.send(Msg::Loaded(p, "Historique Track importé. Les analyses sont prêtes."));
            Ok(())
        });
    }

    fn sync(&mut self, ctx: &egui::Context) {
        self.task(ctx, |b, tx| {
            let p = b.sync()?;
            let _ = tx.send(Msg::Loaded(p, "Dernière sauvegarde Track chargée."));
            Ok(())
        });
    }

    fn login(&mut self, ctx: &egui::Context) {
        if self.busy {
            return;
        }
        self.task(ctx, |b, tx| {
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

    fn footer_meta(&self) -> String {
        match self.data() {
            Some(d) => format!("{} · {} — {}", d.zone().name(), time::day_key(self.state.from), time::day_key(self.state.to)),
            None => "LOCAL · PRIVÉ · PERSONNEL".into(),
        }
    }

    fn source_label(&self) -> Option<String> {
        self.payload.as_ref().map(|p| p.source_name())
    }

    // ── Affichage ───────────────────────────────────────────────────────────────────────────

    fn sidebar(&mut self, ui: &mut Ui, narrow: bool) {
        let rect = ui.max_rect();
        ui.painter().rect_filled(rect, CornerRadius::ZERO, SIDEBAR);
        ui.painter().line_segment([rect.right_top(), rect.right_bottom()], Stroke::new(1.0, BORDER));
        let pad = if narrow { 14.0 } else { 20.0 };
        let inner = rect.shrink2(Vec2::new(pad, 34.0));
        ui.scope_builder(egui::UiBuilder::new().max_rect(inner), |ui| {
            ui.spacing_mut().item_spacing.y = 0.0;
            // Marque.
            let (brand, resp) = ui.allocate_exact_size(Vec2::new(inner.width(), 40.0), Sense::click());
            let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
            if resp.clicked() {
                self.state.page = PageId::Overview;
                self.dirty = true;
                self.scroll_top = true;
            }
            let icon = Rect::from_min_size(brand.left_top() + Vec2::new(12.0, 3.0), Vec2::new(32.0, 34.0));
            ui.painter().rect_filled(icon, CornerRadius::same(10), LIME);
            ui.painter().text(icon.center(), Align2::CENTER_CENTER, "↗", regular(24.0), hex(0x172113));
            let mut job = egui::text::LayoutJob::default();
            job.append("track", 0.0, egui::TextFormat { font_id: strong(34.0), color: TEXT, extra_letter_spacing: -2.0, ..Default::default() });
            job.append(".", 0.0, egui::TextFormat { font_id: strong(34.0), color: LIME, ..Default::default() });
            let g = ui.painter().layout_job(job);
            ui.painter().galley(pos2(icon.right() + 12.0, brand.center().y - g.size().y / 2.0), g, TEXT);
            ui.add_space(48.0);
            ui.horizontal(|ui| {
                ui.add_space(14.0);
                widgets::label_nowrap(ui, "TON ESPACE D’ANALYSE", regular(9.0), hex(0x697387));
            });
            ui.add_space(16.0);
            for (i, page) in PageId::NAV.into_iter().enumerate() {
                if i == 8 {
                    ui.add_space(14.0);
                    let (r, _) = ui.allocate_exact_size(Vec2::new(inner.width(), 1.0), Sense::hover());
                    ui.painter()
                        .line_segment([r.left_center() + Vec2::new(14.0, 0.0), r.right_center() - Vec2::new(14.0, 0.0)], Stroke::new(1.0, BORDER));
                    ui.add_space(14.0);
                }
                let active = self.state.page == page;
                let color = if active { LIME } else { hex(0x959fb1) };
                // Libellé sur deux lignes s'il ne tient pas à côté du point actif (comme en CSS).
                let text_width = inner.width() - 14.0 - 18.0 - 12.0 - 14.0 - if active { 17.0 } else { 0.0 };
                let galley = ui.painter().layout(page.title().to_owned(), regular(13.0), color, text_width);
                let height = (galley.size().y + 26.0).max(44.0);
                let (r, resp) = ui.allocate_exact_size(Vec2::new(inner.width(), height), Sense::click());
                let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
                if active {
                    ui.painter().rect_filled(r, CornerRadius::same(8), Color32::from_rgba_unmultiplied(184, 237, 128, 16));
                } else if resp.hovered() {
                    ui.painter().rect_filled(r, CornerRadius::same(8), PANEL2);
                }
                let icon = Rect::from_min_size(pos2(r.left() + 14.0, r.center().y - 9.0), Vec2::splat(18.0));
                icons::paint(ui.painter(), icon, page, widgets::fade(color, 0.9));
                ui.painter().galley(pos2(icon.right() + 12.0, r.center().y - galley.size().y / 2.0), galley, color);
                if active {
                    ui.painter().circle_filled(pos2(r.right() - 16.0, r.center().y), 2.5, LIME);
                }
                if resp.clicked() {
                    self.state.page = page;
                    self.dirty = true;
                    self.scroll_top = true;
                }
                ui.add_space(6.0);
            }
            // Bas de la barre latérale.
            let bottom = Rect::from_min_max(pos2(inner.left(), inner.bottom() - 96.0), inner.max);
            ui.scope_builder(egui::UiBuilder::new().max_rect(bottom), |ui| {
                ui.spacing_mut().item_spacing.y = 0.0;
                let (r, _) = ui.allocate_exact_size(Vec2::new(bottom.width(), 14.0), Sense::hover());
                ui.painter().circle_filled(pos2(r.left() + 15.0, r.center().y), 3.0, LIME);
                ui.painter().text(
                    pos2(r.left() + 26.0, r.center().y),
                    Align2::LEFT_CENTER,
                    "Analyse locale sur ton PC",
                    regular(10.0),
                    hex(0xa8b1c1),
                );
                ui.add_space(10.0);
                let (r, _) = ui.allocate_exact_size(Vec2::new(bottom.width(), 14.0), Sense::hover());
                ui.painter().text(
                    pos2(r.left() + 12.0, r.center().y),
                    Align2::LEFT_CENTER,
                    "Tes données. Une vue plus loin.",
                    regular(10.0),
                    hex(0x657087),
                );
                ui.add_space(14.0);
                let (r, resp) = ui.allocate_exact_size(Vec2::new(bottom.width(), 46.0), Sense::click());
                let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
                ui.painter().rect(
                    r,
                    CornerRadius::same(10),
                    if resp.hovered() { PANEL2 } else { PANEL },
                    Stroke::new(1.0, BORDER),
                    StrokeKind::Inside,
                );
                let av = pos2(r.left() + 24.0, r.center().y);
                ui.painter().circle(av, 14.0, hex(0x202a20), Stroke::new(1.0, hex(0x35402d)));
                ui.painter().text(av, Align2::CENTER_CENTER, "T", regular(11.0), LIME);
                let label = self.source_label().unwrap_or_else(|| "Connecter mes données".into());
                let max_w = r.width() - 70.0;
                let g = ui.painter().layout_job(ellipsis(&label, regular(10.0), TEXT, max_w));
                ui.painter().galley(pos2(av.x + 21.0, r.center().y - g.size().y / 2.0), g, TEXT);
                ui.painter().text(pos2(r.right() - 12.0, r.center().y), Align2::RIGHT_CENTER, "⌁", regular(12.0), MUTED);
                if resp.clicked() {
                    self.dialog = Some(Dialog::Source);
                }
            });
        });
    }

    fn topbar(&mut self, ui: &mut Ui, frame: &eframe::Frame, narrow: bool) {
        let rect = ui.max_rect();
        ui.painter().line_segment([rect.left_bottom(), rect.right_bottom()], Stroke::new(1.0, BORDER));
        let inner = rect.shrink2(Vec2::new(if narrow { 24.0 } else { 38.0 }, 0.0));
        ui.scope_builder(egui::UiBuilder::new().max_rect(inner).layout(Layout::left_to_right(Align::Center)), |ui| {
            widgets::label_nowrap(ui, "MON ENTRAÎNEMENT", regular(9.0), hex(0x68758a));
            ui.add_space(9.0);
            widgets::label_nowrap(ui, "/", regular(11.0), hex(0x394153));
            ui.add_space(9.0);
            widgets::label_nowrap(ui, self.state.page.title(), regular(11.0), TEXT);
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.x = 10.0;
                let ctx = ui.ctx().clone();
                if widgets::button(ui, "+ Importer Track", Kind::Primary, !self.busy).clicked() {
                    self.import(&ctx, frame);
                }
                if widgets::button(ui, "↓ Exporter", Kind::Subtle, self.payload.is_some()).clicked() {
                    self.dialog = Some(Dialog::Export);
                }
                if widgets::icon_button(ui, "↻", !self.busy && self.account.is_some(), "Actualiser le cloud").clicked() {
                    self.sync(&ctx);
                }
                if !narrow {
                    let status = self.source_label().unwrap_or_else(|| "Aucune source".into());
                    let g = ui.painter().layout_job(ellipsis(&status, regular(10.0), MUTED, 210.0));
                    let (r, _) = ui.allocate_exact_size(g.size(), Sense::hover());
                    ui.painter().galley(r.min, g, MUTED);
                }
            });
        });
    }

    fn heading(&self, ui: &mut Ui) {
        let page = self.state.page;
        let width = ui.available_width();
        let (rect, _) = ui.allocate_exact_size(Vec2::new(width, 82.0), Sense::hover());
        let p = ui.painter();
        p.text(rect.left_top(), Align2::LEFT_TOP, "UNE VUE PLUS LOIN", strong(9.0), LIME);
        let mut job = egui::text::LayoutJob::default();
        job.append(page.title(), 0.0, egui::TextFormat { font_id: strong(34.0), color: TEXT, extra_letter_spacing: -1.0, ..Default::default() });
        job.append(".", 0.0, egui::TextFormat { font_id: strong(34.0), color: LIME, ..Default::default() });
        let g = p.layout_job(job);
        let h = g.size().y;
        p.galley(rect.left_top() + Vec2::new(0.0, 18.0), g, TEXT);
        p.text(rect.left_top() + Vec2::new(0.0, 26.0 + h), Align2::LEFT_TOP, page.description(), regular(12.0), MUTED);
        let c = pos2(rect.right() - 27.0, rect.center().y);
        p.circle_stroke(c, 26.5, Stroke::new(1.0, hex(0x303c2c)));
        let g = p.layout_no_wrap("↗".into(), regular(30.0), hex(0x46543a));
        let size = g.size();
        let angle = -10f32.to_radians();
        let rot = egui::emath::Rot2::from_angle(angle);
        let pos = c - rot * (size / 2.0);
        p.add(egui::epaint::TextShape::new(pos, g, hex(0x46543a)).with_angle(angle));
        ui.add_space(28.0);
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
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.spacing_mut().item_spacing.x = 5.0;
                if let Some(d) = widgets::date_field(ui, "filter-to", self.state.to, 120.0) {
                    self.set_date(&ctx, false, d);
                }
                widgets::label_nowrap(ui, "au", regular(10.0), MUTED);
                ui.add_space(3.0);
                if let Some(d) = widgets::date_field(ui, "filter-from", self.state.from, 120.0) {
                    self.set_date(&ctx, true, d);
                }
                widgets::label_nowrap(ui, "Du", regular(10.0), MUTED);
                ui.add_space(3.0);
                let mut opts: Vec<(usize, String)> = vec![(0, "Tous les groupes".into())];
                opts.extend(self.categories.iter().enumerate().map(|(i, c)| (i + 1, c.clone())));
                let current = self.categories.iter().position(|c| *c == self.state.category).map_or(0, |i| i + 1);
                if let Some(v) = widgets::combo(ui, "category", &opts[current].1, 160.0, &opts, current) {
                    self.state.category = if v == 0 { String::new() } else { self.categories[v - 1].clone() };
                    self.state.exercise = None;
                    self.state.record_page = 0;
                    self.dirty = true;
                }
            });
        });
        ui.add_space(26.0);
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
        egui::Frame::new()
            .fill(hex(0x242317))
            .stroke(Stroke::new(1.0, hex(0x535034)))
            .corner_radius(CornerRadius::same(7))
            .inner_margin(Margin::symmetric(17, 13))
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.spacing_mut().item_spacing.y = 2.0;
                for (i, line) in self.notices.iter().enumerate() {
                    let is_alt = alt && line.starts_with("Deux historiques cloud");
                    if is_alt {
                        ui.horizontal_wrapped(|ui| {
                            widgets::label(ui, line, regular(11.0), hex(0xe0c88b));
                            let label = if self.alternative { "Voir la sauvegarde active" } else { "Voir l’autre historique" };
                            if widgets::button(ui, label, Kind::Subtle, true).clicked() {
                                toggle = true;
                            }
                        });
                    } else {
                        blocks::text_block(ui, line, 11.0, hex(0xe0c88b), 1.7);
                    }
                    let _ = i;
                }
            });
        ui.add_space(22.0);
        if toggle {
            self.alternative = !self.alternative;
            self.state.exercise = None;
            self.switch_data();
        }
    }

    fn welcome(&mut self, ui: &mut Ui, frame: &eframe::Frame) {
        let ctx = ui.ctx().clone();
        egui::Frame::new()
            .fill(PANEL)
            .stroke(Stroke::new(1.0, BORDER))
            .corner_radius(CornerRadius::same(10))
            .inner_margin(Margin::symmetric(35, 70))
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.vertical_centered(|ui| {
                    ui.spacing_mut().item_spacing.y = 0.0;
                    let (r, _) = ui.allocate_exact_size(Vec2::splat(90.0), Sense::hover());
                    ui.painter().rect(r, CornerRadius::same(24), hex(0x24331f), Stroke::new(1.0, hex(0x3e5432)), StrokeKind::Inside);
                    ui.painter().text(r.center(), Align2::CENTER_CENTER, "↗", regular(56.0), LIME);
                    ui.add_space(30.0);
                    widgets::label_nowrap(ui, "TON HISTORIQUE A PLUS À RACONTER", strong(9.0), LIME);
                    ui.add_space(18.0);
                    widgets::label_nowrap(ui, "Fais parler tes entraînements.", strong(26.0), TEXT);
                    ui.add_space(15.0);
                    ui.scope(|ui| {
                        ui.set_max_width(480.0);
                        let mut job = egui::text::LayoutJob::single_section(
                            "Retrouve tes données Track sur ton PC. Explore tes performances, compare tes périodes et prends du recul sur ta progression.".into(),
                            egui::TextFormat { font_id: regular(12.0), color: MUTED, line_height: Some(22.8), ..Default::default() },
                        );
                        job.wrap.max_width = 480.0;
                        job.halign = Align::Center;
                        let g = ui.painter().layout_job(job);
                        let (r, _) = ui.allocate_exact_size(Vec2::new(480.0, g.size().y), Sense::hover());
                        ui.painter().galley(pos2(r.center().x, r.top()), g, MUTED);
                    });
                    ui.add_space(25.0);
                    let w1 = 220.0;
                    let total = w1 * 2.0 + 12.0;
                    ui.allocate_ui_with_layout(Vec2::new(total, 34.0), Layout::left_to_right(Align::Center), |ui| {
                        ui.spacing_mut().item_spacing.x = 12.0;
                        if widgets::button(ui, "Connecter mon compte Google", Kind::Primary, true).clicked() {
                            self.dialog = Some(Dialog::Source);
                        }
                        if widgets::button(ui, "Ouvrir un export Track", Kind::Normal, !self.busy).clicked() {
                            self.import(&ctx, frame);
                        }
                    });
                    ui.add_space(8.0);
                    if widgets::text_button(ui, "Découvrir avec une démonstration →", LIME, true).clicked() {
                        self.demo();
                    }
                });
            });
        ui.add_space(20.0);
        let cards = [
            ("01", "Chaque mouvement", "Courbes de force, records par répétition et historique détaillé."),
            ("02", "Une vue d’ensemble", "Volume, régularité et répartition de ton entraînement."),
            ("03", "De vrais repères", "Compare les périodes avec des calculs expliqués et vérifiables."),
        ];
        let items: Vec<crate::page::InsightCard> = cards
            .iter()
            .map(|(n, t, p)| crate::page::InsightCard { kind: None, label: format!("{n} / ANALYSE"), title: (*t).into(), text: (*p).into() })
            .collect();
        let page = Page { id: PageId::Overview, blocks: vec![crate::page::Block::Insights(items)] };
        let mut state = self.state.clone();
        let empty = Dataset::empty();
        let mut cx =
            blocks::Cx { state: &mut state, data: &empty, dirty: false, scroll_top: false, narrow: ui.ctx().content_rect().width() < 1200.0 };
        blocks::page(ui, &page, &mut cx);
    }

    fn footer(&self, ui: &mut Ui) {
        ui.add_space(30.0);
        let (r, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 40.0), Sense::hover());
        let p = ui.painter();
        p.line_segment([r.left_top(), r.right_top()], Stroke::new(1.0, BORDER));
        let mut job = egui::text::LayoutJob::default();
        let fmt = |c| egui::TextFormat { font_id: regular(8.0), color: c, extra_letter_spacing: 1.0, ..Default::default() };
        job.append("TRACK ANALYTICS", 0.0, fmt(hex(0x536076)));
        job.append("·", 10.0, fmt(hex(0x7c915e)));
        job.append("L’entraînement en perspective", 10.0, fmt(hex(0x536076)));
        let g = p.layout_job(job);
        p.galley(pos2(r.left(), r.top() + 22.0), g, TEXT);
        p.text(pos2(r.right(), r.top() + 22.0), Align2::RIGHT_TOP, self.footer_meta(), regular(8.0), hex(0x536076));
    }

    fn content(&mut self, ui: &mut Ui, frame: &eframe::Frame, narrow: bool) {
        let mut scroll = egui::ScrollArea::vertical().id_salt("page").auto_shrink([false, false]);
        if std::mem::take(&mut self.scroll_top) {
            scroll = scroll.vertical_scroll_offset(0.0);
        }
        scroll.show(ui, |ui| {
            let pad = if narrow { 24.0 } else { 38.0 };
            let full = ui.available_width();
            let width = (full - 2.0 * pad).min(1800.0 - 2.0 * pad);
            let left = ui.cursor().left() + (full - width) / 2.0;
            let top = ui.cursor().top() + if narrow { 28.0 } else { 36.0 };
            let rect = Rect::from_min_size(pos2(left, top), Vec2::new(width, 1_000_000.0));
            let r = ui.scope_builder(egui::UiBuilder::new().max_rect(rect), |ui| {
                ui.set_width(width);
                ui.spacing_mut().item_spacing.y = 0.0;
                self.notice(ui);
                self.heading(ui);
                if self.payload.is_some() && self.state.page.has_filters() {
                    self.filterbar(ui);
                }
                if self.dirty {
                    self.rebuild();
                }
                if let (Some(page), Some(payload)) = (self.page.take(), self.payload.clone()) {
                    let data = dataset(&payload, self.alternative);
                    let mut cx = blocks::Cx { state: &mut self.state, data, dirty: false, scroll_top: false, narrow };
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
                } else {
                    self.welcome(ui, frame);
                }
                self.footer(ui);
            });
            ui.allocate_space(Vec2::new(full, r.response.rect.height() + if narrow { 28.0 } else { 58.0 }));
        });
    }

    fn source_dialog(&mut self, ctx: &egui::Context, frame: &eframe::Frame) {
        let mut close = false;
        let modal =
            egui::Modal::new(Id::unique("source-dialog")).frame(dialog_frame()).backdrop_color(Color32::from_rgba_unmultiplied(3, 7, 11, 189));
        let resp = modal.show(ctx, |ui| {
            ui.set_width(450.0);
            ui.spacing_mut().item_spacing.y = 0.0;
            close |= dialog_head(ui, "TES DONNÉES, SUR PC");
            dialog_title(ui, "Connecte ton historique", true);
            dialog_text(ui, "Lis ta sauvegarde Track avec ton compte Google, ou ouvre un export enregistré depuis ton téléphone.", 12.0);
            if let Some(email) = self.account.clone() {
                ui.add_space(15.0);
                egui::Frame::new()
                    .fill(hex(0x1b222d))
                    .stroke(Stroke::new(1.0, BORDER))
                    .corner_radius(CornerRadius::same(7))
                    .inner_margin(Margin::same(14))
                    .show(ui, |ui| {
                        ui.set_width(ui.available_width());
                        ui.horizontal_wrapped(|ui| {
                            widgets::label_nowrap(ui, "Connecté :", regular(11.0), hex(0xa4b1c4));
                            widgets::label(ui, &email, strong(11.0), TEXT);
                        });
                        if !self.can_remember {
                            widgets::label(ui, "Trousseau du système indisponible : la connexion ne sera pas mémorisée après fermeture.", regular(10.0), MUTED);
                        }
                        ui.horizontal(|ui| {
                            if widgets::text_button(ui, "Lire la sauvegarde cloud →", LIME, !self.busy).clicked() {
                                self.sync(ctx);
                            }
                            ui.add_space(8.0);
                            if widgets::text_button(ui, "Déconnecter", RED, !self.busy).clicked() {
                                self.logout(ctx);
                            }
                        });
                    });
                ui.add_space(15.0);
            } else {
                ui.add_space(12.0);
                let label = if self.busy { "Connexion / lecture en cours…" } else { "Continuer avec Google" };
                if widgets::full_button(ui, label, Kind::Primary, !self.busy).clicked() {
                    self.login(ctx);
                }
                ui.add_space(6.0);
            }
            if self.logging_in {
                if widgets::full_button(ui, "Annuler la connexion en cours", Kind::Subtle, true).clicked() {
                    self.backend.cancel_login();
                }
                ui.add_space(6.0);
            }
            divider(ui, "OU DEPUIS UN FICHIER");
            if widgets::full_button(ui, "↑ Ouvrir un fichier Track (.json / .txt)", Kind::Normal, !self.busy).clicked() {
                self.import(ctx, frame);
            }
            ui.add_space(6.0);
            dialog_text(ui, "Sur le téléphone : Profil → Exporter les données, puis transfère le fichier sur ton PC. Un export « Analyser avec ChatGPT » fonctionne aussi.", 10.0);
            ui.add_space(12.0);
            blocks::info_box(ui, "La connexion cloud lit la dernière sauvegarde synchronisée du téléphone. Les pas, calories, favoris et le poids actuel sont disponibles via l’export local uniquement. Aucune modification n’est envoyée à Track.");
            ui.add_space(6.0);
            ui.horizontal(|ui| {
                if widgets::text_button(ui, "Explorer avec des données de démonstration →", LIME, true).clicked() {
                    self.demo();
                }
            });
            if self.payload.as_ref().is_some_and(|p| p.source != Source::Demo)
                && widgets::text_button(ui, "Effacer la copie locale des données", RED, !self.busy).clicked()
            {
                self.forget(ctx);
            }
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
            ui.set_width(450.0);
            ui.spacing_mut().item_spacing.y = 0.0;
            close |= dialog_head(ui, "EMPORTER TON ANALYSE");
            dialog_title(ui, "À garder. À comparer.", false);
            dialog_text(ui, "Les exports respectent la période et le groupe sélectionnés.", 12.0);
            ui.add_space(25.0);
            for (kind, title, detail) in [
                (ExportKind::Pdf, "Rapport PDF", "La page actuelle, prête à partager"),
                (ExportKind::Csv, "Séries en CSV", "Données filtrées, pour Excel ou un tableur"),
                (ExportKind::Markdown, "Synthèse en Markdown", "Indicateurs, observations et méthodes"),
                (ExportKind::Json, "Données Track en JSON", "Historique complet de la source active"),
            ] {
                let (r, resp) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 62.0), Sense::click());
                let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
                let p = ui.painter();
                p.rect(
                    r,
                    CornerRadius::same(9),
                    if resp.hovered() { widgets::bright(PANEL2, 1.2) } else { PANEL2 },
                    Stroke::new(1.0, BORDER),
                    StrokeKind::Inside,
                );
                p.text(pos2(r.left() + 17.0, r.top() + 17.0), Align2::LEFT_TOP, "↓", regular(13.0), LIME);
                p.text(pos2(r.left() + 49.0, r.top() + 15.0), Align2::LEFT_TOP, title, strong(13.0), TEXT);
                p.text(pos2(r.left() + 49.0, r.top() + 36.0), Align2::LEFT_TOP, detail, regular(10.0), MUTED);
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
                        blocks::text_block(ui, &t.text, 12.0, TEXT, 1.7);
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
    let warnings = data.warnings();
    if !warnings.is_empty() {
        out.push(warnings.join(" "));
    }
    out
}

fn ellipsis(text: &str, font: egui::FontId, color: Color32, max_width: f32) -> egui::text::LayoutJob {
    let mut job = egui::text::LayoutJob::single_section(text.to_owned(), egui::TextFormat { font_id: font, color, ..Default::default() });
    job.wrap = egui::text::TextWrapping::truncate_at_width(max_width);
    job
}

fn dialog_frame() -> egui::Frame {
    egui::Frame::new()
        .fill(DIALOG)
        .stroke(Stroke::new(1.0, hex(0x343f4f)))
        .corner_radius(CornerRadius::same(18))
        .inner_margin(Margin::same(30))
        .shadow(egui::Shadow { offset: [0, 20], blur: 100, spread: 0, color: Color32::from_black_alpha(136) })
}

/// En-tête de dialogue ; renvoie `true` si la croix est cliquée.
fn dialog_head(ui: &mut Ui, eyebrow: &str) -> bool {
    let mut close = false;
    ui.horizontal(|ui| {
        widgets::label_nowrap(ui, eyebrow, strong(9.0), LIME);
        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            close = widgets::icon_button(ui, "×", true, "Fermer").clicked();
        });
    });
    ui.add_space(20.0);
    close
}

fn dialog_title(ui: &mut Ui, title: &str, dot: bool) {
    let mut job = egui::text::LayoutJob::default();
    job.append(title, 0.0, egui::TextFormat { font_id: strong(26.0), color: TEXT, extra_letter_spacing: -0.8, ..Default::default() });
    if dot {
        job.append(".", 0.0, egui::TextFormat { font_id: strong(26.0), color: LIME, ..Default::default() });
    }
    job.wrap.max_width = ui.available_width();
    let g = ui.painter().layout_job(job);
    let (r, _) = ui.allocate_exact_size(g.size(), Sense::hover());
    ui.painter().galley(r.min, g, TEXT);
    ui.add_space(12.0);
}

fn dialog_text(ui: &mut Ui, text: &str, size: f32) {
    blocks::text_block(ui, text, size, MUTED, 1.8);
}

fn divider(ui: &mut Ui, text: &str) {
    ui.add_space(22.0);
    let (r, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 12.0), Sense::hover());
    let g = ui.painter().layout_no_wrap(text.into(), regular(8.0), MUTED);
    let w = g.size().x;
    let c = r.center();
    ui.painter().galley(pos2(c.x - w / 2.0, c.y - g.size().y / 2.0), g, MUTED);
    ui.painter().line_segment([r.left_center(), pos2(c.x - w / 2.0 - 10.0, c.y)], Stroke::new(1.0, BORDER));
    ui.painter().line_segment([pos2(c.x + w / 2.0 + 10.0, c.y), r.right_center()], Stroke::new(1.0, BORDER));
    ui.add_space(15.0);
}

impl eframe::App for App {
    fn clear_color(&self, _: &egui::Visuals) -> [f32; 4] {
        BG.to_normalized_gamma_f32()
    }

    fn ui(&mut self, ui: &mut Ui, frame: &mut eframe::Frame) {
        let ctx = ui.ctx().clone();
        self.poll(&ctx);
        if let Some(mut smoke) = self.smoke.take() {
            smoke.step(self, &ctx, frame);
            self.smoke = Some(smoke);
        }
        let width = ctx.content_rect().width();
        let narrow = width < 1200.0;
        let sidebar = if narrow { 195.0 } else { 234.0 };
        egui::Panel::left("sidebar").exact_size(sidebar).resizable(false).frame(egui::Frame::NONE).show(ui, |ui| self.sidebar(ui, narrow));
        egui::Panel::top("topbar").exact_size(78.0).resizable(false).frame(egui::Frame::NONE).show(ui, |ui| self.topbar(ui, frame, narrow));
        egui::CentralPanel::default().frame(egui::Frame::NONE.fill(BG)).show(ui, |ui| self.content(ui, frame, narrow));
        match self.dialog {
            Some(Dialog::Source) => self.source_dialog(&ctx, frame),
            Some(Dialog::Export) => self.export_dialog(&ctx, frame),
            None => {}
        }
        self.toast_ui(&ctx, sidebar);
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
