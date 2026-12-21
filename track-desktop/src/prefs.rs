//! Préférences d'affichage gardées d'un lancement à l'autre : page ouverte, période, groupe
//! musculaire, mesure du graphique, tri du journal, réglages des séances, de l'évolution, de la
//! comparaison et du laboratoire.
//!
//! Fichier `preferences.json` du profil, en clair : il ne contient aucune donnée d'entraînement.
//! Une valeur inconnue (fichier d'une autre version, modifié à la main) est ignorée et la valeur
//! par défaut reste en place.

use crate::analysis::TREND_WINDOWS;
use crate::page::{COMPARE_LENGTHS, ChartMetric, Factor, GAPS, PageId, Period, RecordSort, ViewState};
use crate::storage::atomic_write;
use serde::{Deserialize, Serialize};
use std::fmt::Debug;
use std::fs;
use std::path::Path;

pub const FILE: &str = "preferences.json";

#[derive(Serialize, Deserialize, Default, Debug, Clone, PartialEq)]
#[serde(default)]
pub struct Preferences {
    pub page: Option<String>,
    /// Période prédéfinie seulement : des dates choisies à la main ne valent que pour la séance.
    pub period: Option<String>,
    pub category: Option<String>,
    pub metric: Option<String>,
    pub record_sort: Option<String>,
    pub only_favorites: Option<bool>,
    pub gap: Option<i64>,
    pub trend_days: Option<i32>,
    pub compare_length: Option<i32>,
    pub factor: Option<String>,
}

fn name(value: impl Debug) -> String {
    format!("{value:?}")
}

fn find<T: Copy + Debug>(all: impl IntoIterator<Item = T>, key: Option<&String>) -> Option<T> {
    let key = key?;
    all.into_iter().find(|v| &name(v) == key)
}

impl Preferences {
    pub fn of(state: &ViewState) -> Preferences {
        Preferences {
            page: Some(state.page.key().to_owned()),
            period: (state.period != Period::Custom).then(|| name(state.period)),
            category: Some(state.category.clone()),
            metric: Some(name(state.metric)),
            record_sort: Some(name(state.record_sort)),
            only_favorites: Some(state.only_favorites),
            gap: Some(state.gap),
            trend_days: Some(state.trend_days),
            compare_length: Some(state.compare_length),
            factor: Some(name(state.factor)),
        }
    }

    /// Applique les valeurs reconnues ; les autres gardent leur valeur actuelle.
    pub fn apply(&self, state: &mut ViewState) {
        if let Some(page) = self.page.as_deref().and_then(PageId::from_key) {
            state.page = page;
        }
        if let Some(period) = find(Period::PRESETS.map(|p| p.0), self.period.as_ref()) {
            state.period = period;
        }
        if let Some(category) = &self.category {
            // Vérifié à l'arrivée des données : un groupe absent est retiré (`switch_data`).
            state.category = category.chars().take(80).collect();
        }
        if let Some(metric) = find(ChartMetric::ALL.map(|m| m.0), self.metric.as_ref()) {
            state.metric = metric;
        }
        if let Some(sort) = find(RecordSort::ALL.map(|s| s.0), self.record_sort.as_ref()) {
            state.record_sort = sort;
        }
        if let Some(only) = self.only_favorites {
            state.only_favorites = only;
        }
        if let Some(gap) = self.gap.filter(|g| GAPS.contains(g)) {
            state.gap = gap;
        }
        if let Some(days) = self.trend_days.filter(|d| TREND_WINDOWS.contains(d)) {
            state.trend_days = days;
        }
        if let Some(length) = self.compare_length.filter(|l| COMPARE_LENGTHS.contains(l)) {
            state.compare_length = length;
        }
        if let Some(factor) = find(Factor::ALL.map(|f| f.0), self.factor.as_ref()) {
            state.factor = factor;
        }
    }

    /// Préférences du profil ; aucune (fichier absent ou illisible) si elles n'ont jamais été
    /// enregistrées.
    pub fn load(dir: &Path) -> Preferences {
        fs::read(dir.join(FILE)).ok().and_then(|bytes| serde_json::from_slice(&bytes).ok()).unwrap_or_default()
    }

    pub fn save(&self, dir: &Path) -> Result<(), String> {
        let json = serde_json::to_vec_pretty(self).map_err(|e| e.to_string())?;
        atomic_write(&dir.join(FILE), &json)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trip_keeps_every_choice() {
        let mut state = ViewState {
            page: PageId::Lab,
            period: Period::Days180,
            category: "Dos".into(),
            metric: ChartMetric::Volume,
            record_sort: RecordSort::WeightDesc,
            only_favorites: true,
            gap: 180,
            trend_days: 30,
            compare_length: 56,
            factor: Factor::Bodyweight,
            ..ViewState::default()
        };
        let prefs = Preferences::of(&state);
        let json = serde_json::to_string(&prefs).unwrap();
        let mut restored = ViewState::default();
        serde_json::from_str::<Preferences>(&json).unwrap().apply(&mut restored);
        assert_eq!(Preferences::of(&restored), prefs);
        // Des dates choisies à la main ne sont pas gardées : la période par défaut reste.
        state.period = Period::Custom;
        let mut fresh = ViewState::default();
        Preferences::of(&state).apply(&mut fresh);
        assert_eq!(fresh.period, ViewState::default().period);
    }

    #[test]
    fn unknown_or_out_of_range_values_are_ignored() {
        let prefs: Preferences = serde_json::from_str(
            r#"{"page":"nulle-part","period":"Days9999","metric":"Laser","gap":7,"trend_days":-1,"compare_length":1000,"factor":"?","futur":true}"#,
        )
        .unwrap();
        let mut state = ViewState::default();
        prefs.apply(&mut state);
        assert_eq!(Preferences::of(&state), Preferences::of(&ViewState::default()));
    }

    #[test]
    fn missing_or_broken_file_gives_defaults() {
        let dir = std::env::temp_dir().join(format!("track-prefs-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        assert_eq!(Preferences::load(&dir), Preferences::default());
        fs::create_dir_all(&dir).unwrap();
        fs::write(dir.join(FILE), b"{ pas du json").unwrap();
        assert_eq!(Preferences::load(&dir), Preferences::default());
        let prefs = Preferences { page: Some("goals".into()), ..Preferences::default() };
        prefs.save(&dir).unwrap();
        assert_eq!(Preferences::load(&dir), prefs);
        let _ = fs::remove_dir_all(&dir);
    }
}
