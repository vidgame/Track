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

pub const WINDOW_FILE: &str = "window.json";

/// Taille de la fenêtre (points logiques), état agrandi et taille d'affichage (Ctrl + / Ctrl −) au
/// dernier arrêt, rétablis au lancement suivant. La position n'est pas gardée : un écran débranché
/// entre-temps laisserait la fenêtre hors de vue.
#[derive(Serialize, Deserialize, Debug, Clone, Copy, PartialEq)]
pub struct WindowState {
    pub size: [f32; 2],
    pub maximized: bool,
    /// Facteur de zoom d'egui ; absent des fichiers écrits avant lui (taille normale).
    #[serde(default = "WindowState::normal_zoom")]
    pub zoom: f32,
}

impl WindowState {
    pub const MIN: [f32; 2] = [1000.0, 700.0];
    pub const DEFAULT: [f32; 2] = [1480.0, 960.0];
    const MAX: f32 = 16_384.0;
    /// Bornes du zoom : au-delà, le texte ne tient plus dans la fenêtre minimale, ou devient illisible.
    pub const ZOOM: [f32; 2] = [0.5, 3.0];

    fn normal_zoom() -> f32 {
        1.0
    }

    /// Zoom le plus fort que la fenêtre peut afficher : les pages sont prévues pour la taille
    /// minimale de la fenêtre ([`Self::MIN`]), au-delà les blocs se chevaucheraient. `unzoomed` :
    /// taille de la fenêtre en points, zoom compris (taille vue à 100 %).
    pub fn zoom_limit(unzoomed: [f32; 2]) -> f32 {
        (unzoomed[0] / Self::MIN[0]).min(unzoomed[1] / Self::MIN[1]).clamp(1.0, Self::ZOOM[1])
    }

    /// Taille ramenée entre le minimum de la fenêtre et une borne large, zoom entre ses bornes
    /// (valeur abîmée).
    fn clamped(self) -> Option<WindowState> {
        let [w, h] = self.size;
        if !w.is_finite() || !h.is_finite() {
            return None;
        }
        let zoom = if self.zoom.is_finite() { self.zoom.clamp(Self::ZOOM[0], Self::ZOOM[1]) } else { 1.0 };
        Some(WindowState { size: [w.clamp(Self::MIN[0], Self::MAX), h.clamp(Self::MIN[1], Self::MAX)], zoom, ..self })
    }

    pub fn load(dir: &Path) -> Option<WindowState> {
        let bytes = fs::read(dir.join(WINDOW_FILE)).ok()?;
        serde_json::from_slice::<WindowState>(&bytes).ok()?.clamped()
    }

    pub fn save(&self, dir: &Path) -> Result<(), String> {
        let json = serde_json::to_vec_pretty(self).map_err(|e| e.to_string())?;
        atomic_write(&dir.join(WINDOW_FILE), &json)
    }

    /// Premier lancement : la taille par défaut, ou la fenêtre agrandie si l'écran est trop petit
    /// pour elle (portable en 1366 × 768, par exemple).
    pub fn first_launch(monitor: [f32; 2]) -> bool {
        monitor[0] < Self::DEFAULT[0] + 40.0 || monitor[1] < Self::DEFAULT[1] + 80.0
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn window_state_is_kept_and_checked() {
        let dir = std::env::temp_dir().join(format!("track-window-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        assert_eq!(WindowState::load(&dir), None);
        fs::create_dir_all(&dir).unwrap();
        let saved = WindowState { size: [1600.0, 1000.0], maximized: true, zoom: 1.5 };
        saved.save(&dir).unwrap();
        assert_eq!(WindowState::load(&dir), Some(saved));
        // Fichier d'une version sans zoom : taille normale.
        fs::write(dir.join(WINDOW_FILE), br#"{"size":[10,99999],"maximized":false}"#).unwrap();
        assert_eq!(WindowState::load(&dir), Some(WindowState { size: [1000.0, 16_384.0], maximized: false, zoom: 1.0 }));
        fs::write(dir.join(WINDOW_FILE), br#"{"size":[1200,800],"maximized":false,"zoom":40}"#).unwrap();
        assert_eq!(WindowState::load(&dir).map(|w| w.zoom), Some(3.0));
        fs::write(dir.join(WINDOW_FILE), br#"{"size":[1200],"maximized":false}"#).unwrap();
        assert_eq!(WindowState::load(&dir), None);
        let _ = fs::remove_dir_all(&dir);
        // Le zoom s'arrête où la page n'a plus sa taille minimale ; jamais en dessous de 100 %.
        assert_eq!(WindowState::zoom_limit([1920.0, 1050.0]), 1.5);
        assert_eq!(WindowState::zoom_limit([2560.0, 1400.0]), 2.0);
        assert_eq!(WindowState::zoom_limit([1000.0, 700.0]), 1.0);
        assert_eq!(WindowState::zoom_limit([800.0, 600.0]), 1.0);
        assert_eq!(WindowState::zoom_limit([7680.0, 4320.0]), 3.0);
        assert!(WindowState::first_launch([1366.0, 768.0]));
        assert!(!WindowState::first_launch([1920.0, 1080.0]));
    }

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
