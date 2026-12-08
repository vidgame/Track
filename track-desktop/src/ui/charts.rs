//! Graphiques : courbes, nuages de points, barres, calendrier et grille horaire, avec infobulles.
//! Mêmes proportions que les SVG de la version Electron (le dessin suit la largeur de la carte).

use super::theme::*;
use super::widgets::fade;
use crate::page::{Bar, COLORS, Calendar, LineChart, Scatter, Spark, WEEKDAYS, WEEKDAYS_LONG};
use eframe::egui::{self, Align2, Color32, CornerRadius, Id, Mesh, Pos2, Rect, Sense, Shape, Stroke, Ui, Vec2, epaint::Vertex, pos2};

/// Repère d'un graphique : coordonnées du `viewBox` → écran.
struct Frame {
    origin: Pos2,
    scale: f32,
}

impl Frame {
    fn at(&self, x: f32, y: f32) -> Pos2 {
        self.origin + Vec2::new(x, y) * self.scale
    }
}

fn dashed(painter: &egui::Painter, a: Pos2, b: Pos2, scale: f32) {
    painter.extend(Shape::dashed_line(&[a, b], Stroke::new(scale.max(0.6), GRID_LINE), 3.0 * scale, 5.0 * scale));
}

/// Point le plus proche du pointeur (dans un rayon donné).
fn nearest(points: impl Iterator<Item = (usize, Pos2)>, pointer: Option<Pos2>, radius: f32) -> Option<(usize, Pos2)> {
    let pointer = pointer?;
    points.map(|(i, p)| (i, p, p.distance_sq(pointer))).filter(|x| x.2 <= radius * radius).min_by(|a, b| a.2.total_cmp(&b.2)).map(|(i, p, _)| (i, p))
}

pub fn empty(ui: &mut Ui, text: &str) {
    let (rect, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 180.0), Sense::hover());
    ui.painter().text(rect.center(), Align2::CENTER_CENTER, text, regular(12.0), MUTED);
}

pub fn line(ui: &mut Ui, c: &LineChart, id: Id) {
    let (w, h, l, r, top, bottom) = (720.0f32, c.height, 48.0f32, 12.0f32, 16.0f32, 32.0f32);
    let width = ui.available_width().max(200.0);
    let scale = width / w;
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(width, h * scale), Sense::hover());
    if !ui.is_rect_visible(rect) {
        return;
    }
    let f = Frame { origin: rect.min, scale };
    let span_x = (c.xmax - c.xmin) as f32;
    let span_y = (c.ymax - c.ymin) as f32;
    let x = |v: f64| l + ((v - c.xmin) as f32 / span_x) * (w - l - r);
    let y = |v: f64| h - bottom - ((v - c.ymin) as f32 / span_y) * (h - top - bottom);
    let painter = ui.painter_at(rect.expand(6.0));
    let font = regular(10.0 * scale);
    for (v, label) in &c.y_ticks {
        let yy = y(*v);
        dashed(&painter, f.at(l, yy), f.at(w - r, yy), scale);
        painter.text(f.at(l - 10.0, yy), Align2::RIGHT_CENTER, label, font.clone(), CHART_TEXT);
    }
    let color = hex(c.color);
    let pts: Vec<Pos2> = c.points.iter().map(|p| f.at(x(p.x), y(p.y))).collect();
    // Remplissage dégradé sous la courbe.
    let base = f.at(0.0, h - bottom).y;
    let top_y = pts.iter().map(|p| p.y).fold(base, f32::min);
    let alpha = |py: f32| if base - top_y > 0.0 { 0.12 * (base - py) / (base - top_y) } else { 0.0 };
    let mut mesh = Mesh::default();
    for (i, p) in pts.iter().enumerate() {
        mesh.vertices.push(Vertex { pos: *p, uv: egui::epaint::WHITE_UV, color: fade(color, alpha(p.y)) });
        mesh.vertices.push(Vertex { pos: pos2(p.x, base), uv: egui::epaint::WHITE_UV, color: Color32::TRANSPARENT });
        if i > 0 {
            let k = (i as u32) * 2;
            mesh.add_triangle(k - 2, k - 1, k);
            mesh.add_triangle(k - 1, k + 1, k);
        }
    }
    painter.add(Shape::mesh(mesh));
    if pts.len() > 1 {
        painter.add(Shape::line(pts.clone(), Stroke::new(2.0 * scale, color)));
    }
    let radius = c.marker_radius() * scale;
    let ring = Stroke::new(1.5 * scale, PANEL);
    for p in &pts {
        painter.circle(*p, radius, color, ring);
    }
    for (i, (v, label)) in c.x_ticks.iter().enumerate() {
        let align = match i {
            0 => Align2::LEFT_BOTTOM,
            2 => Align2::RIGHT_BOTTOM,
            _ => Align2::CENTER_BOTTOM,
        };
        painter.text(f.at(x(*v), h - 2.0), align, label, font.clone(), CHART_TEXT);
    }
    if let Some((i, p)) = nearest(pts.iter().copied().enumerate(), resp.hover_pos(), (8.0f32).max(radius + 4.0)) {
        painter.circle(p, radius + 2.5, color, Stroke::new(2.0, TEXT));
        let text = c.tooltip(&c.points[i]);
        resp.on_hover_text_at_pointer(text);
    }
    let _ = id;
}

pub fn scatter(ui: &mut Ui, s: &Scatter) {
    let (w, h, l, r, t, b) = (720.0f32, 265.0f32, 52.0f32, 18.0f32, 18.0f32, 42.0f32);
    let width = ui.available_width().max(200.0);
    let scale = width / w;
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(width, h * scale), Sense::hover());
    if !ui.is_rect_visible(rect) {
        return;
    }
    let f = Frame { origin: rect.min, scale };
    let x = |v: f64| l + ((v - s.xmin) / (s.xmax - s.xmin)) as f32 * (w - l - r);
    let y = |v: f64| h - b - ((v - s.ymin) / (s.ymax - s.ymin)) as f32 * (h - t - b);
    let painter = ui.painter_at(rect.expand(6.0));
    let font = regular(10.0 * scale);
    for i in 0..4 {
        let (yv, ylabel) = &s.y_ticks[i];
        let (xv, xlabel) = &s.x_ticks[i];
        let yy = y(*yv);
        dashed(&painter, f.at(l, yy), f.at(w - r, yy), scale);
        painter.text(f.at(l - 10.0, yy), Align2::RIGHT_CENTER, ylabel, font.clone(), CHART_TEXT);
        painter.text(f.at(x(*xv), h - 22.0), Align2::CENTER_BOTTOM, xlabel, font.clone(), CHART_TEXT);
    }
    let n = s.points.len() as f32;
    let pts: Vec<Pos2> = s.points.iter().map(|p| f.at(x(p.x), y(p.y))).collect();
    for (i, p) in pts.iter().enumerate() {
        painter.circle_filled(*p, 5.0 * scale, fade(hex(COLORS[0]), 0.25 + 0.7 * i as f32 / n));
    }
    painter.text(f.at(w / 2.0, h - 2.0), Align2::CENTER_BOTTOM, s.x_unit, font, CHART_TEXT);
    if let Some((i, p)) = nearest(pts.iter().copied().enumerate(), resp.hover_pos(), 9.0) {
        painter.circle_stroke(p, 5.0 * scale + 2.0, Stroke::new(1.5, TEXT));
        resp.on_hover_text_at_pointer(s.tooltip(&s.points[i]));
    }
}

/// Mini-courbe d'un exercice (110 × 30).
pub fn spark(ui: &mut Ui, s: &Spark) {
    let (rect, _) = ui.allocate_exact_size(Vec2::new(110.0, 30.0), Sense::hover());
    let min = s.values.iter().copied().fold(f64::INFINITY, f64::min);
    let max = s.values.iter().copied().fold(f64::NEG_INFINITY, f64::max);
    let range = if max - min == 0.0 { 1.0 } else { max - min };
    let n = (s.values.len() - 1) as f32;
    let pts: Vec<Pos2> = s
        .values
        .iter()
        .enumerate()
        .map(|(i, v)| rect.min + Vec2::new(i as f32 / n * 104.0 + 3.0, 26.0 - ((v - min) / range) as f32 * 22.0))
        .collect();
    let color = hex(if s.up { COLORS[0] } else { COLORS[3] });
    ui.painter().add(Shape::line(pts, Stroke::new(1.7, color)));
}

pub fn bars(ui: &mut Ui, rows: &[Bar]) {
    for (i, row) in rows.iter().enumerate() {
        let width = ui.available_width();
        let (rect, _) = ui.allocate_exact_size(Vec2::new(width, 18.0), Sense::hover());
        let p = ui.painter();
        p.text(rect.left_top(), Align2::LEFT_TOP, &row.name, regular(11.0), TEXT);
        p.text(rect.right_top() + Vec2::new(0.0, 1.0), Align2::RIGHT_TOP, &row.value, regular(10.0), MUTED);
        let (track, _) = ui.allocate_exact_size(Vec2::new(width, 5.0), Sense::hover());
        ui.painter().rect_filled(track, CornerRadius::same(3), TRACK);
        let mut fill = track;
        fill.set_width((track.width() * row.frac.clamp(0.0, 1.0)).max(if row.frac > 0.0 { 2.0 } else { 0.0 }));
        ui.painter().rect_filled(fill, CornerRadius::same(3), hex(row.color));
        if i + 1 < rows.len() {
            ui.add_space(19.0 - ui.spacing().item_spacing.y);
        }
    }
}

const LEVELS: [Color32; 5] = [hex(0x222936), hex(0x395031), hex(0x64834d), hex(0x8ab45f), LIME];

pub fn calendar(ui: &mut Ui, c: &Calendar, id: Id) {
    let width = ui.available_width();
    let (row, _) = ui.allocate_exact_size(Vec2::new(width, 14.0), Sense::hover());
    ui.painter().text(row.left_top(), Align2::LEFT_TOP, &c.from_label, regular(9.0), MUTED);
    ui.painter().text(row.right_top(), Align2::RIGHT_TOP, &c.to_label, regular(9.0), MUTED);
    ui.add_space(4.0);
    let weeks = c.weeks();
    let grid_w = weeks as f32 * 15.0 - 4.0;
    let draw = |ui: &mut Ui| {
        let (rect, resp) = ui.allocate_exact_size(Vec2::new(grid_w, 7.0 * 15.0 - 4.0 + 15.0), Sense::hover());
        let p = ui.painter();
        let mut hovered = None;
        for w in 0..weeks {
            for d in 0..7 {
                let i = w * 7 + d;
                let day = c.start + i as i32;
                if day > c.to {
                    continue;
                }
                let r = Rect::from_min_size(rect.min + Vec2::new(w as f32 * 15.0, 5.0 + d as f32 * 15.0), Vec2::splat(11.0));
                p.rect_filled(r, CornerRadius::same(2), LEVELS[Calendar::level(c.counts[i]) as usize]);
                if resp.hover_pos().is_some_and(|pos| r.expand(2.0).contains(pos)) {
                    hovered = Some((i, r));
                }
            }
        }
        if let Some((i, r)) = hovered {
            p.rect_stroke(r, CornerRadius::same(2), Stroke::new(1.0, TEXT), egui::StrokeKind::Outside);
            resp.on_hover_text_at_pointer(c.tooltip(i));
        }
    };
    if grid_w > width {
        egui::ScrollArea::horizontal().id_salt(id).show(ui, draw);
    } else {
        draw(ui);
    }
    let (cap, _) = ui.allocate_exact_size(Vec2::new(width, 20.0), Sense::hover());
    let p = ui.painter();
    p.text(cap.left_bottom(), Align2::LEFT_BOTTOM, &c.caption, regular(9.0), hex(0x717e92));
    // Légende : « Moins ▪ ▪ ▪ ▪ Plus » avec les couleurs des niveaux.
    let plus = p.layout_no_wrap("Plus".into(), regular(9.0), hex(0x717e92));
    let mut xr = cap.right() - plus.size().x;
    p.galley(pos2(xr, cap.bottom() - plus.size().y), plus, hex(0x717e92));
    for level in (1..=4).rev() {
        xr -= 13.0;
        p.rect_filled(Rect::from_min_size(pos2(xr, cap.bottom() - 10.0), Vec2::splat(9.0)), CornerRadius::same(2), LEVELS[level]);
    }
    p.text(pos2(xr - 5.0, cap.bottom()), Align2::RIGHT_BOTTOM, "Moins", regular(9.0), hex(0x717e92));
}

pub fn heat(ui: &mut Ui, slots: &[[u32; 24]; 7]) {
    let width = ui.available_width();
    let gap = 4.0;
    let cell = ((width - 35.0 - 24.0 * gap) / 24.0).max(3.0);
    let height = 14.0 + 7.0 * (cell + gap);
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(width, height), Sense::hover());
    let p = ui.painter();
    let max = slots.iter().flatten().copied().max().unwrap_or(0).max(1) as f32;
    let col = |h: usize| rect.left() + 35.0 + gap + h as f32 * (cell + gap);
    for h in (0..24).step_by(3) {
        p.text(pos2(col(h), rect.top()), Align2::LEFT_TOP, format!("{h}h"), regular(8.0), MUTED);
    }
    let mut hovered = None;
    for (d, hours) in slots.iter().enumerate() {
        let top = rect.top() + 14.0 + d as f32 * (cell + gap);
        p.text(pos2(rect.left(), top + cell / 2.0), Align2::LEFT_CENTER, WEEKDAYS[d], regular(8.0), MUTED);
        for (h, &n) in hours.iter().enumerate() {
            let r = Rect::from_min_size(pos2(col(h), top), Vec2::splat(cell));
            let fill =
                if n > 0 { Color32::from_rgba_unmultiplied(184, 237, 128, ((0.15 + 0.85 * n as f32 / max) * 255.0) as u8) } else { hex(0x242b35) };
            p.rect_filled(r, CornerRadius::same(3), fill);
            if resp.hover_pos().is_some_and(|pos| r.contains(pos)) {
                hovered = Some((d, h, n, r));
            }
        }
    }
    if let Some((d, h, n, r)) = hovered {
        p.rect_stroke(r, CornerRadius::same(3), Stroke::new(1.0, TEXT), egui::StrokeKind::Outside);
        resp.on_hover_text_at_pointer(format!("{} {h} h : {n} séances estimées", WEEKDAYS_LONG[d]));
    }
}

/// Barre de progression d'un objectif.
pub fn progress(ui: &mut Ui, frac: f32) {
    let (track, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 5.0), Sense::hover());
    ui.painter().rect_filled(track, CornerRadius::same(3), TRACK);
    let mut fill = track;
    fill.set_width(track.width() * frac.clamp(0.0, 1.0));
    ui.painter().rect_filled(fill, CornerRadius::same(3), LIME);
}
