//! Rapport PDF de la page affichée (A4 paysage, thème clair), comme l'impression de la version
//! Electron : mêmes blocs que l'écran, sans les commandes interactives. Les polices du système
//! sont intégrées en sous-ensemble (seuls les glyphes utilisés) et le texte reste sélectionnable.
//!
//! La mise en page se fait en pixels CSS (1 px = 0,75 pt) : chaque bloc devient une liste de
//! tranches insécables, réparties ensuite sur les pages ; les cartes trop hautes pour une page
//! sont coupées entre deux tranches (lignes de tableau, graphiques).

use crate::analysis::InsightKind;
use crate::fonts;
use crate::page::*;
use pdf_writer::types::{CidFontType, FontFlags, SystemInfo, UnicodeCmap};
use pdf_writer::{Content, Filter, Finish, Name, Pdf, Rect, Ref, Str, TextStr};
use std::collections::{BTreeMap, HashMap};

/// Contenu du rapport : la page, les avertissements affichés au-dessus et le pied de page.
pub struct Report {
    pub page: Page,
    pub notices: Vec<String>,
    pub footer: String,
}

// ── Géométrie ─────────────────────────────────────────────────────────────────────────────────

const PT: f32 = 0.75;
const PAGE_W: f32 = 841.89;
const PAGE_H: f32 = 595.28;
/// 12 mm.
const MARGIN: f32 = 34.016;
/// Zone imprimable en pixels CSS.
const W: f32 = (PAGE_W - 2.0 * MARGIN) / PT;
const H: f32 = (PAGE_H - 2.0 * MARGIN) / PT;
const CARD_PAD: f32 = 22.0;

// ── Couleurs (feuille d'impression) ───────────────────────────────────────────────────────────

const INK: u32 = 0x152016;
const BODY: u32 = 0x18241b;
const MUTED: u32 = 0x526054;
const NOTE: u32 = 0x6d7a70;
const BORDER: u32 = 0xcccccc;
const RULE: u32 = 0xdddddd;
const HEAD: u32 = 0x778399;
const GREEN: u32 = 0x3f7a1f;
const RED: u32 = 0xc0392b;
const ORANGE: u32 = 0xb8650f;
const CYAN: u32 = 0x1f7f8c;
const GRID: u32 = 0xd5d9d3;
/// Niveaux du calendrier, lisibles sur papier.
const LEVELS: [u32; 5] = [0xe4e8e1, 0xc9e3ae, 0x9fcb72, 0x73a849, 0x4c8a2a];

// ── Polices ───────────────────────────────────────────────────────────────────────────────────

#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
enum Style {
    Regular,
    Bold,
}

struct Face {
    data: &'static [u8],
    face: ttf_parser::Face<'static>,
    upem: f32,
    remap: subsetter::GlyphRemapper,
    /// Glyphes utilisés (identifiant du sous-ensemble) → caractère et chasse.
    used: BTreeMap<u16, (char, u16)>,
}

#[derive(Clone, Copy)]
struct Glyph {
    face: usize,
    gid: u16,
    /// Chasse pour une taille de 1.
    advance: f32,
}

struct Fonts {
    faces: Vec<Face>,
    chains: [Vec<usize>; 2],
    cache: HashMap<(Style, char), (Glyph, char)>,
}

impl Fonts {
    fn load() -> Fonts {
        let sys = fonts::system();
        let mut faces: Vec<Face> = Vec::new();
        let mut add = |data: &'static [u8]| -> Option<usize> {
            if let Some(i) = faces.iter().position(|f| std::ptr::eq(f.data, data)) {
                return Some(i);
            }
            let face = ttf_parser::Face::parse(data, 0).ok()?;
            let upem = f32::from(face.units_per_em().max(1));
            faces.push(Face { data, face, upem, remap: subsetter::GlyphRemapper::new(), used: BTreeMap::new() });
            Some(faces.len() - 1)
        };
        let regular = sys.regular.as_ref().and_then(|f| add(f.bytes.as_slice()));
        let bold = sys.bold.as_ref().and_then(|f| add(f.bytes.as_slice()));
        let symbols = sys.symbols.as_ref().and_then(|f| add(f.bytes.as_slice()));
        // Police d'egui, toujours présente : le rapport reste lisible sans police système.
        let fallback = add(epaint_default_fonts::UBUNTU_LIGHT);
        let chain = |first: Option<usize>| {
            let mut v: Vec<usize> = Vec::new();
            for i in [first, regular, symbols, fallback].into_iter().flatten() {
                if !v.contains(&i) {
                    v.push(i);
                }
            }
            v
        };
        let chains = [chain(regular), chain(bold.or(regular))];
        Fonts { faces, chains, cache: HashMap::new() }
    }

    fn chain(&self, style: Style) -> &[usize] {
        &self.chains[style as usize]
    }

    /// Glyphe d'un caractère : première police qui le contient, sinon un substitut.
    fn glyph(&mut self, style: Style, c: char) -> (Glyph, char) {
        if let Some(g) = self.cache.get(&(style, c)) {
            return *g;
        }
        let substitutes: &[char] = match c {
            '\u{202f}' | '\u{a0}' | '\u{2009}' | '\u{2007}' => &[' '],
            '’' | '‘' => &['\''],
            '“' | '”' | '«' | '»' => &['"'],
            '−' | '–' | '—' => &['-'],
            '…' => &['.'],
            '★' => &['*'],
            '→' | '↗' => &['>'],
            _ => &[],
        };
        let found = std::iter::once(c).chain(substitutes.iter().copied()).find_map(|ch| {
            self.chain(style).iter().find_map(|&i| {
                let f = &self.faces[i];
                let gid = f.face.glyph_index(ch)?;
                let adv = f.face.glyph_hor_advance(gid).unwrap_or(0);
                Some((Glyph { face: i, gid: gid.0, advance: f32::from(adv) / f.upem }, ch))
            })
        });
        let g = found.unwrap_or_else(|| {
            let i = self.chain(style)[0];
            let f = &self.faces[i];
            (Glyph { face: i, gid: 0, advance: f32::from(f.face.glyph_hor_advance(ttf_parser::GlyphId(0)).unwrap_or(0)) / f.upem }, c)
        });
        self.cache.insert((style, c), g);
        g
    }

    fn width(&mut self, text: &str, style: Style, size: f32, spacing: f32) -> f32 {
        text.chars().map(|c| self.glyph(style, c).0.advance * size + spacing).sum()
    }

    /// Ascendante et descendante (positives, pour une taille de 1) de la police principale.
    fn metrics(&self, style: Style) -> (f32, f32) {
        let f = &self.faces[self.chain(style)[0]];
        (f32::from(f.face.ascender()) / f.upem, -f32::from(f.face.descender()) / f.upem)
    }

    /// Hauteur de ligne « normale » (CSS) pour une taille.
    fn normal(&self, style: Style, size: f32) -> f32 {
        let f = &self.faces[self.chain(style)[0]];
        let (a, d) = self.metrics(style);
        ((a + d + f32::from(f.face.line_gap().max(0)) / f.upem) * size).ceil()
    }

    /// Ligne de base d'une ligne de hauteur `lh` commençant en `top`.
    fn baseline(&self, style: Style, size: f32, top: f32, lh: f32) -> f32 {
        let (a, d) = self.metrics(style);
        top + (lh - (a + d) * size) / 2.0 + a * size
    }

    /// Découpe en lignes (espaces, puis caractères pour les mots trop longs).
    fn wrap(&mut self, text: &str, style: Style, size: f32, max: f32) -> Vec<String> {
        let mut lines = Vec::new();
        for para in text.split('\n') {
            let mut line = String::new();
            let mut line_w = 0.0;
            let space = self.width(" ", style, size, 0.0);
            for word in para.split(' ').filter(|w| !w.is_empty()) {
                let ww = self.width(word, style, size, 0.0);
                if !line.is_empty() && line_w + space + ww > max {
                    lines.push(std::mem::take(&mut line));
                    line_w = 0.0;
                }
                if line.is_empty() && ww > max {
                    // Mot plus long que la ligne : coupé (`overflow-wrap: anywhere`).
                    for c in word.chars() {
                        let cw = self.width(c.encode_utf8(&mut [0; 4]), style, size, 0.0);
                        if !line.is_empty() && line_w + cw > max {
                            lines.push(std::mem::take(&mut line));
                            line_w = 0.0;
                        }
                        line.push(c);
                        line_w += cw;
                    }
                    continue;
                }
                if !line.is_empty() {
                    line.push(' ');
                    line_w += space;
                }
                line.push_str(word);
                line_w += ww;
            }
            lines.push(line);
        }
        lines
    }

    /// Glyphes à écrire (identifiants du sous-ensemble), groupés par police.
    fn encode(&mut self, text: &str, style: Style) -> Vec<(usize, Vec<u16>, f32)> {
        let mut runs: Vec<(usize, Vec<u16>, f32)> = Vec::new();
        for c in text.chars() {
            let (g, ch) = self.glyph(style, c);
            let face = &mut self.faces[g.face];
            let new = face.remap.remap(g.gid);
            let adv = face.face.glyph_hor_advance(ttf_parser::GlyphId(g.gid)).unwrap_or(0);
            face.used.entry(new).or_insert((ch, adv));
            match runs.last_mut() {
                Some(run) if run.0 == g.face => {
                    run.1.push(new);
                    run.2 += g.advance;
                }
                _ => runs.push((g.face, vec![new], g.advance)),
            }
        }
        runs
    }
}

// ── Liste d'affichage ─────────────────────────────────────────────────────────────────────────

#[derive(Clone, Debug)]
enum Op {
    /// Texte posé sur sa ligne de base.
    Text {
        x: f32,
        y: f32,
        text: String,
        style: Style,
        size: f32,
        color: u32,
        spacing: f32,
    },
    Rect {
        x: f32,
        y: f32,
        w: f32,
        h: f32,
        r: f32,
        fill: Option<u32>,
        stroke: Option<u32>,
    },
    Path {
        pts: Vec<[f32; 2]>,
        close: bool,
        fill: Option<(u32, f32)>,
        stroke: Option<(u32, f32)>,
        dash: Option<(f32, f32)>,
    },
    Circle {
        x: f32,
        y: f32,
        r: f32,
        fill: u32,
        alpha: f32,
        ring: Option<(u32, f32)>,
    },
}

impl Op {
    fn moved(&self, dx: f32, dy: f32) -> Op {
        let mut op = self.clone();
        match &mut op {
            Op::Text { x, y, .. } | Op::Rect { x, y, .. } | Op::Circle { x, y, .. } => {
                *x += dx;
                *y += dy;
            }
            Op::Path { pts, .. } => {
                for p in pts {
                    p[0] += dx;
                    p[1] += dy;
                }
            }
        }
        op
    }
}

#[derive(Clone, Copy)]
enum Align {
    Left,
    Center,
    Right,
}

/// Rôle d'une tranche dans un tableau : l'en-tête est répété en haut de chaque page de suite.
#[derive(Clone, Copy, Default, PartialEq, Eq)]
enum Part {
    #[default]
    Plain,
    Header,
    Row,
}

/// Tranche insécable : hauteur et dessin relatif à son coin supérieur gauche.
#[derive(Default)]
struct Leaf {
    h: f32,
    ops: Vec<Op>,
    part: Part,
}

enum Node {
    Leaf(Leaf),
    Space(f32),
    /// Carte encadrée, sécable entre ses tranches.
    Card(Vec<Node>),
}

/// Outils de mise en page.
struct Lay<'a> {
    fonts: &'a mut Fonts,
}

impl Lay<'_> {
    #[allow(clippy::too_many_arguments)]
    fn text(&mut self, ops: &mut Vec<Op>, x: f32, top: f32, lh: f32, text: &str, style: Style, size: f32, color: u32, align: Align) -> f32 {
        let w = self.fonts.width(text, style, size, 0.0);
        let x = match align {
            Align::Left => x,
            Align::Center => x - w / 2.0,
            Align::Right => x - w,
        };
        let y = self.fonts.baseline(style, size, top, lh);
        ops.push(Op::Text { x, y, text: text.to_owned(), style, size, color, spacing: 0.0 });
        w
    }

    /// Paragraphe ; renvoie sa hauteur.
    #[allow(clippy::too_many_arguments)]
    fn paragraph(&mut self, ops: &mut Vec<Op>, x: f32, top: f32, w: f32, text: &str, style: Style, size: f32, color: u32, lh: f32) -> f32 {
        let lines = self.fonts.wrap(text, style, size, w);
        let lh = if lh > 0.0 { (size * lh).round() } else { self.fonts.normal(style, size) };
        for (i, line) in lines.iter().enumerate() {
            self.text(ops, x, top + i as f32 * lh, lh, line, style, size, color, Align::Left);
        }
        lines.len() as f32 * lh
    }

    /// Tranche d'un paragraphe.
    fn para_leaf(&mut self, w: f32, text: &str, style: Style, size: f32, color: u32, lh: f32) -> Leaf {
        let mut ops = Vec::new();
        let h = self.paragraph(&mut ops, 0.0, 0.0, w, text, style, size, color, lh);
        Leaf { h, ops, ..Leaf::default() }
    }

    fn pill(&mut self, ops: &mut Vec<Op>, right: f32, top: f32, text: &str, green: bool) {
        let tw = self.fonts.width(text, Style::Regular, 9.0, 0.0);
        let lh = self.fonts.normal(Style::Regular, 9.0);
        let (w, h) = (tw + 16.0, lh + 10.0);
        ops.push(Op::Rect { x: right - w, y: top, w, h, r: 5.0, fill: None, stroke: Some(BORDER) });
        let color = if green { 0x2d5e1f } else { 0x344c39 };
        self.text(ops, right - w + 8.0, top + 5.0, lh, text, Style::Regular, 9.0, color, Align::Left);
    }

    // ── Blocs ────────────────────────────────────────────────────────────────────────────────

    fn heading(&mut self, page: PageId) -> Leaf {
        let mut ops = Vec::new();
        let eyebrow = "UNE VUE PLUS LOIN";
        let lh = self.fonts.normal(Style::Bold, 9.0);
        let y = self.fonts.baseline(Style::Bold, 9.0, 0.0, lh);
        ops.push(Op::Text { x: 0.0, y, text: eyebrow.into(), style: Style::Bold, size: 9.0, color: GREEN, spacing: 2.0 });
        let mut top = lh + 9.0;
        let lh1 = self.fonts.normal(Style::Bold, 28.0);
        let w = self.text(&mut ops, 0.0, top, lh1, page.title(), Style::Bold, 28.0, INK, Align::Left);
        self.text(&mut ops, w, top, lh1, ".", Style::Bold, 28.0, GREEN, Align::Left);
        top += lh1 + 8.0;
        top += self.paragraph(&mut ops, 0.0, top, W, page.description(), Style::Regular, 12.0, MUTED, 0.0);
        Leaf { h: top, ops, ..Leaf::default() }
    }

    fn notice(&mut self, notices: &[String]) -> Leaf {
        let mut ops = Vec::new();
        let mut body = Vec::new();
        let mut y = 13.0;
        for n in notices {
            y += self.paragraph(&mut body, 17.0, y, W - 34.0, n, Style::Regular, 11.0, 0x6b5725, 1.7);
        }
        let h = y + 13.0;
        ops.push(Op::Rect { x: 0.0, y: 0.0, w: W, h, r: 7.0, fill: Some(0xfff7dc), stroke: Some(0xe3d29a) });
        ops.extend(body);
        Leaf { h, ops, ..Leaf::default() }
    }

    fn metrics(&mut self, ms: &[Metric]) -> Leaf {
        let gap = 10.0;
        let n = ms.len().max(1) as f32;
        let cw = (W - gap * (n - 1.0)) / n;
        let mut bodies = Vec::new();
        let mut height: f32 = 0.0;
        for (i, m) in ms.iter().enumerate() {
            let x = i as f32 * (cw + gap) + 14.0;
            let iw = cw - 28.0;
            let mut ops = Vec::new();
            let mut y = 14.0;
            let lh = self.fonts.normal(Style::Regular, 10.0);
            y += self.paragraph(&mut ops, x, y, iw - 18.0, &m.label, Style::Regular, 10.0, MUTED, 0.0).max(13.0);
            self.text(&mut ops, x + iw, 14.0, lh, "↗", Style::Regular, 10.0, 0x6c785f, Align::Right);
            y += 15.0;
            let vlh = self.fonts.normal(Style::Bold, 25.0);
            let vw = self.text(&mut ops, x, y, vlh, &m.value, Style::Bold, 25.0, INK, Align::Left);
            if !m.unit.is_empty() {
                // Unité alignée sur la ligne de base de la valeur.
                let base = self.fonts.baseline(Style::Bold, 25.0, y, vlh);
                ops.push(Op::Text {
                    x: x + vw + 5.0,
                    y: base,
                    text: m.unit.clone(),
                    style: Style::Regular,
                    size: 12.0,
                    color: 0x6f8060,
                    spacing: 0.0,
                });
            }
            y += vlh + 10.0;
            y += self.paragraph(&mut ops, x, y, iw, &m.detail, Style::Regular, 10.0, MUTED, 1.5);
            height = height.max(y + 14.0);
            bodies.push(ops);
        }
        let mut ops = Vec::new();
        for i in 0..ms.len() {
            let x = i as f32 * (cw + gap);
            ops.push(Op::Rect { x, y: 0.0, w: cw, h: height, r: 10.0, fill: None, stroke: Some(BORDER) });
        }
        ops.extend(bodies.into_iter().flatten());
        Leaf { h: height, ops, ..Leaf::default() }
    }

    fn insights(&mut self, items: &[InsightCard]) -> Vec<Node> {
        let mut out = Vec::new();
        let gap = 18.0;
        let cw = (W - gap) / 2.0;
        for (row, chunk) in items.chunks(2).enumerate() {
            if row > 0 {
                out.push(Node::Space(gap));
            }
            let mut ops = Vec::new();
            let mut height: f32 = 0.0;
            let mut bodies = Vec::new();
            for (i, it) in chunk.iter().enumerate() {
                let x = i as f32 * (cw + gap) + 20.0;
                let iw = cw - 40.0;
                let mut b = Vec::new();
                let color = match it.kind {
                    Some(InsightKind::Good) => GREEN,
                    Some(InsightKind::Attention) => ORANGE,
                    _ => CYAN,
                };
                let mut y = 20.0;
                y += self.paragraph(&mut b, x, y, iw, &it.label, Style::Regular, 10.0, color, 0.0) + 14.0;
                y += self.paragraph(&mut b, x, y, iw, &it.title, Style::Bold, 12.0, INK, 0.0) + 10.0;
                y += self.paragraph(&mut b, x, y, iw, &it.text, Style::Regular, 10.0, MUTED, 1.8);
                height = height.max(y + 20.0);
                bodies.push(b);
            }
            for i in 0..chunk.len() {
                ops.push(Op::Rect { x: i as f32 * (cw + gap), y: 0.0, w: cw, h: height, r: 9.0, fill: None, stroke: Some(BORDER) });
            }
            ops.extend(bodies.into_iter().flatten());
            out.push(Node::Leaf(Leaf { h: height, ops, ..Leaf::default() }));
        }
        out
    }

    fn info_box(&mut self, text: &str) -> Leaf {
        let mut body = Vec::new();
        let h = self.paragraph(&mut body, 14.0, 14.0, W - 28.0, text, Style::Regular, 11.0, 0x364b3a, 1.8) + 28.0;
        let mut ops = vec![Op::Rect { x: 0.0, y: 0.0, w: W, h, r: 7.0, fill: Some(0xf0f4ef), stroke: Some(BORDER) }];
        ops.extend(body);
        Leaf { h, ops, ..Leaf::default() }
    }

    fn goal(&mut self, g: &GoalCard, w: f32) -> Leaf {
        let mut ops = Vec::new();
        let mut y = self.paragraph(&mut ops, 0.0, 0.0, w - 170.0, &g.name, Style::Bold, 14.0, INK, 0.0) + 8.0;
        y += self.paragraph(&mut ops, 0.0, y, w - 170.0, &g.detail, Style::Regular, 11.0, MUTED, 0.0);
        self.pill(&mut ops, w, 0.0, &g.pill, g.achieved);
        if let Some((p, note)) = &g.progress {
            y += 15.0;
            ops.push(Op::Rect { x: 0.0, y, w, h: 5.0, r: 2.5, fill: Some(RULE), stroke: None });
            let fw = w * (*p / 100.0).clamp(0.0, 1.0) as f32;
            if fw > 0.0 {
                ops.push(Op::Rect { x: 0.0, y, w: fw, h: 5.0, r: 2.5, fill: Some(0x8ab45f), stroke: None });
            }
            y += 5.0 + 14.0;
            y += self.paragraph(&mut ops, 0.0, y, w, note.trim_end(), Style::Regular, 9.0, NOTE, 0.0);
        }
        Leaf { h: y, ops, ..Leaf::default() }
    }

    /// Tranches d'une carte (sans le cadre), pour une largeur intérieure `w`.
    fn card_children(&mut self, c: &Card, w: f32) -> Vec<Node> {
        let mut out = Vec::new();
        let pill = match &c.extra {
            Some(HeadExtra::Pill(t, green)) => Some((t.as_str(), *green)),
            _ => None,
        };
        if !c.title.is_empty() || pill.is_some() {
            let mut ops = Vec::new();
            let tw = (w - if pill.is_some() { 172.0 } else { 0.0 }).max(120.0);
            let mut y = 0.0;
            if !c.title.is_empty() {
                y += self.paragraph(&mut ops, 0.0, 0.0, tw, &c.title, Style::Bold, 14.0, INK, 0.0) + 7.0;
            }
            if !c.subtitle.is_empty() {
                y += self.paragraph(&mut ops, 0.0, y, tw, &c.subtitle, Style::Regular, 10.0, MUTED, 1.6);
            }
            if let Some((t, green)) = pill {
                self.pill(&mut ops, w, 0.0, t, green);
                y = y.max(self.fonts.normal(Style::Regular, 9.0) + 10.0);
            }
            out.push(Node::Leaf(Leaf { h: y, ops, ..Leaf::default() }));
            out.push(Node::Space(22.0));
        }
        for (i, item) in c.body.iter().enumerate() {
            match item {
                Item::Line(l) => out.push(Node::Leaf(self.line(l, w))),
                Item::Scatter(s) => out.push(Node::Leaf(self.scatter(s, w))),
                Item::Empty(t) => {
                    let mut ops = Vec::new();
                    self.text(&mut ops, w / 2.0, 80.0, 20.0, t, Style::Regular, 12.0, MUTED, Align::Center);
                    out.push(Node::Leaf(Leaf { h: 180.0, ops, ..Leaf::default() }));
                }
                Item::Bars(b) => out.push(Node::Leaf(self.bars(b, w))),
                Item::Calendar(cal) => out.push(Node::Leaf(self.calendar(cal, w))),
                Item::Heat(h) => out.push(Node::Leaf(self.heat(h, w))),
                Item::Table(t) => out.extend(self.table(t, w).into_iter().map(Node::Leaf)),
                Item::Compare(t) => out.extend(self.compare(t, w).into_iter().map(Node::Leaf)),
                Item::Prose(t) => out.push(Node::Leaf(self.para_leaf(w, t, Style::Regular, 12.0, MUTED, 1.9))),
                Item::Muted(t) => out.push(Node::Leaf(self.para_leaf(w, t, Style::Regular, 12.0, MUTED, 0.0))),
                Item::Note(t) => {
                    out.push(Node::Space(20.0));
                    out.push(Node::Leaf(self.para_leaf(w, t, Style::Regular, 9.0, NOTE, 1.7)));
                }
                Item::Caption(a, b) => {
                    out.push(Node::Space(14.0));
                    let mut ops = Vec::new();
                    self.text(&mut ops, 0.0, 0.0, 12.0, a, Style::Regular, 9.0, NOTE, Align::Left);
                    self.text(&mut ops, w, 0.0, 12.0, b, Style::Regular, 9.0, NOTE, Align::Right);
                    out.push(Node::Leaf(Leaf { h: 12.0, ops, ..Leaf::default() }));
                }
                Item::BigNumber(v, unit) => {
                    let mut ops = Vec::new();
                    let lh = self.fonts.normal(Style::Bold, 42.0);
                    let vw = self.text(&mut ops, 0.0, 0.0, lh, v, Style::Bold, 42.0, INK, Align::Left);
                    let base = self.fonts.baseline(Style::Bold, 42.0, 0.0, lh);
                    ops.push(Op::Text { x: vw + 8.0, y: base, text: unit.clone(), style: Style::Regular, size: 14.0, color: MUTED, spacing: 0.0 });
                    out.push(Node::Leaf(Leaf { h: lh, ops, ..Leaf::default() }));
                    out.push(Node::Space(12.0));
                }
                Item::StatLine(a, b) => {
                    let mut ops = Vec::new();
                    self.text(&mut ops, 0.0, 0.0, 40.0, a, Style::Regular, 11.0, MUTED, Align::Left);
                    self.text(&mut ops, w, 0.0, 40.0, b, Style::Bold, 11.0, INK, Align::Right);
                    if matches!(c.body.get(i + 1), Some(Item::StatLine(..))) {
                        ops.push(Op::Path { pts: vec![[0.0, 40.0], [w, 40.0]], close: false, fill: None, stroke: Some((RULE, 1.0)), dash: None });
                    }
                    out.push(Node::Leaf(Leaf { h: 40.0, ops, ..Leaf::default() }));
                }
                Item::Sessions(rows) => {
                    for s in rows {
                        out.push(Node::Space(10.0));
                        out.push(Node::Leaf(self.session(s, w)));
                    }
                }
                Item::Control(ctl) => {
                    if let Some(leaf) = self.control(ctl, w) {
                        out.push(Node::Leaf(leaf));
                        out.push(Node::Space(20.0));
                    }
                }
            }
        }
        out
    }

    /// Commandes : seuls le résumé des périodes comparées et l'explication d'une période vide
    /// restent utiles sur papier.
    fn control(&mut self, ctl: &Control, w: f32) -> Option<Leaf> {
        match ctl {
            Control::Compare { summary } | Control::EmptyPeriod { text: summary } => {
                Some(self.para_leaf(w, summary, Style::Regular, 11.0, MUTED, 0.0))
            }
            _ => None,
        }
    }

    fn session(&mut self, s: &SessionRow, w: f32) -> Leaf {
        let mut ops = Vec::new();
        let lh = self.fonts.normal(Style::Regular, 12.0);
        let h = lh + 32.0;
        ops.push(Op::Rect { x: 0.0, y: 0.0, w, h, r: 8.0, fill: Some(0xf3f5f2), stroke: None });
        let dw = self.text(&mut ops, 16.0, 16.0, lh, &s.date, Style::Regular, 12.0, BODY, Align::Left);
        self.text(&mut ops, 16.0 + dw, 16.0, lh, &s.time, Style::Regular, 12.0, MUTED, Align::Left);
        let ew = self.text(&mut ops, w - 16.0, 16.0, lh, &s.exercises, Style::Regular, 12.0, MUTED, Align::Right);
        self.text(&mut ops, w - 16.0 - ew, 16.0, lh, &s.sets, Style::Regular, 12.0, BODY, Align::Right);
        Leaf { h, ops, ..Leaf::default() }
    }

    // ── Graphiques ───────────────────────────────────────────────────────────────────────────

    fn line(&mut self, c: &LineChart, width: f32) -> Leaf {
        let (w, h, l, r, top, bottom) = (720.0f32, c.height, 48.0f32, 12.0f32, 16.0f32, 32.0f32);
        let k = width / w;
        let span_x = (c.xmax - c.xmin) as f32;
        let span_y = (c.ymax - c.ymin) as f32;
        let x = |v: f64| (l + ((v - c.xmin) as f32 / span_x) * (w - l - r)) * k;
        let y = |v: f64| (h - bottom - ((v - c.ymin) as f32 / span_y) * (h - top - bottom)) * k;
        let mut ops = Vec::new();
        let size = 10.0 * k;
        let lh = self.fonts.normal(Style::Regular, size);
        for (v, label) in &c.y_ticks {
            let yy = y(*v);
            ops.push(Op::Path {
                pts: vec![[l * k, yy], [(w - r) * k, yy]],
                close: false,
                fill: None,
                stroke: Some((GRID, k)),
                dash: Some((3.0 * k, 5.0 * k)),
            });
            self.text(&mut ops, (l - 10.0) * k, yy - lh / 2.0, lh, label, Style::Regular, size, MUTED, Align::Right);
        }
        let pts: Vec<[f32; 2]> = c.points.iter().map(|p| [x(p.x), y(p.y)]).collect();
        if let (Some(first), Some(last)) = (pts.first(), pts.last()) {
            let base = (h - bottom) * k;
            let mut area = pts.clone();
            area.push([last[0], base]);
            area.push([first[0], base]);
            ops.push(Op::Path { pts: area, close: true, fill: Some((c.color, 0.10)), stroke: None, dash: None });
        }
        if pts.len() > 1 {
            let solid = if c.partial_last { &pts[..pts.len() - 1] } else { &pts[..] };
            if solid.len() > 1 {
                ops.push(Op::Path { pts: solid.to_vec(), close: false, fill: None, stroke: Some((c.color, 2.0 * k)), dash: None });
            }
            if c.partial_last {
                let tail = pts[pts.len() - 2..].to_vec();
                ops.push(Op::Path { pts: tail, close: false, fill: None, stroke: Some((c.color, 1.6 * k)), dash: Some((4.0 * k, 3.0 * k)) });
            }
        }
        let radius = c.marker_radius() * k;
        for p in &pts {
            ops.push(Op::Circle { x: p[0], y: p[1], r: radius, fill: c.color, alpha: 1.0, ring: Some((0xffffff, 1.5 * k)) });
        }
        for (i, (v, label)) in c.x_ticks.iter().enumerate() {
            let align = match i {
                0 => Align::Left,
                2 => Align::Right,
                _ => Align::Center,
            };
            self.text(&mut ops, x(*v), (h - 2.0) * k - lh, lh, label, Style::Regular, size, MUTED, align);
        }
        Leaf { h: h * k, ops, ..Leaf::default() }
    }

    fn scatter(&mut self, s: &Scatter, width: f32) -> Leaf {
        let (w, h, l, r, t, b) = (720.0f32, 265.0f32, 52.0f32, 18.0f32, 18.0f32, 42.0f32);
        let k = width / w;
        let x = |v: f64| (l + ((v - s.xmin) / (s.xmax - s.xmin)) as f32 * (w - l - r)) * k;
        let y = |v: f64| (h - b - ((v - s.ymin) / (s.ymax - s.ymin)) as f32 * (h - t - b)) * k;
        let mut ops = Vec::new();
        let size = 10.0 * k;
        let lh = self.fonts.normal(Style::Regular, size);
        for i in 0..4 {
            let (yv, ylabel) = &s.y_ticks[i];
            let (xv, xlabel) = &s.x_ticks[i];
            let yy = y(*yv);
            ops.push(Op::Path {
                pts: vec![[l * k, yy], [(w - r) * k, yy]],
                close: false,
                fill: None,
                stroke: Some((GRID, k)),
                dash: Some((3.0 * k, 5.0 * k)),
            });
            self.text(&mut ops, (l - 10.0) * k, yy - lh / 2.0, lh, ylabel, Style::Regular, size, MUTED, Align::Right);
            self.text(&mut ops, x(*xv), (h - 22.0) * k - lh, lh, xlabel, Style::Regular, size, MUTED, Align::Center);
        }
        let n = s.points.len() as f32;
        for (i, p) in s.points.iter().enumerate() {
            ops.push(Op::Circle { x: x(p.x), y: y(p.y), r: 5.0 * k, fill: COLORS[0], alpha: 0.25 + 0.7 * i as f32 / n, ring: None });
        }
        self.text(&mut ops, w / 2.0 * k, (h - 2.0) * k - lh, lh, s.x_unit, Style::Regular, size, MUTED, Align::Center);
        Leaf { h: h * k, ops, ..Leaf::default() }
    }

    fn bars(&mut self, rows: &[Bar], w: f32) -> Leaf {
        let mut ops = Vec::new();
        let mut y = 0.0;
        for (i, row) in rows.iter().enumerate() {
            self.text(&mut ops, 0.0, y, 16.0, &row.name, Style::Regular, 11.0, BODY, Align::Left);
            self.text(&mut ops, w, y + 1.0, 16.0, &row.value, Style::Regular, 10.0, MUTED, Align::Right);
            y += 18.0;
            ops.push(Op::Rect { x: 0.0, y, w, h: 5.0, r: 2.5, fill: Some(RULE), stroke: None });
            let fw = (w * row.frac.clamp(0.0, 1.0)).max(if row.frac > 0.0 { 2.0 } else { 0.0 });
            if fw > 0.0 {
                ops.push(Op::Rect { x: 0.0, y, w: fw, h: 5.0, r: 2.5, fill: Some(row.color), stroke: None });
            }
            y += 5.0;
            if i + 1 < rows.len() {
                y += 19.0;
            }
        }
        Leaf { h: y, ops, ..Leaf::default() }
    }

    fn calendar(&mut self, c: &Calendar, w: f32) -> Leaf {
        let mut ops = Vec::new();
        self.text(&mut ops, 0.0, 0.0, 12.0, &c.from_label, Style::Regular, 9.0, MUTED, Align::Left);
        self.text(&mut ops, w, 0.0, 12.0, &c.to_label, Style::Regular, 9.0, MUTED, Align::Right);
        let top = 12.0 + 12.0 + 5.0;
        for wk in 0..c.weeks() {
            for d in 0..7 {
                let i = wk * 7 + d;
                if c.start + i as i32 > c.to {
                    continue;
                }
                let fill = LEVELS[Calendar::level(c.counts[i]) as usize];
                ops.push(Op::Rect { x: wk as f32 * 15.0, y: top + d as f32 * 15.0, w: 11.0, h: 11.0, r: 2.0, fill: Some(fill), stroke: None });
            }
        }
        let cap = top + 7.0 * 15.0 - 4.0 + 10.0;
        self.text(&mut ops, 0.0, cap, 14.0, &c.caption, Style::Regular, 9.0, NOTE, Align::Left);
        let pw = self.text(&mut ops, w, cap, 14.0, "Plus", Style::Regular, 9.0, NOTE, Align::Right);
        let mut xr = w - pw;
        for level in (1..=4).rev() {
            xr -= 13.0;
            ops.push(Op::Rect { x: xr, y: cap + 2.5, w: 9.0, h: 9.0, r: 2.0, fill: Some(LEVELS[level]), stroke: None });
        }
        self.text(&mut ops, xr - 5.0, cap, 14.0, "Moins", Style::Regular, 9.0, NOTE, Align::Right);
        Leaf { h: cap + 14.0, ops, ..Leaf::default() }
    }

    fn heat(&mut self, slots: &[[u32; 24]; 7], w: f32) -> Leaf {
        let mut ops = Vec::new();
        let gap = 4.0;
        let cell = ((w - 35.0 - 24.0 * gap) / 24.0).max(3.0);
        let max = slots.iter().flatten().copied().max().unwrap_or(0).max(1) as f32;
        let col = |h: usize| 35.0 + gap + h as f32 * (cell + gap);
        for h in (0..24).step_by(3) {
            self.text(&mut ops, col(h), 0.0, 10.0, &format!("{h}h"), Style::Regular, 8.0, MUTED, Align::Left);
        }
        for (d, hours) in slots.iter().enumerate() {
            let top = 14.0 + d as f32 * (cell + gap);
            self.text(&mut ops, 0.0, top, cell, WEEKDAYS[d], Style::Regular, 8.0, MUTED, Align::Left);
            for (h, &n) in hours.iter().enumerate() {
                let fill = if n > 0 { blend(0x8ab45f, 0.15 + 0.85 * n as f32 / max) } else { 0xe8ebe6 };
                ops.push(Op::Rect { x: col(h), y: top, w: cell, h: cell, r: 3.0, fill: Some(fill), stroke: None });
            }
        }
        Leaf { h: 14.0 + 7.0 * (cell + gap), ops, ..Leaf::default() }
    }

    fn spark(&mut self, ops: &mut Vec<Op>, x: f32, y: f32, s: &Spark) {
        if s.values.len() < 2 {
            return;
        }
        let min = s.values.iter().copied().fold(f64::INFINITY, f64::min);
        let max = s.values.iter().copied().fold(f64::NEG_INFINITY, f64::max);
        let range = if max - min == 0.0 { 1.0 } else { max - min };
        let n = (s.values.len() - 1) as f32;
        let pts = s.values.iter().enumerate().map(|(i, v)| [x + i as f32 / n * 104.0 + 3.0, y + 26.0 - ((v - min) / range) as f32 * 22.0]).collect();
        let color = if s.up { COLORS[0] } else { COLORS[3] };
        ops.push(Op::Path { pts, close: false, fill: None, stroke: Some((color, 1.7)), dash: None });
    }

    // ── Tableaux ─────────────────────────────────────────────────────────────────────────────

    fn cell_style(c: &Cell) -> (Style, f32) {
        if c.strong {
            (Style::Bold, 11.0)
        } else if c.delta {
            (Style::Regular, 10.0)
        } else {
            (Style::Regular, 11.0)
        }
    }

    fn cell_color(c: &Cell) -> u32 {
        match c.tone {
            Tone::Normal => BODY,
            Tone::Muted => MUTED,
            Tone::Positive => GREEN,
            Tone::Negative => RED,
        }
    }

    fn cell_text(c: &Cell) -> String {
        let text = crate::format::glue(&c.text);
        if c.star { format!("★ {text}") } else { text }
    }

    /// Largeurs naturelle et minimale (comme l'écran).
    fn measure(&mut self, c: &Cell) -> (f32, f32) {
        if c.spark.is_some() {
            return (110.0, 110.0);
        }
        let (style, size) = Self::cell_style(c);
        let text = Self::cell_text(c);
        let rank = c.rank.as_ref().map_or(0.0, |r| self.fonts.width(r, Style::Regular, 10.0, 0.0) + 12.0);
        let full = self.fonts.width(&text, style, size, 0.0) + rank;
        let word = crate::format::words(&text).map(|w| self.fonts.width(w, style, size, 0.0)).fold(0.0, f32::max) + rank;
        let (sf, sw) = c.small.as_ref().map_or((0.0, 0.0), |s| {
            let f = self.fonts.width(s, Style::Regular, 9.0, 0.0);
            let w = crate::format::words(s).map(|w| self.fonts.width(w, Style::Regular, 9.0, 0.0)).fold(0.0, f32::max);
            (f, w)
        });
        let mut max = full.max(sf);
        if c.star || (c.tone == Tone::Normal && c.small.is_none() && c.link.is_none() && text.len() > 40) {
            max = max.min(250.0);
        }
        (max.max(word.max(sw)), word.max(sw))
    }

    fn table(&mut self, t: &Table, w: f32) -> Vec<Leaf> {
        let cols = t.headers.len();
        let mut natural = vec![0.0f32; cols];
        let mut minimal = vec![0.0f32; cols];
        for (i, h) in t.headers.iter().enumerate() {
            let hw = self.fonts.width(h, Style::Regular, 9.0, 0.7) + 8.0;
            natural[i] = hw;
            minimal[i] = hw;
        }
        for row in &t.rows {
            for (i, c) in row.iter().enumerate().take(cols) {
                let (n, m) = self.measure(c);
                natural[i] = natural[i].max(n);
                minimal[i] = minimal[i].max(m);
            }
        }
        let widths = column_widths(w, &natural, &minimal, 24.0);
        // Tableau plus large que la page : colonnes réduites proportionnellement.
        let total: f32 = widths.iter().sum();
        let widths: Vec<f32> = if total > w { widths.iter().map(|x| x * w / total).collect() } else { widths };
        let mut out = Vec::with_capacity(t.rows.len() + 1);
        let mut ops = Vec::new();
        let mut x = 0.0;
        let hlh = self.fonts.normal(Style::Regular, 9.0);
        for (i, h) in t.headers.iter().enumerate() {
            let y = self.fonts.baseline(Style::Regular, 9.0, 0.0, hlh);
            ops.push(Op::Text { x: x + 12.0, y, text: h.clone(), style: Style::Regular, size: 9.0, color: HEAD, spacing: 0.7 });
            x += widths[i];
        }
        let hh = hlh + 12.0;
        ops.push(Op::Path { pts: vec![[0.0, hh], [w, hh]], close: false, fill: None, stroke: Some((RULE, 1.0)), dash: None });
        out.push(Leaf { h: hh, ops, part: Part::Header });
        let n = t.rows.len();
        for (ri, row) in t.rows.iter().enumerate() {
            let mut ops = Vec::new();
            let mut cells = Vec::new();
            let mut content: f32 = 0.0;
            for (i, c) in row.iter().enumerate().take(widths.len()) {
                let cw = widths[i] - 24.0;
                if c.spark.is_some() {
                    content = content.max(30.0);
                    cells.push(None);
                    continue;
                }
                let (style, size) = Self::cell_style(c);
                let rank_w = c.rank.as_ref().map_or(0.0, |r| self.fonts.width(r, Style::Regular, 10.0, 0.0) + 12.0);
                let lines = self.fonts.wrap(&Self::cell_text(c), style, size, (cw - rank_w).max(10.0));
                let lh = self.fonts.normal(style, size);
                let small = c.small.as_ref().map(|s| self.fonts.wrap(s, Style::Regular, 9.0, cw.max(10.0)));
                let slh = self.fonts.normal(Style::Regular, 9.0);
                let height = lines.len() as f32 * lh + small.as_ref().map_or(0.0, |s| s.len() as f32 * slh + 4.0);
                content = content.max(height);
                cells.push(Some((lines, lh, small, slh, height, rank_w, style, size)));
            }
            let row_h = content + 30.0;
            let mut x = 0.0;
            for (i, c) in row.iter().enumerate().take(widths.len()) {
                let left = x + 12.0;
                x += widths[i];
                if let Some(s) = &c.spark {
                    self.spark(&mut ops, left, row_h / 2.0 - 15.0, s);
                    continue;
                }
                let Some(Some((lines, lh, small, slh, height, rank_w, style, size))) = cells.get(i) else { continue };
                let mut y = row_h / 2.0 - height / 2.0;
                if let Some(rank) = &c.rank {
                    self.text(&mut ops, left, y, *lh, rank, Style::Regular, 10.0, 0x647187, Align::Left);
                }
                let tx = left + rank_w;
                let color = Self::cell_color(c);
                for (li, line) in lines.iter().enumerate() {
                    if li == 0 && c.star {
                        // Étoile des favoris en vert, puis le texte.
                        let rest = line.strip_prefix("★ ").unwrap_or(line);
                        let sw = self.text(&mut ops, tx, y, *lh, "★ ", *style, *size, GREEN, Align::Left);
                        self.text(&mut ops, tx + sw, y, *lh, rest, *style, *size, color, Align::Left);
                    } else {
                        self.text(&mut ops, tx, y, *lh, line, *style, *size, color, Align::Left);
                    }
                    y += lh;
                }
                if let Some(small) = small {
                    y += 4.0;
                    for line in small {
                        self.text(&mut ops, left, y, *slh, line, Style::Regular, 9.0, MUTED, Align::Left);
                        y += slh;
                    }
                }
            }
            if ri + 1 < n {
                ops.push(Op::Path { pts: vec![[0.0, row_h], [w, row_h]], close: false, fill: None, stroke: Some((RULE, 1.0)), dash: None });
            }
            out.push(Leaf { h: row_h, ops, part: Part::Row });
        }
        out
    }

    fn compare(&mut self, t: &Table, width: f32) -> Vec<Leaf> {
        let unit = width / 5.0;
        let widths = [unit * 2.0, unit, unit, unit];
        let mut out = Vec::new();
        let mut line = |lay: &mut Self, cells: Vec<(String, f32, u32)>| {
            let mut laid = Vec::new();
            let mut hmax: f32 = 0.0;
            for (i, (s, size, color)) in cells.into_iter().enumerate() {
                let lines = lay.fonts.wrap(&s, Style::Regular, size, widths[i.min(3)] - 20.0);
                let lh = lay.fonts.normal(Style::Regular, size);
                hmax = hmax.max(lines.len() as f32 * lh);
                laid.push((lines, lh, size, color));
            }
            let h = hmax + 34.0;
            let mut ops = Vec::new();
            let mut x = 0.0;
            for (i, (lines, lh, size, color)) in laid.into_iter().enumerate() {
                let mut y = h / 2.0 - lines.len() as f32 * lh / 2.0;
                for l in &lines {
                    lay.text(&mut ops, x + 10.0, y, lh, l, Style::Regular, size, color, Align::Left);
                    y += lh;
                }
                x += widths[i.min(3)];
            }
            ops.push(Op::Path { pts: vec![[0.0, h], [width, h]], close: false, fill: None, stroke: Some((RULE, 1.0)), dash: None });
            let part = if out.is_empty() { Part::Header } else { Part::Row };
            out.push(Leaf { h, ops, part });
        };
        line(self, t.headers.iter().map(|h| (h.clone(), 10.0, MUTED)).collect());
        for row in &t.rows {
            let cells = row
                .iter()
                .map(|c| (c.text.clone(), if c.delta { 10.0 } else { 12.0 }, if c.tone == Tone::Normal { BODY } else { Self::cell_color(c) }))
                .collect();
            line(self, cells);
        }
        out
    }
}

/// Couleur mélangée au blanc (`alpha` = part de la couleur).
fn blend(color: u32, alpha: f32) -> u32 {
    let a = alpha.clamp(0.0, 1.0);
    let ch = |shift: u32| {
        let c = ((color >> shift) & 0xff) as f32;
        ((c * a + 255.0 * (1.0 - a)).round() as u32) << shift
    };
    ch(16) | ch(8) | ch(0)
}

// ── Construction de la page ───────────────────────────────────────────────────────────────────

fn build(lay: &mut Lay, report: &Report) -> Vec<Node> {
    let mut nodes = Vec::new();
    if !report.notices.is_empty() {
        nodes.push(Node::Leaf(lay.notice(&report.notices)));
        nodes.push(Node::Space(22.0));
    }
    nodes.push(Node::Leaf(lay.heading(report.page.id)));
    nodes.push(Node::Space(20.0));
    for block in &report.page.blocks {
        match block {
            Block::Metrics(ms) => {
                nodes.push(Node::Leaf(lay.metrics(ms)));
                nodes.push(Node::Space(22.0));
            }
            Block::Grid(cols, cards) => {
                let weights: [f32; 2] = match cols {
                    Cols::Main => [1.7, 1.0],
                    Cols::Equal => [1.0, 1.0],
                };
                grid(lay, &mut nodes, &weights, cards);
                nodes.push(Node::Space(18.0));
            }
            Block::Card(c) => nodes.push(Node::Card(lay.card_children(c, W - 2.0 * CARD_PAD))),
            Block::Spacer => nodes.push(Node::Space(20.0)),
            Block::SectionTitle(a, b) => {
                nodes.push(Node::Space(28.0));
                let mut ops = Vec::new();
                lay.text(&mut ops, 0.0, 0.0, 14.0, a, Style::Regular, 10.0, NOTE, Align::Left);
                lay.text(&mut ops, W, 0.0, 14.0, b, Style::Regular, 10.0, NOTE, Align::Right);
                nodes.push(Node::Leaf(Leaf { h: 14.0, ops, ..Leaf::default() }));
                nodes.push(Node::Space(15.0));
            }
            Block::Insights(items) => {
                nodes.extend(lay.insights(items));
                nodes.push(Node::Space(22.0));
            }
            Block::Info(text) => {
                nodes.push(Node::Space(15.0));
                nodes.push(Node::Leaf(lay.info_box(text)));
                nodes.push(Node::Space(15.0));
            }
            Block::Note(text) => {
                nodes.push(Node::Space(20.0));
                nodes.push(Node::Leaf(lay.para_leaf(W, text, Style::Regular, 9.0, NOTE, 0.0)));
            }
            Block::Goal(g) => {
                nodes.push(Node::Card(vec![Node::Leaf(lay.goal(g, W - 2.0 * CARD_PAD))]));
                nodes.push(Node::Space(16.0));
            }
            Block::Methods(sections) => {
                for pair in sections.chunks(2) {
                    let cols: Vec<Vec<Node>> = pair
                        .iter()
                        .map(|(h, p)| {
                            let iw = (W - 18.0) / 2.0 - 2.0 * CARD_PAD;
                            vec![
                                Node::Leaf(lay.para_leaf(iw, h, Style::Bold, 13.0, INK, 0.0)),
                                Node::Space(12.0),
                                Node::Leaf(lay.para_leaf(iw, p, Style::Regular, 12.0, MUTED, 1.9)),
                            ]
                        })
                        .collect();
                    columns(&mut nodes, &[1.0, 1.0], cols);
                    nodes.push(Node::Space(18.0));
                }
            }
            Block::Control(c) => {
                if let Some(leaf) = lay.control(c, W) {
                    nodes.push(Node::Leaf(leaf));
                    nodes.push(Node::Space(20.0));
                }
            }
        }
    }
    nodes
}

fn grid(lay: &mut Lay, nodes: &mut Vec<Node>, weights: &[f32], cards: &[Card]) {
    let gap = 18.0;
    let total: f32 = weights.iter().take(cards.len()).sum();
    let free = W - gap * (cards.len() as f32 - 1.0);
    let cols: Vec<Vec<Node>> =
        cards.iter().enumerate().map(|(i, c)| lay.card_children(c, free * weights[i.min(weights.len() - 1)] / total - 2.0 * CARD_PAD)).collect();
    columns(nodes, &weights[..cards.len().min(weights.len())], cols);
}

fn content_height(children: &[Node]) -> f32 {
    children
        .iter()
        .map(|n| match n {
            Node::Leaf(l) => l.h,
            Node::Space(s) => *s,
            Node::Card(c) => content_height(c) + 2.0 * CARD_PAD,
        })
        .sum()
}

/// Cartes côte à côte de même hauteur ; empilées si la rangée dépasse une page.
fn columns(nodes: &mut Vec<Node>, weights: &[f32], cols: Vec<Vec<Node>>) {
    let gap = 18.0;
    let height = cols.iter().map(|c| content_height(c)).fold(0.0, f32::max) + 2.0 * CARD_PAD;
    if height > H || cols.len() == 1 {
        for (i, c) in cols.into_iter().enumerate() {
            if i > 0 {
                nodes.push(Node::Space(gap));
            }
            nodes.push(Node::Card(c));
        }
        return;
    }
    let total: f32 = weights.iter().sum();
    let free = W - gap * (cols.len() as f32 - 1.0);
    let mut ops = Vec::new();
    let mut x = 0.0;
    for (i, col) in cols.into_iter().enumerate() {
        let w = free * weights[i] / total;
        ops.push(Op::Rect { x, y: 0.0, w, h: height, r: 10.0, fill: None, stroke: Some(BORDER) });
        let mut y = CARD_PAD;
        for n in col {
            match n {
                Node::Leaf(l) => {
                    ops.extend(l.ops.iter().map(|o| o.moved(x + CARD_PAD, y)));
                    y += l.h;
                }
                Node::Space(s) => y += s,
                Node::Card(_) => {}
            }
        }
        x += w + gap;
    }
    nodes.push(Node::Leaf(Leaf { h: height, ops, ..Leaf::default() }));
}

// ── Pagination ────────────────────────────────────────────────────────────────────────────────

struct Pager {
    pages: Vec<Vec<Op>>,
    y: f32,
}

impl Pager {
    fn new_page(&mut self) {
        self.pages.push(Vec::new());
        self.y = 0.0;
    }

    fn emit(&mut self, leaf: &Leaf, x: f32) {
        let (y, page) = (self.y, self.pages.last_mut().expect("page"));
        page.extend(leaf.ops.iter().map(|o| o.moved(x, y)));
        self.y += leaf.h;
    }

    fn place(&mut self, node: &Node) {
        match node {
            Node::Space(s) => {
                if self.y > 0.0 {
                    self.y += s;
                }
            }
            Node::Leaf(l) => {
                if self.y > 0.0 && self.y + l.h > H {
                    self.new_page();
                }
                self.emit(l, 0.0);
            }
            Node::Card(children) => self.card(children),
        }
    }

    /// Carte : entière sur une page si possible, sinon coupée entre deux tranches.
    fn card(&mut self, children: &[Node]) {
        let total = content_height(children) + 2.0 * CARD_PAD;
        if self.y > 0.0 && self.y + total > H {
            // Une carte qui tient sur une page n'est pas coupée ; une plus grande commence
            // sur la page en cours si au moins sa première tranche y tient.
            let first = children.iter().find_map(|n| if let Node::Leaf(l) = n { Some(l.h) } else { None }).unwrap_or(0.0);
            if total <= H || self.y + 2.0 * CARD_PAD + first > H {
                self.new_page();
            }
        }
        let mut top = self.y;
        let mut bottom = self.y + CARD_PAD;
        self.y += CARD_PAD;
        let mut fresh = true;
        let mut header: Option<&Leaf> = None;
        for child in children {
            match child {
                Node::Space(s) => {
                    if !fresh {
                        self.y += s;
                    }
                }
                Node::Leaf(l) => {
                    match l.part {
                        Part::Header => header = Some(l),
                        Part::Plain => header = None,
                        Part::Row => {}
                    }
                    if !fresh && self.y + l.h + CARD_PAD > H {
                        self.frame(top, bottom + CARD_PAD);
                        self.new_page();
                        top = 0.0;
                        self.y = CARD_PAD;
                        if let Some(h) = header.filter(|_| l.part == Part::Row) {
                            self.emit(h, CARD_PAD);
                        }
                    }
                    self.emit(l, CARD_PAD);
                    bottom = self.y;
                    fresh = false;
                }
                Node::Card(c) => self.card(c),
            }
        }
        self.frame(top, bottom + CARD_PAD);
        self.y = bottom + CARD_PAD;
    }

    fn frame(&mut self, top: f32, bottom: f32) {
        let page = self.pages.last_mut().expect("page");
        page.push(Op::Rect { x: 0.0, y: top, w: W, h: bottom - top, r: 10.0, fill: None, stroke: Some(BORDER) });
    }
}

// ── Écriture PDF ──────────────────────────────────────────────────────────────────────────────

fn rgb(c: u32) -> (f32, f32, f32) {
    (((c >> 16) & 0xff) as f32 / 255.0, ((c >> 8) & 0xff) as f32 / 255.0, (c & 0xff) as f32 / 255.0)
}

/// États graphiques de transparence utilisés (pourcentage → nom).
#[derive(Default)]
struct Alphas(BTreeMap<u8, String>);

impl Alphas {
    fn name(&mut self, alpha: f32) -> Option<String> {
        let pct = (alpha.clamp(0.0, 1.0) * 100.0).round() as u8;
        if pct >= 100 {
            return None;
        }
        Some(self.0.entry(pct).or_insert_with(|| format!("A{pct}")).clone())
    }
}

fn rounded(content: &mut Content, x: f32, y: f32, w: f32, h: f32, r: f32) {
    let r = r.min(w / 2.0).min(h / 2.0).max(0.0);
    if r <= 0.0 {
        content.rect(x, y, w, h);
        return;
    }
    let k = 0.552_284_8 * r;
    content.move_to(x + r, y);
    content.line_to(x + w - r, y);
    content.cubic_to(x + w - r + k, y, x + w, y + r - k, x + w, y + r);
    content.line_to(x + w, y + h - r);
    content.cubic_to(x + w, y + h - r + k, x + w - r + k, y + h, x + w - r, y + h);
    content.line_to(x + r, y + h);
    content.cubic_to(x + r - k, y + h, x, y + h - r + k, x, y + h - r);
    content.line_to(x, y + r);
    content.cubic_to(x, y + r - k, x + r - k, y, x + r, y);
    content.close_path();
}

fn circle(content: &mut Content, x: f32, y: f32, r: f32) {
    rounded(content, x - r, y - r, 2.0 * r, 2.0 * r, r);
}

fn draw(content: &mut Content, ops: &[Op], fonts: &mut Fonts, alphas: &mut Alphas) {
    for op in ops {
        match op {
            Op::Text { x, y, text, style, size, color, spacing } => {
                if text.is_empty() {
                    continue;
                }
                let (r, g, b) = rgb(*color);
                content.set_fill_rgb(r, g, b);
                content.begin_text();
                if *spacing != 0.0 {
                    content.set_char_spacing(*spacing);
                }
                let mut cx = *x;
                for (face, glyphs, advance) in fonts.encode(text, *style) {
                    let bytes: Vec<u8> = glyphs.iter().flat_map(|g| g.to_be_bytes()).collect();
                    content.set_font(Name(format!("F{face}").as_bytes()), *size);
                    // Repère de la page inversé : le texte est remis à l'endroit.
                    content.set_text_matrix([1.0, 0.0, 0.0, -1.0, cx, *y]);
                    content.show(Str(&bytes));
                    cx += advance * size + spacing * glyphs.len() as f32;
                }
                if *spacing != 0.0 {
                    content.set_char_spacing(0.0);
                }
                content.end_text();
            }
            Op::Rect { x, y, w, h, r, fill, stroke } => {
                if let Some(f) = fill {
                    let (cr, cg, cb) = rgb(*f);
                    content.set_fill_rgb(cr, cg, cb);
                    rounded(content, *x, *y, *w, *h, *r);
                    content.fill_nonzero();
                }
                if let Some(s) = stroke {
                    let (cr, cg, cb) = rgb(*s);
                    content.set_stroke_rgb(cr, cg, cb);
                    content.set_line_width(1.0);
                    rounded(content, x + 0.5, y + 0.5, w - 1.0, h - 1.0, (r - 0.5).max(0.0));
                    content.stroke();
                }
            }
            Op::Path { pts, close, fill, stroke, dash } => {
                if pts.len() < 2 {
                    continue;
                }
                let path = |content: &mut Content| {
                    content.move_to(pts[0][0], pts[0][1]);
                    for p in &pts[1..] {
                        content.line_to(p[0], p[1]);
                    }
                    if *close {
                        content.close_path();
                    }
                };
                if let Some((f, alpha)) = fill {
                    content.save_state();
                    if let Some(name) = alphas.name(*alpha) {
                        content.set_parameters(Name(name.as_bytes()));
                    }
                    let (r, g, b) = rgb(*f);
                    content.set_fill_rgb(r, g, b);
                    path(content);
                    content.fill_nonzero();
                    content.restore_state();
                }
                if let Some((s, width)) = stroke {
                    content.save_state();
                    let (r, g, b) = rgb(*s);
                    content.set_stroke_rgb(r, g, b);
                    content.set_line_width(*width);
                    content.set_line_join(pdf_writer::types::LineJoinStyle::RoundJoin);
                    content.set_line_cap(pdf_writer::types::LineCapStyle::RoundCap);
                    if let Some((on, off)) = dash {
                        content.set_line_cap(pdf_writer::types::LineCapStyle::ButtCap);
                        content.set_dash_pattern([*on, *off], 0.0);
                    }
                    path(content);
                    content.stroke();
                    content.restore_state();
                }
            }
            Op::Circle { x, y, r, fill, alpha, ring } => {
                content.save_state();
                if let Some(name) = alphas.name(*alpha) {
                    content.set_parameters(Name(name.as_bytes()));
                }
                let (cr, cg, cb) = rgb(*fill);
                content.set_fill_rgb(cr, cg, cb);
                if let Some((rc, rw)) = ring {
                    let (sr, sg, sb) = rgb(*rc);
                    content.set_stroke_rgb(sr, sg, sb);
                    content.set_line_width(*rw);
                    circle(content, *x, *y, *r);
                    content.fill_nonzero_and_stroke();
                } else {
                    circle(content, *x, *y, *r);
                    content.fill_nonzero();
                }
                content.restore_state();
            }
        }
    }
}

/// Nom PostScript de la police (pour `/BaseFont`), limité aux caractères sûrs.
fn postscript_name(face: &ttf_parser::Face) -> String {
    let name = face
        .names()
        .into_iter()
        .filter(|n| n.name_id == ttf_parser::name_id::POST_SCRIPT_NAME)
        .find_map(|n| n.to_string())
        .unwrap_or_else(|| "Police".into());
    let clean: String = name.chars().filter(|c| c.is_ascii_alphanumeric() || *c == '-').take(60).collect();
    if clean.is_empty() { "Police".into() } else { clean }
}

/// Écrit une police utilisée : sous-ensemble, largeurs et table Unicode.
fn write_font(pdf: &mut Pdf, alloc: &mut impl FnMut() -> Ref, index: usize, face: &Face) -> Result<Ref, String> {
    let subset = subsetter::subset(face.data, 0, &face.remap).map_err(|e| format!("Police non intégrable ({e:?})."))?;
    let compressed = miniz_oxide::deflate::compress_to_vec_zlib(&subset, 6);
    let (type0, cid, descriptor, file, cmap) = (alloc(), alloc(), alloc(), alloc(), alloc());
    let truetype = face.face.tables().glyf.is_some();
    // Préfixe de sous-ensemble (six majuscules), propre à chaque police du document.
    let tag: String = (0..6).map(|i| char::from(b'A' + ((index * 7 + i * 3) % 26) as u8)).collect();
    let base = format!("{tag}+{}", postscript_name(&face.face));
    let scale = |v: f32| v * 1000.0 / face.upem;

    pdf.type0_font(type0).base_font(Name(base.as_bytes())).encoding_predefined(Name(b"Identity-H")).descendant_font(cid).to_unicode(cmap);

    let info = SystemInfo { registry: Str(b"Adobe"), ordering: Str(b"Identity"), supplement: 0 };
    let mut cid_font = pdf.cid_font(cid);
    cid_font
        .subtype(if truetype { CidFontType::Type2 } else { CidFontType::Type0 })
        .base_font(Name(base.as_bytes()))
        .system_info(info)
        .font_descriptor(descriptor)
        .default_width(0.0);
    if truetype {
        cid_font.cid_to_gid_map_predefined(Name(b"Identity"));
    }
    {
        let mut widths = cid_font.widths();
        let mut run: Vec<f32> = Vec::new();
        let mut start = 0u16;
        let mut prev: Option<u16> = None;
        for (&gid, &(_, adv)) in &face.used {
            if prev.is_some_and(|p| p + 1 != gid) {
                widths.consecutive(start, run.drain(..));
            }
            if run.is_empty() {
                start = gid;
            }
            run.push(scale(f32::from(adv)));
            prev = Some(gid);
        }
        if !run.is_empty() {
            widths.consecutive(start, run.drain(..));
        }
    }
    cid_font.finish();

    let bbox = face.face.global_bounding_box();
    let mut flags = FontFlags::SYMBOLIC;
    if face.face.is_monospaced() {
        flags |= FontFlags::FIXED_PITCH;
    }
    let ascent = scale(f32::from(face.face.ascender()));
    let descent = scale(f32::from(face.face.descender()));
    let cap = face.face.capital_height().map_or(ascent * 0.7, |c| scale(f32::from(c)));
    let mut d = pdf.font_descriptor(descriptor);
    d.name(Name(base.as_bytes()))
        .flags(flags)
        .bbox(Rect::new(scale(f32::from(bbox.x_min)), scale(f32::from(bbox.y_min)), scale(f32::from(bbox.x_max)), scale(f32::from(bbox.y_max))))
        .italic_angle(0.0)
        .ascent(ascent)
        .descent(descent)
        .cap_height(cap)
        .stem_v(80.0);
    if truetype {
        d.font_file2(file);
    } else {
        d.font_file3(file);
    }
    d.finish();

    let mut stream = pdf.stream(file, &compressed);
    stream.filter(Filter::FlateDecode);
    if !truetype {
        stream.pair(Name(b"Subtype"), Name(b"OpenType"));
    }
    stream.finish();

    let mut unicode = UnicodeCmap::new(Name(b"Track-UTF16"), info);
    for (&gid, &(c, _)) in &face.used {
        unicode.pair(gid, c);
    }
    pdf.cmap(cmap, &unicode.finish());
    Ok(type0)
}

/// Produit le rapport PDF.
pub fn render(report: &Report) -> Result<Vec<u8>, String> {
    let mut fonts = Fonts::load();
    let nodes = build(&mut Lay { fonts: &mut fonts }, report);
    let mut pager = Pager { pages: vec![Vec::new()], y: 0.0 };
    for node in &nodes {
        pager.place(node);
    }
    let count = pager.pages.len();
    // Pied de page dans la marge basse : application, période, numéro.
    let mut lay = Lay { fonts: &mut fonts };
    for (i, page) in pager.pages.iter_mut().enumerate() {
        let top = H + 8.0;
        lay.text(page, 0.0, top, 12.0, "TRACK ANALYTICS · L’entraînement en perspective", Style::Regular, 8.0, NOTE, Align::Left);
        let right = format!("{} · {}/{count}", report.footer, i + 1);
        lay.text(page, W, top, 12.0, &right, Style::Regular, 8.0, NOTE, Align::Right);
    }

    let mut pdf = Pdf::new();
    pdf.set_version(1, 7);
    let mut next = 1;
    let mut alloc = || {
        let r = Ref::new(next);
        next += 1;
        r
    };
    let (catalog, tree, info) = (alloc(), alloc(), alloc());
    let mut alphas = Alphas::default();
    let mut streams = Vec::with_capacity(count);
    for ops in &pager.pages {
        let mut content = Content::new();
        // Pixels CSS, origine en haut à gauche de la zone imprimable.
        content.transform([PT, 0.0, 0.0, -PT, MARGIN, PAGE_H - MARGIN]);
        draw(&mut content, ops, &mut fonts, &mut alphas);
        streams.push(miniz_oxide::deflate::compress_to_vec_zlib(&content.finish(), 6));
    }
    let mut font_refs = Vec::new();
    for (i, face) in fonts.faces.iter().enumerate() {
        if !face.used.is_empty() {
            font_refs.push((format!("F{i}"), write_font(&mut pdf, &mut alloc, i, face)?));
        }
    }
    let alpha_refs: Vec<(String, u8, Ref)> = alphas.0.iter().map(|(pct, name)| (name.clone(), *pct, alloc())).collect();
    for (_, pct, r) in &alpha_refs {
        let a = f32::from(*pct) / 100.0;
        pdf.ext_graphics(*r).non_stroking_alpha(a).stroking_alpha(a);
    }
    let page_refs: Vec<(Ref, Ref)> = (0..count).map(|_| (alloc(), alloc())).collect();
    pdf.catalog(catalog).pages(tree);
    pdf.pages(tree).kids(page_refs.iter().map(|p| p.0)).count(count as i32);
    for ((page_ref, content_ref), data) in page_refs.iter().zip(&streams) {
        let mut page = pdf.page(*page_ref);
        page.media_box(Rect::new(0.0, 0.0, PAGE_W, PAGE_H)).parent(tree).contents(*content_ref);
        let mut res = page.resources();
        {
            let mut f = res.fonts();
            for (name, r) in &font_refs {
                f.pair(Name(name.as_bytes()), *r);
            }
        }
        if !alpha_refs.is_empty() {
            let mut g = res.ext_g_states();
            for (name, _, r) in &alpha_refs {
                g.pair(Name(name.as_bytes()), *r);
            }
        }
        res.finish();
        page.finish();
        pdf.stream(*content_ref, data).filter(Filter::FlateDecode);
    }
    let title = format!("Track Analytics — {}", report.page.id.title());
    pdf.document_info(info).title(TextStr(&title)).creator(TextStr("Track Analytics")).producer(TextStr("Track Analytics"));
    Ok(pdf.finish())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn blend_mixes_with_white() {
        assert_eq!(blend(0x000000, 0.0), 0xffffff);
        assert_eq!(blend(0x102030, 1.0), 0x102030);
    }

    #[test]
    fn wrap_breaks_on_spaces_and_long_words() {
        let mut fonts = Fonts::load();
        let lines = fonts.wrap("un deux trois quatre", Style::Regular, 10.0, 40.0);
        assert!(lines.len() > 1);
        assert_eq!(lines.join(" "), "un deux trois quatre");
        let long = fonts.wrap(&"x".repeat(200), Style::Regular, 10.0, 50.0);
        assert!(long.len() > 3);
    }
}
