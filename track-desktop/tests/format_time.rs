//! Formatage des nombres, des dates et calendrier civil : cas limites (années bissextiles,
//! changements d'heure, conversions JavaScript).

use track_desktop::format::{DateStyle, Locale, fixed1, js_number, num_with};
use track_desktop::time::{self, DAY_MS, Zone};

#[test]
fn locale_tags_choose_separators_and_date_style() {
    let fr = Locale::from_tag("fr-BE");
    assert_eq!((fr.decimal, fr.group, fr.dates), (',', "\u{a0}", DateStyle::French));
    let us = Locale::from_tag("en_US");
    assert_eq!((us.decimal, us.group, us.dates), ('.', ",", DateStyle::EnglishUs));
    let en = Locale::from_tag("en");
    assert_eq!(en.dates, DateStyle::EnglishUs, "anglais sans région : style américain");
    let gb = Locale::from_tag("en-GB");
    assert_eq!((gb.decimal, gb.dates), ('.', DateStyle::EnglishGb));
    let de = Locale::from_tag("de-DE");
    assert_eq!((de.decimal, de.group, de.dates), (',', ".", DateStyle::French));
    let ch = Locale::from_tag("de-CH");
    assert_eq!((ch.decimal, ch.group), ('.', "’"));
    let nl = Locale::from_tag("nl-Latn-BE");
    assert_eq!((nl.decimal, nl.group), (',', "."), "le script (4 lettres) n'est pas pris pour une région");
    let unknown = Locale::from_tag("xx");
    assert_eq!((unknown.decimal, unknown.group), (',', "\u{a0}"));
}

#[test]
fn number_grouping_and_rounding() {
    let fr = Locale::FRENCH;
    let en = Locale::from_tag("en-US");
    let de = Locale::from_tag("de-DE");
    assert_eq!(num_with(&fr, 0.0), "0");
    assert_eq!(num_with(&fr, 999.0), "999");
    assert_eq!(num_with(&fr, 1000.0), "1\u{a0}000");
    assert_eq!(num_with(&fr, 1_234_567.0), "1\u{a0}234\u{a0}567");
    assert_eq!(num_with(&en, 1_234_567.89), "1,234,567.9");
    assert_eq!(num_with(&de, 12_345.75), "12.345,8");
    assert_eq!(num_with(&fr, 0.05), "0,1", "à égalité, loin de zéro");
    assert_eq!(num_with(&fr, -0.05), "-0,1");
    assert_eq!(num_with(&fr, 2.96), "3");
    assert_eq!(num_with(&fr, -999.95), "-1\u{a0}000");
    assert_eq!(num_with(&fr, 1e15), "1\u{a0}000\u{a0}000\u{a0}000\u{a0}000\u{a0}000");
}

#[test]
fn to_fixed_matches_javascript() {
    assert_eq!(fixed1(0.0), "0.0");
    assert_eq!(fixed1(-0.0), "0.0");
    assert_eq!(fixed1(-0.04), "0.0", "pas de « -0.0 »");
    assert_eq!(fixed1(0.95), "0.9", "0.95 vaut 0.94999… en binaire");
    assert_eq!(fixed1(9.96), "10.0");
    assert_eq!(fixed1(123.0), "123.0");
    assert_eq!(fixed1(f64::NAN), "NaN");
    assert_eq!(fixed1(f64::INFINITY), "Infinity");
    assert_eq!(fixed1(f64::NEG_INFINITY), "-Infinity");
}

#[test]
fn string_conversion_matches_javascript() {
    assert_eq!(js_number(0.1 + 0.2), "0.30000000000000004");
    assert_eq!(js_number(-12.5), "-12.5");
    assert_eq!(js_number(1e20), "100000000000000000000");
    assert_eq!(js_number(1.5e21), "1.5e+21");
    assert_eq!(js_number(0.000001), "0.000001");
    assert_eq!(js_number(-2e-7), "-2e-7");
    assert_eq!(js_number(f64::NAN), "NaN");
    assert_eq!(js_number(f64::INFINITY), "Infinity");
    assert_eq!(js_number(f64::NEG_INFINITY), "-Infinity");
}

#[test]
fn calendar_handles_leap_years() {
    assert!(time::parse_day_key("2024-02-29").is_some());
    assert!(time::parse_day_key("2023-02-29").is_none());
    assert!(time::parse_day_key("2000-02-29").is_some(), "divisible par 400");
    assert!(time::parse_day_key("1900-02-29").is_none(), "divisible par 100");
    for bad in ["2026-00-10", "2026-13-01", "2026-04-31", "2026-01-00", "2026/01/01", "2026-01-1a", "", "2026-01-011"] {
        assert!(time::parse_day_key(bad).is_none(), "{bad} devrait être refusée");
    }
    let d = time::parse_day_key("2024-12-31").unwrap();
    assert_eq!(time::day_key(d + 1), "2025-01-01");
    assert_eq!(time::day_key(d - 365), "2024-01-01", "2024 compte 366 jours");
    for day in -1000..1000 {
        assert_eq!(time::parse_day_key(&time::day_key(day * 37)), Some(day * 37));
    }
}

#[test]
fn weeks_start_on_monday() {
    let monday = time::parse_day_key("2026-12-07").unwrap();
    for offset in 0..7 {
        assert_eq!(time::weekday(monday + offset), offset as u32);
        assert_eq!(time::week_start(monday + offset), monday);
    }
    assert_eq!(time::week_start(monday + 7), monday + 7);
    assert_eq!(time::weekday(-1), 2, "1969-12-31 était un mercredi");
    assert_eq!(time::week_start(-1), -3);
}

#[test]
fn iso_parsing_accepts_track_formats_only() {
    let base = time::parse_iso("2026-10-01T00:00:00.000Z").unwrap();
    assert_eq!(time::parse_iso("2026-10-01"), Some(base));
    assert_eq!(time::parse_iso(" 2026-10-01T10:15Z "), Some(base + 10 * 3_600_000 + 15 * 60_000));
    assert_eq!(time::parse_iso("2026-10-01 10:15:30"), Some(base + 10 * 3_600_000 + 15 * 60_000 + 30_000));
    assert_eq!(time::parse_iso("2026-10-01T10:15:30.5Z"), Some(base + 36_930_500));
    assert_eq!(time::parse_iso("2026-10-01T10:15:30.123456Z"), Some(base + 36_930_123), "au-delà de la milliseconde : tronqué");
    assert_eq!(time::parse_iso("2026-10-01T02:00-03:30"), Some(base + 5 * 3_600_000 + 30 * 60_000));
    for bad in ["2026-10-01T25:00Z", "2026-10-01T10:60Z", "2026-10-01T10:00:60Z", "2026-10-01X10:00", "2026-10-01T", "hier", "2026-02-30T10:00Z"] {
        assert_eq!(time::parse_iso(bad), None, "{bad} devrait être refusée");
    }
}

#[test]
fn iso_output_covers_negative_instants() {
    assert_eq!(time::iso_utc(0), "1970-01-01T00:00:00.000Z");
    assert_eq!(time::iso_utc(-1), "1969-12-31T23:59:59.999Z");
    assert_eq!(time::parse_iso(&time::iso_utc(-86_399_999)), Some(-86_399_999));
}

#[test]
fn spring_forward_day_is_23_hours_long() {
    let z = Zone::get("Europe/Brussels").unwrap();
    let day = time::parse_day_key("2026-03-29").unwrap();
    assert_eq!(z.midnight(day + 1) - z.midnight(day), 23 * 3_600_000);
    let autumn = time::parse_day_key("2026-10-25").unwrap();
    assert_eq!(z.midnight(autumn + 1) - z.midnight(autumn), 25 * 3_600_000);
    let ordinary = time::parse_day_key("2026-06-15").unwrap();
    assert_eq!(z.midnight(ordinary + 1) - z.midnight(ordinary), DAY_MS);
    assert_eq!(iso(z.midnight(ordinary)), "2026-06-14T22:00:00.000Z");
}

fn iso(ms: i64) -> String {
    time::iso_utc(ms)
}

#[test]
fn zones_report_offsets_and_hours() {
    let z = Zone::get("America/New_York").unwrap();
    assert_eq!(z.name(), "America/New_York");
    let winter = time::parse_iso("2026-01-15T12:00Z").unwrap();
    let summer = time::parse_iso("2026-07-15T12:00Z").unwrap();
    assert_eq!(z.offset_seconds(winter), -5 * 3600);
    assert_eq!(z.offset_seconds(summer), -4 * 3600);
    assert_eq!(z.hour(winter), 7);
    assert_eq!(z.hour(summer), 8);
    let utc = Zone::utc();
    assert_eq!(utc.name(), "UTC");
    assert_eq!(utc.offset_seconds(summer), 0);
    assert_eq!(utc.day(summer), time::parse_day_key("2026-07-15").unwrap());
    assert!(Zone::get("").is_none());
    assert!(Zone::get(&"A".repeat(65)).is_none());
    assert_eq!(Zone::get("UTC"), Some(Zone::utc()));
}

#[test]
fn zones_east_of_utc_shift_the_day_forward() {
    let tokyo = Zone::get("Asia/Tokyo").unwrap();
    let t = time::parse_iso("2026-12-31T16:30Z").unwrap();
    assert_eq!(time::day_key(tokyo.day(t)), "2027-01-01");
    assert_eq!(tokyo.hour(t), 1);
    assert_eq!(tokyo.wall_to_instant(tokyo.local_ms(t)), t);
}
