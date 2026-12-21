//! Formatage des nombres et des dates selon la locale du système (l'interface reste en français).

use crate::time::{self, Zone};
use std::sync::OnceLock;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum DateStyle {
    /// « 01 oct. 2026 », 24 h.
    French,
    /// « Oct 01, 2026 », 12 h.
    EnglishUs,
    /// « 01 Oct 2026 », 24 h.
    EnglishGb,
}

#[derive(Clone, Debug)]
pub struct Locale {
    pub decimal: char,
    pub group: &'static str,
    pub dates: DateStyle,
}

impl Locale {
    pub const FRENCH: Locale = Locale { decimal: ',', group: "\u{a0}", dates: DateStyle::French };

    /// Déduit les séparateurs d'une étiquette BCP 47 (`fr-BE`, `en-US`, `de-DE`…).
    pub fn from_tag(tag: &str) -> Locale {
        let tag = tag.replace('_', "-");
        let mut parts = tag.split('-');
        let lang = parts.next().unwrap_or("fr").to_ascii_lowercase();
        let region = parts.find(|p| p.len() == 2).map(|p| p.to_ascii_uppercase()).unwrap_or_default();
        let dates = match (lang.as_str(), region.as_str()) {
            ("en", "US" | "") => DateStyle::EnglishUs,
            ("en", _) => DateStyle::EnglishGb,
            _ => DateStyle::French,
        };
        let (decimal, group) = match lang.as_str() {
            "en" | "ja" | "zh" | "ko" | "he" | "th" | "ga" | "mt" => ('.', ","),
            "de" | "it" | "nl" | "es" | "pt" | "da" | "id" | "tr" | "el" | "ro" | "sl" | "hr" => {
                if lang == "de" && region == "CH" {
                    ('.', "’")
                } else {
                    (',', ".")
                }
            }
            _ => (',', "\u{a0}"),
        };
        Locale { decimal, group, dates }
    }
}

static LOCALE: OnceLock<Locale> = OnceLock::new();

/// Locale active : celle du système au premier appel (français par défaut).
pub fn locale() -> &'static Locale {
    LOCALE.get_or_init(|| {
        if cfg!(test) {
            return Locale::FRENCH;
        }
        sys_locale::get_locale().map(|t| Locale::from_tag(&t)).unwrap_or(Locale::FRENCH)
    })
}

/// Arrondi décimal « au plus proche, à égalité loin de zéro » sur la valeur décimale exacte,
/// comme `Intl.NumberFormat` et `toFixed`. Renvoie (partie entière, décimales) en chiffres.
fn round_digits(x: f64, places: usize) -> (String, String, bool) {
    let negative = x.is_sign_negative() && x != 0.0;
    let exact = format!("{:.*}", places + 30, x.abs());
    let (int_part, frac) = exact.split_once('.').unwrap_or((&exact, ""));
    let mut digits: Vec<u8> = int_part.bytes().chain(frac.bytes().take(places)).collect();
    let next = frac.as_bytes().get(places).copied().unwrap_or(b'0');
    if next >= b'5' {
        let mut i = digits.len();
        loop {
            if i == 0 {
                digits.insert(0, b'1');
                break;
            }
            i -= 1;
            if digits[i] == b'9' {
                digits[i] = b'0';
            } else {
                digits[i] += 1;
                break;
            }
        }
    }
    let split = digits.len() - places;
    let int = String::from_utf8(digits[..split].to_vec()).unwrap_or_default();
    let dec = String::from_utf8(digits[split..].to_vec()).unwrap_or_default();
    let zero = int.bytes().all(|c| c == b'0') && dec.bytes().all(|c| c == b'0');
    (int, dec, negative && !zero)
}

/// `Intl.NumberFormat(locale, { maximumFractionDigits: 1 })` ; « — » si absent ou non fini.
pub fn num(x: Option<f64>) -> String {
    match x {
        Some(v) if v.is_finite() => num_with(locale(), v),
        _ => "—".to_owned(),
    }
}

pub fn n(x: f64) -> String {
    num(Some(x))
}

/// Unité accordée à la valeur : au singulier en dessous de 2, comme en français (« 1 jour »,
/// « 1,5 série », « 0 séance »).
pub fn unit_for(value: f64, unit: &str) -> &str {
    match unit {
        "jours" | "séries" | "séances" | "reps" | "exercices" if value.abs() < 2.0 => &unit[..unit.len() - 1],
        _ => unit,
    }
}

pub fn num_with(loc: &Locale, x: f64) -> String {
    let (int, dec, negative) = round_digits(x, 1);
    let mut out = String::with_capacity(int.len() + 6);
    if negative {
        out.push('-');
    }
    let grouping = int.len() > 3;
    for (i, c) in int.chars().enumerate() {
        if grouping && i > 0 && (int.len() - i) % 3 == 0 {
            out.push_str(loc.group);
        }
        out.push(c);
    }
    let dec = dec.trim_end_matches('0');
    if !dec.is_empty() {
        out.push(loc.decimal);
        out.push_str(dec);
    }
    out
}

/// `Number.prototype.toFixed(1)` (point décimal, sans séparateur de milliers).
pub fn fixed1(x: f64) -> String {
    if !x.is_finite() {
        return if x.is_nan() {
            "NaN".into()
        } else if x > 0.0 {
            "Infinity".into()
        } else {
            "-Infinity".into()
        };
    }
    let (int, dec, negative) = round_digits(x, 1);
    let int = int.trim_start_matches('0');
    format!("{}{}.{}", if negative { "-" } else { "" }, if int.is_empty() { "0" } else { int }, dec)
}

/// `String(nombre)` en JavaScript : plus courte représentation exacte, notation exponentielle
/// hors de [1e-6, 1e21).
pub fn js_number(x: f64) -> String {
    if x.is_nan() {
        return "NaN".into();
    }
    if x.is_infinite() {
        return if x > 0.0 { "Infinity" } else { "-Infinity" }.into();
    }
    if x == 0.0 {
        return "0".into();
    }
    let a = x.abs();
    if (1e-6..1e21).contains(&a) {
        let s = format!("{x}");
        return s;
    }
    // Notation exponentielle : mantisse la plus courte.
    let s = format!("{x:e}");
    let (m, e) = s.split_once('e').unwrap_or((&s, "0"));
    let e: i32 = e.parse().unwrap_or(0);
    format!("{m}e{}{e}", if e >= 0 { "+" } else { "" })
}

const FR_SHORT: [&str; 12] = ["janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc."];
const FR_LONG: [&str; 12] = ["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre"];
const EN_SHORT: [&str; 12] = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
const EN_LONG: [&str; 12] =
    ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];

/// Jour civil : « 01 oct. » (court) ou « 01 octobre 2026 » (long).
pub fn day(day: i32, short: bool) -> String {
    let (y, m, d) = time::civil(day);
    let i = (m - 1) as usize;
    match (locale().dates, short) {
        (DateStyle::French, true) => format!("{d:02} {}", FR_SHORT[i]),
        (DateStyle::French, false) => format!("{d:02} {} {y}", FR_LONG[i]),
        (DateStyle::EnglishUs, true) => format!("{} {d:02}", EN_SHORT[i]),
        (DateStyle::EnglishUs, false) => format!("{} {d:02}, {y}", EN_LONG[i]),
        (DateStyle::EnglishGb, true) => format!("{d:02} {}", EN_SHORT[i]),
        (DateStyle::EnglishGb, false) => format!("{d:02} {} {y}", EN_LONG[i]),
    }
}

/// Instant affiché dans le fuseau des données.
pub fn date(ms: i64, zone: &Zone, short: bool) -> String {
    day(zone.day(ms), short)
}

fn clock(local_ms: i64, seconds: bool) -> String {
    let rest = local_ms.rem_euclid(time::DAY_MS);
    let (h, m, s) = (rest / 3_600_000, rest / 60_000 % 60, rest / 1000 % 60);
    match locale().dates {
        DateStyle::EnglishUs => {
            let (h12, suffix) = (if h % 12 == 0 { 12 } else { h % 12 }, if h < 12 { "AM" } else { "PM" });
            if seconds { format!("{h12}:{m:02}:{s:02} {suffix}") } else { format!("{h12:02}:{m:02} {suffix}") }
        }
        _ if seconds => format!("{h:02}:{m:02}:{s:02}"),
        _ => format!("{h:02}:{m:02}"),
    }
}

/// Heure et minutes dans le fuseau des données.
pub fn hour_minute(ms: i64, zone: &Zone) -> String {
    clock(zone.local_ms(ms), false)
}

/// Date et heure complètes dans le fuseau du système (`toLocaleString`).
pub fn date_time(ms: i64) -> String {
    let zone = system_zone();
    let local = zone.local_ms(ms);
    let (y, m, d) = time::civil(local.div_euclid(time::DAY_MS) as i32);
    match locale().dates {
        DateStyle::EnglishUs => format!("{m}/{d}/{y}, {}", clock(local, true)),
        DateStyle::EnglishGb => format!("{d:02}/{m:02}/{y}, {}", clock(local, true)),
        DateStyle::French => format!("{d:02}/{m:02}/{y} {}", clock(local, true)),
    }
}

/// Fuseau du système, résolu une seule fois.
pub fn system_zone() -> &'static Zone {
    static ZONE: OnceLock<Zone> = OnceLock::new();
    ZONE.get_or_init(Zone::system)
}

/// Soude un nombre à son unité ou à son mois (« 78,2 kg », « 21 déc. », « +7,9 % ») par une
/// espace insécable : une colonne étroite ne les coupe plus en deux lignes.
pub fn glue(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut prev = None;
    for (i, ch) in text.char_indices() {
        let short_word = || text[i + 1..].split([' ', '\n']).next().is_some_and(|w| (1..=4).contains(&w.chars().count()));
        if ch == ' ' && prev.is_some_and(|p: char| p.is_ascii_digit()) && short_word() {
            out.push('\u{a0}');
        } else {
            out.push(ch);
        }
        prev = Some(ch);
    }
    out
}

/// Mots d'un texte, coupés aux seules espaces sécables.
pub fn words(text: &str) -> impl Iterator<Item = &str> {
    text.split([' ', '\n', '\t']).filter(|w| !w.is_empty())
}

#[cfg(test)]
mod tests {

    #[test]
    fn units_agree_with_the_value() {
        assert_eq!(unit_for(1.0, "jours"), "jour");
        assert_eq!(unit_for(0.0, "séries"), "série");
        assert_eq!(unit_for(1.5, "séances"), "séance");
        assert_eq!(unit_for(2.0, "jours"), "jours");
        assert_eq!(unit_for(1.0, "kg"), "kg");
        assert_eq!(unit_for(1.0, "pas"), "pas");
    }
    use super::*;

    #[test]
    fn numbers_follow_intl_rounding() {
        let fr = Locale::FRENCH;
        assert_eq!(num_with(&fr, 0.25), "0,3");
        assert_eq!(num_with(&fr, 1.45), "1,4");
        assert_eq!(num_with(&fr, 80.0), "80");
        assert_eq!(num_with(&fr, 1234.56), "1\u{a0}234,6");
        assert_eq!(num_with(&fr, -0.04), "0");
        assert_eq!(num_with(&fr, 999.96), "1\u{a0}000");
        let en = Locale::from_tag("en-US");
        assert_eq!(num_with(&en, -12345.25), "-12,345.3");
        assert_eq!(num(None), "—");
        assert_eq!(num(Some(f64::NAN)), "—");
    }

    #[test]
    fn javascript_conversions() {
        assert_eq!(fixed1(2.25), "2.3");
        assert_eq!(fixed1(-2.25), "-2.3");
        assert_eq!(fixed1(0.04), "0.0");
        assert_eq!(js_number(85.33333333333333), "85.33333333333333");
        assert_eq!(js_number(80.0), "80");
        assert_eq!(js_number(-0.0), "0");
        assert_eq!(js_number(1e21), "1e+21");
        assert_eq!(js_number(1.5e-7), "1.5e-7");
    }

    #[test]
    fn french_dates() {
        let d = time::parse_day_key("2026-10-01").unwrap();
        assert_eq!(day(d, true), "01 oct.");
        assert_eq!(day(d, false), "01 octobre 2026");
    }
}
