//! Historique validé : exercices, séries, objectifs et activité.
//!
//! Les séries sont stockées dans une structure compacte ; le jour et l'heure locaux
//! sont calculés une seule fois au chargement (la version Electron reformatait chaque date avec
//! `Intl.DateTimeFormat` à chaque rendu).

use crate::raw::{RawExport, Scalar};
use crate::time::{self, DAY_MS, Zone};
use serde::{Deserialize, Serialize};
use serde_json::Value;

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct Exercise {
    pub id: i64,
    pub name: Box<str>,
    pub category: Box<str>,
    pub is_bodyweight: bool,
    pub bodyweight_kg: f64,
}

#[derive(Clone, Copy, Debug, Serialize, Deserialize, PartialEq)]
pub struct Record {
    pub id: i64,
    pub date: i64,
    pub weight: f64,
    pub bodyweight_kg: f64,
    /// Index + 1 dans `Dataset::notes` (0 : pas de note).
    pub note: u32,
    /// Index de l'exercice dans `Dataset::exercises`.
    pub ex: u32,
    /// Jour civil local (calculé).
    #[serde(skip)]
    pub day: i32,
    pub reps: u16,
    /// Heure locale (calculée).
    #[serde(skip)]
    pub hour: u8,
    /// RIR saisi (0 à 10), tel quel.
    pub rir: Option<u8>,
    /// RPE saisi (1 à 10 par pas de 0,5), tel quel. Jamais en même temps qu'un RIR.
    pub rpe: Option<f32>,
}

impl Record {
    /// Répétitions en réserve notées (RIR, ou 10 − RPE) ; 0 sans saisie.
    #[inline]
    pub fn reserve(&self) -> f64 {
        match (self.rir, self.rpe) {
            (Some(v), _) => f64::from(v),
            (None, Some(v)) => 10.0 - f64::from(v),
            (None, None) => 0.0,
        }
    }
}

/// RPE valide : 1 à 10 par pas de 0,5 (faux pour NaN).
pub fn valid_rpe(v: f64) -> bool {
    (1.0..=10.0).contains(&v) && (v * 2.0).fract() == 0.0
}

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct Activity {
    pub day: i32,
    pub steps: f64,
    pub calories_kcal: Option<f64>,
}

/// Objectif : l'objet d'origine est conservé (texte JSON) et lu selon la sémantique de Track.
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Goal {
    pub json: Box<str>,
    #[serde(skip)]
    pub parsed: GoalFields,
}

#[derive(Clone, Debug, Default)]
pub struct GoalFields {
    pub name: String,
    pub linked_exercise_id: Option<f64>,
    pub target_weight: f64,
    pub target_reps: f64,
    pub exact_match: bool,
    pub is_completed: bool,
}

impl Goal {
    fn from_value(v: &Value) -> Goal {
        let mut g = Goal { json: serde_json::to_string(v).unwrap_or_else(|_| "null".into()).into(), parsed: GoalFields::default() };
        g.parse_from(v);
        g
    }

    fn parse_from(&mut self, v: &Value) {
        let get = |k: &str| v.get(k).filter(|x| !x.is_null());
        self.parsed = GoalFields {
            name: match v.get("name") {
                None | Some(Value::Null) => String::new(),
                Some(x) => Scalar::from_value(x).to_js_string(),
            },
            linked_exercise_id: v.get("linkedExerciseId").and_then(Value::as_f64),
            target_weight: crate::raw::value_to_number(get("targetWeight").or_else(|| v.get("target"))),
            target_reps: match get("targetReps") {
                Some(x) => crate::raw::value_to_number(Some(x)),
                None => 1.0,
            },
            exact_match: crate::raw::value_truthy(v.get("exactMatch")),
            is_completed: crate::raw::value_truthy(v.get("isCompleted")),
        };
    }

    fn reparse(&mut self) {
        let v: Value = serde_json::from_str(&self.json).unwrap_or(Value::Null);
        self.parse_from(&v);
    }
}

/// Historique normalisé, prêt pour l'analyse.
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Dataset {
    pub exercises: Vec<Exercise>,
    /// Triées par date puis identifiant.
    pub records: Vec<Record>,
    pub notes: Vec<Box<str>>,
    pub goals: Vec<Goal>,
    pub daily_activity: Vec<Activity>,
    /// Fuseau publié par la source (sinon celui du système).
    pub timezone_raw: Option<String>,
    pub current_bodyweight_kg: Option<f64>,
    pub exported_at: Option<String>,
    /// Identifiants triés.
    pub favorite_record_ids: Vec<i64>,
    pub rejected: u32,
    #[serde(skip)]
    pub zone: Option<Zone>,
}

pub const MAX_RECORDS: usize = 500_000;
pub const MAX_EXERCISES: usize = 20_000;
/// 2000-01-01T00:00:00Z.
const MIN_DATE: f64 = 946_684_800_000.0;

impl Dataset {
    /// Jeu vide (écran d'accueil), dans le fuseau du système.
    pub fn empty() -> Dataset {
        Dataset {
            exercises: Vec::new(),
            records: Vec::new(),
            notes: Vec::new(),
            goals: Vec::new(),
            daily_activity: Vec::new(),
            timezone_raw: None,
            current_bodyweight_kg: None,
            exported_at: None,
            favorite_record_ids: Vec::new(),
            rejected: 0,
            zone: Some(crate::format::system_zone().clone()),
        }
    }

    pub fn zone(&self) -> &Zone {
        self.zone.as_ref().expect("Dataset::finish non appelé")
    }

    pub fn timezone_from_data(&self) -> bool {
        self.timezone_raw.is_some()
    }

    pub fn note(&self, r: &Record) -> &str {
        if r.note == 0 { "" } else { &self.notes[(r.note - 1) as usize] }
    }

    pub fn exercise(&self, r: &Record) -> &Exercise {
        &self.exercises[r.ex as usize]
    }

    pub fn exercise_index(&self, id: i64) -> Option<usize> {
        self.exercises.iter().position(|e| e.id == id)
    }

    pub fn is_favorite(&self, id: i64) -> bool {
        self.favorite_record_ids.binary_search(&id).is_ok()
    }

    pub fn warnings(&self) -> Vec<String> {
        if self.rejected > 0 {
            vec![format!("{} série(s) historique(s) invalide(s) ou sans exercice exclue(s) des calculs.", self.rejected)]
        } else {
            Vec::new()
        }
    }

    /// Calcule les champs dérivés (fuseau, jour et heure locaux, objectifs) après lecture.
    pub fn finish(&mut self) -> Result<(), String> {
        let zone = match &self.timezone_raw {
            Some(name) => Zone::get(name).ok_or("Fuseau horaire invalide dans le fichier.")?,
            None => crate::format::system_zone().clone(),
        };
        for r in &mut self.records {
            let local = zone.local_ms(r.date);
            r.day = local.div_euclid(DAY_MS) as i32;
            r.hour = (local.rem_euclid(DAY_MS) / 3_600_000) as u8;
        }
        for g in &mut self.goals {
            g.reparse();
        }
        self.zone = Some(zone);
        Ok(())
    }

    /// Contrôle de cohérence d'une copie locale relue (fichier non chiffré éventuellement altéré).
    pub fn check(&self) -> Result<(), String> {
        let bad = || Err("Copie locale incohérente.".to_owned());
        if self.records.len() > MAX_RECORDS || self.exercises.len() > MAX_EXERCISES {
            return bad();
        }
        let mut ids: Vec<i64> = self.exercises.iter().map(|e| e.id).collect();
        ids.sort_unstable();
        if ids.windows(2).any(|w| w[0] == w[1]) || ids.first().is_some_and(|&i| i < 1) {
            return bad();
        }
        let mut rids: Vec<i64> = self.records.iter().map(|r| r.id).collect();
        rids.sort_unstable();
        if rids.windows(2).any(|w| w[0] == w[1]) {
            return bad();
        }
        let n = self.exercises.len() as u32;
        let notes = self.notes.len() as u32;
        let bad_effort =
            |r: &Record| r.rir.is_some_and(|v| v > 10) || r.rpe.is_some_and(|v| !valid_rpe(f64::from(v))) || (r.rir.is_some() && r.rpe.is_some());
        if self.records.iter().any(|r| r.ex >= n || r.note > notes || r.reps == 0 || r.reps > 1000 || bad_effort(r))
            || self.records.windows(2).any(|w| (w[0].date, w[0].id) > (w[1].date, w[1].id))
        {
            return bad();
        }
        Ok(())
    }
}

/// Validation d'un export (`normalize` de la version Electron). Les séries invalides sont exclues
/// et comptées ; un export incohérent est refusé.
pub fn normalize(raw: &RawExport) -> Result<Dataset, String> {
    normalize_at(raw, time::now_ms())
}

pub fn normalize_at(raw: &RawExport, now: i64) -> Result<Dataset, String> {
    let (Some(raw_exercises), Some(raw_records), true) = (&raw.exercises, &raw.records, raw.is_object) else {
        return Err("Ce fichier n’est pas un export Track : exercices et séries sont requis.".into());
    };
    if raw.weight_unit.truthy() && raw.weight_unit.str() != Some("kg") {
        return Err("Seuls les exports en kg sont pris en charge.".into());
    }
    if !raw.schema_version.is_null() && raw.schema_version.num() != Some(1.0) {
        return Err("Version d’export non prise en charge.".into());
    }
    if raw_exercises.len() > MAX_EXERCISES || raw_records.len() > MAX_RECORDS {
        return Err("Export trop volumineux (maximum 500 000 séries).".into());
    }
    let timezone_raw = if raw.timezone.truthy() {
        let name = raw.timezone.str().ok_or("Fuseau horaire invalide dans le fichier.")?;
        Zone::get(name).ok_or("Fuseau horaire invalide dans le fichier.")?;
        Some(name.to_owned())
    } else {
        None
    };

    let mut exercises = Vec::with_capacity(raw_exercises.len());
    let mut by_id = std::collections::HashMap::with_capacity(raw_exercises.len());
    for e in raw_exercises {
        let invalid = || "Identifiant d’exercice invalide ou dupliqué.".to_owned();
        let id = e.id.integer().ok_or_else(invalid)?;
        let name = e.name.str().ok_or_else(invalid)?;
        if id < 1.0 || id > i64::MAX as f64 || by_id.contains_key(&(id as i64)) {
            return Err(invalid());
        }
        let id = id as i64;
        by_id.insert(id, exercises.len() as u32);
        let bw = e.bodyweight_kg.to_number();
        exercises.push(Exercise {
            id,
            name: name.into(),
            category: if e.category.truthy() { e.category.to_js_string().into() } else { "Autres".into() },
            is_bodyweight: e.is_bodyweight == Scalar::Bool(true),
            bodyweight_kg: if bw.is_nan() || bw == 0.0 { 0.0 } else { bw },
        });
    }

    let mut seen = std::collections::HashSet::with_capacity(raw_records.len());
    let mut records = Vec::with_capacity(raw_records.len());
    let mut notes: Vec<Box<str>> = Vec::new();
    let mut rejected = 0u32;
    let max_date = (now + DAY_MS) as f64;
    for r in raw_records {
        let id = r.id.integer().filter(|v| v.abs() < 9.2e18).ok_or("Identifiant de série invalide ou dupliqué.")?;
        if !seen.insert(id as i64) {
            return Err("Identifiant de série invalide ou dupliqué.".into());
        }
        let ex = r.exercise_id.num().and_then(|v| if v.fract() == 0.0 && v.abs() < 9.2e18 { by_id.get(&(v as i64)).copied() } else { None });
        let date = r.date.num().filter(|d| d.is_finite() && *d >= MIN_DATE && *d <= max_date);
        let weight = r.weight.num().filter(|w| w.is_finite());
        let reps = r.reps.integer().filter(|n| *n > 0.0 && *n <= 1000.0);
        let bodyweight = match &r.bodyweight_kg {
            Scalar::Null => Some(0.0),
            Scalar::Num(v) if v.is_finite() && *v >= 0.0 => Some(*v),
            _ => None,
        };
        let (Some(ex), Some(date), Some(weight), Some(reps), Some(bodyweight)) = (ex, date, weight, reps, bodyweight) else {
            rejected += 1;
            continue;
        };
        // Une charge négative (assistance) n'est valide que pour un exercice au poids du corps.
        if weight < 0.0 && !exercises[ex as usize].is_bodyweight {
            rejected += 1;
            continue;
        }
        let note = match r.note.str() {
            Some(s) if !s.is_empty() => {
                notes.push(s.into());
                notes.len() as u32
            }
            _ => 0,
        };
        // RIR (0 à 10) ou RPE (1 à 10 par pas de 0,5), mêmes règles que l'app : une valeur
        // invalide, ou un RIR et un RPE à la fois, est ignorée, pas la série.
        let rir = r.rir.integer().filter(|v| (0.0..=10.0).contains(v));
        let rpe = r.rpe.num().filter(|v| valid_rpe(*v));
        let (rir, rpe) = match (rir, rpe) {
            (Some(v), None) => (Some(v as u8), None),
            (None, Some(v)) => (None, Some(v as f32)),
            _ => (None, None),
        };
        records.push(Record {
            id: id as i64,
            date: date as i64,
            weight,
            bodyweight_kg: bodyweight,
            note,
            ex,
            day: 0,
            reps: reps as u16,
            hour: 0,
            rir,
            rpe,
        });
    }
    records.sort_by(|a, b| a.date.cmp(&b.date).then(a.id.cmp(&b.id)));

    // Activité : jours valides, pas positifs ; un doublon remplace l'entrée précédente.
    let mut activity: Vec<Activity> = Vec::new();
    for a in raw.daily_activity.iter().flatten() {
        let (Some(key), Some(steps)) = (a.day.str(), a.steps.num()) else {
            continue;
        };
        let Some(day) = time::parse_day_key(key) else { continue };
        if !steps.is_finite() || steps < 0.0 {
            continue;
        }
        let calories = a.calories_kcal.num().filter(|c| c.is_finite() && *c > 0.0);
        activity.push(Activity { day, steps, calories_kcal: calories });
    }
    activity.reverse();
    activity.sort_by_key(|a| a.day); // tri stable : la dernière occurrence d'un jour passe devant
    activity.dedup_by_key(|a| a.day);

    let bodyweight = raw.current_bodyweight_kg.to_number();
    let mut favorites: Vec<i64> =
        raw.favorite_record_ids.iter().flatten().filter_map(|x| x.integer()).filter(|v| v.abs() < 9.2e18).map(|v| v as i64).collect();
    favorites.sort_unstable();
    favorites.dedup();

    let mut data = Dataset {
        exercises,
        records,
        notes,
        goals: raw.goals.iter().flatten().map(Goal::from_value).collect(),
        daily_activity: activity,
        timezone_raw,
        current_bodyweight_kg: if bodyweight.is_nan() || bodyweight == 0.0 || raw.current_bodyweight_kg.is_null() { None } else { Some(bodyweight) },
        exported_at: if raw.exported_at.truthy() { Some(raw.exported_at.to_js_string()) } else { None },
        favorite_record_ids: favorites,
        rejected,
        zone: None,
    };
    data.finish()?;
    Ok(data)
}

/// Charge effective : poids du corps historique + charge ajoutée (minimum 0) pour un exercice au
/// poids du corps ; `None` sans poids du corps historique.
#[inline]
pub fn load_for(e: &Exercise, r: &Record) -> Option<f64> {
    if e.is_bodyweight { if r.bodyweight_kg > 0.0 { Some((r.bodyweight_kg + r.weight).max(0.0)) } else { None } } else { Some(r.weight) }
}

/// 1RM estimé (Epley), de 1 à 12 répétitions ; une répétition sans réserve garde sa charge réelle.
/// Les répétitions en réserve (RIR / RPE du mode pro) s'ajoutent aux répétitions faites,
/// pour 4 au plus, dans la limite de 12 au total.
#[inline]
pub fn e1rm(e: &Exercise, r: &Record) -> Option<f64> {
    let w = load_for(e, r)?;
    // Total plafonné à 12 : au-delà, Epley n'est plus fiable.
    // Réserve comptée pour 4 au plus (RIR 4, RPE 6) : au-delà, la marge ressentie est trop imprécise.
    let reps = (f64::from(r.reps) + r.reserve().min(4.0)).min(12.0);
    if r.reps > 12 {
        None
    } else if reps == 1.0 {
        Some(w)
    } else {
        Some(w * (1.0 + reps / 30.0))
    }
}
