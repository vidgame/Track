//! Icônes : chemins SVG (grille 24 × 24) convertis en polylignes et dessinés au trait.

use crate::page::PageId;
use eframe::egui::{Color32, Painter, Pos2, Rect, Shape, Stroke, Vec2, pos2};

pub fn path(page: PageId) -> &'static str {
    match page {
        PageId::Overview => "M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z",
        PageId::Exercises => "M3 9v6 M6 6v12 M18 6v12 M21 9v6 M6 12h12",
        PageId::Sessions => "M5 5h14v16H5z M8 2v6 M16 2v6 M5 10h14 M8 14h3 M14 14h2 M8 18h3",
        PageId::Volume => "M4 20V10h4v10 M10 20V4h4v16 M16 20V7h4v13",
        PageId::Activity => "M2 12h5l3-8 4 16 3-8h5",
        PageId::Compare => "M4 6h16 M16 2l4 4-4 4 M20 18H4 M8 14l-4 4 4 4",
        PageId::Goals => "M12 3a9 9 0 1 0 9 9 M12 7a5 5 0 1 0 5 5 M12 12l8-8 M16 4h4v4",
        PageId::Records => "M4 4h16v16H4z M4 9h16 M9 9v11",
        PageId::Methods => "M12 16v-5 M12 7v1 M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0",
        PageId::Lab => "M9 3h6 M10 3v7L4 20h16l-6-10V3 M8 14h8",
    }
}

/// Icônes d'interface (même style que la navigation).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Glyph {
    Upload,
    Download,
    Refresh,
    Help,
    Info,
    Calendar,
    Clock,
    Flame,
    Steps,
    Weight,
    Trophy,
    Layers,
    Repeat,
    TrendUp,
    TrendDown,
    Target,
    Bars,
    Chart,
    Zap,
    Sparkle,
    Alert,
    File,
    Cloud,
    Play,
    Filter,
    Search,
    Close,
    Check,
    Table,
    Compare,
    Lock,
    Monitor,
    ArrowLeft,
}

impl Glyph {
    pub fn path(self) -> &'static str {
        match self {
            Glyph::Upload => "M12 15V3 M7 8l5-5 5 5 M4 15v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4",
            Glyph::Download => "M12 3v12 M7 10l5 5 5-5 M4 15v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4",
            Glyph::Refresh => "M20 12a8 8 0 1 1-2.4-5.7 M20 4v5h-5",
            Glyph::Help => "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0 M9.5 9.5a2.5 2.5 0 1 1 2.5 2.5v1.5 M12 17v.4",
            Glyph::Info => "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0 M12 16v-5 M12 7.6v.4",
            Glyph::Calendar => "M4 5h16v16H4z M8 2v6 M16 2v6 M4 10h16",
            Glyph::Clock => "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0 M12 7v5l3 2",
            Glyph::Flame => "M12 22a7 7 0 0 1-7-7l3-5 2.5 3L13 2l6 9v4a7 7 0 0 1-7 7z",
            Glyph::Steps => "M5 7a2.5 3.5 0 1 1 5 0v6H5z M14 13a2.5 3.5 0 1 1 5 0v6h-5z M5 16h5 M14 22h5",
            Glyph::Weight => "M5 21h14l-2-12H7z M15 9a3 3 0 1 0-6 0",
            Glyph::Trophy => "M8 21h8 M12 16v5 M7 4h10v5a5 5 0 0 1-10 0z M7 6H4v1a3 3 0 0 0 3 3 M17 6h3v1a3 3 0 0 1-3 3",
            Glyph::Layers => "M12 3l9 5-9 5-9-5z M3 13l9 5 9-5 M3 17.5l9 5 9-5",
            Glyph::Repeat => "M17 2l4 4-4 4 M3 12V9a3 3 0 0 1 3-3h15 M7 22l-4-4 4-4 M21 12v3a3 3 0 0 1-3 3H3",
            Glyph::TrendUp => "M3 17l6-6 4 4 8-8 M15 7h6v6",
            Glyph::TrendDown => "M3 7l6 6 4-4 8 8 M15 17h6v-6",
            Glyph::Target => "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0 M17 12a5 5 0 1 1-10 0 5 5 0 0 1 10 0 M13 12a1 1 0 1 1-2 0 1 1 0 0 1 2 0",
            Glyph::Bars => "M4 20V10h4v10 M10 20V4h4v16 M16 20V7h4v13",
            Glyph::Chart => "M3 3v18h18 M7 15l4-5 3 3 5-7",
            Glyph::Zap => "M13 2L4 14h7l-1 8 9-12h-7z",
            Glyph::Sparkle => "M12 3l2 6 6 2-6 2-2 6-2-6-6-2 6-2z M19 3v4 M17 5h4",
            Glyph::Alert => "M12 9v4 M12 16.6v.4 M10.3 4L2.5 18a2 2 0 0 0 1.7 3h15.6a2 2 0 0 0 1.7-3L13.7 4a2 2 0 0 0-3.4 0z",
            Glyph::File => "M14 3H6v18h12V7z M14 3v4h4 M9 13h6 M9 17h6",
            Glyph::Cloud => "M7 19h10a4 4 0 0 0 .6-8 6 6 0 0 0-11.4 1.5A3.5 3.5 0 0 0 7 19z",
            Glyph::Play => "M7 4l13 8-13 8z",
            Glyph::Filter => "M3 5h18l-7 8v6l-4 2v-8z",
            Glyph::Search => "M18 11a7 7 0 1 1-14 0 7 7 0 0 1 14 0 M21 21l-5-5",
            Glyph::Close => "M6 6l12 12 M18 6L6 18",
            Glyph::Check => "M5 12l5 5 9-10",
            Glyph::Table => "M4 4h16v16H4z M4 9h16 M9 9v11",
            Glyph::Compare => "M4 6h16 M16 2l4 4-4 4 M20 18H4 M8 14l-4 4 4 4",
            Glyph::Lock => "M5 11h14v10H5z M8 11V8a4 4 0 0 1 8 0v3",
            Glyph::Monitor => "M3 4h18v12H3z M8 21h8 M12 16v5",
            Glyph::ArrowLeft => "M19 12H5 M12 19l-7-7 7-7",
        }
    }
}

/// Icône d'une carte chiffrée, déduite de son libellé.
pub fn metric_glyph(label: &str, value: &str) -> Glyph {
    let l = label.to_lowercase();
    let has = |w: &str| l.contains(w);
    if has("record") {
        Glyph::Trophy
    } else if has("évolution") || has("écart première") {
        if value.trim_start().starts_with('-') || value.trim_start().starts_with('−') { Glyph::TrendDown } else { Glyph::TrendUp }
    } else if has("corrélation") {
        Glyph::Chart
    } else if has("force") {
        Glyph::Zap
    } else if has("calorie") {
        Glyph::Flame
    } else if has("pas ") || l.starts_with("pas") {
        Glyph::Steps
    } else if has("1rm") || has("charge") || has("poids") {
        Glyph::Weight
    } else if has("volume") || has("tonnage") {
        Glyph::Bars
    } else if has("répétition") {
        Glyph::Repeat
    } else if has("série") {
        Glyph::Layers
    } else if has("écart") || has("fenêtre") || has("durée") {
        Glyph::Clock
    } else if has("jour") || has("séance") {
        Glyph::Calendar
    } else {
        Glyph::Sparkle
    }
}

/// Dessine une icône d'interface dans `rect`.
pub fn glyph(painter: &Painter, rect: Rect, g: Glyph, color: Color32) {
    paint_path(painter, rect, g.path(), color);
}

/// Sous-chemins d'un tracé SVG (commandes M, L, H, V, Z, A, absolues ou relatives).
pub fn polylines(d: &str) -> Vec<Vec<Pos2>> {
    let mut tokens: Vec<String> = Vec::new();
    let mut cur = String::new();
    for c in d.chars() {
        if c.is_ascii_alphabetic() {
            if !cur.is_empty() {
                tokens.push(std::mem::take(&mut cur));
            }
            tokens.push(c.to_string());
        } else if c == '-' {
            if !cur.is_empty() && !cur.ends_with('e') {
                tokens.push(std::mem::take(&mut cur));
            }
            cur.push(c);
        } else if c == ' ' || c == ',' {
            if !cur.is_empty() {
                tokens.push(std::mem::take(&mut cur));
            }
        } else {
            cur.push(c);
        }
    }
    if !cur.is_empty() {
        tokens.push(cur);
    }
    let mut out: Vec<Vec<Pos2>> = Vec::new();
    let mut p = pos2(0.0, 0.0);
    let mut start = p;
    let mut cmd = 'M';
    let mut i = 0;
    let num = |i: &mut usize| -> f32 {
        let v = tokens.get(*i).and_then(|t| t.parse().ok()).unwrap_or(0.0);
        *i += 1;
        v
    };
    while i < tokens.len() {
        if let Some(c) = tokens[i].chars().next().filter(|c| c.is_ascii_alphabetic()) {
            cmd = c;
            i += 1;
            if cmd == 'z' || cmd == 'Z' {
                if let Some(last) = out.last_mut() {
                    last.push(start);
                }
                p = start;
                continue;
            }
        }
        let rel = cmd.is_ascii_lowercase();
        let base = if rel { p.to_vec2() } else { Vec2::ZERO };
        match cmd.to_ascii_uppercase() {
            'M' => {
                p = pos2(num(&mut i), num(&mut i)) + base;
                start = p;
                out.push(vec![p]);
                // Les coordonnées suivantes sont des segments.
                cmd = if rel { 'l' } else { 'L' };
            }
            'L' => {
                p = pos2(num(&mut i), num(&mut i)) + base;
                if let Some(l) = out.last_mut() {
                    l.push(p)
                }
            }
            'H' => {
                let x = num(&mut i);
                p = pos2(if rel { p.x + x } else { x }, p.y);
                if let Some(l) = out.last_mut() {
                    l.push(p)
                }
            }
            'V' => {
                let y = num(&mut i);
                p = pos2(p.x, if rel { p.y + y } else { y });
                if let Some(l) = out.last_mut() {
                    l.push(p)
                }
            }
            'A' => {
                let (rx, ry, rot, large, sweep) = (num(&mut i), num(&mut i), num(&mut i), num(&mut i), num(&mut i));
                let end = pos2(num(&mut i), num(&mut i)) + base;
                let pts = arc(p, end, rx, ry, rot, large != 0.0, sweep != 0.0);
                if let Some(l) = out.last_mut() {
                    l.extend(pts)
                }
                p = end;
            }
            _ => i += 1,
        }
    }
    out
}

/// Arc elliptique SVG (paramétrage par extrémités) approché par segments.
fn arc(from: Pos2, to: Pos2, rx: f32, ry: f32, rot_deg: f32, large: bool, sweep: bool) -> Vec<Pos2> {
    let (mut rx, mut ry) = (rx.abs(), ry.abs());
    if rx == 0.0 || ry == 0.0 {
        return vec![to];
    }
    let phi = rot_deg.to_radians();
    let (sin, cos) = phi.sin_cos();
    let dx = (from.x - to.x) / 2.0;
    let dy = (from.y - to.y) / 2.0;
    let x1 = cos * dx + sin * dy;
    let y1 = -sin * dx + cos * dy;
    let lambda = (x1 * x1) / (rx * rx) + (y1 * y1) / (ry * ry);
    if lambda > 1.0 {
        rx *= lambda.sqrt();
        ry *= lambda.sqrt();
    }
    let num = (rx * rx * ry * ry - rx * rx * y1 * y1 - ry * ry * x1 * x1).max(0.0);
    let den = rx * rx * y1 * y1 + ry * ry * x1 * x1;
    let mut coef = if den == 0.0 { 0.0 } else { (num / den).sqrt() };
    if large == sweep {
        coef = -coef;
    }
    let cx1 = coef * rx * y1 / ry;
    let cy1 = -coef * ry * x1 / rx;
    let cx = cos * cx1 - sin * cy1 + (from.x + to.x) / 2.0;
    let cy = sin * cx1 + cos * cy1 + (from.y + to.y) / 2.0;
    let angle = |ux: f32, uy: f32, vx: f32, vy: f32| (ux * vy - uy * vx).atan2(ux * vx + uy * vy);
    let t1 = angle(1.0, 0.0, (x1 - cx1) / rx, (y1 - cy1) / ry);
    let mut dt = angle((x1 - cx1) / rx, (y1 - cy1) / ry, (-x1 - cx1) / rx, (-y1 - cy1) / ry);
    if !sweep && dt > 0.0 {
        dt -= std::f32::consts::TAU;
    } else if sweep && dt < 0.0 {
        dt += std::f32::consts::TAU;
    }
    let steps = ((dt.abs() / std::f32::consts::TAU) * 48.0).ceil().max(4.0) as usize;
    (1..=steps)
        .map(|k| {
            let t = t1 + dt * k as f32 / steps as f32;
            let (s, c) = t.sin_cos();
            pos2(cx + rx * c * cos - ry * s * sin, cy + rx * c * sin + ry * s * cos)
        })
        .collect()
}

/// Dessine l'icône d'une page dans `rect`.
pub fn paint(painter: &Painter, rect: Rect, page: PageId, color: Color32) {
    paint_path(painter, rect, path(page), color);
}

/// Dessine un tracé 24 × 24 dans `rect`.
fn paint_path(painter: &Painter, rect: Rect, d: &str, color: Color32) {
    let scale = rect.width() / 24.0;
    let stroke = Stroke::new(1.6 * scale.max(0.75), color);
    for line in polylines(d) {
        let pts: Vec<Pos2> = line.iter().map(|p| rect.min + p.to_vec2() * scale).collect();
        if pts.len() >= 2 {
            painter.add(Shape::line(pts.clone(), stroke));
            // Extrémités arrondies.
            for p in [pts[0], pts[pts.len() - 1]] {
                painter.circle_filled(p, stroke.width / 2.0, color);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn paths_parse() {
        let lines = polylines(path(PageId::Overview));
        assert_eq!(lines.len(), 4);
        assert_eq!(lines[0], vec![pos2(3.0, 3.0), pos2(10.0, 3.0), pos2(10.0, 10.0), pos2(3.0, 10.0), pos2(3.0, 3.0)]);
        let act = polylines(path(PageId::Activity));
        assert_eq!(act[0].last().copied(), Some(pos2(22.0, 12.0)));
        // Cercle complet : retour au point de départ.
        let m = polylines(path(PageId::Methods));
        let circle = &m[2];
        let last = circle.last().unwrap();
        assert!((last.x - 21.0).abs() < 0.01 && (last.y - 12.0).abs() < 0.01);
        assert!(circle.iter().any(|p| (p.x - 3.0).abs() < 0.2));
        for page in PageId::NAV {
            assert!(!polylines(path(page)).is_empty());
        }
        // Chaque icône d'interface donne au moins un trait dans la grille.
        use Glyph::*;
        for g in [
            Upload, Download, Refresh, Help, Info, Calendar, Clock, Flame, Steps, Weight, Trophy, Layers, Repeat, TrendUp, TrendDown, Target, Bars,
            Chart, Zap, Sparkle, Alert, File, Cloud, Play, Filter, Search, Close, Check, Table, Compare, Lock,
        ] {
            let lines = polylines(g.path());
            assert!(!lines.is_empty(), "{g:?}");
            for p in lines.iter().flatten() {
                assert!((-0.5..=24.5).contains(&p.x) && (-0.5..=24.5).contains(&p.y), "{g:?} hors grille : {p:?}");
            }
        }
        assert_eq!(metric_glyph("Nouveaux records estimés", "41"), Trophy);
        assert_eq!(metric_glyph("Écart première → dernière", "-0,7"), TrendDown);
        assert_eq!(metric_glyph("Pas moyens", "8 306"), Steps);
    }
}
