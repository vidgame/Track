//! Empreinte d'une sauvegarde cloud, identique à celle calculée par l'application Android.
//!
//! v1 : chaînes Java (`Float.toString`) ; v2 : champs typés et flottants binary32 en hexadécimal ;
//! v3 : v2 + poids du profil.

use crate::raw::{RawExport, Scalar};
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::cmp::Ordering;

/// Grand entier non signé minimal (limbes de 32 bits, petit-boutiste) pour l'arrondi exact de
/// `Float.toString`.
#[derive(Clone, Debug, PartialEq, Eq)]
struct Big(Vec<u32>);

impl Big {
    fn from_u64(v: u64) -> Big {
        let mut b = Big(vec![v as u32, (v >> 32) as u32]);
        b.trim();
        b
    }
    fn trim(&mut self) {
        while self.0.last() == Some(&0) {
            self.0.pop();
        }
    }
    fn shl(&self, bits: u32) -> Big {
        let (words, rest) = ((bits / 32) as usize, bits % 32);
        let mut out = vec![0u32; words];
        let mut carry = 0u32;
        for &w in &self.0 {
            if rest == 0 {
                out.push(w);
            } else {
                out.push((w << rest) | carry);
                carry = w >> (32 - rest);
            }
        }
        out.push(carry);
        let mut b = Big(out);
        b.trim();
        b
    }
    fn mul_small(&self, m: u32) -> Big {
        let mut carry = 0u64;
        let mut out = Vec::with_capacity(self.0.len() + 1);
        for &w in &self.0 {
            let v = u64::from(w) * u64::from(m) + carry;
            out.push(v as u32);
            carry = v >> 32;
        }
        out.push(carry as u32);
        let mut b = Big(out);
        b.trim();
        b
    }
    fn mul_pow10(&self, k: u32) -> Big {
        (0..k).fold(self.clone(), |b, _| b.mul_small(10))
    }
    fn sub(&self, other: &Big) -> Big {
        let mut out = Vec::with_capacity(self.0.len());
        let mut borrow = 0i64;
        for (i, &word) in self.0.iter().enumerate() {
            let mut v = i64::from(word) - i64::from(*other.0.get(i).unwrap_or(&0)) - borrow;
            borrow = i64::from(v < 0);
            if v < 0 {
                v += 1 << 32;
            }
            out.push(v as u32);
        }
        let mut b = Big(out);
        b.trim();
        b
    }
    fn cmp(&self, other: &Big) -> Ordering {
        self.0.len().cmp(&other.0.len()).then_with(|| self.0.iter().rev().cmp(other.0.iter().rev()))
    }
    /// Quotient (< 2^40) et reste.
    fn div_small_quotient(&self, d: &Big) -> (u64, Big) {
        let mut rem = self.clone();
        let mut q = 0u64;
        for bit in (0..40).rev() {
            let t = d.shl(bit);
            if t.cmp(&rem) != Ordering::Greater {
                rem = rem.sub(&t);
                q |= 1 << bit;
            }
        }
        (q, rem)
    }
}

fn float_bits(value: f64) -> Result<u32, String> {
    let f = value as f32;
    if !value.is_finite() || !f.is_finite() {
        return Err("Poids non fini dans la sauvegarde.".into());
    }
    Ok(f.to_bits())
}

/// `Float.toString` de Java pour la valeur arrondie en binary32.
pub fn java_float(value: f64) -> Result<String, String> {
    let f = value as f32;
    if !f.is_finite() {
        return Err("Poids non fini dans la sauvegarde.".into());
    }
    if f == 0.0 {
        return Ok(if f.is_sign_negative() { "-0.0" } else { "0.0" }.into());
    }
    let v = f64::from(f);
    let abs = v.abs();
    let bits = f.abs().to_bits();
    let exp = (bits >> 23) & 255;
    let mantissa = u64::from((bits & 0x7f_ffff) + if exp != 0 { 0x80_0000 } else { 0 });
    let power: i32 = if exp != 0 { exp as i32 - 150 } else { -149 };
    let numerator = if power >= 0 { Big::from_u64(mantissa).shl(power as u32) } else { Big::from_u64(mantissa) };
    let denominator = if power < 0 { Big::from_u64(1).shl((-power) as u32) } else { Big::from_u64(1) };
    let decimal_exponent = abs.log10().floor() as i32;
    let start = if !(1e-3..1e7).contains(&abs) { 2 } else { 1 };
    let mut digits = None;
    for p in start..=9 {
        let scale = p - 1 - decimal_exponent;
        let n = if scale >= 0 { numerator.mul_pow10(scale as u32) } else { numerator.clone() };
        let d = if scale < 0 { denominator.mul_pow10((-scale) as u32) } else { denominator.clone() };
        let (mut rounded, remainder) = n.div_small_quotient(&d);
        // Java arrondit à égalité vers le pair.
        match remainder.shl(1).cmp(&d) {
            Ordering::Greater => rounded += 1,
            Ordering::Equal if rounded % 2 != 0 => rounded += 1,
            _ => {}
        }
        let sign = if v < 0.0 { "-" } else { "" };
        let candidate: f64 = format!("{sign}{rounded}e{}", -scale).parse().unwrap_or(f64::NAN);
        if candidate as f32 == f {
            digits = Some(candidate);
            break;
        }
    }
    let n = digits.unwrap_or(v);
    let a = n.abs();
    if (1e-3..1e7).contains(&a) {
        let fixed = crate::format::js_number(n);
        return Ok(if fixed.contains('.') { fixed } else { fixed + ".0" });
    }
    let s = format!("{n:e}");
    let (m, e) = s.split_once('e').unwrap_or((&s, "0"));
    let e: i32 = e.parse().unwrap_or(0);
    Ok(format!("{}{}E{e}", m, if m.contains('.') { "" } else { ".0" }))
}

/// Champ JavaScript facultatif d'un objectif.
fn goal_field(g: &Value, key: &str) -> Scalar {
    g.get(key).map(Scalar::from_value).unwrap_or(Scalar::Null)
}

fn coalesce(a: Scalar, b: Scalar) -> Scalar {
    if a.is_null() { b } else { a }
}

/// `String(x)` d'un champ éventuellement absent (« undefined »).
fn js_key(g: &Value, key: &str) -> String {
    match g.get(key) {
        None => "undefined".into(),
        Some(v) => Scalar::from_value(v).to_js_string(),
    }
}

/// Comparaison de chaînes JavaScript (unités UTF-16).
fn js_cmp(a: &str, b: &str) -> Ordering {
    a.encode_utf16().cmp(b.encode_utf16())
}

struct Hasher {
    hash: Sha256,
    v1: bool,
}

impl Hasher {
    fn field(&mut self, value: &Scalar, kind: char) -> Result<(), String> {
        let (kind, text) = if value.is_null() {
            ('n', if self.v1 { "<null>".to_owned() } else { String::new() })
        } else if kind == 'f' {
            if self.v1 {
                (kind, java_float(value.to_number())?)
            } else {
                let Scalar::Num(x) = value else {
                    return Err("Poids non fini dans la sauvegarde.".into());
                };
                (kind, format!("{:08x}", float_bits(*x)?))
            }
        } else {
            (kind, value.to_js_string())
        };
        let prefix = if self.v1 { format!("{}:", text.len()) } else { format!("{kind}{}:", text.len()) };
        self.hash.update(prefix.as_bytes());
        self.hash.update(text.as_bytes());
        Ok(())
    }

    fn integer(&mut self, value: &Scalar, name: &str) -> Result<(), String> {
        let v = value.safe_integer().ok_or_else(|| format!("Identifiant ou date invalide : {name}"))?;
        self.field(&Scalar::Num(v as f64), 'i')
    }

    fn text(&mut self, s: &str) -> Result<(), String> {
        self.field(&Scalar::Str(s.into()), 's')
    }
}

/// Empreinte d'une sauvegarde. `version` : 1 (historique) ou 2 (typée, v3 si poids du profil).
/// `profile` : inclure `currentBodyweightKg` (faux pour comparer uniquement les entraînements).
pub fn fingerprint(data: &RawExport, version: u8, profile: bool) -> Result<String, String> {
    let profile_weight = if profile && !data.current_bodyweight_kg.is_null() {
        match data.current_bodyweight_kg {
            Scalar::Num(x) if (x as f32).is_finite() && x.is_finite() && x >= 0.0 => Some(x),
            _ => return Err("Poids du profil invalide.".into()),
        }
    } else {
        None
    };
    let v1 = version == 1;
    let mut h = Hasher { hash: Sha256::new(), v1 };
    let empty_ex = Vec::new();
    let empty_rec = Vec::new();
    let empty_goals = Vec::new();
    let by_id = |a: &Scalar, b: &Scalar| {
        let (x, y) = (a.to_number(), b.to_number());
        x.partial_cmp(&y).unwrap_or(Ordering::Equal)
    };

    let mut exercises: Vec<_> = data.exercises.as_ref().unwrap_or(&empty_ex).iter().collect();
    exercises.sort_by(|a, b| by_id(&a.id, &b.id));
    h.text("exercises")?;
    for e in exercises {
        h.integer(&e.id, "exercise")?;
        h.field(&e.name, 's')?;
        h.field(&e.category, 's')?;
        h.field(&coalesce(e.is_bodyweight.clone(), Scalar::Bool(false)), 'b')?;
        h.field(&coalesce(e.bodyweight_kg.clone(), Scalar::Num(0.0)), 'f')?;
    }

    let mut records: Vec<_> = data.records.as_ref().unwrap_or(&empty_rec).iter().collect();
    records.sort_by(|a, b| by_id(&a.id, &b.id));
    h.text("records")?;
    for r in records {
        h.integer(&r.id, "record")?;
        h.integer(&r.exercise_id, "exerciseId")?;
        h.integer(&r.date, "date")?;
        h.field(&r.weight, 'f')?;
        h.integer(&r.reps, "reps")?;
        h.field(&coalesce(r.bodyweight_kg.clone(), Scalar::Num(0.0)), 'f')?;
        h.field(&r.note, 's')?;
    }

    let mut goals: Vec<_> = data.goals.as_ref().unwrap_or(&empty_goals).iter().collect();
    goals.sort_by(|a, b| js_cmp(&js_key(a, "id"), &js_key(b, "id")));
    h.text("goals")?;
    for g in goals {
        h.field(&goal_field(g, "id"), 's')?;
        h.field(&goal_field(g, "name"), 's')?;
        h.field(&coalesce(goal_field(g, "targetWeight"), goal_field(g, "target")), 'f')?;
        h.field(&coalesce(goal_field(g, "targetReps"), Scalar::Num(1.0)), 'i')?;
        h.field(&coalesce(goal_field(g, "isCompleted"), Scalar::Bool(false)), 'b')?;
        h.field(&goal_field(g, "linkedExerciseId"), 'i')?;
        h.field(&coalesce(goal_field(g, "autoValidate"), Scalar::Bool(true)), 'b')?;
        h.field(&coalesce(goal_field(g, "exactMatch"), Scalar::Bool(false)), 'b')?;
    }

    if !v1 && let Some(w) = profile_weight {
        h.text("currentBodyweightKg")?;
        h.field(&Scalar::Num(w), 'f')?;
    }
    let digest = h.hash.finalize();
    let hex: String = digest.iter().map(|b| format!("{b:02x}")).collect();
    Ok(match (v1, profile_weight) {
        (true, _) => hex,
        (false, None) => format!("v2:{hex}"),
        (false, Some(_)) => format!("v3:{hex}"),
    })
}

/// Vérifie une sauvegarde contre ses métadonnées (empreinte la plus récente disponible).
pub fn verify_snapshot(data: &RawExport, metadata: &Value) -> Result<(), String> {
    let field = |k: &str| metadata.get(k).filter(|v| !v.is_null());
    if let Some(v3) = field("fingerprint_v3") {
        if v3.as_str() != Some(fingerprint(data, 2, true)?.as_str()) {
            return Err("Empreinte du profil invalide. Synchronise à nouveau sur le téléphone.".into());
        }
        return Ok(());
    }
    if !data.current_bodyweight_kg.is_null() {
        return Err("Empreinte du profil manquante. Synchronise à nouveau sur le téléphone.".into());
    }
    if let Some(v2) = field("fingerprint_v2") {
        if v2.as_str() != Some(fingerprint(data, 2, true)?.as_str()) {
            return Err("Empreinte de sauvegarde invalide. Synchronise à nouveau sur le téléphone.".into());
        }
    } else if metadata.get("fingerprint").and_then(Value::as_str) != Some(fingerprint(data, 1, true)?.as_str()) {
        return Err("Empreinte historique invalide. Synchronise à nouveau sur le téléphone.".into());
    }
    Ok(())
}
