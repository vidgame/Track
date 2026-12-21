//! Contrôles dessinés : boutons, sélecteurs, champs de date.
//!
//! Chaque contrôle est accessible au clavier (Tab, Entrée, Espace), affiche un anneau de focus
//! visible et publie son rôle et son libellé aux lecteurs d'écran (AccessKit).

use super::icons::{self, Glyph};
use super::theme::*;
use crate::time;
use eframe::egui::{
    self, Align2, Color32, CornerRadius, FontId, Id, Popup, PopupCloseBehavior, Rect, Response, RichText, Role, Sense, Stroke, StrokeKind, Ui, Vec2,
    WidgetInfo,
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

/// Anneau de focus clavier (2 px, contraste élevé), dessiné autour du contrôle.
pub fn focus_ring(ui: &Ui, rect: Rect, resp: &Response, radius: u8) {
    if resp.has_focus() {
        ui.painter().rect_stroke(rect.expand(3.0), CornerRadius::same(radius.saturating_add(3)), Stroke::new(2.0, FOCUS), StrokeKind::Outside);
    }
}

/// Rôle et libellé pour les lecteurs d'écran.
pub fn describe(resp: &Response, kind: Role, enabled: bool, label: &str) {
    resp.widget_info(|| WidgetInfo::labeled(kind, enabled, label));
}

/// Libellé lisible d'un bouton : sans les flèches et symboles décoratifs.
fn spoken(text: &str) -> String {
    text.trim_matches(|c: char| !c.is_alphanumeric() && c != '…').trim().to_owned()
}

#[allow(clippy::too_many_arguments)]
fn paint_button(ui: &Ui, rect: Rect, resp: &Response, kind: Kind, enabled: bool, text: &str, font: FontId, icon: Option<Glyph>) {
    let (mut fill, mut stroke, mut color) = match kind {
        Kind::Primary => (LIME, LIME, ON_LIME),
        Kind::Normal => (PANEL2, hex(0x2a313d), TEXT),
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
    p.rect(rect, CornerRadius::same(10), fill, Stroke::new(1.0, stroke), StrokeKind::Inside);
    if kind == Kind::Primary && enabled {
        // Reflet sur le bord haut : relief discret.
        let top = Rect::from_min_size(rect.min, Vec2::new(rect.width(), rect.height() * 0.5));
        p.add(textured(top, 10, fade_texture(ui.ctx()), Color32::from_white_alpha(40)));
    }
    // Icône et texte centrés ensemble.
    let galley = p.layout_no_wrap(text.to_owned(), font, color);
    let icon_w = if icon.is_some() { ICON + ICON_GAP } else { 0.0 };
    let left = rect.center().x - (icon_w + galley.size().x) / 2.0;
    if let Some(g) = icon {
        icons::glyph(p, Rect::from_min_size(egui::pos2(left, rect.center().y - ICON / 2.0), Vec2::splat(ICON)), g, color);
    }
    p.galley(egui::pos2(left + icon_w, rect.center().y - galley.size().y / 2.0), galley, color);
    focus_ring(ui, rect, resp, 10);
    describe(resp, Role::Button, enabled, &spoken(text));
}

fn cursor(resp: Response, enabled: bool) -> Response {
    if enabled { resp.on_hover_cursor(egui::CursorIcon::PointingHand) } else { resp.on_hover_cursor(egui::CursorIcon::Wait) }
}

const ICON: f32 = 16.0;
const ICON_GAP: f32 = 8.0;

/// Bouton (`primary`, normal ou `subtle`).
pub fn button(ui: &mut Ui, text: &str, kind: Kind, enabled: bool) -> Response {
    icon_text_button(ui, None, text, kind, enabled)
}

/// Bouton précédé d'une icône.
pub fn icon_text_button(ui: &mut Ui, icon: Option<Glyph>, text: &str, kind: Kind, enabled: bool) -> Response {
    let font = strong(12.0);
    let w = ui.painter().layout_no_wrap(text.to_owned(), font.clone(), TEXT).size().x + if icon.is_some() { ICON + ICON_GAP } else { 0.0 };
    let size = Vec2::new(w + 32.0, 36.0);
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(size, sense);
    paint_button(ui, rect, &resp, kind, enabled, text, font, icon);
    cursor(resp, enabled)
}

/// Bouton « Continuer avec Google » : fond clair et logo G, comme les écrans de connexion habituels.
pub fn google_button(ui: &mut Ui, text: &str, enabled: bool) -> Response {
    let size = Vec2::new(ui.available_width(), 48.0);
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(size, sense);
    let mut fill = hex(0xf3f5f7);
    if enabled && resp.hovered() {
        fill = Color32::WHITE;
    }
    if !enabled {
        fill = fade(fill, 0.5);
    }
    let p = ui.painter();
    p.rect_filled(rect, CornerRadius::same(12), fill);
    let font = strong(13.0);
    let galley = p.layout_no_wrap(text.to_owned(), font, hex(0x1f2328));
    let total = 20.0 + 12.0 + galley.size().x;
    let left = rect.center().x - total / 2.0;
    paint_google_g(p, egui::pos2(left + 10.0, rect.center().y), 9.0);
    p.galley(egui::pos2(left + 32.0, rect.center().y - galley.size().y / 2.0), galley, hex(0x1f2328));
    focus_ring(ui, rect, &resp, 12);
    describe(&resp, Role::Button, enabled, text);
    cursor(resp, enabled)
}

/// « G » en quatre couleurs, dessiné au trait.
fn paint_google_g(p: &egui::Painter, c: egui::Pos2, r: f32) {
    let w = r * 0.42;
    let arc = |from: f32, to: f32, color: Color32| {
        let n = 16;
        let pts: Vec<egui::Pos2> = (0..=n)
            .map(|k| {
                let t = (from + (to - from) * k as f32 / n as f32).to_radians();
                c + Vec2::new(t.cos(), -t.sin()) * (r - w / 2.0)
            })
            .collect();
        p.add(egui::Shape::line(pts, Stroke::new(w, color)));
    };
    arc(40.0, 140.0, hex(0xea4335));
    arc(140.0, 220.0, hex(0xfbbc05));
    arc(220.0, 320.0, hex(0x34a853));
    arc(320.0, 360.0, hex(0x4285f4));
    p.line_segment([c, c + Vec2::new(r - w * 0.2, 0.0)], Stroke::new(w, hex(0x4285f4)));
}

/// Pastille ⓘ : le détail s'affiche au survol et il est lu par les lecteurs d'écran.
pub fn info_tip(ui: &mut Ui, text: &str) -> Response {
    let (rect, resp) = ui.allocate_exact_size(Vec2::splat(22.0), Sense::click());
    let color = if resp.hovered() || resp.has_focus() { TEXT } else { NOTE };
    icons::glyph(ui.painter(), rect.shrink(3.0), Glyph::Info, color);
    focus_ring(ui, rect, &resp, 11);
    describe(&resp, Role::Button, true, &format!("Détails : {text}"));
    resp.on_hover_cursor(egui::CursorIcon::Help).tip(text)
}

/// Bouton pleine largeur, icône facultative.
pub fn icon_text_button_full(ui: &mut Ui, icon: Option<Glyph>, text: &str, kind: Kind, enabled: bool) -> Response {
    let size = Vec2::new(ui.available_width(), 48.0);
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(size, sense);
    paint_button(ui, rect, &resp, kind, enabled, text, strong(13.0), icon);
    cursor(resp, enabled)
}

/// Lien texte, toujours souligné (repérable sans la couleur).
pub fn text_button(ui: &mut Ui, text: &str, color: Color32, enabled: bool) -> Response {
    let font = regular(12.0);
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
    let y = rect.bottom() - 5.0;
    let underline = if resp.hovered() && enabled { c } else { fade(c, 0.5) };
    ui.painter().line_segment([egui::pos2(rect.left(), y), egui::pos2(rect.right(), y)], Stroke::new(1.0, underline));
    focus_ring(ui, rect, &resp, 4);
    describe(&resp, Role::Link, enabled, &spoken(text));
    cursor(resp, enabled)
}

/// Bouton carré à symbole ; `hint` sert d'infobulle et de nom pour les lecteurs d'écran.
pub fn icon_button(ui: &mut Ui, symbol: Glyph, enabled: bool, hint: &str) -> Response {
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, resp) = ui.allocate_exact_size(Vec2::splat(36.0), sense);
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
        CornerRadius::same(10),
        if resp.hovered() && enabled { PANEL2 } else { Color32::TRANSPARENT },
        Stroke::new(1.0, BORDER),
        StrokeKind::Inside,
    );
    icons::glyph(p, Rect::from_center_size(rect.center(), Vec2::splat(18.0)), symbol, color);
    focus_ring(ui, rect, &resp, 10);
    describe(&resp, Role::Button, enabled, hint);
    cursor(resp, enabled).tip(hint)
}

/// Contrôle segmenté : un choix parmi quelques options, chacune atteignable au clavier.
pub fn segmented<T: Copy + PartialEq>(ui: &mut Ui, options: &[(T, &str)], selected: Option<T>) -> Option<T> {
    let font = regular(12.0);
    let widths: Vec<f32> = options.iter().map(|o| ui.painter().layout_no_wrap(o.1.to_owned(), font.clone(), TEXT).size().x + 26.0).collect();
    let total = widths.iter().sum::<f32>() + 8.0;
    let (rect, _) = ui.allocate_exact_size(Vec2::new(total, 38.0), Sense::hover());
    ui.painter().rect(rect, CornerRadius::same(19), PANEL, Stroke::new(1.0, HAIRLINE), StrokeKind::Inside);
    let mut x = rect.left() + 4.0;
    let mut out = None;
    for (i, (value, label)) in options.iter().enumerate() {
        let r = Rect::from_min_size(egui::pos2(x, rect.top() + 4.0), Vec2::new(widths[i], rect.height() - 8.0));
        x += widths[i];
        let resp = ui.interact(r, ui.scope_id().with(("segment", i)), Sense::click()).on_hover_cursor(egui::CursorIcon::PointingHand);
        let on = selected == Some(*value);
        if on {
            ui.painter().rect(r, CornerRadius::same(15), hex(0x1f2a1c), Stroke::new(1.0, hex(0x3d5530)), StrokeKind::Inside);
        } else if resp.hovered() {
            ui.painter().rect_filled(r, CornerRadius::same(15), PANEL2);
        }
        ui.painter().text(
            r.center(),
            Align2::CENTER_CENTER,
            *label,
            if on { strong(12.0) } else { font.clone() },
            if on { LIME } else { INPUT_TEXT },
        );
        focus_ring(ui, r, &resp, 15);
        resp.widget_info(|| WidgetInfo::selected(Role::RadioButton, true, on, *label));
        if resp.clicked() {
            out = Some(*value);
        }
    }
    out
}

/// Infobulles masquées sous une fenêtre de dialogue : egui garde ouverte celle d'un widget
/// resté sous le pointeur quand le dialogue s'ouvre (Ctrl+E sur l'icône du filtre), par-dessus
/// le dialogue.
pub trait Tip: Sized {
    fn tip(self, text: impl Into<egui::WidgetText>) -> Self;
    fn tip_at_pointer(self, text: impl Into<egui::WidgetText>) -> Self;
}

impl Tip for Response {
    fn tip(self, text: impl Into<egui::WidgetText>) -> Self {
        if reachable(&self) { self.on_hover_text(text) } else { self }
    }
    fn tip_at_pointer(self, text: impl Into<egui::WidgetText>) -> Self {
        if reachable(&self) { self.on_hover_text_at_pointer(text) } else { self }
    }
}

/// Le widget n'est pas recouvert par une fenêtre de dialogue.
fn reachable(resp: &Response) -> bool {
    resp.ctx.memory(|m| m.allows_interaction(resp.layer_id))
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
    // Un nom très long est raccourci (en entier au survol et dans la liste, sur plusieurs
    // lignes) au lieu d'étirer la liste jusqu'à pousser le reste de la barre hors de la fenêtre.
    let max_width = width.max(COMBO_MAX);
    let shown = shorten(ui, selected_text, regular(12.0), max_width - 40.0);
    let resp = egui::ComboBox::from_id_salt(id)
        .selected_text(RichText::new(shown.as_str()).size(12.0).color(INPUT_TEXT))
        .width(width)
        .height(360.0)
        .show_ui(ui, |ui| {
            ui.style_mut().override_font_id = Some(regular(12.0));
            ui.style_mut().wrap_mode = Some(egui::TextWrapMode::Wrap);
            ui.set_max_width(max_width);
            for (v, label) in options {
                if ui.selectable_value(&mut current, *v, label.as_str()).clicked() {
                    chosen = Some(*v);
                }
            }
        })
        .response;
    if shown != selected_text {
        resp.tip(selected_text);
    }
    chosen
}

/// `text` raccourci avec « … » pour tenir dans `max_width`.
pub fn shorten(ui: &Ui, text: &str, font: egui::FontId, max_width: f32) -> String {
    let width = |t: &str| ui.painter().layout_no_wrap(t.to_owned(), font.clone(), INPUT_TEXT).size().x;
    if width(text) <= max_width {
        return text.to_owned();
    }
    let chars: Vec<char> = text.chars().collect();
    let (mut lo, mut hi) = (0, chars.len());
    while lo < hi {
        let mid = (lo + hi).div_ceil(2);
        let candidate: String = chars[..mid].iter().collect::<String>() + "…";
        if width(&candidate) <= max_width {
            lo = mid;
        } else {
            hi = mid - 1;
        }
    }
    chars[..lo].iter().collect::<String>().trim_end().to_owned() + "…"
}

/// Largeur maximale d'une liste déroulante, quel que soit le nom choisi.
const COMBO_MAX: f32 = 420.0;

/// Champ de recherche ; renvoie `true` si le texte a changé. `focus` y place le curseur ;
/// Échap vide le champ.
pub fn search(ui: &mut Ui, id: &str, text: &mut String, hint: &str, width: f32, focus: bool) -> bool {
    let edit = egui::TextEdit::singleline(text)
        .id_salt(id)
        .hint_text(RichText::new(hint).color(MUTED))
        .font(regular(12.0))
        .text_color(INPUT_TEXT)
        .desired_width(width)
        .margin(egui::Margin::symmetric(11, 10));
    let resp = ui.add(edit);
    if focus {
        resp.request_focus();
    }
    if resp.has_focus() && !text.is_empty() && ui.input_mut(|i| i.consume_key(egui::Modifiers::NONE, egui::Key::Escape)) {
        text.clear();
        return true;
    }
    focus_ring(ui, resp.rect, &resp, 6);
    resp.changed()
}

/// Texte comparable pour la recherche : minuscules, sans accents.
pub fn fold(text: &str) -> String {
    text.to_lowercase()
        .chars()
        .map(|c| match c {
            'à' | 'á' | 'â' | 'ä' | 'ã' => 'a',
            'ç' => 'c',
            'è' | 'é' | 'ê' | 'ë' => 'e',
            'ì' | 'í' | 'î' | 'ï' => 'i',
            'ñ' => 'n',
            'ò' | 'ó' | 'ô' | 'ö' | 'õ' => 'o',
            'ù' | 'ú' | 'û' | 'ü' => 'u',
            'ÿ' => 'y',
            '’' => '\'',
            c => c,
        })
        .collect()
}

/// Recherche avec suggestions : un seul champ pour chercher et choisir.
/// Taper filtre la liste ; ↑ ↓ pour parcourir, Entrée ou clic pour choisir, Échap pour fermer.
/// Sans saisie, le champ affiche l'élément choisi.
pub fn search_select<T: Copy + PartialEq>(
    ui: &mut Ui,
    id: &str,
    query: &mut String,
    options: &[(T, String)],
    selected: T,
    selected_name: &str,
    focus: bool,
) -> Option<T> {
    let width = ui.available_width().min(560.0);
    let base = egui::Id::unique(("search-select", id));
    let hi_id = base.with("hi");
    let rect_id = base.with("popup");
    let q = fold(query.trim());
    let matches: Vec<&(T, String)> = options.iter().filter(|(_, l)| q.is_empty() || fold(l).contains(&q)).collect();

    let (frame, _) = ui.allocate_exact_size(Vec2::new(width, 40.0), Sense::hover());
    let field = frame.shrink2(Vec2::new(0.0, 2.0));
    let mut hi: usize = ui.data(|d| d.get_temp(hi_id)).unwrap_or(0);
    let edit = egui::TextEdit::singleline(query)
        .id_salt(id)
        .frame(egui::Frame::NONE)
        .hint_text(RichText::new(selected_name).color(INPUT_TEXT))
        .font(regular(12.5))
        .text_color(TEXT)
        .desired_width(field.width() - 64.0)
        .margin(egui::Margin::ZERO);
    let p = ui.painter().clone();
    let bg = p.add(egui::Shape::Noop);
    // Zone de texte de la hauteur d'une ligne, centrée verticalement.
    let text_rect =
        Rect::from_min_max(egui::pos2(field.left() + 38.0, field.center().y - 9.0), egui::pos2(field.right() - 76.0, field.center().y + 9.0));
    let resp = ui.put(text_rect, edit);
    if focus {
        resp.request_focus();
    }
    let popup_rect: Option<Rect> = ui.data(|d| d.get_temp(rect_id));
    let over_popup = popup_rect.is_some_and(|r| ui.input(|i| i.pointer.hover_pos().is_some_and(|p| r.contains(p))));
    // Le clic sur une suggestion retire le focus au champ : la liste reste ouverte le temps du clic.
    let mut open = resp.has_focus() || (over_popup && ui.input(|i| i.pointer.any_down() || i.pointer.any_released()));
    if resp.changed() {
        hi = 0;
    }
    let mut chosen = None;
    if resp.has_focus() {
        ui.input_mut(|i| {
            if i.consume_key(egui::Modifiers::NONE, egui::Key::ArrowDown) {
                hi = (hi + 1).min(matches.len().saturating_sub(1));
            }
            if i.consume_key(egui::Modifiers::NONE, egui::Key::ArrowUp) {
                hi = hi.saturating_sub(1);
            }
            if i.consume_key(egui::Modifiers::NONE, egui::Key::Escape) {
                open = false;
            }
        });
    }
    if resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter)) {
        chosen = matches.get(hi).map(|m| m.0);
    }
    // Liste fermée (Échap, Tab, clic ailleurs) : la saisie est abandonnée et le champ réaffiche
    // l'exercice choisi. Le TextEdit perd seul le focus sur Échap : on ne teste donc pas le focus.
    // Pendant un clic dans la liste, `open` reste vrai : la saisie n'est pas vidée avant le choix.
    if !open {
        query.clear();
        if resp.has_focus() {
            resp.surrender_focus();
        }
    }
    // Champ.
    let active = resp.has_focus();
    p.set(
        bg,
        egui::Shape::Rect(egui::epaint::RectShape::new(
            field,
            CornerRadius::same(10),
            INPUT_BG,
            Stroke::new(1.0, if active { fade(LIME, 0.7) } else { BORDER }),
            StrokeKind::Inside,
        )),
    );
    icons::glyph(
        &p,
        Rect::from_center_size(egui::pos2(field.left() + 20.0, field.center().y), Vec2::splat(16.0)),
        Glyph::Search,
        if active { LIME } else { MUTED },
    );
    let chev = egui::pos2(field.right() - 16.0, field.center().y);
    p.add(egui::Shape::convex_polygon(
        vec![chev + Vec2::new(-4.5, -2.0), chev + Vec2::new(4.5, -2.0), chev + Vec2::new(0.0, 3.0)],
        MUTED,
        Stroke::NONE,
    ));
    if !active {
        // Raccourci, discret.
        p.text(egui::pos2(field.right() - 32.0, field.center().y), Align2::RIGHT_CENTER, "Ctrl+F", regular(11.0), NOTE);
    }
    // Un clic n'importe où sur le champ y place le curseur.
    let click = ui.interact(field, base.with("click"), Sense::click());
    if click.clicked() {
        resp.request_focus();
    }
    describe(&resp, Role::ComboBox, true, &format!("Rechercher un exercice. Choisi : {selected_name}"));

    // Liste des suggestions.
    if open {
        let row_h = 34.0;
        let shown = matches.len().min(9);
        let area =
            egui::Area::new(base.with("area")).order(egui::Order::Foreground).fade_in(false).fixed_pos(field.left_bottom() + Vec2::new(0.0, 6.0));
        let inner = area.show(ui.ctx(), |ui| {
            egui::Frame::new()
                .fill(DIALOG)
                .stroke(Stroke::new(1.0, hex(0x2a3240)))
                .corner_radius(CornerRadius::same(12))
                .inner_margin(egui::Margin::same(6))
                .shadow(egui::Shadow { offset: [0, 12], blur: 40, spread: 0, color: Color32::from_black_alpha(120) })
                .show(ui, |ui| {
                    ui.set_width(field.width() - 12.0);
                    if matches.is_empty() {
                        let (r, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), row_h), Sense::hover());
                        ui.painter().text(r.left_center() + Vec2::new(10.0, 0.0), Align2::LEFT_CENTER, "Aucun exercice trouvé", regular(12.5), MUTED);
                        return;
                    }
                    let mut scroll = egui::ScrollArea::vertical().max_height(row_h * shown as f32).auto_shrink([false, true]);
                    if resp.has_focus() {
                        scroll = scroll.id_salt(base.with("scroll"));
                    }
                    scroll.show(ui, |ui| {
                        ui.spacing_mut().item_spacing.y = 0.0;
                        for (k, (v, label)) in matches.iter().enumerate() {
                            let (r, row) = ui.allocate_exact_size(Vec2::new(ui.available_width(), row_h), Sense::click());
                            if row.hovered() {
                                hi = k;
                            }
                            let is_sel = *v == selected;
                            if k == hi {
                                ui.painter().rect_filled(r, CornerRadius::same(8), PANEL2);
                                if resp.has_focus() {
                                    ui.scroll_to_rect(r, None);
                                }
                            }
                            ui.painter().text(
                                r.left_center() + Vec2::new(10.0, 0.0),
                                Align2::LEFT_CENTER,
                                label,
                                if is_sel { strong(12.5) } else { regular(12.5) },
                                if is_sel { LIME } else { TEXT },
                            );
                            if is_sel {
                                icons::glyph(
                                    ui.painter(),
                                    Rect::from_center_size(r.right_center() - Vec2::new(18.0, 0.0), Vec2::splat(14.0)),
                                    Glyph::Check,
                                    LIME,
                                );
                            }
                            if row.clicked() {
                                chosen = Some(*v);
                            }
                        }
                    });
                });
        });
        ui.data_mut(|d| d.insert_temp(rect_id, inner.response.rect));
    } else {
        ui.data_mut(|d| d.remove::<Rect>(rect_id));
    }
    if chosen.is_some() {
        query.clear();
        resp.surrender_focus();
        ui.data_mut(|d| d.remove::<Rect>(rect_id));
        hi = 0;
    }
    ui.data_mut(|d| d.insert_temp(hi_id, hi));
    focus_ring(ui, field, &resp, 10);
    chosen
}

/// Pastille « Alpha » ou « Bêta » à côté du nom de l'app, comme sur Track web ; rien pour
/// une version finale. Renvoie sa largeur.
pub fn stage_badge(p: &egui::Painter, left_center: egui::Pos2) -> f32 {
    let Some(label) = super::stage_label(env!("CARGO_PKG_VERSION")) else { return 0.0 };
    let color = ORANGE;
    let g = p.layout_job(eyebrow(label, 9.0, color));
    let r = Rect::from_min_size(egui::pos2(left_center.x, left_center.y - 9.0), Vec2::new(g.size().x + 12.0, 18.0));
    p.rect(r, CornerRadius::same(9), fade(color, 0.12), Stroke::new(1.0, fade(color, 0.45)), StrokeKind::Inside);
    p.galley(egui::pos2(r.left() + 6.0, r.center().y - g.size().y / 2.0), g, color);
    r.width()
}

/// Case à cocher compacte.
pub fn checkbox(ui: &mut Ui, checked: bool, label: &str) -> bool {
    let font = regular(12.0);
    let w = ui.painter().layout_no_wrap(label.to_owned(), font.clone(), TEXT).size().x;
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(w + 26.0, 36.0), Sense::click());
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
        let c = ON_LIME;
        p.line_segment([bx.left_center() + Vec2::new(3.0, 0.0), bx.center_bottom() + Vec2::new(-1.0, -3.5)], Stroke::new(1.8, c));
        p.line_segment([bx.center_bottom() + Vec2::new(-1.0, -3.5), bx.right_top() + Vec2::new(-3.0, 3.5)], Stroke::new(1.8, c));
    }
    p.text(egui::pos2(rect.left() + 20.0, rect.center().y), Align2::LEFT_CENTER, label, font, INPUT_TEXT);
    focus_ring(ui, rect, &resp, 4);
    resp.widget_info(|| WidgetInfo::selected(Role::CheckBox, true, checked, label));
    resp.clicked()
}

/// Badge (`.pill`).
pub fn pill(ui: &mut Ui, text: &str, green: bool) {
    let color = if green { LIME } else { hex(0xa4aec0) };
    let galley = ui.painter().layout_job(eyebrow(text, 10.5, color));
    let (rect, _) = ui.allocate_exact_size(galley.size() + Vec2::new(20.0, 12.0), Sense::hover());
    let fill = if green { hex(0x1b2418) } else { PANEL2 };
    ui.painter().rect_filled(rect, CornerRadius::same(255), fill);
    ui.painter().galley(rect.min + Vec2::new(10.0, 6.0), galley, color);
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
///
/// Au clavier, le champ focalisé accepte aussi ↑/↓ (jour suivant/précédent) sans ouvrir le
/// calendrier. `label` nomme le champ pour les lecteurs d'écran.
/// `today` : jour civil actuel dans le fuseau des données (bouton « Aujourd’hui »).
pub fn date_field(ui: &mut Ui, id: &str, label: &str, day: i32, width: f32, today: i32) -> Option<i32> {
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(width, 36.0), Sense::click());
    let resp = resp.on_hover_cursor(egui::CursorIcon::PointingHand);
    let p = ui.painter();
    let hovered = resp.hovered();
    p.rect(rect, CornerRadius::same(9), INPUT_BG, Stroke::new(1.0, if hovered { hex(0x343e4d) } else { BORDER }), StrokeKind::Inside);
    p.text(rect.left_center() + Vec2::new(10.0, 0.0), Align2::LEFT_CENTER, date_text(day), regular(12.0), INPUT_TEXT);
    p.text(rect.right_center() - Vec2::new(10.0, 0.0), Align2::RIGHT_CENTER, "▾", regular(11.0), MUTED);
    focus_ring(ui, rect, &resp, 9);
    let spoken_date = crate::format::day(day, false);
    resp.widget_info(|| WidgetInfo::labeled(Role::ComboBox, true, format!("{label} : {spoken_date}")));
    let state_id = Id::unique((id, "month"));
    let mut chosen = None;
    if resp.has_focus() {
        let step = ui.input(|i| i32::from(i.key_pressed(egui::Key::ArrowUp)) - i32::from(i.key_pressed(egui::Key::ArrowDown)));
        if step != 0 {
            chosen = Some(day + step);
        }
    }
    let popup = Popup::from_toggle_button_response(&resp).close_behavior(PopupCloseBehavior::CloseOnClickOutside);
    let popup_id = popup.get_id();
    // Fenêtre fermée : le mois affiché à la prochaine ouverture est celui de la date choisie.
    if !Popup::is_id_open(ui.ctx(), popup_id) {
        ui.data_mut(|d| d.remove::<(i32, u32)>(state_id));
    }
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
                ui.add_sized(Vec2::new(30.0, 18.0), egui::Label::new(RichText::new(&w[..2]).size(11.0).color(MUTED)));
            }
            ui.end_row();
            let mut d = start;
            while d < next_month {
                for _ in 0..7 {
                    let (_, _, dd) = time::civil(d);
                    let inside = d >= first && d < next_month;
                    let selected = d == day;
                    let text = RichText::new(dd.to_string()).size(12.0).color(if selected {
                        ON_LIME
                    } else if inside {
                        TEXT
                    } else {
                        fade(MUTED, 0.5)
                    });
                    let b = egui::Button::new(text)
                        .min_size(Vec2::new(30.0, 26.0))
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
                chosen = Some(today);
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

#[cfg(test)]
mod tests {
    use super::{Tip, fold, shorten};
    use crate::ui::theme::regular;
    use eframe::egui;

    /// Exécute `f` dans une image d'interface sans rendu.
    fn with_ui(f: impl Fn(&mut egui::Ui)) {
        let ctx = egui::Context::default();
        let mut out = ctx.run_ui(egui::RawInput::default(), |ui| f(ui));
        out.textures_delta.clear(); // aucun rendu ici
    }

    #[test]
    fn un_nom_trop_long_est_raccourci() {
        with_ui(|ui| {
            assert_eq!(shorten(ui, "Squat", regular(12.0), 200.0), "Squat");
            let long = "Développécouchéinclinéprisserrée".repeat(5);
            let short = shorten(ui, &long, regular(12.0), 200.0);
            assert!(short.ends_with('…') && long.starts_with(short.trim_end_matches('…')), "{short}");
            let width = ui.painter().layout_no_wrap(short, regular(12.0), egui::Color32::WHITE).size().x;
            assert!(width <= 200.0, "{width}");
        });
    }

    #[test]
    fn recherche_sans_accents_ni_majuscules() {
        assert_eq!(fold("Développé Couché"), "developpe couche");
        assert!(fold("Élévations latérales").contains(&fold("elevation")));
        assert!(fold("Hammer curl").contains(&fold("CURL")));
    }

    #[test]
    fn une_infobulle_ne_reste_pas_au_dessus_d_un_dialogue() {
        let ctx = egui::Context::default();
        let mut events = vec![egui::Event::PointerMoved(egui::pos2(50.0, 50.0))];
        let mut open = Vec::new();
        for frame in 0..40 {
            let screen = egui::Rect::from_min_size(egui::Pos2::ZERO, egui::vec2(400.0, 400.0));
            let input = egui::RawInput {
                screen_rect: Some(screen),
                events: std::mem::take(&mut events),
                time: Some(frame as f64 * 0.1),
                ..Default::default()
            };
            let mut out = ctx.run_ui(input, |ui| {
                let (_, resp) = ui.allocate_exact_size(egui::vec2(100.0, 100.0), egui::Sense::hover());
                open.push(resp.is_tooltip_open());
                resp.tip("Groupe musculaire");
                if frame >= 20 {
                    egui::Modal::new(egui::Id::unique("dialogue")).show(ui.ctx(), |ui| ui.set_min_size(egui::vec2(300.0, 300.0)));
                }
            });
            out.textures_delta.clear(); // aucun rendu ici
        }
        assert!(open[19], "l'infobulle s'ouvre au survol");
        assert!(!open[39], "elle se ferme sous le dialogue");
    }
}
