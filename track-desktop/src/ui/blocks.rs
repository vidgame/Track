//! Affichage des blocs d'une page : cartes, grilles, indicateurs, tableaux et contrôles.

use super::charts;
use super::icons::{self, Glyph};
use super::theme::*;
use super::widgets::{self, Kind, Tip, fade};
use crate::analysis::InsightKind;
use crate::data::Dataset;
use crate::format::{glue, words};
use crate::page::*;
use eframe::egui::{self, Align2, Color32, CornerRadius, Galley, Id, Rect, Sense, Shape, Stroke, Ui, UiBuilder, Vec2, pos2, text::LayoutJob};
use std::sync::Arc;

/// État partagé pendant l'affichage d'une page.
pub struct Cx<'a> {
    pub state: &'a mut ViewState,
    pub data: &'a Dataset,
    /// Une sélection a changé : la page sera reconstruite.
    pub dirty: bool,
    /// Revenir en haut de la page.
    pub scroll_top: bool,
    /// Fenêtre étroite (< 1200 px) : mise en page resserrée.
    pub narrow: bool,
    /// Ctrl+F : focus sur le champ de recherche de la page.
    pub focus_search: bool,
}

impl Cx<'_> {
    fn open_exercise(&mut self, id: i64) {
        self.state.exercise = Some(id);
        self.state.page = PageId::Exercises;
        self.state.query.clear();
        self.dirty = true;
        self.scroll_top = true;
    }
}

const CARD_PAD: f32 = 26.0;
const GAP: f32 = 20.0;

/// Style d'une carte : fond, halo coloré éventuel, rayon.
type Style = (Color32, Option<Color32>, u8);
const CARD: Style = (PANEL, None, 16);

/// Ligne de colonnes de même hauteur (grilles CSS) ; `pad` est la marge intérieure.
#[allow(clippy::too_many_arguments)]
fn columns<T>(
    ui: &mut Ui,
    id: Id,
    weights: &[f32],
    gap: f32,
    pad: f32,
    items: &[T],
    style: impl Fn(&T) -> Style,
    mut content: impl FnMut(&mut Ui, &T),
) {
    let avail = ui.available_width();
    let total: f32 = weights.iter().sum();
    let free = avail - gap * (weights.len() as f32 - 1.0);
    let top = ui.cursor().min;
    let mut x = top.x;
    let mut placed = Vec::with_capacity(items.len());
    let mut height: f32 = 0.0;
    for (i, item) in items.iter().enumerate() {
        let w = free * weights[i % weights.len()] / total;
        let bg = ui.painter().add(Shape::Noop);
        let inner = Rect::from_min_size(pos2(x + pad, top.y + pad), Vec2::new(w - 2.0 * pad, 100_000.0));
        let r = ui.scope_builder(UiBuilder::new().max_rect(inner).id_salt(id.with(i)), |ui| {
            ui.set_width(w - 2.0 * pad);
            content(ui, item);
        });
        height = height.max(r.response.rect.height() + 2.0 * pad);
        placed.push((bg, x, w, style(item)));
        x += w + gap;
    }
    for (bg, x, w, (fill, tint, radius)) in placed {
        let shape = surface(ui.ctx(), Rect::from_min_size(pos2(x, top.y), Vec2::new(w, height)), radius, fill, tint);
        ui.painter().set(bg, shape);
    }
    ui.advance_cursor_after_rect(Rect::from_min_size(top, Vec2::new(avail, height)));
}

pub fn page(ui: &mut Ui, page: &Page, cx: &mut Cx) {
    ui.spacing_mut().item_spacing.y = 0.0;
    for (i, block) in page.blocks.iter().enumerate() {
        let id = Id::unique(("block", page.id, i));
        match block {
            Block::Metrics(ms) => {
                metrics(ui, id, ms, cx.narrow);
                ui.add_space(GAP);
            }
            Block::Grid(cols, cards) => {
                let weights: &[f32] = match cols {
                    Cols::Main if cx.narrow => &[1.5, 1.0],
                    Cols::Main => &[1.85, 1.0],
                    Cols::Equal => &[1.0, 1.0],
                };
                columns(ui, id, weights, GAP, CARD_PAD, cards, |_| CARD, |ui, c| card_contents(ui, c, cx, id));
                ui.add_space(GAP);
            }
            Block::Card(c) => {
                columns(ui, id, &[1.0], 0.0, CARD_PAD, std::slice::from_ref(c), |_| CARD, |ui, c| card_contents(ui, c, cx, id));
            }
            Block::Spacer => ui.add_space(20.0),
            Block::SectionTitle(a, b) => {
                ui.add_space(26.0);
                let (rect, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 16.0), Sense::hover());
                // Titre de section avec icône ; la légende de droite passe en infobulle.
                icons::glyph(ui.painter(), Rect::from_min_size(pos2(rect.left(), rect.center().y - 8.0), Vec2::splat(16.0)), Glyph::Sparkle, LIME);
                let left = ui.painter().layout_job(eyebrow(a, 11.5, TEXT));
                ui.painter().galley(pos2(rect.left() + 26.0, rect.center().y - left.size().y / 2.0), left, TEXT);
                let tip = ui.interact(rect, id.with("section"), Sense::hover());
                widgets::describe(&tip, egui::Role::Label, true, &format!("{a}. {b}"));
                if !b.is_empty() {
                    tip.tip(b);
                }
                ui.add_space(16.0);
            }
            Block::Insights(items) => {
                insights(ui, id, items, cx.narrow);
                ui.add_space(GAP);
            }
            Block::Info(text) => {
                ui.add_space(15.0);
                info_box(ui, text);
                ui.add_space(15.0);
            }
            Block::Note(text) => {
                ui.add_space(20.0);
                widgets::label(ui, text, regular(11.0), NOTE);
            }
            Block::Goal(g) => {
                columns(ui, id, &[1.0], 0.0, CARD_PAD, std::slice::from_ref(g), |_| CARD, goal);
                ui.add_space(16.0);
            }
            Block::Methods(sections) => {
                for (row, pair) in sections.chunks(2).enumerate() {
                    columns(
                        ui,
                        id.with(row),
                        &[1.0, 1.0],
                        GAP,
                        CARD_PAD,
                        pair,
                        |_| CARD,
                        |ui, (h, p)| {
                            widgets::label(ui, h, strong(15.0), TEXT);
                            ui.add_space(12.0);
                            prose(ui, p);
                        },
                    );
                    ui.add_space(GAP);
                }
            }
            Block::Control(c) => {
                control(ui, c, cx, id);
                ui.add_space(20.0);
            }
        }
    }
}

fn metrics(ui: &mut Ui, id: Id, ms: &[Metric], narrow: bool) {
    let style = |m: &Metric| if m.accent { (hex(0x131a14), Some(fade(LIME, 0.16)), 16) } else { CARD };
    let pad = if narrow { 20.0 } else { 24.0 };
    let gap = if narrow { 14.0 } else { GAP };
    columns(ui, id, &[1.0, 1.0, 1.0, 1.0], gap, pad, ms, style, |ui, m| {
        let w = ui.available_width();
        // Icône dans une tuile teintée, libellé à côté.
        let tile = 34.0;
        let label_color = if m.accent { LIME } else { hex(0xa3adbd) };
        let mut label = eyebrow(&m.label, 10.0, label_color);
        label.wrap.max_width = w - tile - 12.0;
        let label = ui.painter().layout_job(label);
        let (r, resp) = ui.allocate_exact_size(Vec2::new(w, tile.max(label.size().y)), Sense::hover());
        // Lu d'un trait par les lecteurs d'écran : libellé, valeur, unité, détail.
        widgets::describe(&resp, egui::Role::Label, true, &format!("{} : {} {}. {}", m.label, m.value, m.unit, m.detail));
        let t = Rect::from_min_size(r.min, Vec2::splat(tile));
        ui.painter().rect_filled(t, CornerRadius::same(10), if m.accent { fade(LIME, 0.16) } else { PANEL2 });
        icons::glyph(ui.painter(), t.shrink(9.0), icons::metric_glyph(&m.label, &m.value), if m.accent { LIME } else { INPUT_TEXT });
        ui.painter().galley(pos2(t.right() + 12.0, t.center().y - label.size().y / 2.0), label, label_color);
        ui.add_space(16.0);
        let mut job = LayoutJob::default();
        // Un chiffre n'est jamais coupé (« 8 051, » puis « 9 ») : trop large pour la carte, il
        // est écrit plus petit ; l'unité peut passer à la ligne.
        let size = value_size(ui, &m.value, if narrow { 34.0 } else { 40.0 }, w);
        job.append(&m.value, 0.0, egui::TextFormat { font_id: strong(size), color: TEXT, extra_letter_spacing: -1.2, ..Default::default() });
        if !m.unit.is_empty() {
            let unit_w = ui.painter().layout_no_wrap(m.unit.clone(), regular(14.0), MUTED).size().x;
            let value_w = ui.painter().layout_no_wrap(m.value.clone(), strong(size), TEXT).size().x - 1.2 * m.value.chars().count() as f32;
            let (unit, space) = if value_w + 6.0 + unit_w <= w { (m.unit.clone(), 6.0) } else { (format!("\n{}", m.unit), 0.0) };
            job.append(&unit, space, egui::TextFormat { font_id: regular(14.0), color: MUTED, valign: egui::Align::BOTTOM, ..Default::default() });
        }
        job.wrap.max_width = w;
        let g = ui.painter().layout_job(job);
        let (r, _) = ui.allocate_exact_size(g.size(), Sense::hover());
        ui.painter().galley(r.min, g, TEXT);
        ui.add_space(10.0);
        widgets::label(ui, &m.detail, regular(12.0), NOTE);
    });
}

/// Taille de police (au plus `size`, au moins 20) pour que `value` tienne dans `width`.
fn value_size(ui: &Ui, value: &str, size: f32, width: f32) -> f32 {
    let at = |s: f32| ui.painter().layout_no_wrap(value.to_owned(), strong(s), TEXT).size().x - 1.2 * value.chars().count() as f32;
    let needed = at(size);
    if needed <= width { size } else { (size * width / needed).floor().max(20.0) }
}

fn insights(ui: &mut Ui, id: Id, items: &[InsightCard], narrow: bool) {
    let per_row = if narrow { 2 } else { 3 };
    for (row, chunk) in items.chunks(per_row).enumerate() {
        if row > 0 {
            ui.add_space(GAP);
        }
        let mut weights = vec![1.0; per_row];
        weights.truncate(per_row);
        // Une ligne incomplète garde la largeur des colonnes.
        let width = ui.available_width();
        let col = (width - GAP * (per_row as f32 - 1.0)) / per_row as f32;
        let used = col * chunk.len() as f32 + GAP * (chunk.len() as f32 - 1.0);
        let rect = Rect::from_min_size(ui.cursor().min, Vec2::new(used, 1.0));
        ui.scope_builder(UiBuilder::new().max_rect(rect.with_max_y(rect.top() + 100_000.0)), |ui| {
            columns(
                ui,
                id.with(row),
                &vec![1.0; chunk.len()],
                GAP,
                CARD_PAD,
                chunk,
                |i| (PANEL, Some(fade(insight_color(i.kind), 0.07)), 16),
                |ui, i| {
                    let color = insight_color(i.kind);
                    chip(ui, &i.label, color);
                    ui.add_space(14.0);
                    widgets::label(ui, &i.title, strong(15.0), TEXT);
                    ui.add_space(8.0);
                    text_block(ui, &i.text, 12.5, MUTED, 1.6);
                },
            );
        });
    }
}

fn insight_color(kind: Option<InsightKind>) -> Color32 {
    match kind {
        Some(InsightKind::Good) => LIME,
        Some(InsightKind::Attention) => ORANGE,
        _ => CYAN,
    }
}

/// Étiquette teintée en forme de pilule.
pub fn chip(ui: &mut Ui, text: &str, color: Color32) {
    let galley = ui.painter().layout_job(eyebrow(text, 10.0, color));
    let (rect, _) = ui.allocate_exact_size(galley.size() + Vec2::new(18.0, 10.0), Sense::hover());
    ui.painter().rect_filled(rect, CornerRadius::same(255), fade(color, 0.12));
    ui.painter().galley(rect.min + Vec2::new(9.0, 5.0), galley, color);
}

/// Paragraphe à interligne aéré.
pub fn text_block(ui: &mut Ui, text: &str, size: f32, color: Color32, line_height: f32) {
    let mut job = LayoutJob::single_section(
        text.to_owned(),
        egui::TextFormat { font_id: regular(size), color, line_height: Some(size * line_height), ..Default::default() },
    );
    job.wrap.max_width = ui.available_width();
    let g = ui.painter().layout_job(job);
    let (r, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), g.size().y), Sense::hover());
    ui.painter().galley(r.min, g, color);
}

fn prose(ui: &mut Ui, text: &str) {
    text_block(ui, text, 13.0, MUTED, 1.7);
}

pub fn info_box(ui: &mut Ui, text: &str) {
    egui::Frame::new()
        .fill(hex(0x141a23))
        .stroke(Stroke::new(1.0, HAIRLINE))
        .corner_radius(CornerRadius::same(12))
        .inner_margin(egui::Margin::same(16))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            text_block(ui, text, 12.0, hex(0xa4b1c4), 1.6);
        });
}

fn goal(ui: &mut Ui, g: &GoalCard) {
    ui.horizontal_top(|ui| {
        let w = ui.available_width();
        ui.vertical(|ui| {
            ui.set_width(w - 170.0);
            widgets::label(ui, &g.name, strong(15.0), TEXT);
            ui.add_space(8.0);
            widgets::label(ui, &g.detail, regular(12.0), MUTED);
        });
        ui.with_layout(egui::Layout::right_to_left(egui::Align::Min), |ui| widgets::pill(ui, &g.pill, g.achieved));
    });
    if let Some((p, note)) = &g.progress {
        ui.add_space(18.0);
        ui.horizontal(|ui| {
            widgets::label_nowrap(ui, &crate::format::n(*p), strong(26.0), if g.achieved { LIME } else { TEXT });
            widgets::label_nowrap(ui, "%", regular(14.0), MUTED);
        });
        ui.add_space(10.0);
        charts::progress(ui, (*p / 100.0) as f32);
        ui.add_space(12.0);
        widgets::label(ui, note.trim_end(), regular(12.0), NOTE);
    }
}

/// Icône d'une carte selon son premier contenu.
fn card_glyph(c: &Card) -> Glyph {
    let t = c.title.to_lowercase();
    if t.contains("record") {
        return Glyph::Trophy;
    }
    if t.contains("objectif") {
        return Glyph::Target;
    }
    c.body
        .iter()
        .find_map(|i| match i {
            Item::Line(_) => Some(Glyph::Chart),
            Item::Scatter(_) => Some(Glyph::Sparkle),
            Item::Bars(_) => Some(Glyph::Bars),
            Item::Calendar(_) => Some(Glyph::Calendar),
            Item::Heat(_) => Some(Glyph::Clock),
            Item::Table(_) | Item::Sessions(_) => Some(Glyph::Table),
            Item::Compare(_) => Some(Glyph::Compare),
            Item::BigNumber(..) | Item::StatLine(..) => Some(Glyph::Weight),
            _ => None,
        })
        .unwrap_or(Glyph::Info)
}

/// Texte de l'infobulle d'une carte : sous-titre et légendes.
fn card_details(c: &Card) -> String {
    let mut parts: Vec<&str> = Vec::new();
    if !c.subtitle.is_empty() {
        parts.push(&c.subtitle);
    }
    for item in &c.body {
        if let Item::Caption(a, b) = item {
            parts.extend([a.as_str(), b.as_str()].into_iter().filter(|s| !s.is_empty()));
        }
    }
    parts.join(
        "
",
    )
}

fn card_contents(ui: &mut Ui, c: &Card, cx: &mut Cx, id: Id) {
    if !c.title.is_empty() || c.extra.is_some() {
        let width = ui.available_width();
        ui.horizontal_top(|ui| {
            let extra_w = match &c.extra {
                Some(HeadExtra::Control(_)) => 190.0,
                Some(HeadExtra::Pill(t, _)) => ui.painter().layout_job(eyebrow(t, 10.5, TEXT)).size().x + 28.0,
                Some(_) => 160.0,
                None => 0.0,
            };
            // Titre précédé d'une icône ; sous-titre et légendes regroupés dans l'infobulle ⓘ.
            ui.horizontal(|ui| {
                ui.set_width((width - extra_w - 12.0).max(120.0));
                ui.spacing_mut().item_spacing.x = 10.0;
                let (r, _) = ui.allocate_exact_size(Vec2::splat(20.0), Sense::hover());
                icons::glyph(ui.painter(), r, card_glyph(c), LIME);
                if !c.title.is_empty() {
                    widgets::label(ui, &c.title, strong(16.0), TEXT);
                }
                let details = card_details(c);
                if !details.is_empty() {
                    widgets::info_tip(ui, &details);
                }
            });
            if let Some(extra) = &c.extra {
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Min), |ui| match extra {
                    HeadExtra::Pill(t, green) => widgets::pill(ui, t, *green),
                    HeadExtra::Link(t, page) => {
                        if widgets::text_button(ui, t, LIME, true).clicked() {
                            cx.state.page = *page;
                            cx.dirty = true;
                            cx.scroll_top = true;
                        }
                    }
                    HeadExtra::Control(ctl) => control(ui, ctl, cx, id.with("head")),
                });
            }
        });
        ui.add_space(22.0);
    }
    for (i, item) in c.body.iter().enumerate() {
        let iid = id.with(("item", &c.title, i));
        match item {
            Item::Line(l) => charts::line(ui, l),
            Item::Scatter(s) => charts::scatter(ui, s),
            Item::Empty(t) => charts::empty(ui, t),
            Item::Bars(b) => charts::bars(ui, b),
            Item::Calendar(cal) => charts::calendar(ui, cal, iid),
            Item::Heat(h) => charts::heat(ui, h),
            Item::Table(t) => table(ui, t, cx, iid),
            Item::Compare(t) => compare(ui, t),
            Item::Prose(t) => prose(ui, t),
            Item::Muted(t) => {
                widgets::label(ui, t, regular(13.0), MUTED);
            }
            Item::Note(t) => {
                ui.add_space(16.0);
                text_block(ui, t, 11.0, NOTE, 1.6);
            }
            // Légendes : dans l'infobulle du titre (voir `card_details`).
            Item::Caption(..) => {}
            Item::BigNumber(v, unit) => {
                let mut job = LayoutJob::default();
                job.append(v, 0.0, egui::TextFormat { font_id: strong(42.0), color: TEXT, ..Default::default() });
                job.append(unit, 8.0, egui::TextFormat { font_id: regular(14.0), color: MUTED, valign: egui::Align::BOTTOM, ..Default::default() });
                let g = ui.painter().layout_job(job);
                let (r, _) = ui.allocate_exact_size(g.size(), Sense::hover());
                ui.painter().galley(r.min, g, TEXT);
                ui.add_space(12.0);
            }
            Item::StatLine(a, b) => {
                let (r, resp) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 40.0), Sense::hover());
                widgets::describe(&resp, egui::Role::Label, true, &format!("{a} : {b}"));
                ui.painter().text(r.left_center(), Align2::LEFT_CENTER, a, regular(12.0), MUTED);
                ui.painter().text(r.right_center(), Align2::RIGHT_CENTER, b, strong(12.0), TEXT);
                let last = matches!(c.body.get(i + 1), Some(Item::StatLine(..))) as u8;
                if last == 1 {
                    ui.painter().line_segment([r.left_bottom(), r.right_bottom()], Stroke::new(1.0, TRACK));
                }
            }
            Item::Sessions(rows) => sessions(ui, rows, cx, iid),
            Item::Control(ctl) => {
                control(ui, ctl, cx, iid);
                if !matches!(ctl, Control::Pagination { .. }) {
                    ui.add_space(20.0);
                }
            }
        }
    }
}

// ── Tableaux ──────────────────────────────────────────────────────────────────────────────────

struct LaidCell {
    main: Arc<Galley>,
    small: Option<Arc<Galley>>,
    rank: Option<Arc<Galley>>,
    height: f32,
}

fn cell_color(c: &Cell) -> Color32 {
    match c.tone {
        Tone::Normal => TEXT,
        Tone::Muted => MUTED,
        Tone::Positive => LIME,
        Tone::Negative => RED,
    }
}

fn cell_text(c: &Cell) -> String {
    let text = glue(&c.text);
    if c.star { format!("★ {text}") } else { text }
}

/// Texte d'une cellule ; l'étoile des favoris est verte, les liens prennent la couleur de survol.
fn cell_galley(ui: &Ui, c: &Cell, width: f32) -> Arc<Galley> {
    let mut job = LayoutJob::default();
    let font = cell_font(c);
    if c.star {
        job.append("★ ", 0.0, egui::TextFormat { font_id: font.clone(), color: LIME, ..Default::default() });
    }
    let color = if c.link.is_some() { Color32::PLACEHOLDER } else { cell_color(c) };
    job.append(&glue(&c.text), 0.0, egui::TextFormat { font_id: font, color, ..Default::default() });
    job.wrap.max_width = width;
    ui.painter().layout_job(job)
}

/// Police d'une cellule telle qu'affichée : les chiffres simples d'une colonne chiffrée sont en
/// semi-gras (ils portent l'information de la ligne).
fn shown_font(c: &Cell, numeric: bool) -> egui::FontId {
    if numeric && !c.delta && c.tone == Tone::Normal { strong(12.5) } else { cell_font(c) }
}

fn cell_font(c: &Cell) -> egui::FontId {
    if c.strong {
        strong(12.0)
    } else if c.delta {
        regular(11.0)
    } else {
        regular(12.0)
    }
}

/// Largeurs naturelle (sans retour à la ligne) et minimale (mot le plus long) d'une cellule.
/// Largeur au-delà de laquelle un mot insécable est coupé dans une cellule.
const LONG_WORD: f32 = 180.0;
/// Largeur naturelle maximale d'une cellule de texte.
const LONG_TEXT: f32 = 360.0;

fn measure(ui: &Ui, c: &Cell, numeric: bool) -> (f32, f32) {
    if c.spark.is_some() {
        return (110.0, 110.0);
    }
    let font = shown_font(c, numeric);
    let text = cell_text(c);
    let rank = c.rank.as_ref().map_or(0.0, |r| ui.painter().layout_no_wrap(r.clone(), regular(11.0), MUTED).size().x + 12.0);
    let full = ui.painter().layout_no_wrap(text.clone(), font.clone(), TEXT).size().x + rank;
    let word = words(&text).map(|w| ui.painter().layout_no_wrap(w.to_owned(), font.clone(), TEXT).size().x).fold(0.0, f32::max) + rank;
    let (sf, sw) = c.small.as_ref().map_or((0.0, 0.0), |s| {
        let f = ui.painter().layout_no_wrap(s.clone(), regular(11.0), MUTED).size().x;
        let w = words(s).map(|w| ui.painter().layout_no_wrap(w.to_owned(), regular(11.0), MUTED).size().x).fold(0.0, f32::max);
        (f, w)
    });
    // Un nom sans espace (collé ou très long) se coupe au caractère plutôt que d'élargir la
    // colonne jusqu'à pousser les chiffres hors du tableau.
    let word = word.min(LONG_WORD);
    let sw = sw.min(LONG_WORD);
    // Un nom très long passe sur plusieurs lignes au lieu d'écraser les autres colonnes.
    let mut max = full.max(sf).min(LONG_TEXT);
    // Notes longues : 250 px au plus (`.record-note`).
    if c.star || (c.tone == Tone::Normal && c.small.is_none() && c.link.is_none() && text.len() > 40) {
        max = max.min(250.0);
    }
    (max.max(word.max(sw)), word.max(sw))
}

/// Colonnes chiffrées, alignées à droite : toutes leurs cellules commencent par un chiffre,
/// un signe ou une flèche de variation.
fn numeric_columns(t: &Table) -> Vec<bool> {
    let looks_numeric = |c: &Cell| {
        let text = c.text.trim();
        c.delta
            || text.is_empty()
            || text == "—"
            || text.chars().next().is_some_and(|ch| ch.is_ascii_digit() || matches!(ch, '+' | '-' | '−' | '↗' | '↘' | '→'))
    };
    (0..t.headers.len())
        .map(|i| {
            let cells: Vec<&Cell> = t.rows.iter().filter_map(|r| r.get(i)).collect();
            i > 0
                && !cells.is_empty()
                && cells.iter().all(|c| looks_numeric(c) && c.link.is_none() && !c.star && c.rank.is_none() && c.spark.is_none())
        })
        .collect()
}

fn header_galley(ui: &Ui, h: &str) -> Arc<Galley> {
    ui.painter().layout_job(eyebrow(h, 10.0, NOTE))
}

/// Pastille d'une variation : fond teinté selon le sens.
fn delta_fill(c: &Cell) -> Color32 {
    match c.tone {
        Tone::Positive => fade(LIME, 0.12),
        Tone::Negative => fade(RED, 0.13),
        _ => PANEL2,
    }
}

const CELL_PAD: f32 = 14.0;

pub fn table(ui: &mut Ui, t: &Table, cx: &mut Cx, id: Id) {
    let cols = t.headers.len();
    let mut natural = vec![0.0f32; cols];
    let mut minimal = vec![0.0f32; cols];
    for (i, h) in t.headers.iter().enumerate() {
        let w = header_galley(ui, h).size().x + 8.0;
        natural[i] = w;
        minimal[i] = w;
    }
    let numeric = numeric_columns(t);
    for row in &t.rows {
        for (i, c) in row.iter().enumerate().take(cols) {
            let (mut n, mut m) = measure(ui, c, numeric[i]);
            if c.delta {
                n += 16.0;
                m += 16.0;
            }
            natural[i] = natural[i].max(n);
            minimal[i] = minimal[i].max(m);
        }
    }
    let avail = ui.available_width();
    let widths = column_widths(avail, &natural, &minimal, 2.0 * CELL_PAD);
    let total: f32 = widths.iter().sum();
    let mut draw = |ui: &mut Ui| draw_table(ui, t, cx, id, &widths, &numeric, total.max(avail));
    if total > avail + 1.0 {
        egui::ScrollArea::horizontal().id_salt(id).show(ui, |ui| draw(ui));
    } else {
        draw(ui);
    }
}

#[allow(clippy::too_many_arguments)]
fn draw_table(ui: &mut Ui, t: &Table, cx: &mut Cx, id: Id, widths: &[f32], numeric: &[bool], total: f32) {
    let (hr, _) = ui.allocate_exact_size(Vec2::new(total, 30.0), Sense::hover());
    let mut x = hr.left();
    for (i, h) in t.headers.iter().enumerate() {
        let g = header_galley(ui, h);
        let hx = if numeric[i] { x + widths[i] - CELL_PAD - g.size().x } else { x + CELL_PAD };
        ui.painter().galley(pos2(hx, hr.top() + 4.0), g, NOTE);
        x += widths[i];
    }
    ui.painter().line_segment([hr.left_bottom(), hr.right_bottom()], Stroke::new(1.0, HAIRLINE));
    ui.add_space(4.0);
    let n = t.rows.len();
    for (ri, row) in t.rows.iter().enumerate() {
        // Mise en page des cellules (mise en cache par egui).
        let laid: Vec<Option<LaidCell>> = row
            .iter()
            .enumerate()
            .map(|(i, c)| {
                if c.spark.is_some() {
                    return None;
                }
                let w = widths[i] - 2.0 * CELL_PAD - if c.delta { 16.0 } else { 0.0 };
                let rank = c.rank.as_ref().map(|r| ui.painter().layout_no_wrap(r.clone(), regular(11.0), NOTE));
                let rank_w = rank.as_ref().map_or(0.0, |g| g.size().x + 12.0);
                let main = if numeric[i] && !c.delta && c.tone == Tone::Normal {
                    ui.painter().layout(glue(&c.text), shown_font(c, true), Color32::PLACEHOLDER, (w - rank_w).max(10.0))
                } else {
                    cell_galley(ui, c, (w - rank_w).max(10.0))
                };
                let small = c.small.as_ref().map(|s| ui.painter().layout(s.clone(), regular(11.0), NOTE, w.max(10.0)));
                let height = main.size().y + small.as_ref().map_or(0.0, |g| g.size().y + 4.0);
                Some(LaidCell { main, small, rank, height })
            })
            .collect();
        let content_h =
            laid.iter().flatten().map(|c| c.height).fold(0.0, f32::max).max(if row.iter().any(|c| c.spark.is_some()) { 30.0 } else { 0.0 });
        let row_h = content_h + 26.0;
        let (rr, resp) = ui.allocate_exact_size(Vec2::new(total, row_h), Sense::hover());
        if !ui.is_rect_visible(rr) {
            continue;
        }
        // Ligne lue d'un trait : « en-tête : valeur » pour chaque colonne.
        resp.widget_info(|| {
            let text = t
                .headers
                .iter()
                .zip(row)
                .filter(|(_, c)| !c.text.is_empty())
                .map(|(h, c)| format!("{h} : {}", c.text))
                .collect::<Vec<_>>()
                .join(", ");
            egui::WidgetInfo::labeled(egui::Role::Label, true, text)
        });
        if resp.hovered() {
            ui.painter().rect_filled(rr.shrink2(Vec2::new(0.0, 2.0)), CornerRadius::same(10), fade(PANEL2, 0.8));
        }
        let mut x = rr.left();
        for (i, c) in row.iter().enumerate().take(widths.len()) {
            let cell_rect = Rect::from_min_size(pos2(x + CELL_PAD, rr.top() + 13.0), Vec2::new(widths[i] - 2.0 * CELL_PAD, content_h));
            x += widths[i];
            if let Some(s) = &c.spark {
                let r = Rect::from_min_size(pos2(cell_rect.left(), rr.center().y - 15.0), Vec2::new(110.0, 30.0));
                ui.scope_builder(UiBuilder::new().max_rect(r), |ui| charts::spark(ui, s));
                continue;
            }
            let Some(l) = &laid[i] else { continue };
            // Cellules d'une seule ligne centrées verticalement ; chiffres alignés à droite.
            let left = if numeric[i] { cell_rect.right() - l.main.size().x - if c.delta { 8.0 } else { 0.0 } } else { cell_rect.left() };
            let mut pos = pos2(left, rr.center().y - l.height / 2.0);
            if let Some(rank) = &l.rank {
                let rw = rank.size().x;
                ui.painter().galley(pos2(pos.x, pos.y + (l.main.size().y - rank.size().y) / 2.0), rank.clone(), NOTE);
                pos.x += rw + 12.0;
            }
            let main_rect = Rect::from_min_size(pos, l.main.size());
            if c.delta && !c.text.is_empty() && c.text != "—" {
                ui.painter().rect_filled(main_rect.expand2(Vec2::new(8.0, 4.0)), CornerRadius::same(255), delta_fill(c));
            }
            let mut color = cell_color(c);
            if let Some(ex) = c.link {
                let resp = ui
                    .interact(main_rect.union(Rect::from_min_size(pos, Vec2::new(l.main.size().x, l.height))), id.with((ri, i)), Sense::click())
                    .on_hover_cursor(egui::CursorIcon::PointingHand);
                if resp.hovered() || resp.has_focus() {
                    color = LIME;
                }
                widgets::focus_ring(ui, main_rect, &resp, 3);
                widgets::describe(&resp, egui::Role::Link, true, &format!("Ouvrir {}", c.text));
                if resp.clicked() {
                    cx.open_exercise(ex);
                }
            }
            ui.painter().galley(pos, l.main.clone(), color);
            if let Some(s) = &l.small {
                let sx = if numeric[i] { cell_rect.right() - s.size().x } else { cell_rect.left() };
                ui.painter().galley(pos2(sx, pos.y + l.main.size().y + 4.0), s.clone(), NOTE);
            }
        }
        if ri + 1 < n {
            let y = rr.bottom();
            ui.painter().line_segment([pos2(rr.left() + CELL_PAD, y), pos2(rr.right() - CELL_PAD, y)], Stroke::new(1.0, ROW_LINE));
        }
    }
}

/// Comparaison de deux périodes : indicateur, valeurs A et B, variation en pastille.
fn compare(ui: &mut Ui, t: &Table) {
    let width = ui.available_width();
    let unit = width / 5.0;
    let widths = [unit * 2.0, unit, unit, unit];
    let (hr, _) = ui.allocate_exact_size(Vec2::new(width, 30.0), Sense::hover());
    let mut x = hr.left();
    for (i, h) in t.headers.iter().enumerate().take(4) {
        let g = header_galley(ui, h);
        let hx = if i == 0 { x + CELL_PAD } else { x + widths[i] - CELL_PAD - g.size().x };
        ui.painter().galley(pos2(hx, hr.top() + 4.0), g, NOTE);
        x += widths[i];
    }
    ui.painter().line_segment([hr.left_bottom(), hr.right_bottom()], Stroke::new(1.0, HAIRLINE));
    for (ri, row) in t.rows.iter().enumerate() {
        let laid: Vec<_> = row
            .iter()
            .enumerate()
            .take(4)
            .map(|(i, c)| {
                let font = if i == 0 {
                    regular(13.5)
                } else if c.delta {
                    strong(12.0)
                } else {
                    strong(14.0)
                };
                let color = if i == 0 || c.tone == Tone::Normal { TEXT } else { cell_color(c) };
                (ui.painter().layout(glue(&c.text), font, color, widths[i] - 2.0 * CELL_PAD - 16.0), c)
            })
            .collect();
        let h = laid.iter().map(|g| g.0.size().y).fold(0.0, f32::max) + 32.0;
        let (r, resp) = ui.allocate_exact_size(Vec2::new(width, h), Sense::hover());
        resp.widget_info(|| {
            let text = t.headers.iter().zip(row).map(|(h, c)| format!("{h} : {}", c.text)).collect::<Vec<_>>().join(", ");
            egui::WidgetInfo::labeled(egui::Role::Label, true, text)
        });
        if resp.hovered() {
            ui.painter().rect_filled(r.shrink2(Vec2::new(0.0, 2.0)), CornerRadius::same(10), fade(PANEL2, 0.8));
        }
        let mut x = r.left();
        for (i, (g, c)) in laid.into_iter().enumerate() {
            let gx = if i == 0 { x + CELL_PAD } else { x + widths[i] - CELL_PAD - g.size().x - if c.delta { 8.0 } else { 0.0 } };
            let pos = pos2(gx, r.center().y - g.size().y / 2.0);
            if c.delta && !c.text.is_empty() && c.text != "—" {
                ui.painter().rect_filled(Rect::from_min_size(pos, g.size()).expand2(Vec2::new(8.0, 5.0)), CornerRadius::same(255), delta_fill(c));
            }
            ui.painter().galley(pos, g, TEXT);
            x += widths[i];
        }
        if ri + 1 < t.rows.len() {
            ui.painter().line_segment([pos2(r.left() + CELL_PAD, r.bottom()), pos2(r.right() - CELL_PAD, r.bottom())], Stroke::new(1.0, ROW_LINE));
        }
    }
}

/// Séances : lignes dépliables, avec date en évidence et résumé à droite.
fn sessions(ui: &mut Ui, rows: &[SessionRow], cx: &mut Cx, id: Id) {
    for (i, s) in rows.iter().enumerate() {
        let open_id = id.with(("open", i, s.date.as_str(), s.time.as_str()));
        let open: bool = ui.data(|d| d.get_temp(open_id).unwrap_or(false));
        ui.add_space(8.0);
        let fill = if open { PANEL2 } else { hex(0x141922) };
        let frame = egui::Frame::new()
            .fill(fill)
            .stroke(Stroke::new(1.0, HAIRLINE))
            .corner_radius(CornerRadius::same(12))
            .inner_margin(egui::Margin::symmetric(18, 14));
        frame.show(ui, |ui| {
            ui.set_width(ui.available_width());
            let width = ui.available_width();
            let (r, resp) = ui.allocate_exact_size(Vec2::new(width, 26.0), Sense::click());
            let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
            widgets::focus_ring(ui, r, &resp, 6);
            resp.widget_info(|| {
                let state = if open { "ouverte" } else { "fermée" };
                egui::WidgetInfo::labeled(egui::Role::Button, true, format!("Séance du {}{}, {}{} — {state}", s.date, s.time, s.sets, s.exercises))
            });
            // Chevron dans une pastille.
            let dot = Rect::from_center_size(pos2(r.left() + 12.0, r.center().y), Vec2::splat(24.0));
            ui.painter().rect_filled(dot, CornerRadius::same(255), if open || resp.hovered() { fade(LIME, 0.14) } else { PANEL2 });
            ui.painter().text(dot.center(), Align2::CENTER_CENTER, if open { "▾" } else { "▸" }, regular(12.0), if open { LIME } else { MUTED });
            let mut job = LayoutJob::default();
            job.append(&s.date, 0.0, egui::TextFormat { font_id: strong(13.5), color: TEXT, ..Default::default() });
            job.append(&s.time, 0.0, egui::TextFormat { font_id: regular(13.0), color: NOTE, ..Default::default() });
            let left = ui.painter().layout_job(job);
            ui.painter().galley(pos2(dot.right() + 12.0, r.center().y - left.size().y / 2.0), left, TEXT);
            let mut job = LayoutJob::default();
            job.append(&s.sets, 0.0, egui::TextFormat { font_id: strong(12.5), color: TEXT, ..Default::default() });
            job.append(&s.exercises, 0.0, egui::TextFormat { font_id: regular(12.5), color: NOTE, ..Default::default() });
            let right = ui.painter().layout_job(job);
            ui.painter().galley(pos2(r.right() - right.size().x, r.center().y - right.size().y / 2.0), right, TEXT);
            if resp.clicked() {
                ui.data_mut(|d| d.insert_temp(open_id, !open));
            }
            if open {
                ui.add_space(14.0);
                prose(ui, &s.names);
                ui.add_space(16.0);
                let t = record_table(cx.data, &s.records, true);
                table(ui, &t, cx, open_id.with("table"));
            }
        });
    }
}

// ── Contrôles ─────────────────────────────────────────────────────────────────────────────────

/// Libellé de contrôle, centré sur la hauteur des champs (36 px).
fn small_label(ui: &mut Ui, text: &str) {
    let g = ui.painter().layout_no_wrap(text.to_owned(), regular(12.5), MUTED);
    let (r, _) = ui.allocate_exact_size(Vec2::new(g.size().x, 36.0), Sense::hover());
    ui.painter().galley(pos2(r.left(), r.center().y - g.size().y / 2.0), g, MUTED);
}

pub fn control(ui: &mut Ui, c: &Control, cx: &mut Cx, _id: Id) {
    match c {
        Control::ExerciseToolbar { options, selected, selected_name } => {
            // Un seul champ : taper filtre, choisir affiche l'exercice.
            if let Some(v) = widgets::search_select(ui, "exercise-search", &mut cx.state.query, options, *selected, selected_name, cx.focus_search) {
                cx.state.exercise = Some(v);
                cx.dirty = true;
            }
        }
        Control::TrendWindow => {
            // Réglage posé sur le tableau qu'il modifie : les N derniers jours comparés aux N précédents.
            let (row, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 38.0), Sense::hover());
            ui.scope_builder(egui::UiBuilder::new().max_rect(row).layout(egui::Layout::right_to_left(egui::Align::Center)), |ui| {
                ui.spacing_mut().item_spacing.x = 12.0;
                let opts: Vec<(i32, String)> = crate::analysis::TREND_WINDOWS.iter().map(|d| (*d, format!("{d} j"))).collect();
                let opts: Vec<(i32, &str)> = opts.iter().map(|(d, l)| (*d, l.as_str())).collect();
                if let Some(v) = widgets::segmented(ui, &opts, Some(cx.state.trend_days)) {
                    cx.state.trend_days = v;
                    cx.dirty = true;
                }
                let w = cx.state.trend_days;
                widgets::label_nowrap(ui, &format!("Évolution : {w} derniers jours comparés aux {w} précédents"), regular(12.0), MUTED);
                let (r, _) = ui.allocate_exact_size(Vec2::new(16.0, 20.0), Sense::hover());
                icons::glyph(ui.painter(), Rect::from_center_size(r.center(), Vec2::splat(15.0)), Glyph::TrendUp, MUTED);
            });
        }
        Control::ExerciseMetric => {
            let opts: Vec<(ChartMetric, String)> = ChartMetric::ALL.iter().map(|m| (m.0, m.1.to_owned())).collect();
            if let Some(v) = widgets::combo(ui, "exercise-metric", cx.state.metric.label(), 160.0, &opts, cx.state.metric) {
                cx.state.metric = v;
                cx.dirty = true;
            }
        }
        Control::SessionGap => {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 10.0;
                small_label(ui, "Nouvelle séance après une pause de");
                let opts: Vec<(i64, String)> = GAPS.iter().map(|g| (*g, format!("{g} minutes"))).collect();
                if let Some(v) = widgets::combo(ui, "session-gap", &format!("{} minutes", cx.state.gap), 110.0, &opts, cx.state.gap) {
                    cx.state.gap = v;
                    cx.dirty = true;
                }
                widgets::label_nowrap(ui, "Regroupement estimé à partir des horaires des séries filtrées.", regular(12.0), MUTED);
            });
        }
        Control::Compare { summary } => {
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                small_label(ui, "A commence le");
                if let Some(d) = widgets::date_field(
                    ui,
                    "compare-a",
                    "Début de la période A",
                    cx.state.compare_a.unwrap_or(cx.state.to),
                    120.0,
                    cx.data.zone().day(crate::time::now_ms()),
                ) {
                    cx.state.compare_a = Some(d);
                    cx.dirty = true;
                }
                ui.add_space(12.0);
                small_label(ui, "B commence le");
                if let Some(d) = widgets::date_field(
                    ui,
                    "compare-b",
                    "Début de la période B",
                    cx.state.compare_b.unwrap_or(cx.state.to),
                    120.0,
                    cx.data.zone().day(crate::time::now_ms()),
                ) {
                    cx.state.compare_b = Some(d);
                    cx.dirty = true;
                }
                ui.add_space(12.0);
                small_label(ui, "Durée");
                let opts: Vec<(i32, String)> = COMPARE_LENGTHS.iter().map(|n| (*n, format!("{n} jours"))).collect();
                let len = cx.state.compare_length;
                if let Some(v) = widgets::combo(ui, "compare-length", &format!("{len} jours"), 90.0, &opts, len) {
                    cx.state.compare_length = v;
                    cx.dirty = true;
                }
            });
            ui.add_space(20.0);
            widgets::label(ui, summary, regular(12.0), MUTED);
        }
        Control::LabToolbar { options, selected, selected_name } => {
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing.x = 10.0;
                small_label(ui, "Exercice");
                if let Some(v) = widgets::combo(ui, "lab-exercise", selected_name, 240.0, options, *selected) {
                    cx.state.lab_exercise = Some(v);
                    cx.dirty = true;
                }
                small_label(ui, "Facteur à explorer");
                let opts: Vec<(Factor, String)> = Factor::ALL.iter().map(|f| (f.0, f.1.to_owned())).collect();
                if let Some(v) = widgets::combo(ui, "lab-factor", cx.state.factor.label(), 260.0, &opts, cx.state.factor) {
                    cx.state.factor = v;
                    cx.dirty = true;
                }
            });
        }
        Control::Journal => {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 10.0;
                let w = (ui.available_width() - 290.0).max(180.0);
                if widgets::search(
                    ui,
                    "record-search",
                    &mut cx.state.record_query,
                    "Rechercher un exercice ou une note… (Ctrl+F)",
                    w,
                    cx.focus_search,
                ) {
                    cx.state.record_page = 0;
                    cx.dirty = true;
                }
                let opts: Vec<(RecordSort, String)> = RecordSort::ALL.iter().map(|s| (s.0, s.1.to_owned())).collect();
                if let Some(v) = widgets::combo(ui, "record-sort", cx.state.record_sort.label(), 180.0, &opts, cx.state.record_sort) {
                    cx.state.record_sort = v;
                    cx.dirty = true;
                }
                if widgets::checkbox(ui, cx.state.only_favorites, "Favoris") {
                    cx.state.only_favorites = !cx.state.only_favorites;
                    cx.state.record_page = 0;
                    cx.dirty = true;
                }
            });
        }
        Control::EmptyPeriod { text } => {
            egui::Frame::new()
                .fill(hex(0x141a23))
                .stroke(Stroke::new(1.0, HAIRLINE))
                .corner_radius(CornerRadius::same(12))
                .inner_margin(egui::Margin::same(16))
                .show(ui, |ui| {
                    ui.set_width(ui.available_width());
                    ui.horizontal_wrapped(|ui| {
                        ui.spacing_mut().item_spacing = Vec2::new(16.0, 10.0);
                        widgets::label(ui, text, regular(13.0), TEXT);
                        if widgets::button(ui, "Afficher tout l’historique", Kind::Subtle, true).clicked() {
                            cx.state.period = Period::All;
                            cx.state.record_page = 0;
                            cx.state.set_dates(Some(cx.data), crate::time::now_ms());
                            cx.dirty = true;
                        }
                    });
                });
        }
        Control::Pagination { text, prev, next } => {
            ui.add_space(18.0);
            ui.horizontal(|ui| {
                widgets::label_nowrap(ui, text, regular(12.0), MUTED);
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = 10.0;
                    if widgets::button(ui, "Suivant →", Kind::Subtle, *next).tip("Page suivante du journal").clicked() {
                        cx.state.record_page += 1;
                        cx.dirty = true;
                    }
                    if widgets::button(ui, "← Précédent", Kind::Subtle, *prev).clicked() {
                        cx.state.record_page = cx.state.record_page.saturating_sub(1);
                        cx.dirty = true;
                    }
                });
            });
        }
    }
}

#[cfg(test)]
mod tests {
    use super::{LONG_TEXT, LONG_WORD, glue, measure, value_size};

    use crate::page::Cell;
    use crate::ui::theme::{TEXT, install_fonts, strong};
    use eframe::egui;

    #[test]
    fn un_nom_sans_espace_ne_force_pas_une_colonne_demesuree() {
        let ctx = egui::Context::default();
        let mut out = ctx.run_ui(egui::RawInput::default(), |ui| {
            let (natural, minimal) = measure(ui, &Cell::text("Développécouchéinclinéprisserrée".repeat(5)), false);
            assert!(minimal <= LONG_WORD && natural <= LONG_TEXT, "{natural} / {minimal}");
            let (natural, minimal) = measure(ui, &Cell::text("Squat"), false);
            assert!(natural == minimal && natural < 60.0, "{natural} / {minimal}");
        });
        out.textures_delta.clear(); // aucun rendu ici
    }

    #[test]
    fn un_nombre_reste_sur_la_meme_ligne_que_son_unite() {
        assert_eq!(glue("78,2 kg"), "78,2\u{a0}kg");
        assert_eq!(glue("21 déc."), "21\u{a0}déc.");
        assert_eq!(glue("+7,9 %"), "+7,9\u{a0}%");
        // Un mot long après un nombre reste sécable, comme le texte sans chiffre.
        assert_eq!(glue("12 séances"), "12 séances");
        assert_eq!(glue("Squat barre"), "Squat barre");
        assert_eq!(glue("é 3 é"), "é 3\u{a0}é");
        let ctx = egui::Context::default();
        install_fonts(&ctx);
        let mut out = ctx.run_ui(egui::RawInput::default(), |ui| {
            let (natural, minimal) = measure(ui, &Cell::text("78,2 kg"), false);
            assert_eq!(natural, minimal, "« 78,2 kg » ne se coupe pas");
            // Colonne chiffrée : mesurée dans le semi-gras affiché, et la colonne la plus étroite
            // laisse encore toute la place au texte une fois les marges retirées.
            let (_, minimal) = measure(ui, &Cell::text("78,2 kg"), true);
            let shown = ui.painter().layout_no_wrap(glue("78,2 kg"), strong(12.5), TEXT).size().x;
            let width = crate::page::column_widths(10.0, &[minimal], &[minimal], 2.0 * super::CELL_PAD)[0];
            assert!(width - 2.0 * super::CELL_PAD >= shown, "{width} pour {shown}");
        });
        out.textures_delta.clear();
    }

    #[test]
    fn un_chiffre_trop_large_pour_sa_carte_est_ecrit_plus_petit() {
        let ctx = egui::Context::default();
        install_fonts(&ctx);
        let mut out = ctx.run_ui(egui::RawInput::default(), |ui| {
            // Largeurs tirées des polices installées (Segoe UI sous Windows est plus étroite).
            let at = |size: f32| ui.painter().layout_no_wrap("8 051,9".into(), strong(size), TEXT).size().x - 1.2 * 7.0;
            let roomy = at(34.0) + 2.0;
            assert_eq!(value_size(ui, "8 051,9", 34.0, roomy), 34.0);
            let narrow = at(34.0) * 0.8;
            let size = value_size(ui, "8 051,9", 34.0, narrow);
            assert!((20.0..34.0).contains(&size), "{size}");
            assert!(at(size) <= narrow, "{} > {narrow}", at(size));
        });
        out.textures_delta.clear(); // aucun rendu ici
    }
}
