//! Couleurs, polices et style : mêmes valeurs que la feuille de style de la version Electron.

use eframe::egui::{self, Color32, CornerRadius, FontData, FontDefinitions, FontFamily, FontId, Margin, Stroke, Vec2};
use std::sync::Arc;

pub const fn hex(rgb: u32) -> Color32 {
    Color32::from_rgb((rgb >> 16) as u8, (rgb >> 8) as u8, rgb as u8)
}

pub const BG: Color32 = hex(0x0b0e14);
pub const SIDEBAR: Color32 = hex(0x0e1118);
pub const PANEL: Color32 = hex(0x12161e);
pub const PANEL2: Color32 = hex(0x171c26);
pub const BORDER: Color32 = hex(0x252b36);
pub const TEXT: Color32 = hex(0xedf0f5);
pub const MUTED: Color32 = hex(0x8993a7);
pub const LIME: Color32 = hex(0xb8ed80);
pub const CYAN: Color32 = hex(0x74cedb);
pub const ORANGE: Color32 = hex(0xe9b67a);
pub const RED: Color32 = hex(0xee9296);
pub const INPUT_BG: Color32 = hex(0x121720);
pub const INPUT_TEXT: Color32 = hex(0xb3bdcc);
pub const GRID_LINE: Color32 = hex(0x252c37);
pub const CHART_TEXT: Color32 = hex(0x737f93);
pub const NOTE: Color32 = hex(0x778399);
pub const ROW_LINE: Color32 = hex(0x202733);
pub const TRACK: Color32 = hex(0x242c36);
pub const DIALOG: Color32 = hex(0x131923);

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
            w.corner_radius = CornerRadius::same(6);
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
        style.text_styles.insert(egui::TextStyle::Body, regular(12.0));
        style.text_styles.insert(egui::TextStyle::Button, regular(11.0));
        style.text_styles.insert(egui::TextStyle::Small, regular(10.0));
        style.text_styles.insert(egui::TextStyle::Heading, strong(20.0));
        style.text_styles.insert(egui::TextStyle::Monospace, FontId::monospace(12.0));
        style.url_in_tooltip = false;
    });
}
