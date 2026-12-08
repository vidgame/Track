//! Contrôles dessinés à l'image de la version Electron : boutons, sélecteurs, champs de date.

use super::theme::*;
use crate::time;
use eframe::egui::{
    self, Align2, Color32, CornerRadius, FontId, Id, Popup, PopupCloseBehavior, Rect, Response, RichText, Sense, Stroke, StrokeKind, Ui, Vec2,
};

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Kind {
    Primary,
    Normal,
    Subtle,
}

/// Éclaircit une couleur (`filter: brightness()`).
pub fn bright(c: Color32, f: f32) -> Color32 {
    let m = |x: u8| ((f32::from(x) * f).round().min(255.0)) as u8;
    Color32::from_rgba_premultiplied(m(c.r()), m(c.g()), m(c.b()), c.a())
}

pub fn fade(c: Color32, alpha: f32) -> Color32 {
    c.gamma_multiply(alpha)
}

#[allow(clippy::too_many_arguments)]
fn paint_button(ui: &Ui, rect: Rect, resp: &Response, kind: Kind, enabled: bool, text: &str, font: FontId, align: Align2) {
    let (mut fill, mut stroke, mut color) = match kind {
        Kind::Primary => (LIME, LIME, hex(0x1b2516)),
        Kind::Normal => (hex(0x1b222e), hex(0x333c48), TEXT),
        Kind::Subtle => (Color32::TRANSPARENT, BORDER, TEXT),
    };
    if enabled && resp.hovered() {
        fill = bright(fill, 1.16);
        stroke = bright(stroke, 1.16);
        color = bright(color, 1.1);
    }
    if !enabled {
        fill = fade(fill, 0.45);
        stroke = fade(stroke, 0.45);
        color = fade(color, 0.45);
    }
    let p = ui.painter();
    p.rect(rect, CornerRadius::same(7), fill, Stroke::new(1.0, stroke), StrokeKind::Inside);
    let pos = match align {
        Align2::LEFT_CENTER => rect.left_center() + Vec2::new(16.0, 0.0),
        _ => rect.center(),
    };
    p.text(pos, align, text, font, color);
    if resp.has_focus() {
        p.rect_stroke(rect.expand(3.0), CornerRadius::same(9), Stroke::new(1.0, fade(LIME, 0.6)), StrokeKind::Outside);
    }
}

fn cursor(resp: Response, enabled: bool) -> Response {
    if enabled { resp.on_hover_cursor(egui::CursorIcon::PointingHand) } else { resp.on_hover_cursor(egui::CursorIcon::Wait) }
}

/// Bouton `.button` (`primary`, normal ou `subtle`).
pub fn button(ui: &mut Ui, text: &str, kind: Kind, enabled: bool) -> Response {
    let font = strong(11.0);
    let w = ui.painter().layout_no_wrap(text.to_owned(), font.clone(), TEXT).size().x;
    let size = Vec2::new(w + 32.0, 34.0);
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(size, sense);
    paint_button(ui, rect, &resp, kind, enabled, text, font, Align2::CENTER_CENTER);
    cursor(resp, enabled)
}

/// Bouton pleine largeur (`.button.full`).
pub fn full_button(ui: &mut Ui, text: &str, kind: Kind, enabled: bool) -> Response {
    let size = Vec2::new(ui.available_width(), 48.0);
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(size, sense);
    paint_button(ui, rect, &resp, kind, enabled, text, strong(11.0), Align2::CENTER_CENTER);
    cursor(resp, enabled)
}

/// Lien texte (`.text-button`).
pub fn text_button(ui: &mut Ui, text: &str, color: Color32, enabled: bool) -> Response {
    let font = regular(11.0);
    let galley = ui.painter().layout_no_wrap(text.to_owned(), font, color);
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(galley.size().x, galley.size().y + 12.0), sense);
    let c = if !enabled {
        fade(color, 0.45)
    } else if resp.hovered() {
        bright(color, 1.15)
    } else {
        color
    };
    ui.painter().galley(rect.left_top() + Vec2::new(0.0, 6.0), galley, c);
    if resp.hovered() && enabled {
        let y = rect.bottom() - 5.0;
        ui.painter().line_segment([egui::pos2(rect.left(), y), egui::pos2(rect.right(), y)], Stroke::new(1.0, fade(c, 0.5)));
    }
    cursor(resp, enabled)
}

/// Bouton carré à symbole (`.icon-button`).
pub fn icon_button(ui: &mut Ui, symbol: &str, enabled: bool, hint: &str) -> Response {
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(Vec2::splat(32.0), sense);
    let color = if !enabled {
        fade(MUTED, 0.45)
    } else if resp.hovered() {
        TEXT
    } else {
        MUTED
    };
    let p = ui.painter();
    p.rect(
        rect,
        CornerRadius::same(7),
        if resp.hovered() && enabled { PANEL2 } else { Color32::TRANSPARENT },
        Stroke::new(1.0, BORDER),
        StrokeKind::Inside,
    );
    p.text(rect.center(), Align2::CENTER_CENTER, symbol, regular(19.0), color);
    cursor(resp, enabled).on_hover_text(hint)
}

/// Contrôle segmenté (`.segmented`).
pub fn segmented<T: Copy + PartialEq>(ui: &mut Ui, options: &[(T, &str)], selected: Option<T>) -> Option<T> {
    let font = regular(10.0);
    let widths: Vec<f32> = options.iter().map(|o| ui.painter().layout_no_wrap(o.1.to_owned(), font.clone(), TEXT).size().x + 26.0).collect();
    let total = widths.iter().sum::<f32>() + 8.0;
    let (rect, _) = ui.allocate_exact_size(Vec2::new(total, 38.0), Sense::hover());
    ui.painter().rect(rect, CornerRadius::same(7), hex(0x141922), Stroke::new(1.0, BORDER), StrokeKind::Inside);
    let mut x = rect.left() + 4.0;
    let mut out = None;
    for (i, (value, label)) in options.iter().enumerate() {
        let r = Rect::from_min_size(egui::pos2(x, rect.top() + 4.0), Vec2::new(widths[i], rect.height() - 8.0));
        x += widths[i];
        let resp = ui.interact(r, ui.scope_id().with(("segment", i)), Sense::click()).on_hover_cursor(egui::CursorIcon::PointingHand);
        let on = selected == Some(*value);
        if on {
            ui.painter().rect_filled(r, CornerRadius::same(4), hex(0x303744));
        } else if resp.hovered() {
            ui.painter().rect_filled(r, CornerRadius::same(4), hex(0x1d232d));
        }
        ui.painter().text(r.center(), Align2::CENTER_CENTER, *label, font.clone(), if on { TEXT } else { MUTED });
        if resp.clicked() {
            out = Some(*value);
        }
    }
    out
}

/// Liste déroulante (`select`).
pub fn combo<T: Copy + PartialEq>(
    ui: &mut Ui,
    id: impl std::hash::Hash + std::fmt::Debug,
    selected_text: &str,
    width: f32,
    options: &[(T, String)],
    value: T,
) -> Option<T> {
    let mut chosen = None;
    let mut current = value;
    egui::ComboBox::from_id_salt(id).selected_text(RichText::new(selected_text).size(11.0).color(INPUT_TEXT)).width(width).height(360.0).show_ui(
        ui,
        |ui| {
            ui.style_mut().override_font_id = Some(regular(11.0));
            for (v, label) in options {
                if ui.selectable_value(&mut current, *v, label.as_str()).clicked() {
                    chosen = Some(*v);
                }
            }
        },
    );
    chosen
}

/// Champ de recherche ; renvoie `true` si le texte a changé.
pub fn search(ui: &mut Ui, id: &str, text: &mut String, hint: &str, width: f32) -> bool {
    let edit = egui::TextEdit::singleline(text)
        .id_salt(id)
        .hint_text(RichText::new(hint).color(fade(MUTED, 0.8)))
        .font(regular(11.0))
        .text_color(INPUT_TEXT)
        .desired_width(width)
        .margin(egui::Margin::symmetric(11, 9));
    ui.add(edit).changed()
}

/// Case à cocher compacte.
pub fn checkbox(ui: &mut Ui, checked: bool, label: &str) -> bool {
    let font = regular(11.0);
    let w = ui.painter().layout_no_wrap(label.to_owned(), font.clone(), TEXT).size().x;
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(w + 24.0, 30.0), Sense::click());
    let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
    let bx = Rect::from_center_size(egui::pos2(rect.left() + 7.0, rect.center().y), Vec2::splat(14.0));
    let p = ui.painter();
    p.rect(
        bx,
        CornerRadius::same(3),
        if checked { LIME } else { INPUT_BG },
        Stroke::new(1.0, if checked { LIME } else { hex(0x3a4352) }),
        StrokeKind::Inside,
    );
    if checked {
        let c = hex(0x1b2516);
        p.line_segment([bx.left_center() + Vec2::new(3.0, 0.0), bx.center_bottom() + Vec2::new(-1.0, -3.5)], Stroke::new(1.8, c));
        p.line_segment([bx.center_bottom() + Vec2::new(-1.0, -3.5), bx.right_top() + Vec2::new(-3.0, 3.5)], Stroke::new(1.8, c));
    }
    p.text(egui::pos2(rect.left() + 20.0, rect.center().y), Align2::LEFT_CENTER, label, font, MUTED);
    resp.clicked()
}

/// Badge (`.pill`).
pub fn pill(ui: &mut Ui, text: &str, green: bool) {
    let font = regular(9.0);
    let color = if green { LIME } else { hex(0xa4aec0) };
    let galley = ui.painter().layout_no_wrap(text.to_owned(), font, color);
    let (rect, _) = ui.allocate_exact_size(galley.size() + Vec2::new(16.0, 10.0), Sense::hover());
    let (fill, stroke) = if green { (fade(LIME, 0.04), hex(0x34432d)) } else { (Color32::TRANSPARENT, BORDER) };
    ui.painter().rect(rect, CornerRadius::same(5), fill, Stroke::new(1.0, stroke), StrokeKind::Inside);
    ui.painter().galley(rect.min + Vec2::new(8.0, 5.0), galley, color);
}

/// Date affichée selon la langue du système (comme `<input type="date">`).
pub fn date_text(day: i32) -> String {
    let (y, m, d) = time::civil(day);
    match crate::format::locale().dates {
        crate::format::DateStyle::EnglishUs => format!("{m:02}/{d:02}/{y}"),
        _ => format!("{d:02}/{m:02}/{y}"),
    }
}

const MONTHS: [&str; 12] = ["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre"];

/// Champ de date avec calendrier déroulant ; renvoie la date choisie.
pub fn date_field(ui: &mut Ui, id: &str, day: i32, width: f32) -> Option<i32> {
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(width, 32.0), Sense::click());
    let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
    let p = ui.painter();
    let hovered = resp.hovered();
    p.rect(rect, CornerRadius::same(6), INPUT_BG, Stroke::new(1.0, if hovered { hex(0x343e4d) } else { BORDER }), StrokeKind::Inside);
    p.text(rect.left_center() + Vec2::new(8.0, 0.0), Align2::LEFT_CENTER, date_text(day), regular(11.0), INPUT_TEXT);
    p.text(rect.right_center() - Vec2::new(9.0, 0.0), Align2::RIGHT_CENTER, "▾", regular(10.0), MUTED);
    let state_id = Id::unique((id, "month"));
    let mut chosen = None;
    let popup = Popup::from_toggle_button_response(&resp).close_behavior(PopupCloseBehavior::CloseOnClickOutside);
    let popup_id = popup.get_id();
    popup.show(|ui| {
        ui.set_width(236.0);
        let (y, m, _) = time::civil(day);
        let mut month: (i32, u32) = ui.data_mut(|d| *d.get_temp_mut_or(state_id, (y, m)));
        ui.horizontal(|ui| {
            if ui.small_button("‹").clicked() {
                month = if month.1 == 1 { (month.0 - 1, 12) } else { (month.0, month.1 - 1) };
            }
            ui.add_sized(
                Vec2::new(170.0, 20.0),
                egui::Label::new(RichText::new(format!("{} {}", MONTHS[month.1 as usize - 1], month.0)).font(strong(12.0)).color(TEXT)),
            );
            if ui.small_button("›").clicked() {
                month = if month.1 == 12 { (month.0 + 1, 1) } else { (month.0, month.1 + 1) };
            }
        });
        ui.data_mut(|d| d.insert_temp(state_id, month));
        let first = time::days_from_civil(month.0, month.1, 1);
        let start = time::week_start(first);
        let next_month = if month.1 == 12 { time::days_from_civil(month.0 + 1, 1, 1) } else { time::days_from_civil(month.0, month.1 + 1, 1) };
        egui::Grid::new((id, "days")).spacing(Vec2::new(2.0, 2.0)).show(ui, |ui| {
            for w in crate::page::WEEKDAYS {
                ui.add_sized(Vec2::new(30.0, 18.0), egui::Label::new(RichText::new(&w[..2]).size(9.0).color(MUTED)));
            }
            ui.end_row();
            let mut d = start;
            while d < next_month {
                for _ in 0..7 {
                    let (_, _, dd) = time::civil(d);
                    let inside = d >= first && d < next_month;
                    let selected = d == day;
                    let text = RichText::new(dd.to_string()).size(11.0).color(if selected {
                        hex(0x1b2516)
                    } else if inside {
                        TEXT
                    } else {
                        fade(MUTED, 0.5)
                    });
                    let b = egui::Button::new(text)
                        .min_size(Vec2::new(30.0, 24.0))
                        .fill(if selected { LIME } else { Color32::TRANSPARENT })
                        .stroke(Stroke::NONE);
                    if ui.add(b).clicked() {
                        chosen = Some(d);
                    }
                    d += 1;
                }
                ui.end_row();
            }
        });
        ui.horizontal(|ui| {
            if ui.small_button("Aujourd’hui").clicked() {
                chosen = Some(time::now_ms().div_euclid(time::DAY_MS) as i32);
            }
        });
    });
    if chosen.is_some() {
        Popup::close_id(ui.ctx(), popup_id);
        ui.data_mut(|d| d.remove::<(i32, u32)>(state_id));
    }
    chosen
}

/// Texte simple.
pub fn label(ui: &mut Ui, text: &str, font: FontId, color: Color32) -> Response {
    ui.add(egui::Label::new(RichText::new(text).font(font).color(color)).wrap())
}

/// Texte non coupé.
pub fn label_nowrap(ui: &mut Ui, text: &str, font: FontId, color: Color32) -> Response {
    ui.add(egui::Label::new(RichText::new(text).font(font).color(color)).extend())
}
