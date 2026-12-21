//! Graphiques : courbes, nuages de points, barres, calendrier et grille horaire, avec infobulles.
//! Mêmes proportions que les SVG de la version Electron (le dessin suit la largeur de la carte).

use super::theme::*;
use super::widgets::fade;
use crate::page::{Bar, COLORS, Calendar, LineChart, Scatter, Spark, WEEKDAYS, WEEKDAYS_LONG, heat_summary};
use eframe::egui::{self, Align2, Color32, CornerRadius, Id, Mesh, Pos2, Rect, Sense, Shape, Stroke, Ui, Vec2, epaint::Vertex, pos2};

/// Point le plus proche du pointeur (dans un rayon donné).
fn nearest(points: impl Iterator<Item = (usize, Pos2)>, pointer: Option<Pos2>, radius: f32) -> Option<(usize, Pos2)> {
    let pointer = pointer?;
    points.map(|(i, p)| (i, p, p.distance_sq(pointer))).filter(|x| x.2 <= radius * radius).min_by(|a, b| a.2.total_cmp(&b.2)).map(|(i, p, _)| (i, p))
}

pub fn empty(ui: &mut Ui, text: &str) {
    let (rect, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 180.0), Sense::hover());
    ui.painter().text(rect.center(), Align2::CENTER_CENTER, text, regular(12.0), MUTED);
}

/// Zone de tracé : marges en pixels, hauteur bornée pour rester lisible sur grand écran.
fn plot_area(ui: &mut Ui, base_height: f32, left: f32, bottom: f32) -> (Rect, Rect, egui::Response) {
    let width = ui.available_width().max(200.0);
    let height = (base_height * (width / 720.0)).clamp(base_height * 0.85, base_height * 1.25);
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(width, height), Sense::hover());
    let plot = Rect::from_min_max(pos2(rect.left() + left, rect.top() + 10.0), pos2(rect.right() - 8.0, rect.bottom() - bottom));
    (rect, plot, resp)
}

fn grid_line(painter: &egui::Painter, plot: Rect, y: f32) {
    painter.line_segment([pos2(plot.left(), y), pos2(plot.right(), y)], Stroke::new(1.0, GRID_LINE));
}

/// Un graphique, pour les lecteurs d'écran (AccessKit) : une image décrite par son résumé.
/// Le résumé n'est calculé que si un lecteur d'écran (ou un événement d'accessibilité) le demande.
fn describe(resp: &egui::Response, summary: impl Fn() -> String) {
    resp.widget_info(|| egui::WidgetInfo::labeled(egui::Role::Image, true, summary()));
}

/// Point mis en valeur : halo, anneau sombre et cœur coloré.
fn highlight(painter: &egui::Painter, p: Pos2, color: Color32, r: f32) {
    painter.circle_filled(p, r + 7.0, fade(color, 0.16));
    painter.circle(p, r, color, Stroke::new(2.5, BG));
}

pub fn line(ui: &mut Ui, c: &LineChart) {
    let (rect, plot, resp) = plot_area(ui, c.height, 54.0, 30.0);
    describe(&resp, || c.summary());
    if !ui.is_rect_visible(rect) {
        return;
    }
    let span_x = (c.xmax - c.xmin) as f32;
    let span_y = (c.ymax - c.ymin) as f32;
    let x = |v: f64| plot.left() + ((v - c.xmin) as f32 / span_x) * plot.width();
    let y = |v: f64| plot.bottom() - ((v - c.ymin) as f32 / span_y) * plot.height();
    let painter = ui.painter_at(rect.expand(8.0));
    let font = regular(11.0);
    for (v, label) in &c.y_ticks {
        let yy = y(*v);
        grid_line(&painter, plot, yy);
        painter.text(pos2(plot.left() - 12.0, yy), Align2::RIGHT_CENTER, label, font.clone(), CHART_TEXT);
    }
    let color = hex(c.color);
    let pts: Vec<Pos2> = c.points.iter().map(|p| pos2(x(p.x), y(p.y))).collect();
    // Remplissage dégradé sous la courbe : intense près du tracé, nul sur l'axe.
    let base = plot.bottom();
    let top_y = pts.iter().map(|p| p.y).fold(base, f32::min);
    let alpha = |py: f32| if base - top_y > 0.0 { 0.26 * ((base - py) / (base - top_y)).powf(1.3) } else { 0.0 };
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
        // Trait lumineux : un voile large sous la ligne nette. Une dernière semaine incomplète
        // est reliée en pointillés.
        let solid = if c.partial_last { &pts[..pts.len() - 1] } else { &pts[..] };
        if solid.len() > 1 {
            painter.add(Shape::line(solid.to_vec(), Stroke::new(6.0, fade(color, 0.12))));
            painter.add(Shape::line(solid.to_vec(), Stroke::new(2.4, color)));
        }
        if c.partial_last {
            painter.extend(Shape::dashed_line(&pts[pts.len() - 2..], Stroke::new(2.0, fade(color, 0.8)), 5.0, 4.0));
        }
    }
    // Repères seulement quand ils restent lisibles ; le dernier point est toujours marqué.
    if pts.len() <= 24 {
        for p in &pts {
            painter.circle(*p, 3.2, color, Stroke::new(2.0, PANEL));
        }
    }
    if let Some(last) = pts.last() {
        highlight(&painter, *last, color, 4.5);
    }
    for (i, (v, label)) in c.x_ticks.iter().enumerate() {
        let align = match i {
            0 => Align2::LEFT_TOP,
            2 => Align2::RIGHT_TOP,
            _ => Align2::CENTER_TOP,
        };
        painter.text(pos2(x(*v), plot.bottom() + 10.0), align, label, font.clone(), CHART_TEXT);
    }
    // Survol : le point le plus proche horizontalement, avec un repère vertical.
    let hovered = resp.hover_pos().filter(|p| plot.expand(10.0).contains(*p)).and_then(|pointer| {
        pts.iter().enumerate().min_by(|a, b| (a.1.x - pointer.x).abs().total_cmp(&(b.1.x - pointer.x).abs())).map(|(i, p)| (i, *p))
    });
    if let Some((i, p)) = hovered {
        painter.extend(Shape::dashed_line(&[pos2(p.x, plot.top()), pos2(p.x, plot.bottom())], Stroke::new(1.0, fade(TEXT, 0.3)), 3.0, 4.0));
        highlight(&painter, p, color, 5.0);
        resp.on_hover_text_at_pointer(c.tooltip(&c.points[i]));
    }
}

pub fn scatter(ui: &mut Ui, s: &Scatter) {
    let (rect, plot, resp) = plot_area(ui, 265.0, 58.0, 46.0);
    describe(&resp, || s.summary());
    if !ui.is_rect_visible(rect) {
        return;
    }
    let x = |v: f64| plot.left() + ((v - s.xmin) / (s.xmax - s.xmin)) as f32 * plot.width();
    let y = |v: f64| plot.bottom() - ((v - s.ymin) / (s.ymax - s.ymin)) as f32 * plot.height();
    let painter = ui.painter_at(rect.expand(8.0));
    let font = regular(11.0);
    for i in 0..4 {
        let (yv, ylabel) = &s.y_ticks[i];
        let (xv, xlabel) = &s.x_ticks[i];
        let yy = y(*yv);
        grid_line(&painter, plot, yy);
        painter.text(pos2(plot.left() - 12.0, yy), Align2::RIGHT_CENTER, ylabel, font.clone(), CHART_TEXT);
        painter.text(pos2(x(*xv), plot.bottom() + 8.0), Align2::CENTER_TOP, xlabel, font.clone(), CHART_TEXT);
    }
    let n = s.points.len() as f32;
    let color = hex(COLORS[0]);
    let pts: Vec<Pos2> = s.points.iter().map(|p| pos2(x(p.x), y(p.y))).collect();
    // Les points récents sont plus opaques.
    for (i, p) in pts.iter().enumerate() {
        let a = 0.2 + 0.7 * i as f32 / n;
        painter.circle_filled(*p, 8.0, fade(color, a * 0.15));
        painter.circle_filled(*p, 4.2, fade(color, a));
    }
    painter.text(pos2(plot.center().x, rect.bottom()), Align2::CENTER_BOTTOM, s.x_unit, font, CHART_TEXT);
    if let Some((i, p)) = nearest(pts.iter().copied().enumerate(), resp.hover_pos(), 10.0) {
        highlight(&painter, p, color, 5.0);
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
        let (rect, resp) = ui.allocate_exact_size(Vec2::new(width, 20.0), Sense::hover());
        resp.widget_info(|| egui::WidgetInfo::labeled(egui::Role::Label, true, format!("{} : {}", row.name, row.value)));
        let color = hex(row.color);
        let p = ui.painter();
        p.circle_filled(pos2(rect.left() + 4.0, rect.center().y), 4.0, color);
        p.text(pos2(rect.left() + 16.0, rect.center().y), Align2::LEFT_CENTER, &row.name, regular(13.0), TEXT);
        p.text(rect.right_center(), Align2::RIGHT_CENTER, &row.value, strong(12.5), INPUT_TEXT);
        ui.add_space(8.0);
        let (track, _) = ui.allocate_exact_size(Vec2::new(width, 8.0), Sense::hover());
        ui.painter().rect_filled(track, CornerRadius::same(255), TRACK);
        let mut fill = track;
        fill.set_width((track.width() * row.frac.clamp(0.0, 1.0)).max(if row.frac > 0.0 { 8.0 } else { 0.0 }));
        if fill.width() > 0.0 {
            ui.painter().rect_filled(fill, CornerRadius::same(255), color);
            ui.painter().add(textured(fill.with_max_y(fill.center().y), 4, fade_texture(ui.ctx()), Color32::from_white_alpha(30)));
        }
        if i + 1 < rows.len() {
            ui.add_space(20.0);
        }
    }
}

const LEVELS: [Color32; 5] = [hex(0x1a2029), hex(0x2f4428), hex(0x557a40), hex(0x86b45c), LIME];

pub fn calendar(ui: &mut Ui, c: &Calendar, id: Id) {
    let width = ui.available_width();
    let (row, _) = ui.allocate_exact_size(Vec2::new(width, 14.0), Sense::hover());
    ui.painter().text(row.left_top(), Align2::LEFT_TOP, &c.from_label, regular(11.0), MUTED);
    ui.painter().text(row.right_top(), Align2::RIGHT_TOP, &c.to_label, regular(11.0), MUTED);
    ui.add_space(4.0);
    let weeks = c.weeks();
    // Les semaines occupent toute la largeur de la carte (11 px au minimum, sinon défilement) ;
    // la hauteur des cases reste bornée.
    let gap = 4.0;
    let label_w = 38.0;
    let cell_w = ((width - label_w + gap) / weeks.max(1) as f32 - gap).max(11.0);
    let cell_h = cell_w.clamp(11.0, 20.0);
    let (step_x, step_y) = (cell_w + gap, cell_h + gap);
    let grid_w = label_w + weeks as f32 * step_x - gap;
    let radius = (cell_h / 4.0) as u8;
    let draw = |ui: &mut Ui| {
        let (rect, resp) = ui.allocate_exact_size(Vec2::new(grid_w, 7.0 * step_y - gap + 15.0), Sense::hover());
        describe(&resp, || c.summary());
        let p = ui.painter();
        for (d, name) in WEEKDAYS.iter().enumerate().step_by(2) {
            p.text(pos2(rect.left(), rect.top() + 5.0 + d as f32 * step_y + cell_h / 2.0), Align2::LEFT_CENTER, *name, regular(10.5), NOTE);
        }
        let origin = rect.min + Vec2::new(label_w, 0.0);
        let mut hovered = None;
        for w in 0..weeks {
            for d in 0..7 {
                let i = w * 7 + d;
                let day = c.start + i as i32;
                if day > c.to {
                    continue;
                }
                let r = Rect::from_min_size(origin + Vec2::new(w as f32 * step_x, 5.0 + d as f32 * step_y), Vec2::new(cell_w, cell_h));
                p.rect_filled(r, CornerRadius::same(radius), LEVELS[Calendar::level(c.counts[i]) as usize]);
                if resp.hover_pos().is_some_and(|pos| r.expand(2.0).contains(pos)) {
                    hovered = Some((i, r));
                }
            }
        }
        if let Some((i, r)) = hovered {
            p.rect_stroke(r, CornerRadius::same(radius), Stroke::new(1.5, TEXT), egui::StrokeKind::Outside);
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
    p.text(cap.left_bottom(), Align2::LEFT_BOTTOM, &c.caption, regular(11.0), NOTE);
    // Légende : « Moins ▪ ▪ ▪ ▪ Plus » avec les couleurs des niveaux.
    let plus = p.layout_no_wrap("Plus".into(), regular(11.0), NOTE);
    let mut xr = cap.right() - plus.size().x;
    p.galley(pos2(xr, cap.bottom() - plus.size().y), plus, NOTE);
    for level in (1..=4).rev() {
        xr -= 13.0;
        p.rect_filled(Rect::from_min_size(pos2(xr, cap.bottom() - 10.0), Vec2::splat(9.0)), CornerRadius::same(2), LEVELS[level]);
    }
    p.text(pos2(xr - 5.0, cap.bottom()), Align2::RIGHT_BOTTOM, "Moins", regular(11.0), NOTE);
}

pub fn heat(ui: &mut Ui, slots: &[[u32; 24]; 7]) {
    let width = ui.available_width();
    let gap = 4.0;
    let cell = ((width - 35.0 - 24.0 * gap) / 24.0).max(3.0);
    let height = 14.0 + 7.0 * (cell + gap);
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(width, height), Sense::hover());
    describe(&resp, || heat_summary(slots));
    let p = ui.painter();
    let max = slots.iter().flatten().copied().max().unwrap_or(0).max(1) as f32;
    let col = |h: usize| rect.left() + 35.0 + gap + h as f32 * (cell + gap);
    for h in (0..24).step_by(3) {
        p.text(pos2(col(h), rect.top()), Align2::LEFT_TOP, format!("{h}h"), regular(10.0), MUTED);
    }
    let mut hovered = None;
    for (d, hours) in slots.iter().enumerate() {
        let top = rect.top() + 14.0 + d as f32 * (cell + gap);
        p.text(pos2(rect.left(), top + cell / 2.0), Align2::LEFT_CENTER, WEEKDAYS[d], regular(10.0), MUTED);
        for (h, &n) in hours.iter().enumerate() {
            let r = Rect::from_min_size(pos2(col(h), top), Vec2::splat(cell));
            let fill =
                if n > 0 { Color32::from_rgba_unmultiplied(184, 237, 128, ((0.15 + 0.85 * n as f32 / max) * 255.0) as u8) } else { hex(0x1a2029) };
            p.rect_filled(r, CornerRadius::same((cell / 4.0).min(6.0) as u8), fill);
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
    let (track, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 10.0), Sense::hover());
    ui.painter().rect_filled(track, CornerRadius::same(255), TRACK);
    let mut fill = track;
    fill.set_width((track.width() * frac.clamp(0.0, 1.0)).max(if frac > 0.0 { 10.0 } else { 0.0 }));
    if fill.width() > 0.0 {
        ui.painter().rect_filled(fill, CornerRadius::same(255), LIME);
        ui.painter().add(textured(fill.with_max_y(fill.center().y), 5, fade_texture(ui.ctx()), Color32::from_white_alpha(45)));
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::page::{Point, PointLabel};

    /// L'arbre d'accessibilité d'une image de l'interface contenant ce graphique.
    fn spoken(draw: impl Fn(&mut Ui)) -> Vec<(egui::accesskit::Role, String)> {
        let ctx = egui::Context::default();
        ctx.enable_accesskit();
        let input = egui::RawInput { screen_rect: Some(Rect::from_min_size(Pos2::ZERO, Vec2::new(900.0, 700.0))), ..Default::default() };
        let mut out = ctx.run_ui(input, |ui| {
            egui::CentralPanel::default().show(ui, |ui| draw(ui));
        });
        out.textures_delta.clear(); // aucun rendu ici
        let update = out.platform_output.accesskit_update.expect("arbre AccessKit");
        update.nodes.iter().filter_map(|(_, node)| node.label().map(|l| (node.role(), l.to_string()))).collect()
    }

    #[test]
    fn charts_are_described_to_screen_readers() {
        let points: Vec<Point> = (0..5).map(|i| Point { x: i as f64, y: 80.0 + i as f64, day: 20_000 + 7 * i }).collect();
        let tick = |v: f64| (v, format!("{v}"));
        let chart = LineChart {
            points,
            color: COLORS[0],
            unit: "kg",
            height: 200.0,
            label: PointLabel::Week,
            xmin: 0.0,
            xmax: 4.0,
            ymin: 78.0,
            ymax: 86.0,
            y_ticks: [tick(78.0), tick(80.0), tick(82.0), tick(84.0)],
            x_ticks: [tick(0.0), tick(2.0), tick(4.0)],
            partial_last: false,
        };
        let nodes = spoken(|ui| line(ui, &chart));
        assert!(nodes.contains(&(egui::accesskit::Role::Image, chart.summary())), "{nodes:?}");
        let mut slots = [[0u32; 24]; 7];
        slots[4][18] = 3;
        let nodes = spoken(|ui| heat(ui, &slots));
        assert!(nodes.iter().any(|(role, label)| *role == egui::accesskit::Role::Image && label.contains("vendredi à 18 h")), "{nodes:?}");
    }
}
