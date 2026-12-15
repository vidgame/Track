//! Lecture tolérante d'un export Track (fichier ou sauvegarde cloud).
//!
//! Chaque champ est lu comme un [`Scalar`] avec la sémantique de JavaScript (`Number(x)`,
//! `String(x)`, valeurs « vraies »), ce qui reproduit exactement la validation de la version
//! Electron. Les séries sont désérialisées directement dans des structures compactes, sans arbre
//! JSON intermédiaire : un export de 100 Mo n'est jamais dupliqué en mémoire sous forme d'objets.

use serde::Deserialize;
use serde::de::{self, Deserializer, IgnoredAny, MapAccess, SeqAccess, Visitor};
use serde_json::Value;
use std::fmt;

/// Valeur JSON scalaire. Les tableaux et objets sont réduits à leur conversion `String(x)`.
#[derive(Clone, Debug, Default, PartialEq)]
pub enum Scalar {
    /// `null` ou champ absent.
    #[default]
    Null,
    Bool(bool),
    Num(f64),
    Str(Box<str>),
    /// Tableau ou objet (toujours « vrai »), avec sa conversion en chaîne.
    Other(Box<str>),
}

impl Scalar {
    pub fn is_null(&self) -> bool {
        matches!(self, Scalar::Null)
    }

    /// Nombre JSON (sans conversion).
    pub fn num(&self) -> Option<f64> {
        match self {
            Scalar::Num(v) => Some(*v),
            _ => None,
        }
    }

    /// `Number.isInteger(x)`.
    pub fn integer(&self) -> Option<f64> {
        self.num().filter(|v| v.is_finite() && v.fract() == 0.0)
    }

    /// `Number.isSafeInteger(x)`.
    pub fn safe_integer(&self) -> Option<i64> {
        self.integer().filter(|v| v.abs() <= 9_007_199_254_740_991.0).map(|v| v as i64)
    }

    pub fn str(&self) -> Option<&str> {
        match self {
            Scalar::Str(s) => Some(s),
            _ => None,
        }
    }

    /// Valeur « vraie » au sens de JavaScript.
    pub fn truthy(&self) -> bool {
        match self {
            Scalar::Null => false,
            Scalar::Bool(b) => *b,
            Scalar::Num(v) => *v != 0.0 && !v.is_nan(),
            Scalar::Str(s) => !s.is_empty(),
            Scalar::Other(_) => true,
        }
    }

    /// `Number(x)`.
    pub fn to_number(&self) -> f64 {
        match self {
            Scalar::Null => f64::NAN, // undefined → NaN (null → 0 est traité par les appelants)
            Scalar::Bool(b) => f64::from(u8::from(*b)),
            Scalar::Num(v) => *v,
            Scalar::Str(s) => string_to_number(s),
            Scalar::Other(s) => {
                if s.as_ref() == "[object Object]" {
                    f64::NAN
                } else {
                    string_to_number(s)
                }
            }
        }
    }

    /// `String(x)`.
    pub fn to_js_string(&self) -> String {
        match self {
            Scalar::Null => "null".into(),
            Scalar::Bool(b) => b.to_string(),
            Scalar::Num(v) => crate::format::js_number(*v),
            Scalar::Str(s) | Scalar::Other(s) => s.to_string(),
        }
    }

    pub fn from_value(v: &Value) -> Scalar {
        match v {
            Value::Null => Scalar::Null,
            Value::Bool(b) => Scalar::Bool(*b),
            Value::Number(n) => Scalar::Num(n.as_f64().unwrap_or(f64::NAN)),
            Value::String(s) => Scalar::Str(s.as_str().into()),
            Value::Array(_) | Value::Object(_) => Scalar::Other(js_string_of(v).into()),
        }
    }
}

/// `Number(chaîne)` : espaces ignorés, chaîne vide → 0, notation décimale, hexadécimale, Infinity.
pub fn string_to_number(s: &str) -> f64 {
    let t = s.trim();
    if t.is_empty() {
        return 0.0;
    }
    match t {
        "Infinity" | "+Infinity" => return f64::INFINITY,
        "-Infinity" => return f64::NEG_INFINITY,
        _ => {}
    }
    for (prefix, radix) in [("0x", 16), ("0X", 16), ("0o", 8), ("0O", 8), ("0b", 2), ("0B", 2)] {
        if let Some(rest) = t.strip_prefix(prefix) {
            return u64::from_str_radix(rest, radix).map_or(f64::NAN, |v| v as f64);
        }
    }
    let valid = t.bytes().all(|c| c.is_ascii_digit() || matches!(c, b'.' | b'e' | b'E' | b'+' | b'-'));
    if !valid {
        return f64::NAN;
    }
    t.parse::<f64>().unwrap_or(f64::NAN)
}

/// `String(valeur)` pour un tableau ou un objet JSON.
fn js_string_of(v: &Value) -> String {
    match v {
        Value::Null => String::new(),
        Value::Array(items) => items
            .iter()
            .map(|x| match x {
                Value::Null => String::new(),
                Value::Bool(b) => b.to_string(),
                Value::Number(n) => crate::format::js_number(n.as_f64().unwrap_or(f64::NAN)),
                Value::String(s) => s.clone(),
                other => js_string_of(other),
            })
            .collect::<Vec<_>>()
            .join(","),
        Value::Object(_) => "[object Object]".into(),
        Value::Bool(b) => b.to_string(),
        Value::Number(n) => crate::format::js_number(n.as_f64().unwrap_or(f64::NAN)),
        Value::String(s) => s.clone(),
    }
}

/// `Number(x)` pour une valeur JSON (null → 0, absent → NaN).
pub fn value_to_number(v: Option<&Value>) -> f64 {
    match v {
        None => f64::NAN,
        Some(Value::Null) => 0.0,
        Some(v) => Scalar::from_value(v).to_number(),
    }
}

/// Valeur « vraie » d'un champ JSON éventuel.
pub fn value_truthy(v: Option<&Value>) -> bool {
    v.is_some_and(|v| Scalar::from_value(v).truthy())
}

impl<'de> Deserialize<'de> for Scalar {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        struct V;
        impl<'de> Visitor<'de> for V {
            type Value = Scalar;
            fn expecting(&self, f: &mut fmt::Formatter) -> fmt::Result {
                f.write_str("une valeur JSON")
            }
            fn visit_unit<E>(self) -> Result<Scalar, E> {
                Ok(Scalar::Null)
            }
            fn visit_none<E>(self) -> Result<Scalar, E> {
                Ok(Scalar::Null)
            }
            fn visit_bool<E>(self, v: bool) -> Result<Scalar, E> {
                Ok(Scalar::Bool(v))
            }
            fn visit_i64<E>(self, v: i64) -> Result<Scalar, E> {
                Ok(Scalar::Num(v as f64))
            }
            fn visit_u64<E>(self, v: u64) -> Result<Scalar, E> {
                Ok(Scalar::Num(v as f64))
            }
            fn visit_f64<E>(self, v: f64) -> Result<Scalar, E> {
                Ok(Scalar::Num(v))
            }
            fn visit_str<E>(self, v: &str) -> Result<Scalar, E> {
                Ok(Scalar::Str(v.into()))
            }
            fn visit_string<E>(self, v: String) -> Result<Scalar, E> {
                Ok(Scalar::Str(v.into_boxed_str()))
            }
            fn visit_seq<A: SeqAccess<'de>>(self, seq: A) -> Result<Scalar, A::Error> {
                let v = Value::deserialize(de::value::SeqAccessDeserializer::new(seq))?;
                Ok(Scalar::Other(js_string_of(&v).into()))
            }
            fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Scalar, A::Error> {
                while map.next_entry::<IgnoredAny, IgnoredAny>()?.is_some() {}
                Ok(Scalar::Other("[object Object]".into()))
            }
        }
        d.deserialize_any(V)
    }
}

/// Champ qui doit être un tableau : `None` sinon (`Array.isArray`).
#[derive(Debug)]
pub struct MaybeArray<T>(pub Option<Vec<T>>);

impl<T> Default for MaybeArray<T> {
    fn default() -> Self {
        MaybeArray(None)
    }
}

impl<'de, T: Deserialize<'de>> Deserialize<'de> for MaybeArray<T> {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        struct V<T>(std::marker::PhantomData<T>);
        impl<'de, T: Deserialize<'de>> Visitor<'de> for V<T> {
            type Value = MaybeArray<T>;
            fn expecting(&self, f: &mut fmt::Formatter) -> fmt::Result {
                f.write_str("un tableau")
            }
            fn visit_seq<A: SeqAccess<'de>>(self, mut seq: A) -> Result<Self::Value, A::Error> {
                let mut out = Vec::with_capacity(seq.size_hint().unwrap_or(0).min(1 << 16));
                while let Some(x) = seq.next_element()? {
                    out.push(x);
                }
                Ok(MaybeArray(Some(out)))
            }
            fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Self::Value, A::Error> {
                while map.next_entry::<IgnoredAny, IgnoredAny>()?.is_some() {}
                Ok(MaybeArray(None))
            }
            fn visit_unit<E>(self) -> Result<Self::Value, E> {
                Ok(MaybeArray(None))
            }
            fn visit_none<E>(self) -> Result<Self::Value, E> {
                Ok(MaybeArray(None))
            }
            fn visit_bool<E>(self, _: bool) -> Result<Self::Value, E> {
                Ok(MaybeArray(None))
            }
            fn visit_i64<E>(self, _: i64) -> Result<Self::Value, E> {
                Ok(MaybeArray(None))
            }
            fn visit_u64<E>(self, _: u64) -> Result<Self::Value, E> {
                Ok(MaybeArray(None))
            }
            fn visit_f64<E>(self, _: f64) -> Result<Self::Value, E> {
                Ok(MaybeArray(None))
            }
            fn visit_str<E>(self, _: &str) -> Result<Self::Value, E> {
                Ok(MaybeArray(None))
            }
        }
        d.deserialize_any(V(std::marker::PhantomData))
    }
}

/// Élément d'un tableau lu comme objet ; toute autre valeur donne l'objet par défaut
/// (tous les champs absents), comme l'accès à une propriété inexistante en JavaScript.
#[derive(Debug, Default)]
pub struct Lenient<T>(pub T);

impl<'de, T: Deserialize<'de> + Default> Deserialize<'de> for Lenient<T> {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        struct V<T>(std::marker::PhantomData<T>);
        impl<'de, T: Deserialize<'de> + Default> Visitor<'de> for V<T> {
            type Value = Lenient<T>;
            fn expecting(&self, f: &mut fmt::Formatter) -> fmt::Result {
                f.write_str("un objet")
            }
            fn visit_map<A: MapAccess<'de>>(self, map: A) -> Result<Self::Value, A::Error> {
                T::deserialize(de::value::MapAccessDeserializer::new(map)).map(Lenient)
            }
            fn visit_seq<A: SeqAccess<'de>>(self, mut seq: A) -> Result<Self::Value, A::Error> {
                while seq.next_element::<IgnoredAny>()?.is_some() {}
                Ok(Lenient(T::default()))
            }
            fn visit_unit<E>(self) -> Result<Self::Value, E> {
                Ok(Lenient(T::default()))
            }
            fn visit_none<E>(self) -> Result<Self::Value, E> {
                Ok(Lenient(T::default()))
            }
            fn visit_bool<E>(self, _: bool) -> Result<Self::Value, E> {
                Ok(Lenient(T::default()))
            }
            fn visit_i64<E>(self, _: i64) -> Result<Self::Value, E> {
                Ok(Lenient(T::default()))
            }
            fn visit_u64<E>(self, _: u64) -> Result<Self::Value, E> {
                Ok(Lenient(T::default()))
            }
            fn visit_f64<E>(self, _: f64) -> Result<Self::Value, E> {
                Ok(Lenient(T::default()))
            }
            fn visit_str<E>(self, _: &str) -> Result<Self::Value, E> {
                Ok(Lenient(T::default()))
            }
        }
        d.deserialize_any(V(std::marker::PhantomData))
    }
}

#[derive(Debug, Default, Deserialize, Clone)]
#[serde(default, rename_all = "camelCase")]
pub struct RawExercise {
    pub id: Scalar,
    pub name: Scalar,
    pub category: Scalar,
    pub is_bodyweight: Scalar,
    pub bodyweight_kg: Scalar,
}

#[derive(Debug, Default, Deserialize, Clone)]
#[serde(default, rename_all = "camelCase")]
pub struct RawRecord {
    pub id: Scalar,
    pub exercise_id: Scalar,
    pub date: Scalar,
    pub weight: Scalar,
    pub reps: Scalar,
    pub bodyweight_kg: Scalar,
    pub note: Scalar,
    /// Répétitions en réserve (mode pro de l'app), facultatives.
    pub rir: Scalar,
    /// Effort perçu sur 10 (mode pro de l'app), facultatif ; jamais avec `rir`.
    pub rpe: Scalar,
}

#[derive(Debug, Default, Deserialize, Clone)]
#[serde(default, rename_all = "camelCase")]
pub struct RawActivity {
    pub day: Scalar,
    pub steps: Scalar,
    pub calories_kcal: Scalar,
}

/// Export Track tel que lu, avant validation.
#[derive(Debug, Default)]
pub struct RawExport {
    /// Faux si la racine n'est pas un objet JSON.
    pub is_object: bool,
    pub exercises: Option<Vec<RawExercise>>,
    pub records: Option<Vec<RawRecord>>,
    /// Les objectifs sont peu nombreux : conservés tels quels.
    pub goals: Option<Vec<Value>>,
    pub daily_activity: Option<Vec<RawActivity>>,
    pub weight_unit: Scalar,
    pub schema_version: Scalar,
    pub timezone: Scalar,
    pub current_bodyweight_kg: Scalar,
    pub exported_at: Scalar,
    pub favorite_record_ids: Option<Vec<Scalar>>,
}

#[derive(Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawExportFields {
    exercises: MaybeArray<Lenient<RawExercise>>,
    records: MaybeArray<Lenient<RawRecord>>,
    goals: MaybeArray<Value>,
    daily_activity: MaybeArray<Lenient<RawActivity>>,
    weight_unit: Scalar,
    schema_version: Scalar,
    timezone: Scalar,
    current_bodyweight_kg: Scalar,
    exported_at: Scalar,
    favorite_record_ids: MaybeArray<Scalar>,
}

impl From<RawExportFields> for RawExport {
    fn from(f: RawExportFields) -> Self {
        RawExport {
            is_object: true,
            exercises: f.exercises.0.map(|v| v.into_iter().map(|x| x.0).collect()),
            records: f.records.0.map(|v| v.into_iter().map(|x| x.0).collect()),
            goals: f.goals.0,
            daily_activity: f.daily_activity.0.map(|v| v.into_iter().map(|x| x.0).collect()),
            weight_unit: f.weight_unit,
            schema_version: f.schema_version,
            timezone: f.timezone,
            current_bodyweight_kg: f.current_bodyweight_kg,
            exported_at: f.exported_at,
            favorite_record_ids: f.favorite_record_ids.0,
        }
    }
}

impl<'de> Deserialize<'de> for RawExport {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        struct V;
        impl<'de> Visitor<'de> for V {
            type Value = RawExport;
            fn expecting(&self, f: &mut fmt::Formatter) -> fmt::Result {
                f.write_str("un export Track")
            }
            fn visit_map<A: MapAccess<'de>>(self, map: A) -> Result<RawExport, A::Error> {
                RawExportFields::deserialize(de::value::MapAccessDeserializer::new(map)).map(RawExport::from)
            }
            fn visit_seq<A: SeqAccess<'de>>(self, mut seq: A) -> Result<RawExport, A::Error> {
                while seq.next_element::<IgnoredAny>()?.is_some() {}
                Ok(RawExport::default())
            }
            fn visit_unit<E>(self) -> Result<RawExport, E> {
                Ok(RawExport::default())
            }
            fn visit_bool<E>(self, _: bool) -> Result<RawExport, E> {
                Ok(RawExport::default())
            }
            fn visit_i64<E>(self, _: i64) -> Result<RawExport, E> {
                Ok(RawExport::default())
            }
            fn visit_u64<E>(self, _: u64) -> Result<RawExport, E> {
                Ok(RawExport::default())
            }
            fn visit_f64<E>(self, _: f64) -> Result<RawExport, E> {
                Ok(RawExport::default())
            }
            fn visit_str<E>(self, _: &str) -> Result<RawExport, E> {
                Ok(RawExport::default())
            }
        }
        d.deserialize_any(V)
    }
}

impl RawExport {
    /// Aucun exercice, aucune série et aucun objectif.
    pub fn is_empty(&self) -> bool {
        self.exercises.as_ref().is_none_or(Vec::is_empty)
            && self.records.as_ref().is_none_or(Vec::is_empty)
            && self.goals.as_ref().is_none_or(Vec::is_empty)
    }

    /// Lit un export depuis des octets JSON (BOM UTF-8 accepté).
    pub fn from_json(bytes: &[u8]) -> Result<RawExport, String> {
        let bytes = bytes.strip_prefix(b"\xEF\xBB\xBF").unwrap_or(bytes);
        let mut de = serde_json::Deserializer::from_slice(bytes);
        let raw = RawExport::deserialize(&mut de).map_err(|e| format!("JSON invalide : {e}"))?;
        de.end().map_err(|e| format!("JSON invalide : {e}"))?;
        Ok(raw)
    }

    /// Construit un export à partir d'une valeur JSON (tests, cloud).
    pub fn from_value(v: &Value) -> RawExport {
        RawExport::deserialize(v).unwrap_or_default()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn javascript_semantics() {
        assert_eq!(string_to_number(" 72.5 "), 72.5);
        assert_eq!(string_to_number(""), 0.0);
        assert_eq!(string_to_number("0x10"), 16.0);
        assert!(string_to_number("72kg").is_nan());
        assert!(string_to_number("inf").is_nan());
        assert!(Scalar::Other("[object Object]".into()).truthy());
        assert!(!Scalar::Num(0.0).truthy());
        assert_eq!(Scalar::Num(5.0).integer(), Some(5.0));
        assert_eq!(Scalar::Num(5.5).integer(), None);
    }

    #[test]
    fn lenient_export_parsing() {
        let raw = RawExport::from_json(
            br#"{"exercises":[{"id":1,"name":"A","extra":[1,2]},null,7],"records":{"a":1},"goals":[{"id":"g"}],"timezone":"UTC"}"#,
        )
        .unwrap();
        assert!(raw.is_object);
        let ex = raw.exercises.unwrap();
        assert_eq!(ex.len(), 3);
        assert_eq!(ex[0].id, Scalar::Num(1.0));
        assert!(ex[1].id.is_null());
        assert!(raw.records.is_none());
        assert_eq!(raw.goals.unwrap().len(), 1);
        assert!(!RawExport::from_json(b"[1,2]").unwrap().is_object);
        assert!(RawExport::from_json(b"\xEF\xBB\xBF{}").unwrap().is_object);
        assert!(RawExport::from_json(b"{").is_err());
    }
}
