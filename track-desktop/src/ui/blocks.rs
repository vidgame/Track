//! Affichage des blocs d'une page : cartes, grilles, indicateurs, tableaux et contrôles.

use super::charts;
use super::theme::*;
use super::widgets::{self, Kind};
use crate::analysis::InsightKind;
use crate::data::Dataset;
use crate::page::*;
use eframe::egui::{
    self, Align2, Color32, CornerRadius, Galley, Id, Rect, Sense, Shape, Stroke, StrokeKind, Ui, UiBuilder, Vec2, epaint::RectShape, pos2,
    text::LayoutJob,
};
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

const CARD_PAD: f32 = 22.0;

fn card_shape(rect: Rect, fill: Color32, stroke: Color32, radius: u8) -> Shape {
    Shape::Rect(RectShape::new(rect, CornerRadius::same(radius), fill, Stroke::new(1.0, stroke), StrokeKind::Inside))
}

/// Ligne de colonnes de même hauteur (grilles CSS) ; `pad` est la marge intérieure.
#[allow(clippy::too_many_arguments)]
fn columns<T>(
    ui: &mut Ui,
    id: Id,
    weights: &[f32],
    gap: f32,
    pad: f32,
    items: &[T],
    style: impl Fn(&T) -> (Color32, Color32, u8),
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
    for (bg, x, w, (fill, stroke, radius)) in placed {
        ui.painter().set(bg, card_shape(Rect::from_min_size(pos2(x, top.y), Vec2::new(w, height)), fill, stroke, radius));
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
                ui.add_space(22.0);
            }
            Block::Grid(cols, cards) => {
                let weights: &[f32] = match cols {
                    Cols::Main if cx.narrow => &[1.5, 1.0],
                    Cols::Main => &[1.85, 1.0],
                    Cols::Equal => &[1.0, 1.0],
                };
                columns(ui, id, weights, 18.0, CARD_PAD, cards, |_| (PANEL, BORDER, 10), |ui, c| card_contents(ui, c, cx, id));
                ui.add_space(18.0);
            }
            Block::Card(c) => {
                columns(ui, id, &[1.0], 0.0, CARD_PAD, std::slice::from_ref(c), |_| (PANEL, BORDER, 10), |ui, c| card_contents(ui, c, cx, id));
            }
            Block::Spacer => ui.add_space(20.0),
            Block::SectionTitle(a, b) => {
                ui.add_space(28.0);
                let (rect, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 14.0), Sense::hover());
                ui.painter().text(rect.left_center(), Align2::LEFT_CENTER, spaced(a), regular(10.0), NOTE);
                ui.painter().text(rect.right_center(), Align2::RIGHT_CENTER, spaced(b), regular(10.0), NOTE);
                ui.add_space(15.0);
            }
            Block::Insights(items) => {
                insights(ui, id, items, cx.narrow);
                ui.add_space(22.0);
            }
            Block::Info(text) => {
                ui.add_space(15.0);
                info_box(ui, text);
                ui.add_space(15.0);
            }
            Block::Note(text) => {
                ui.add_space(20.0);
                widgets::label(ui, text, regular(9.0), NOTE);
            }
            Block::Goal(g) => {
                columns(ui, id, &[1.0], 0.0, CARD_PAD, std::slice::from_ref(g), |_| (PANEL, BORDER, 10), goal);
                ui.add_space(16.0);
            }
            Block::Methods(sections) => {
                for (row, pair) in sections.chunks(2).enumerate() {
                    columns(
                        ui,
                        id.with(row),
                        &[1.0, 1.0],
                        18.0,
                        CARD_PAD,
                        pair,
                        |_| (PANEL, BORDER, 10),
                        |ui, (h, p)| {
                            widgets::label(ui, h, strong(13.0), TEXT);
                            ui.add_space(12.0);
                            prose(ui, p);
                        },
                    );
                    ui.add_space(18.0);
                }
            }
            Block::Control(c) => {
                control(ui, c, cx, id);
                ui.add_space(20.0);
            }
        }
    }
}

/// Texte espacé des étiquettes en capitales (`letter-spacing`).
fn spaced(s: &str) -> String {
    s.to_owned()
}

fn metrics(ui: &mut Ui, id: Id, ms: &[Metric], narrow: bool) {
    let style = |m: &Metric| if m.accent { (hex(0x1c2620), hex(0x3c4c32), 10) } else { (PANEL, BORDER, 10) };
    let pad = if narrow { 18.0 } else { 21.0 };
    let gap = if narrow { 12.0 } else { 18.0 };
    // Fond dégradé des indicateurs mis en avant : peint par-dessus le fond uni.
    let top = ui.cursor().min;
    columns(ui, id, &[1.0, 1.0, 1.0, 1.0], gap, pad, ms, style, |ui, m| {
        let w = ui.available_width();
        let (r, _) = ui.allocate_exact_size(Vec2::new(w, 13.0), Sense::hover());
        let label = ui.painter().layout(m.label.clone(), regular(10.0), hex(0xa2acbb), w - 18.0);
        let lh = label.size().y;
        ui.painter().galley(r.min, label, hex(0xa2acbb));
        ui.painter().text(r.right_top(), Align2::RIGHT_TOP, "↗", regular(10.0), hex(0x6c785f));
        if lh > 13.0 {
            ui.add_space(lh - 13.0);
        }
        ui.add_space(15.0);
        let mut job = LayoutJob::default();
        let size = if narrow { 28.0 } else { 32.0 };
        job.append(&m.value, 0.0, egui::TextFormat { font_id: strong(size), color: TEXT, ..Default::default() });
        if !m.unit.is_empty() {
            job.append(
                &m.unit,
                5.0,
                egui::TextFormat { font_id: regular(12.0), color: hex(0x9aab8d), valign: egui::Align::BOTTOM, ..Default::default() },
            );
        }
        job.wrap.max_width = w;
        let g = ui.painter().layout_job(job);
        let (r, _) = ui.allocate_exact_size(g.size(), Sense::hover());
        ui.painter().galley(r.min, g, TEXT);
        ui.add_space(10.0);
        widgets::label(ui, &m.detail, regular(10.0), MUTED);
    });
    let _ = top;
}

fn insights(ui: &mut Ui, id: Id, items: &[InsightCard], narrow: bool) {
    let per_row = if narrow { 2 } else { 3 };
    for (row, chunk) in items.chunks(per_row).enumerate() {
        if row > 0 {
            ui.add_space(18.0);
        }
        let mut weights = vec![1.0; per_row];
        weights.truncate(per_row);
        // Une ligne incomplète garde la largeur des colonnes.
        let width = ui.available_width();
        let col = (width - 18.0 * (per_row as f32 - 1.0)) / per_row as f32;
        let used = col * chunk.len() as f32 + 18.0 * (chunk.len() as f32 - 1.0);
        let rect = Rect::from_min_size(ui.cursor().min, Vec2::new(used, 1.0));
        ui.scope_builder(UiBuilder::new().max_rect(rect.with_max_y(rect.top() + 100_000.0)), |ui| {
            columns(
                ui,
                id.with(row),
                &vec![1.0; chunk.len()],
                18.0,
                20.0,
                chunk,
                |_| (hex(0x11161d), BORDER, 9),
                |ui, i| {
                    let color = match i.kind {
                        Some(InsightKind::Good) => LIME,
                        Some(InsightKind::Attention) => ORANGE,
                        _ => CYAN,
                    };
                    widgets::label(ui, &i.label, regular(10.0), color);
                    ui.add_space(14.0);
                    widgets::label(ui, &i.title, strong(12.0), TEXT);
                    ui.add_space(10.0);
                    text_block(ui, &i.text, 10.0, MUTED, 1.8);
                },
            );
        });
    }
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
    text_block(ui, text, 12.0, MUTED, 1.9);
}

pub fn info_box(ui: &mut Ui, text: &str) {
    egui::Frame::new()
        .fill(hex(0x1b222d))
        .stroke(Stroke::new(1.0, BORDER))
        .corner_radius(CornerRadius::same(7))
        .inner_margin(egui::Margin::same(14))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            text_block(ui, text, 11.0, hex(0xa4b1c4), 1.8);
        });
}

fn goal(ui: &mut Ui, g: &GoalCard) {
    ui.horizontal_top(|ui| {
        let w = ui.available_width();
        ui.vertical(|ui| {
            ui.set_width(w - 170.0);
            widgets::label(ui, &g.name, strong(14.0), TEXT);
            ui.add_space(8.0);
            widgets::label(ui, &g.detail, regular(11.0), MUTED);
        });
        ui.with_layout(egui::Layout::right_to_left(egui::Align::Min), |ui| widgets::pill(ui, &g.pill, g.achieved));
    });
    if let Some((p, note)) = &g.progress {
        ui.add_space(15.0);
        charts::progress(ui, (*p / 100.0) as f32);
        ui.add_space(14.0);
        widgets::label(ui, note.trim_end(), regular(9.0), NOTE);
    }
}

fn card_contents(ui: &mut Ui, c: &Card, cx: &mut Cx, id: Id) {
    if !c.title.is_empty() || c.extra.is_some() {
        let width = ui.available_width();
        ui.horizontal_top(|ui| {
            let extra_w = match &c.extra {
                Some(HeadExtra::Control(_)) => 190.0,
                Some(_) => 160.0,
                None => 0.0,
            };
            ui.vertical(|ui| {
                ui.set_width((width - extra_w - 12.0).max(120.0));
                if !c.title.is_empty() {
                    widgets::label(ui, &c.title, strong(14.0), TEXT);
                    ui.add_space(7.0);
                }
                if !c.subtitle.is_empty() {
                    text_block(ui, &c.subtitle, 10.0, MUTED, 1.6);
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
            Item::Line(l) => charts::line(ui, l, iid),
            Item::Scatter(s) => charts::scatter(ui, s),
            Item::Empty(t) => charts::empty(ui, t),
            Item::Bars(b) => charts::bars(ui, b),
            Item::Calendar(cal) => charts::calendar(ui, cal, iid),
            Item::Heat(h) => charts::heat(ui, h),
            Item::Table(t) => table(ui, t, cx, iid),
            Item::Compare(t) => compare(ui, t),
            Item::Prose(t) => prose(ui, t),
            Item::Muted(t) => {
                widgets::label(ui, t, regular(12.0), MUTED);
            }
            Item::Note(t) => {
                ui.add_space(20.0);
                text_block(ui, t, 9.0, NOTE, 1.7);
            }
            Item::Caption(a, b) => {
                ui.add_space(14.0);
                let (r, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 12.0), Sense::hover());
                ui.painter().text(r.left_center(), Align2::LEFT_CENTER, a, regular(9.0), hex(0x717e92));
                ui.painter().text(r.right_center(), Align2::RIGHT_CENTER, b, regular(9.0), hex(0x717e92));
            }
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
                let (r, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 40.0), Sense::hover());
                ui.painter().text(r.left_center(), Align2::LEFT_CENTER, a, regular(11.0), MUTED);
                ui.painter().text(r.right_center(), Align2::RIGHT_CENTER, b, strong(11.0), TEXT);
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
    if c.star { format!("★ {}", c.text) } else { c.text.clone() }
}

/// Texte d'une cellule ; l'étoile des favoris est verte, les liens prennent la couleur de survol.
fn cell_galley(ui: &Ui, c: &Cell, width: f32) -> Arc<Galley> {
    let mut job = LayoutJob::default();
    let font = cell_font(c);
    if c.star {
        job.append("★ ", 0.0, egui::TextFormat { font_id: font.clone(), color: LIME, ..Default::default() });
    }
    let color = if c.link.is_some() { Color32::PLACEHOLDER } else { cell_color(c) };
    job.append(&c.text, 0.0, egui::TextFormat { font_id: font, color, ..Default::default() });
    job.wrap.max_width = width;
    ui.painter().layout_job(job)
}

fn cell_font(c: &Cell) -> egui::FontId {
    if c.strong {
        strong(11.0)
    } else if c.delta {
        regular(10.0)
    } else {
        regular(11.0)
    }
}

/// Largeurs naturelle (sans retour à la ligne) et minimale (mot le plus long) d'une cellule.
fn measure(ui: &Ui, c: &Cell) -> (f32, f32) {
    if c.spark.is_some() {
        return (110.0, 110.0);
    }
    let font = cell_font(c);
    let text = cell_text(c);
    let rank = c.rank.as_ref().map_or(0.0, |r| ui.painter().layout_no_wrap(r.clone(), regular(10.0), MUTED).size().x + 12.0);
    let full = ui.painter().layout_no_wrap(text.clone(), font.clone(), TEXT).size().x + rank;
    let word = text.split_whitespace().map(|w| ui.painter().layout_no_wrap(w.to_owned(), font.clone(), TEXT).size().x).fold(0.0, f32::max) + rank;
    let (sf, sw) = c.small.as_ref().map_or((0.0, 0.0), |s| {
        let f = ui.painter().layout_no_wrap(s.clone(), regular(9.0), MUTED).size().x;
        let w = s.split_whitespace().map(|w| ui.painter().layout_no_wrap(w.to_owned(), regular(9.0), MUTED).size().x).fold(0.0, f32::max);
        (f, w)
    });
    let mut max = full.max(sf);
    // Notes longues : 250 px au plus (`.record-note`).
    if c.star || (c.tone == Tone::Normal && c.small.is_none() && c.link.is_none() && text.len() > 40) {
        max = max.min(250.0);
    }
    (max.max(word.max(sw)), word.max(sw))
}

pub fn column_widths(avail: f32, natural: &[f32], minimal: &[f32]) -> Vec<f32> {
    let pad = 24.0;
    let max: Vec<f32> = natural.iter().map(|w| w + pad).collect();
    let min: Vec<f32> = minimal.iter().map(|w| w + pad).collect();
    let (smax, smin): (f32, f32) = (max.iter().sum(), min.iter().sum());
    if smax <= avail {
        let extra = avail - smax;
        max.iter().map(|w| w + extra * w / smax).collect()
    } else if smin >= avail {
        min
    } else {
        let k = (avail - smin) / (smax - smin);
        min.iter().zip(&max).map(|(a, b)| a + (b - a) * k).collect()
    }
}

pub fn table(ui: &mut Ui, t: &Table, cx: &mut Cx, id: Id) {
    let cols = t.headers.len();
    let mut natural = vec![0.0f32; cols];
    let mut minimal = vec![0.0f32; cols];
    for (i, h) in t.headers.iter().enumerate() {
        let w = ui.painter().layout_no_wrap(h.clone(), regular(9.0), NOTE).size().x + 8.0;
        natural[i] = w;
        minimal[i] = w;
    }
    for row in &t.rows {
        for (i, c) in row.iter().enumerate().take(cols) {
            let (n, m) = measure(ui, c);
            natural[i] = natural[i].max(n);
            minimal[i] = minimal[i].max(m);
        }
    }
    let avail = ui.available_width();
    let widths = column_widths(avail, &natural, &minimal);
    let total: f32 = widths.iter().sum();
    let mut draw = |ui: &mut Ui| draw_table(ui, t, cx, id, &widths, total.max(avail));
    if total > avail + 1.0 {
        egui::ScrollArea::horizontal().id_salt(id).show(ui, |ui| draw(ui));
    } else {
        draw(ui);
    }
}

fn draw_table(ui: &mut Ui, t: &Table, cx: &mut Cx, id: Id, widths: &[f32], total: f32) {
    let header_h = 24.0;
    let (hr, _) = ui.allocate_exact_size(Vec2::new(total, header_h), Sense::hover());
    let mut x = hr.left();
    for (i, h) in t.headers.iter().enumerate() {
        ui.painter().text(pos2(x + 12.0, hr.top()), Align2::LEFT_TOP, h, regular(9.0), NOTE);
        x += widths[i];
    }
    ui.painter().line_segment([hr.left_bottom(), hr.right_bottom()], Stroke::new(1.0, BORDER));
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
                let w = widths[i] - 24.0;
                let rank = c.rank.as_ref().map(|r| ui.painter().layout_no_wrap(r.clone(), regular(10.0), hex(0x647187)));
                let rank_w = rank.as_ref().map_or(0.0, |g| g.size().x + 12.0);
                let main = cell_galley(ui, c, (w - rank_w).max(10.0));
                let small = c.small.as_ref().map(|s| ui.painter().layout(s.clone(), regular(9.0), MUTED, w.max(10.0)));
                let height = main.size().y + small.as_ref().map_or(0.0, |g| g.size().y + 4.0);
                Some(LaidCell { main, small, rank, height })
            })
            .collect();
        let content_h =
            laid.iter().flatten().map(|c| c.height).fold(0.0, f32::max).max(if row.iter().any(|c| c.spark.is_some()) { 30.0 } else { 0.0 });
        let row_h = content_h + 30.0;
        let (rr, resp) = ui.allocate_exact_size(Vec2::new(total, row_h), Sense::hover());
        if !ui.is_rect_visible(rr) {
            continue;
        }
        if resp.hovered() {
            ui.painter().rect_filled(rr, CornerRadius::ZERO, Color32::from_white_alpha(3));
        }
        let mut x = rr.left();
        for (i, c) in row.iter().enumerate().take(widths.len()) {
            let cell_rect = Rect::from_min_size(pos2(x + 12.0, rr.top() + 15.0), Vec2::new(widths[i] - 24.0, content_h));
            x += widths[i];
            if let Some(s) = &c.spark {
                let r = Rect::from_min_size(pos2(cell_rect.left(), rr.center().y - 15.0), Vec2::new(110.0, 30.0));
                ui.scope_builder(UiBuilder::new().max_rect(r), |ui| charts::spark(ui, s));
                continue;
            }
            let Some(l) = &laid[i] else { continue };
            // Cellules d'une seule ligne centrées verticalement.
            let mut pos = pos2(cell_rect.left(), rr.center().y - l.height / 2.0);
            if let Some(rank) = &l.rank {
                let rw = rank.size().x;
                ui.painter().galley(pos2(pos.x, pos.y + (l.main.size().y - rank.size().y) / 2.0), rank.clone(), MUTED);
                pos.x += rw + 12.0;
            }
            let main_rect = Rect::from_min_size(pos, l.main.size());
            let mut color = cell_color(c);
            if let Some(ex) = c.link {
                let resp = ui
                    .interact(main_rect.union(Rect::from_min_size(pos, Vec2::new(l.main.size().x, l.height))), id.with((ri, i)), Sense::click())
                    .on_hover_cursor(egui::CursorIcon::PointingHand);
                if resp.hovered() {
                    color = LIME;
                }
                if resp.clicked() {
                    cx.open_exercise(ex);
                }
            }
            ui.painter().galley(pos, l.main.clone(), color);
            if let Some(s) = &l.small {
                ui.painter().galley(pos2(cell_rect.left(), pos.y + l.main.size().y + 4.0), s.clone(), MUTED);
            }
        }
        if ri + 1 < n {
            ui.painter().line_segment([rr.left_bottom(), rr.right_bottom()], Stroke::new(1.0, ROW_LINE));
        }
    }
}

fn compare(ui: &mut Ui, t: &Table) {
    let width = ui.available_width();
    let unit = width / 5.0;
    let widths = [unit * 2.0, unit, unit, unit];
    let line = |ui: &mut Ui, cells: Vec<(String, egui::FontId, Color32)>| {
        let laid: Vec<_> = cells.into_iter().enumerate().map(|(i, (s, f, c))| (ui.painter().layout(s, f, c, widths[i] - 20.0), c)).collect();
        let h = laid.iter().map(|g| g.0.size().y).fold(0.0, f32::max) + 34.0;
        let (r, _) = ui.allocate_exact_size(Vec2::new(width, h), Sense::hover());
        let mut x = r.left();
        for (i, (g, c)) in laid.into_iter().enumerate() {
            ui.painter().galley(pos2(x + 10.0, r.center().y - g.size().y / 2.0), g, c);
            x += widths[i];
        }
        ui.painter().line_segment([r.left_bottom(), r.right_bottom()], Stroke::new(1.0, BORDER));
    };
    line(ui, t.headers.iter().map(|h| (h.clone(), regular(10.0), MUTED)).collect());
    for row in &t.rows {
        line(
            ui,
            row.iter()
                .map(|c| {
                    (c.text.clone(), if c.delta { regular(10.0) } else { regular(12.0) }, if c.tone == Tone::Normal { TEXT } else { cell_color(c) })
                })
                .collect(),
        );
    }
}

fn sessions(ui: &mut Ui, rows: &[SessionRow], cx: &mut Cx, id: Id) {
    for (i, s) in rows.iter().enumerate() {
        let open_id = id.with(("open", i, s.date.as_str(), s.time.as_str()));
        let open: bool = ui.data(|d| d.get_temp(open_id).unwrap_or(false));
        ui.add_space(10.0);
        let frame = egui::Frame::new().fill(hex(0x10151c)).corner_radius(CornerRadius::same(8)).inner_margin(egui::Margin::same(16));
        frame.show(ui, |ui| {
            ui.set_width(ui.available_width());
            let width = ui.available_width();
            let (r, resp) = ui.allocate_exact_size(Vec2::new(width, 18.0), Sense::click());
            let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
            let mut job = LayoutJob::default();
            job.append(if open { "▾ " } else { "▸ " }, 0.0, egui::TextFormat { font_id: regular(11.0), color: MUTED, ..Default::default() });
            job.append(&s.date, 0.0, egui::TextFormat { font_id: regular(12.0), color: TEXT, ..Default::default() });
            job.append(&s.time, 0.0, egui::TextFormat { font_id: regular(12.0), color: MUTED, ..Default::default() });
            let left = ui.painter().layout_job(job);
            ui.painter().galley(pos2(r.left(), r.center().y - left.size().y / 2.0), left, TEXT);
            let mut job = LayoutJob::default();
            job.append(&s.sets, 0.0, egui::TextFormat { font_id: regular(12.0), color: TEXT, ..Default::default() });
            job.append(&s.exercises, 0.0, egui::TextFormat { font_id: regular(12.0), color: MUTED, ..Default::default() });
            let right = ui.painter().layout_job(job);
            ui.painter().galley(pos2(r.right() - right.size().x, r.center().y - right.size().y / 2.0), right, TEXT);
            if resp.clicked() {
                ui.data_mut(|d| d.insert_temp(open_id, !open));
            }
            if open {
                ui.add_space(12.0);
                prose(ui, &s.names);
                ui.add_space(20.0);
                let t = record_table(cx.data, &s.records, true);
                table(ui, &t, cx, open_id.with("table"));
            }
        });
    }
}

// ── Contrôles ─────────────────────────────────────────────────────────────────────────────────

fn small_label(ui: &mut Ui, text: &str) {
    widgets::label_nowrap(ui, text, regular(11.0), MUTED);
}

pub fn control(ui: &mut Ui, c: &Control, cx: &mut Cx, _id: Id) {
    match c {
        Control::ExerciseToolbar { options, selected, selected_name } => {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 10.0;
                small_label(ui, "Rechercher");
                let w = (ui.available_width() - 280.0).max(180.0);
                if widgets::search(ui, "exercise-search", &mut cx.state.query, "Nom d’un exercice…", w) {
                    cx.dirty = true;
                }
                if let Some(v) = widgets::combo(ui, "exercise-select", selected_name, 250.0, options, *selected) {
                    cx.state.exercise = Some(v);
                    cx.dirty = true;
                }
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
                widgets::label_nowrap(ui, "Regroupement estimé à partir des horaires des séries filtrées.", regular(10.0), MUTED);
            });
        }
        Control::Compare { summary } => {
            ui.horizontal_wrapped(|ui| {
                ui.spacing_mut().item_spacing.x = 8.0;
                small_label(ui, "A commence le");
                if let Some(d) = widgets::date_field(ui, "compare-a", cx.state.compare_a.unwrap_or(cx.state.to), 120.0) {
                    cx.state.compare_a = Some(d);
                    cx.dirty = true;
                }
                ui.add_space(12.0);
                small_label(ui, "B commence le");
                if let Some(d) = widgets::date_field(ui, "compare-b", cx.state.compare_b.unwrap_or(cx.state.to), 120.0) {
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
            widgets::label(ui, summary, regular(10.0), MUTED);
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
                if widgets::search(ui, "record-search", &mut cx.state.record_query, "Rechercher un exercice ou une note…", w) {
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
        Control::Pagination { text, prev, next } => {
            ui.add_space(18.0);
            ui.horizontal(|ui| {
                widgets::label_nowrap(ui, text, regular(10.0), MUTED);
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    ui.spacing_mut().item_spacing.x = 10.0;
                    if widgets::button(ui, "Suivant →", Kind::Subtle, *next).clicked() {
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
