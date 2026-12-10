//! Couleurs, polices et style : mêmes valeurs que la feuille de style de la version Electron.

use eframe::egui::{
    self, Color32, ColorImage, CornerRadius, FontData, FontDefinitions, FontFamily, FontId, Id, Margin, Pos2, Rect, Shape, Stroke, StrokeKind,
    TextureHandle, TextureId, TextureOptions, Vec2, epaint::RectShape, pos2,
};
use std::sync::Arc;

pub const fn hex(rgb: u32) -> Color32 {
    Color32::from_rgb((rgb >> 16) as u8, (rgb >> 8) as u8, rgb as u8)
}

pub const BG: Color32 = hex(0x090b0f);
pub const SIDEBAR: Color32 = hex(0x0c0f14);
pub const PANEL: Color32 = hex(0x11151c);
pub const PANEL2: Color32 = hex(0x171c25);
pub const BORDER: Color32 = hex(0x222833);
/// Filet très discret entre les lignes et autour des surfaces.
pub const HAIRLINE: Color32 = hex(0x1b212b);
pub const TEXT: Color32 = hex(0xedf0f5);
pub const MUTED: Color32 = hex(0x8993a7);
pub const LIME: Color32 = hex(0xb8ed80);
pub const CYAN: Color32 = hex(0x74cedb);
pub const ORANGE: Color32 = hex(0xe9b67a);
pub const RED: Color32 = hex(0xee9296);
pub const INPUT_BG: Color32 = hex(0x121720);
pub const INPUT_TEXT: Color32 = hex(0xb3bdcc);
pub const GRID_LINE: Color32 = hex(0x1c222c);
pub const CHART_TEXT: Color32 = hex(0x8a95a9);
/// Texte secondaire discret : contraste ≥ 5,5:1 sur le fond (WCAG AA).
pub const NOTE: Color32 = hex(0x8a95a9);
pub const ROW_LINE: Color32 = hex(0x1a2029);
pub const TRACK: Color32 = hex(0x242c36);
pub const DIALOG: Color32 = hex(0x131923);
/// Anneau de focus clavier, visible sur tous les contrôles.
pub const FOCUS: Color32 = hex(0xd6f5b3);
/// Texte posé sur le vert (boutons principaux, sélection).
pub const ON_LIME: Color32 = hex(0x172113);

// ── Surfaces et dégradés ────────────────────────────────────────────────────────────────────

/// Texture de dégradé, créée une fois et gardée dans la mémoire d'egui.
fn gradient(ctx: &egui::Context, name: &'static str, alpha: impl Fn(f32, f32) -> f32) -> TextureId {
    let id = Id::unique(("gradient", name));
    if let Some(t) = ctx.data(|d| d.get_temp::<TextureHandle>(id)) {
        return t.id();
    }
    const N: usize = 64;
    let mut pixels = Vec::with_capacity(N * N);
    for y in 0..N {
        for x in 0..N {
            let a = alpha(x as f32 / (N - 1) as f32, y as f32 / (N - 1) as f32).clamp(0.0, 1.0);
            pixels.push(Color32::from_white_alpha((a * 255.0).round() as u8));
        }
    }
    let handle = ctx.load_texture(name, ColorImage::new([N, N], pixels), TextureOptions::LINEAR);
    let tex = handle.id();
    ctx.data_mut(|d| d.insert_temp(id, handle));
    tex
}

/// Poing et haltère du logo de l'app mobile (sans le lettrage), pour la marque de la barre latérale.
pub fn brand_texture(ctx: &egui::Context) -> Option<(TextureId, Vec2)> {
    const PNG: &[u8] = include_bytes!("../../assets/brand-fist.png");
    let id = Id::unique("brand_fist");
    if let Some(t) = ctx.data(|d| d.get_temp::<TextureHandle>(id)) {
        return Some((t.id(), t.resolution_vec2()));
    }
    let icon = eframe::icon_data::from_png_bytes(PNG).ok()?;
    let image = ColorImage::from_rgba_unmultiplied([icon.width as usize, icon.height as usize], &icon.rgba);
    let handle = ctx.load_texture("brand_fist", image, TextureOptions::LINEAR.with_mipmap_mode(Some(egui::TextureFilter::Linear)));
    let out = (handle.id(), handle.resolution_vec2());
    ctx.data_mut(|d| d.insert_temp(id, handle));
    Some(out)
}

/// Halo radial depuis le coin supérieur droit.
pub fn glow_texture(ctx: &egui::Context) -> TextureId {
    gradient(ctx, "glow", |x, y| {
        let d = ((1.0 - x).powi(2) + y.powi(2)).sqrt() / 1.15;
        (1.0 - d).max(0.0).powf(1.8)
    })
}

/// Halo radial centré (lueurs d'ambiance).
pub fn orb_texture(ctx: &egui::Context) -> TextureId {
    gradient(ctx, "orb", |x, y| {
        let d = ((x - 0.5).powi(2) + (y - 0.5).powi(2)).sqrt() * 2.0;
        (1.0 - d).max(0.0).powf(2.2)
    })
}

/// Dégradé vertical, opaque en haut.
pub fn fade_texture(ctx: &egui::Context) -> TextureId {
    gradient(ctx, "fade", |_, y| (1.0 - y).powf(1.4))
}

const FULL_UV: Rect = Rect::from_min_max(Pos2::ZERO, pos2(1.0, 1.0));

/// Rectangle arrondi rempli par une texture de dégradé teintée.
pub fn textured(rect: Rect, radius: u8, tex: TextureId, tint: Color32) -> Shape {
    Shape::Rect(RectShape::filled(rect, CornerRadius::same(radius), tint).with_texture(tex, FULL_UV))
}

/// Surface de carte : ombre douce, fond, halo optionnel, filet et reflet sur le bord haut.
pub fn surface(ctx: &egui::Context, rect: Rect, radius: u8, fill: Color32, tint: Option<Color32>) -> Shape {
    let mut shapes = Vec::with_capacity(5);
    let shadow = egui::Shadow { offset: [0, 10], blur: 30, spread: 0, color: Color32::from_black_alpha(70) };
    shapes.push(Shape::Rect(shadow.as_shape(rect, CornerRadius::same(radius))));
    shapes.push(Shape::Rect(RectShape::filled(rect, CornerRadius::same(radius), fill)));
    if let Some(tint) = tint {
        shapes.push(textured(rect, radius, glow_texture(ctx), tint));
    }
    shapes.push(Shape::Rect(RectShape::stroke(rect, CornerRadius::same(radius), Stroke::new(1.0, HAIRLINE), StrokeKind::Inside)));
    let r = f32::from(radius);
    shapes.push(Shape::line_segment(
        [pos2(rect.left() + r, rect.top() + 0.5), pos2(rect.right() - r, rect.top() + 0.5)],
        Stroke::new(1.0, Color32::from_white_alpha(9)),
    ));
    Shape::Vec(shapes)
}

/// Texte en petites capitales espacées (étiquettes, en-têtes de colonnes).
pub fn eyebrow(text: &str, size: f32, color: Color32) -> egui::text::LayoutJob {
    egui::text::LayoutJob::single_section(
        text.to_uppercase(),
        egui::TextFormat { font_id: regular(size), color, extra_letter_spacing: 0.9, ..Default::default() },
    )
}

/// Police semi-grasse (titres, boutons, valeurs).
pub fn bold() -> FontFamily {
    FontFamily::Name("bold".into())
}

pub fn regular(size: f32) -> FontId {
    FontId::new(size, FontFamily::Proportional)
}

pub fn strong(size: f32) -> FontId {
    FontId::new(size, bold())
}

/// Polices du système en tête, polices d'egui en secours.
pub fn install_fonts(ctx: &egui::Context) {
    let sys = crate::fonts::system();
    let mut defs = FontDefinitions::default();
    let defaults = defs.families.get(&FontFamily::Proportional).cloned().unwrap_or_default();
    let mut add = |name: &str, file: &Option<crate::fonts::FontFile>| -> Option<String> {
        let f = file.as_ref()?;
        let blob: Arc<dyn AsRef<[u8]> + Send + Sync> = f.bytes.clone();
        defs.font_data.insert(name.to_owned(), Arc::new(FontData::from_blob(blob, 0)));
        Some(name.to_owned())
    };
    let regular = add("system-regular", &sys.regular);
    let semibold = add("system-bold", &sys.bold);
    let symbols = add("system-symbols", &sys.symbols);
    let chain = |first: Option<String>| -> Vec<String> { first.into_iter().chain(symbols.clone()).chain(defaults.iter().cloned()).collect() };
    let prop = chain(regular.clone());
    let bold_chain = chain(semibold.or(regular));
    defs.families.insert(FontFamily::Proportional, prop);
    defs.families.insert(bold(), bold_chain);
    if let Some(mono) = defs.families.get_mut(&FontFamily::Monospace)
        && let Some(s) = &symbols
    {
        mono.push(s.clone());
    }
    ctx.set_fonts(defs);
}

pub fn apply_style(ctx: &egui::Context) {
    ctx.all_styles_mut(|style| {
        style.visuals = egui::Visuals::dark();
        let v = &mut style.visuals;
        v.panel_fill = BG;
        v.window_fill = DIALOG;
        v.window_stroke = Stroke::new(1.0, hex(0x343f4f));
        v.window_corner_radius = CornerRadius::same(10);
        v.menu_corner_radius = CornerRadius::same(8);
        v.extreme_bg_color = INPUT_BG;
        v.text_edit_bg_color = Some(INPUT_BG);
        v.faint_bg_color = PANEL2;
        v.hyperlink_color = LIME;
        v.selection.bg_fill = hex(0x303744);
        v.selection.stroke = Stroke::new(1.0, TEXT);
        v.override_text_color = None;
        v.window_shadow = egui::Shadow { offset: [0, 20], blur: 80, spread: 0, color: Color32::from_black_alpha(140) };
        v.popup_shadow = egui::Shadow { offset: [0, 8], blur: 24, spread: 0, color: Color32::from_black_alpha(110) };
        for (w, fill, stroke) in [
            (&mut v.widgets.noninteractive, PANEL, BORDER),
            (&mut v.widgets.inactive, INPUT_BG, BORDER),
            (&mut v.widgets.hovered, hex(0x171d28), hex(0x343e4d)),
            (&mut v.widgets.active, hex(0x1b222e), hex(0x3c4757)),
            (&mut v.widgets.open, hex(0x171d28), hex(0x343e4d)),
        ] {
            w.bg_fill = fill;
            w.weak_bg_fill = fill;
            w.bg_stroke = Stroke::new(1.0, stroke);
            w.corner_radius = CornerRadius::same(9);
            w.expansion = 0.0;
        }
        v.widgets.noninteractive.fg_stroke = Stroke::new(1.0, TEXT);
        v.widgets.inactive.fg_stroke = Stroke::new(1.0, INPUT_TEXT);
        v.widgets.hovered.fg_stroke = Stroke::new(1.0, TEXT);
        v.widgets.active.fg_stroke = Stroke::new(1.0, TEXT);
        v.widgets.open.fg_stroke = Stroke::new(1.0, TEXT);
        v.text_cursor.stroke = Stroke::new(1.5, LIME);

        let s = &mut style.spacing;
        s.item_spacing = Vec2::new(8.0, 6.0);
        s.button_padding = Vec2::new(11.0, 7.0);
        s.interact_size = Vec2::new(24.0, 30.0);
        s.menu_margin = Margin::same(6);
        s.combo_height = 320.0;
        s.tooltip_width = 360.0;
        s.scroll.bar_width = 8.0;
        s.scroll.floating = true;

        style.interaction.tooltip_delay = 0.05;
        style.interaction.show_tooltips_only_when_still = false;
        style.interaction.selectable_labels = false;
        style.text_styles.insert(egui::TextStyle::Body, regular(13.0));
        style.text_styles.insert(egui::TextStyle::Button, regular(12.0));
        style.text_styles.insert(egui::TextStyle::Small, regular(11.0));
        style.text_styles.insert(egui::TextStyle::Heading, strong(20.0));
        style.text_styles.insert(egui::TextStyle::Monospace, FontId::monospace(12.0));
        style.url_in_tooltip = false;
    });
}
