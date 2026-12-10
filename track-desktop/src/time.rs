//! Dates civiles et fuseaux horaires.
//!
//! Les jours sont représentés par un entier (jours depuis le 1970-01-01, calendrier civil) au lieu
//! de chaînes `AAAA-MM-JJ` : regroupements et comparaisons deviennent de simples opérations
//! entières. La conversion d'un instant en jour local passe par la base IANA (`jiff`).

use std::fmt;

pub const DAY_MS: i64 = 86_400_000;

/// Fuseau horaire IANA validé.
#[derive(Clone)]
pub struct Zone {
    tz: jiff::tz::TimeZone,
    name: String,
}

impl fmt::Debug for Zone {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.name)
    }
}

impl PartialEq for Zone {
    fn eq(&self, other: &Self) -> bool {
        self.name == other.name
    }
}

impl Zone {
    /// Fuseau nommé (`Europe/Brussels`, `UTC`…), `None` s'il est inconnu.
    pub fn get(name: &str) -> Option<Zone> {
        if name.is_empty() || name.len() > 64 {
            return None;
        }
        jiff::tz::TimeZone::get(name).ok().map(|tz| Zone { name: tz.iana_name().unwrap_or(name).to_owned(), tz })
    }

    /// Fuseau du système, utilisé quand la sauvegarde ne précise pas le sien.
    pub fn system() -> Zone {
        let tz = jiff::tz::TimeZone::try_system().unwrap_or(jiff::tz::TimeZone::UTC);
        match tz.iana_name() {
            Some(name) => Zone { name: name.to_owned(), tz },
            None => Zone::utc(),
        }
    }

    pub fn utc() -> Zone {
        Zone { tz: jiff::tz::TimeZone::UTC, name: "UTC".to_owned() }
    }

    pub fn name(&self) -> &str {
        &self.name
    }

    /// Décalage (secondes) à l'instant donné.
    #[inline]
    pub fn offset_seconds(&self, ms: i64) -> i64 {
        match jiff::Timestamp::from_millisecond(ms) {
            Ok(ts) => i64::from(self.tz.to_offset(ts).seconds()),
            Err(_) => 0,
        }
    }

    /// Heure murale locale exprimée en millisecondes « UTC ».
    #[inline]
    pub fn local_ms(&self, ms: i64) -> i64 {
        ms + self.offset_seconds(ms) * 1000
    }

    /// Jour civil local de l'instant.
    #[inline]
    pub fn day(&self, ms: i64) -> i32 {
        self.local_ms(ms).div_euclid(DAY_MS) as i32
    }

    /// Heure locale (0-23) de l'instant.
    #[inline]
    pub fn hour(&self, ms: i64) -> u8 {
        (self.local_ms(ms).rem_euclid(DAY_MS) / 3_600_000) as u8
    }

    /// Instant du début du jour civil local (même algorithme itératif que la version Electron,
    /// y compris lors des changements d'heure).
    pub fn midnight(&self, day: i32) -> i64 {
        self.wall_to_instant(i64::from(day) * DAY_MS)
    }

    /// Instant dont l'heure murale locale vaut `wall` (ms « UTC »).
    pub fn wall_to_instant(&self, wall: i64) -> i64 {
        let mut t = wall;
        for _ in 0..3 {
            // Heure murale arrondie à la seconde, comme formatToParts.
            let local = (self.local_ms(t)).div_euclid(1000) * 1000;
            t += wall - local;
        }
        t
    }
}

/// Jour de la semaine, lundi = 0.
#[inline]
pub fn weekday(day: i32) -> u32 {
    (day + 3).rem_euclid(7) as u32
}

/// Lundi de la semaine du jour.
#[inline]
pub fn week_start(day: i32) -> i32 {
    day - weekday(day) as i32
}

/// (année, mois 1-12, jour 1-31) d'un jour civil (algorithme de H. Hinnant).
pub fn civil(day: i32) -> (i32, u32, u32) {
    let z = i64::from(day) + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32;
    let m = if mp < 10 { mp + 3 } else { mp - 9 } as u32;
    ((y + i64::from(m <= 2)) as i32, m, d)
}

/// Jour civil d'une date, sans validation.
pub fn days_from_civil(y: i32, m: u32, d: u32) -> i32 {
    let y = i64::from(y) - i64::from(m <= 2);
    let era = y.div_euclid(400);
    let yoe = y - era * 400;
    let m = i64::from(m);
    let doy = (153 * (if m > 2 { m - 3 } else { m + 9 }) + 2) / 5 + i64::from(d) - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    (era * 146_097 + doe - 719_468) as i32
}

fn days_in_month(y: i32, m: u32) -> u32 {
    match m {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        _ if (y % 4 == 0 && y % 100 != 0) || y % 400 == 0 => 29,
        _ => 28,
    }
}

/// `AAAA-MM-JJ`.
pub fn day_key(day: i32) -> String {
    let (y, m, d) = civil(day);
    format!("{y:04}-{m:02}-{d:02}")
}

/// Analyse stricte d'une clé `AAAA-MM-JJ` valide.
pub fn parse_day_key(s: &str) -> Option<i32> {
    let b = s.as_bytes();
    if b.len() != 10 || b[4] != b'-' || b[7] != b'-' {
        return None;
    }
    let num = |r: std::ops::Range<usize>| -> Option<u32> {
        let mut v = 0u32;
        for &c in &b[r] {
            if !c.is_ascii_digit() {
                return None;
            }
            v = v * 10 + u32::from(c - b'0');
        }
        Some(v)
    };
    let (y, m, d) = (num(0..4)? as i32, num(5..7)?, num(8..10)?);
    if !(1..=12).contains(&m) || d == 0 || d > days_in_month(y, m) {
        return None;
    }
    Some(days_from_civil(y, m, d))
}

/// Date ISO 8601 UTC avec millisecondes, comme `Date.prototype.toISOString`.
pub fn iso_utc(ms: i64) -> String {
    let day = ms.div_euclid(DAY_MS) as i32;
    let rest = ms.rem_euclid(DAY_MS);
    let (y, m, d) = civil(day);
    let (h, min, s, milli) = (rest / 3_600_000, rest / 60_000 % 60, rest / 1000 % 60, rest % 1000);
    format!("{y:04}-{m:02}-{d:02}T{h:02}:{min:02}:{s:02}.{milli:03}Z")
}

/// Instant d'une date ISO (`2026-10-01T10:00:00.000Z`, `2026-10-01`), comme `Date.parse` pour les
/// formats produits par Track.
pub fn parse_iso(s: &str) -> Option<i64> {
    let s = s.trim();
    let day = parse_day_key(s.get(0..10)?)?;
    let rest = &s[10..];
    if rest.is_empty() {
        return Some(i64::from(day) * DAY_MS);
    }
    let rest = rest.strip_prefix('T').or_else(|| rest.strip_prefix(' '))?;
    let (clock, offset_ms) = if let Some(c) = rest.strip_suffix('Z') {
        (c, 0)
    } else if rest.len() > 6 && matches!(rest.as_bytes()[rest.len() - 6], b'+' | b'-') {
        let (c, o) = rest.split_at(rest.len() - 6);
        let sign = if o.starts_with('-') { -1 } else { 1 };
        let hh: i64 = o.get(1..3)?.parse().ok()?;
        let mm: i64 = o.get(4..6)?.parse().ok()?;
        (c, sign * (hh * 3600 + mm * 60) * 1000)
    } else {
        (rest, 0)
    };
    let mut parts = clock.splitn(3, ':');
    let h: i64 = parts.next()?.parse().ok()?;
    let m: i64 = parts.next()?.parse().ok()?;
    let (sec, milli) = match parts.next() {
        Some(sec) => {
            let (s, f) = sec.split_once('.').unwrap_or((sec, ""));
            let mut ms = 0i64;
            for (i, c) in f.chars().take(3).enumerate() {
                ms += i64::from(c.to_digit(10)?) * [100, 10, 1][i];
            }
            (s.parse::<i64>().ok()?, ms)
        }
        None => (0, 0),
    };
    if h > 24 || m > 59 || sec > 59 {
        return None;
    }
    Some(i64::from(day) * DAY_MS + h * 3_600_000 + m * 60_000 + sec * 1000 + milli - offset_ms)
}

/// Heure actuelle (ms depuis l'époque Unix).
pub fn now_ms() -> i64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn civil_round_trip() {
        for day in [-800_000, -1, 0, 1, 10_957, 20_000, 2_932_896] {
            let (y, m, d) = civil(day);
            assert_eq!(days_from_civil(y, m, d), day);
        }
        assert_eq!(day_key(0), "1970-01-01");
        assert_eq!(parse_day_key("2026-10-25"), Some(days_from_civil(2026, 10, 25)));
        assert_eq!(parse_day_key("2026-02-30"), None);
        assert_eq!(parse_day_key("2026-1-01"), None);
        assert_eq!(weekday(0), 3, "1970-01-01 était un jeudi");
    }

    #[test]
    fn iso_round_trip() {
        let t = 1_700_000_000_123;
        assert_eq!(iso_utc(t), "2023-11-14T22:13:20.123Z");
        assert_eq!(parse_iso(&iso_utc(t)), Some(t));
        assert_eq!(parse_iso("2026-10-01T12:00+02:00"), parse_iso("2026-10-01T10:00:00Z"));
    }

    #[test]
    fn local_days_follow_the_zone() {
        let z = Zone::get("Europe/Brussels").unwrap();
        let t = parse_iso("2026-10-24T22:30:00Z").unwrap();
        assert_eq!(day_key(z.day(t)), "2026-10-25");
        assert_eq!(z.hour(t), 0);
        // Jour du passage à l'heure d'hiver : minuit local = 22:00 UTC la veille.
        let day = parse_day_key("2026-10-25").unwrap();
        assert_eq!(iso_utc(z.midnight(day)), "2026-10-24T22:00:00.000Z");
        assert!(Zone::get("Pas/UnFuseau").is_none());
    }
}
