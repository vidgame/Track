//! Contenu des pages, indépendant de l'affichage.
//!
//! Chaque page est construite une seule fois par changement d'état (filtres, sélection, source)
//! sous forme de blocs prêts à afficher : l'interface les dessine à chaque image sans recalcul et
//! le rapport PDF les met en page à l'identique. La version Electron reconstruisait tout le HTML,
//! analyses comprises, à chaque interaction.

use crate::analysis::{
    self, Analysis, ExerciseStat, InsightKind, Options, correlation, goal_progress, insights, mean, median, pct, performance_factors,
    session_retention,
};
use crate::data::{Dataset, Record, e1rm};
use crate::format::{self, n, num, unit_for};
use crate::time::{self, DAY_MS};
use std::sync::Arc;

/// Couleurs des séries (`colors` de la version Electron).
pub const COLORS: [u32; 8] = [0xb8ed80, 0x74cedb, 0xafa0ed, 0xe9b67a, 0xe598b7, 0x7eace7, 0xc7cf91, 0xa9b5c7];

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum PageId {
    Overview,
    Exercises,
    Sessions,
    Volume,
    Activity,
    Compare,
    Goals,
    Lab,
    Records,
    Methods,
}

impl PageId {
    /// Ordre de la navigation (un séparateur précède le journal).
    pub const NAV: [PageId; 10] = [
        PageId::Overview,
        PageId::Exercises,
        PageId::Sessions,
        PageId::Volume,
        PageId::Activity,
        PageId::Compare,
        PageId::Goals,
        PageId::Lab,
        PageId::Records,
        PageId::Methods,
    ];

    pub fn key(self) -> &'static str {
        match self {
            PageId::Overview => "overview",
            PageId::Exercises => "exercises",
            PageId::Sessions => "sessions",
            PageId::Volume => "volume",
            PageId::Activity => "activity",
            PageId::Compare => "compare",
            PageId::Goals => "goals",
            PageId::Lab => "lab",
            PageId::Records => "records",
            PageId::Methods => "methods",
        }
    }

    pub fn from_key(key: &str) -> Option<PageId> {
        PageId::NAV.into_iter().find(|p| p.key() == key)
    }

    pub fn title(self) -> &'static str {
        match self {
            PageId::Overview => "Vue d’ensemble",
            PageId::Exercises => "Exercices",
            PageId::Sessions => "Séances & régularité",
            PageId::Volume => "Volume & répartition",
            PageId::Activity => "Corps & activité",
            PageId::Compare => "Comparer les périodes",
            PageId::Goals => "Objectifs",
            PageId::Lab => "Laboratoire",
            PageId::Records => "Journal des séries",
            PageId::Methods => "Données & méthodes",
        }
    }

    /// Surtitre de la page, au-dessus du grand titre.
    pub fn kicker(self) -> &'static str {
        match self {
            PageId::Overview => "Une vue plus loin",
            PageId::Exercises => "Exercice par exercice",
            PageId::Sessions => "Ton rythme",
            PageId::Volume => "Où va l’effort",
            PageId::Activity => "Au-delà de la salle",
            PageId::Compare => "Avant, après",
            PageId::Goals => "Cap sur la suite",
            PageId::Lab => "Pistes à explorer",
            PageId::Records => "Chaque série compte",
            PageId::Methods => "Sous le capot",
        }
    }

    pub fn description(self) -> &'static str {
        match self {
            PageId::Overview => "Régularité, volume, records et tendances de la période.",
            PageId::Exercises => "Progression, records et historique d’un exercice.",
            PageId::Sessions => "Séances estimées, calendrier et horaires d’entraînement.",
            PageId::Volume => "Tonnage, séries et répétitions par semaine et par groupe.",
            PageId::Activity => "Poids du corps, pas et calories à côté des séries.",
            PageId::Compare => "Deux périodes de même durée, indicateur par indicateur.",
            PageId::Goals => "Avancement de tes objectifs selon tes séries réelles.",
            PageId::Lab => "Facteurs associés aux performances d’un exercice.",
            PageId::Records => "Toutes les séries : recherche, tri et favoris.",
            PageId::Methods => "Formules utilisées et limites des calculs.",
        }
    }

    /// Les filtres de période et de groupe ne s'appliquent pas à ces pages.
    pub fn has_filters(self) -> bool {
        !matches!(self, PageId::Goals | PageId::Methods | PageId::Compare)
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Period {
    Days28,
    Days84,
    Days180,
    All,
    Custom,
}

impl Period {
    pub const PRESETS: [(Period, &'static str); 4] =
        [(Period::Days28, "4 semaines"), (Period::Days84, "12 semaines"), (Period::Days180, "6 mois"), (Period::All, "Tout")];
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ChartMetric {
    Best,
    Weight,
    Volume,
    Sets,
    Reps,
}

impl ChartMetric {
    pub const ALL: [(ChartMetric, &'static str, &'static str); 5] = [
        (ChartMetric::Best, "1RM estimé", "kg"),
        (ChartMetric::Weight, "Charge enregistrée", "kg"),
        (ChartMetric::Volume, "Volume par jour", "kg"),
        (ChartMetric::Sets, "Séries par jour", "séries"),
        (ChartMetric::Reps, "Répétitions par jour", "reps"),
    ];

    pub fn label(self) -> &'static str {
        Self::ALL.iter().find(|m| m.0 == self).map_or("", |m| m.1)
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Factor {
    Gap,
    Bodyweight,
    Previous7Sets,
    Sets,
}

impl Factor {
    pub const ALL: [(Factor, &'static str, &'static str); 4] = [
        (Factor::Gap, "Écart depuis le jour précédent", "jours"),
        (Factor::Bodyweight, "Poids du corps historique", "kg"),
        (Factor::Previous7Sets, "Séries de l’exercice sur les 7 jours précédents", "séries"),
        (Factor::Sets, "Séries le même jour", "séries"),
    ];

    pub fn label(self) -> &'static str {
        Self::ALL.iter().find(|m| m.0 == self).map_or("", |m| m.1)
    }

    fn unit(self) -> &'static str {
        Self::ALL.iter().find(|m| m.0 == self).map_or("", |m| m.2)
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum RecordSort {
    DateDesc,
    DateAsc,
    WeightDesc,
    RepsDesc,
}

impl RecordSort {
    pub const ALL: [(RecordSort, &'static str); 4] = [
        (RecordSort::DateDesc, "Plus récentes"),
        (RecordSort::DateAsc, "Plus anciennes"),
        (RecordSort::WeightDesc, "Charge décroissante"),
        (RecordSort::RepsDesc, "Répétitions décroissantes"),
    ];

    pub fn label(self) -> &'static str {
        Self::ALL.iter().find(|m| m.0 == self).map_or("", |m| m.1)
    }
}

pub const GAPS: [i64; 5] = [60, 90, 120, 180, 240];
pub const COMPARE_LENGTHS: [i32; 5] = [7, 14, 28, 56, 84];
pub const RECORD_PAGE_SIZE: usize = 40;

/// Sélections de l'utilisateur (`state` de la version Electron).
#[derive(Clone, Debug)]
pub struct ViewState {
    pub page: PageId,
    pub period: Period,
    pub category: String,
    /// Jours civils inclus.
    pub from: i32,
    pub to: i32,
    pub exercise: Option<i64>,
    pub query: String,
    pub metric: ChartMetric,
    pub record_query: String,
    pub record_page: usize,
    pub record_sort: RecordSort,
    pub only_favorites: bool,
    pub gap: i64,
    /// Fenêtre de l'évolution récente (jours).
    pub trend_days: i32,
    pub compare_a: Option<i32>,
    pub compare_b: Option<i32>,
    pub compare_length: i32,
    pub lab_exercise: Option<i64>,
    pub factor: Factor,
}

impl Default for ViewState {
    fn default() -> Self {
        let today = time::now_ms().div_euclid(DAY_MS) as i32;
        ViewState {
            page: PageId::Overview,
            period: Period::Days84,
            category: String::new(),
            from: today - 83,
            to: today,
            exercise: None,
            query: String::new(),
            metric: ChartMetric::Best,
            record_query: String::new(),
            record_page: 0,
            record_sort: RecordSort::DateDesc,
            only_favorites: false,
            gap: 120,
            trend_days: 14,
            compare_a: None,
            compare_b: None,
            compare_length: 28,
            lab_exercise: None,
            factor: Factor::Gap,
        }
    }
}

impl ViewState {
    /// Bornes de la période (`setDates`) : aujourd'hui dans le fuseau des données.
    pub fn set_dates(&mut self, data: Option<&Dataset>, now: i64) {
        let end = match data {
            Some(d) => d.zone().day(now),
            None => format::system_zone().day(now),
        };
        let days = match self.period {
            Period::Custom => return,
            Period::Days28 => 28,
            Period::Days84 => 84,
            Period::Days180 => 180,
            Period::All => {
                self.to = end;
                self.from = data.and_then(|d| d.records.first()).map_or(end, |r| r.day);
                return;
            }
        };
        self.to = end;
        self.from = end - (days - 1);
    }

    /// Options d'analyse pour des jours civils inclus.
    pub fn options(&self, data: &Dataset, from: i32, to: i32) -> Options {
        let zone = data.zone();
        Options {
            from: Some(zone.midnight(from)),
            to: Some(zone.midnight(to + 1) - 1),
            category: Some(self.category.clone()),
            exercise_id: None,
            gap_minutes: self.gap,
            trend_days: self.trend_days,
        }
    }
}

/// Un endroit de l'app : la page, et l'exercice affiché sur la page Exercices.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Place {
    pub page: PageId,
    pub exercise: Option<i64>,
}

impl Place {
    pub fn of(state: &ViewState) -> Place {
        Place { page: state.page, exercise: if state.page == PageId::Exercises { state.exercise } else { None } }
    }
}

/// Pages visitées : Retour et Avancer comme dans un navigateur (Alt+←, Alt+→, boutons latéraux
/// de la souris). Un lien vers un exercice depuis un tableau ne fait plus perdre la page d'où
/// l'on venait.
#[derive(Default)]
pub struct History {
    back: Vec<Place>,
    forward: Vec<Place>,
    here: Option<Place>,
}

impl History {
    const MAX: usize = 50;

    /// L'endroit affiché à cette image ; un changement est une visite (l'avance est oubliée).
    pub fn visit(&mut self, place: Place) {
        match self.here {
            // Exercice choisi d'office en arrivant sur la page : ce n'est pas un nouvel endroit.
            Some(here) if here.page == place.page && here.exercise.is_none() => {}
            Some(here) if here != place => {
                self.back.push(here);
                if self.back.len() > Self::MAX {
                    self.back.remove(0);
                }
                self.forward.clear();
            }
            _ => {}
        }
        self.here = Some(place);
    }

    pub fn can_go_back(&self) -> bool {
        !self.back.is_empty()
    }

    pub fn can_go_forward(&self) -> bool {
        !self.forward.is_empty()
    }

    pub fn back(&mut self) -> Option<Place> {
        let place = self.back.pop()?;
        self.forward.extend(self.here);
        self.here = Some(place);
        Some(place)
    }

    pub fn forward(&mut self) -> Option<Place> {
        let place = self.forward.pop()?;
        self.back.extend(self.here);
        self.here = Some(place);
        Some(place)
    }

    /// Nouvelle source : ses exercices ne sont plus ceux de l'historique.
    pub fn clear(&mut self) {
        *self = History::default();
    }
}

/// Analyses récentes, réutilisées tant que la source et les filtres ne changent pas.
#[derive(Default)]
pub struct AnalysisCache {
    entries: Vec<(CacheKey, Arc<Analysis>)>,
}

#[derive(Clone, PartialEq, Eq)]
struct CacheKey {
    data: u64,
    from: i32,
    to: i32,
    category: String,
    gap: i64,
    trend_days: i32,
}

impl AnalysisCache {
    const CAPACITY: usize = 6;

    /// `data_id` change à chaque nouvelle source (ou bascule d'historique).
    pub fn get(&mut self, data: &Dataset, data_id: u64, state: &ViewState, from: i32, to: i32) -> Arc<Analysis> {
        let key = CacheKey { data: data_id, from, to, category: state.category.clone(), gap: state.gap, trend_days: state.trend_days };
        if let Some(i) = self.entries.iter().position(|e| e.0 == key) {
            let entry = self.entries.remove(i);
            let a = entry.1.clone();
            self.entries.push(entry);
            return a;
        }
        let a = Arc::new(analysis::analyze(data, &state.options(data, from, to)));
        self.entries.retain(|e| e.0.data == data_id);
        if self.entries.len() >= Self::CAPACITY {
            self.entries.remove(0);
        }
        self.entries.push((key, a.clone()));
        a
    }

    pub fn clear(&mut self) {
        self.entries.clear();
    }
}

// ── Modèle ────────────────────────────────────────────────────────────────────────────────────

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Tone {
    #[default]
    Normal,
    Muted,
    Positive,
    Negative,
}

#[derive(Clone, Debug)]
pub struct Metric {
    pub label: String,
    pub value: String,
    pub unit: String,
    pub detail: String,
    pub accent: bool,
}

#[derive(Clone, Debug, Default)]
pub struct Spark {
    pub values: Vec<f64>,
    pub up: bool,
}

#[derive(Clone, Debug, Default)]
pub struct Cell {
    pub text: String,
    pub small: Option<String>,
    pub tone: Tone,
    /// Lien vers l'analyse d'un exercice.
    pub link: Option<i64>,
    pub rank: Option<String>,
    pub star: bool,
    pub strong: bool,
    /// Variation (petite police).
    pub delta: bool,
    pub spark: Option<Spark>,
}

impl Cell {
    pub fn text(s: impl Into<String>) -> Cell {
        Cell { text: s.into(), ..Cell::default() }
    }
    fn muted(s: impl Into<String>) -> Cell {
        Cell { text: s.into(), tone: Tone::Muted, ..Cell::default() }
    }
    fn small(mut self, s: impl Into<String>) -> Cell {
        self.small = Some(s.into());
        self
    }
    fn tone(mut self, t: Tone) -> Cell {
        self.tone = t;
        self
    }
}

#[derive(Clone, Debug, Default)]
pub struct Table {
    pub headers: Vec<String>,
    pub rows: Vec<Vec<Cell>>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum PointLabel {
    /// « Semaine du 01 oct. »
    Week,
    /// « 01 octobre 2026 »
    Long,
    /// « 01 oct. »
    Short,
}

#[derive(Clone, Copy, Debug)]
pub struct Point {
    pub x: f64,
    pub y: f64,
    /// Jour civil du point (libellé).
    pub day: i32,
}

#[derive(Clone, Debug)]
pub struct LineChart {
    pub points: Vec<Point>,
    pub color: u32,
    pub unit: &'static str,
    pub height: f32,
    pub label: PointLabel,
    pub xmin: f64,
    pub xmax: f64,
    pub ymin: f64,
    pub ymax: f64,
    /// Graduations : valeurs et libellés (4 horizontales, 3 dates).
    pub y_ticks: [(f64, String); 4],
    pub x_ticks: [(f64, String); 3],
    /// Le dernier point couvre une semaine que la période coupe (la semaine en cours, le plus
    /// souvent) : il est relié en pointillés pour ne pas faire croire à une chute.
    pub partial_last: bool,
}

impl LineChart {
    pub fn tooltip(&self, p: &Point) -> String {
        let label = match self.label {
            PointLabel::Week => format!("Semaine du {}", format::day(p.day, true)),
            PointLabel::Long => format::day(p.day, false),
            PointLabel::Short => format::day(p.day, true),
        };
        let partial = if self.partial_last && self.points.last().is_some_and(|l| l.day == p.day) { " (semaine incomplète)" } else { "" };
        format!("{label}{partial} : {} {}", n(p.y), unit_for(p.y, self.unit))
    }

    /// Ce que dit le graphique, pour un lecteur d'écran : étendue, bornes et dernier point.
    pub fn summary(&self) -> String {
        let (Some(first), Some(last)) = (self.points.first(), self.points.last()) else {
            return "Courbe sans données".into();
        };
        let (min, max) = self.points.iter().fold((f64::INFINITY, f64::NEG_INFINITY), |(lo, hi), p| (lo.min(p.y), hi.max(p.y)));
        let count = self.points.len();
        let what = match self.label {
            PointLabel::Week if count > 1 => "semaines",
            PointLabel::Week => "semaine",
            _ if count > 1 => "points",
            _ => "point",
        };
        format!(
            "Courbe, {count} {what} du {} au {} : de {} à {} {}. Dernier point, {}",
            format::day(first.day, true),
            format::day(last.day, true),
            n(min),
            n(max),
            self.unit,
            self.tooltip(last).replacen("Semaine du", "semaine du", 1)
        )
    }

    pub fn marker_radius(&self) -> f32 {
        if self.points.len() > 100 { 1.8 } else { 3.0 }
    }
}

#[derive(Clone, Debug)]
pub struct Scatter {
    pub points: Vec<Point>,
    pub x_unit: &'static str,
    pub y_unit: &'static str,
    pub xmin: f64,
    pub xmax: f64,
    pub ymin: f64,
    pub ymax: f64,
    pub x_ticks: [(f64, String); 4],
    pub y_ticks: [(f64, String); 4],
}

impl Scatter {
    pub fn tooltip(&self, p: &Point) -> String {
        format!("{} : {} {} ; {} {}", format::day(p.day, true), n(p.x), unit_for(p.x, self.x_unit), n(p.y), unit_for(p.y, self.y_unit))
    }

    /// Ce que dit le nuage, pour un lecteur d'écran : nombre de points et étendue des deux axes.
    pub fn summary(&self) -> String {
        if self.points.is_empty() {
            return "Nuage de points sans données".into();
        }
        let range =
            |get: fn(&Point) -> f64| self.points.iter().map(get).fold((f64::INFINITY, f64::NEG_INFINITY), |(lo, hi), v| (lo.min(v), hi.max(v)));
        let ((x0, x1), (y0, y1)) = (range(|p| p.x), range(|p| p.y));
        format!(
            "Nuage de {} point{} : {} de {} à {}, {} de {} à {}",
            self.points.len(),
            if self.points.len() > 1 { "s" } else { "" },
            self.x_unit,
            n(x0),
            n(x1),
            self.y_unit,
            n(y0),
            n(y1)
        )
    }
}

#[derive(Clone, Debug)]
pub struct Bar {
    pub name: String,
    pub value: String,
    pub frac: f32,
    pub color: u32,
}

#[derive(Clone, Debug)]
pub struct Calendar {
    /// Lundi de la première semaine.
    pub start: i32,
    pub to: i32,
    /// Séries par jour depuis `start` (7 par semaine).
    pub counts: Vec<u32>,
    pub from_label: String,
    pub to_label: String,
    pub caption: String,
}

impl Calendar {
    pub fn level(n: u32) -> u8 {
        match n {
            0 => 0,
            1..=3 => 1,
            4..=8 => 2,
            9..=15 => 3,
            _ => 4,
        }
    }

    pub fn weeks(&self) -> usize {
        self.counts.len() / 7
    }

    pub fn tooltip(&self, i: usize) -> String {
        format!("{} · {} séries", time::day_key(self.start + i as i32), self.counts[i])
    }

    /// Ce que dit le calendrier, pour un lecteur d'écran : jours entraînés et séries de la période.
    pub fn summary(&self) -> String {
        let days = self.counts.iter().filter(|&&c| c > 0).count();
        let sets: u32 = self.counts.iter().sum();
        format!(
            "Calendrier du {} au {} : {days} jour{} d’entraînement, {sets} série{}",
            self.from_label,
            self.to_label,
            if days > 1 { "s" } else { "" },
            if sets > 1 { "s" } else { "" }
        )
    }
}

/// Ce que dit la grille jour × heure, pour un lecteur d'écran : le créneau le plus fréquent.
pub fn heat_summary(slots: &[[u32; 24]; 7]) -> String {
    let best = slots
        .iter()
        .enumerate()
        .flat_map(|(d, hours)| hours.iter().enumerate().map(move |(h, &n)| (n, d, h)))
        .max_by_key(|&(n, d, h)| (n, std::cmp::Reverse((d, h))));
    match best {
        Some((n, d, h)) if n > 0 => format!(
            "Grille des séances par jour et par heure : le créneau le plus fréquent est le {} à {h} h ({n} séances estimées)",
            WEEKDAYS_LONG[d].to_lowercase()
        ),
        _ => "Grille des séances par jour et par heure : aucune séance".into(),
    }
}

pub const WEEKDAYS: [&str; 7] = ["Lun", "Mar", "Mer", "Jeu", "Ven", "Sam", "Dim"];
pub const WEEKDAYS_LONG: [&str; 7] = ["Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche"];

#[derive(Clone, Debug)]
pub struct SessionRow {
    pub date: String,
    pub time: String,
    pub sets: String,
    pub exercises: String,
    pub names: String,
    /// Séries de la séance (index dans `Dataset::records`).
    pub records: Vec<u32>,
}

#[derive(Clone, Debug)]
pub enum Item {
    Line(Box<LineChart>),
    Scatter(Box<Scatter>),
    /// Graphique sans données.
    Empty(String),
    Bars(Vec<Bar>),
    Calendar(Box<Calendar>),
    Heat(Box<[[u32; 24]; 7]>),
    Table(Table),
    /// Tableau de comparaison (4 colonnes, 2:1:1:1).
    Compare(Table),
    Prose(String),
    Muted(String),
    Note(String),
    Caption(String, String),
    BigNumber(String, String),
    StatLine(String, String),
    Sessions(Vec<SessionRow>),
    Control(Control),
}

/// Commandes interactives : affichées à l'écran, omises ou résumées dans le PDF.
#[derive(Clone, Debug)]
pub enum Control {
    ExerciseToolbar {
        options: Vec<(i64, String)>,
        selected: i64,
        selected_name: String,
    },
    ExerciseMetric,
    SessionGap,
    Compare {
        summary: String,
    },
    LabToolbar {
        options: Vec<(i64, String)>,
        selected: i64,
        selected_name: String,
    },
    Journal,
    Pagination {
        text: String,
        prev: bool,
        next: bool,
    },
    /// Fenêtre de la colonne d'évolution récente (3, 7, 14 ou 30 jours), au-dessus du tableau.
    TrendWindow,
    /// Période sans série alors que l'historique en contient : message et bouton « Tout ».
    EmptyPeriod {
        text: String,
    },
}

#[derive(Clone, Debug)]
pub enum HeadExtra {
    Pill(String, bool),
    /// Lien texte vers une page.
    Link(String, PageId),
    Control(Control),
}

#[derive(Clone, Debug)]
pub struct Card {
    pub title: String,
    pub subtitle: String,
    pub extra: Option<HeadExtra>,
    pub body: Vec<Item>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Cols {
    /// 1,85 fr / 1 fr.
    Main,
    Equal,
}

#[derive(Clone, Debug)]
pub struct InsightCard {
    pub kind: Option<InsightKind>,
    pub label: String,
    pub title: String,
    pub text: String,
}

#[derive(Clone, Debug)]
pub struct GoalCard {
    pub name: String,
    pub detail: String,
    pub pill: String,
    pub achieved: bool,
    pub progress: Option<(f64, String)>,
}

#[derive(Clone, Debug)]
pub enum Block {
    Metrics(Vec<Metric>),
    Grid(Cols, Vec<Card>),
    Card(Card),
    SectionTitle(String, String),
    Insights(Vec<InsightCard>),
    Info(String),
    Note(String),
    Goal(GoalCard),
    Control(Control),
    /// Bloc à deux colonnes de textes (méthodes).
    Methods(Vec<(String, String)>),
    Spacer,
}

#[derive(Clone, Debug)]
pub struct Page {
    pub id: PageId,
    pub blocks: Vec<Block>,
}

/// Informations de la source affichées dans les pages.
pub struct SourceInfo<'a> {
    pub name: &'a str,
    /// La copie locale est chiffrée (trousseau du système disponible).
    pub encrypted: bool,
}

// ── Construction ──────────────────────────────────────────────────────────────────────────────

pub struct Builder<'a> {
    pub data: &'a Dataset,
    pub data_id: u64,
    pub source: SourceInfo<'a>,
    pub cache: &'a mut AnalysisCache,
}

fn metric(label: &str, value: String, unit: &str, detail: impl Into<String>, accent: bool) -> Metric {
    Metric { label: label.into(), value, unit: unit.into(), detail: detail.into(), accent }
}

fn card(title: impl Into<String>, subtitle: impl Into<String>, body: Vec<Item>) -> Card {
    Card { title: title.into(), subtitle: subtitle.into(), extra: None, body }
}

fn card_with(title: impl Into<String>, subtitle: impl Into<String>, body: Vec<Item>, extra: HeadExtra) -> Card {
    Card { title: title.into(), subtitle: subtitle.into(), extra: Some(extra), body }
}

fn pill(s: &str, green: bool) -> HeadExtra {
    HeadExtra::Pill(s.into(), green)
}

fn delta(v: Option<f64>) -> Cell {
    match v {
        None => Cell::muted("—"),
        Some(v) if v >= 0.0 => Cell { text: format!("↗ +{} %", n(v)), tone: Tone::Positive, delta: true, ..Cell::default() },
        Some(v) => Cell { text: format!("↘ {} %", n(v)), tone: Tone::Negative, delta: true, ..Cell::default() },
    }
}

fn kg(x: Option<f64>) -> String {
    format!("{} kg", num(x))
}

/// Libellés des graduations d'une courbe (`lineChart`).
pub fn line_chart(points: Vec<Point>, zone: &time::Zone, color: u32, unit: &'static str, height: f32, zero: bool, label: PointLabel) -> Item {
    let points: Vec<Point> = points.into_iter().filter(|p| p.x.is_finite() && p.y.is_finite()).collect();
    if points.is_empty() {
        return Item::Empty("Pas assez de données pour ce graphique.".into());
    }
    let fold = |f: fn(f64, f64) -> f64, init: f64, get: fn(&Point) -> f64| points.iter().map(get).fold(init, f);
    let mut ymin = if zero { 0.0 } else { fold(f64::min, f64::INFINITY, |p| p.y) };
    let mut ymax = fold(f64::max, f64::NEG_INFINITY, |p| p.y);
    if ymax == ymin {
        let pad = (ymin.abs() * 0.05).max(1.0);
        ymin = if zero { 0.0 } else { ymin - pad };
        ymax += pad;
    } else if !zero {
        let pad = (ymax - ymin) * 0.15;
        ymin = if ymin >= 0.0 { (ymin - pad).max(0.0) } else { ymin - pad };
        ymax += pad;
    }
    let mut xmin = fold(f64::min, f64::INFINITY, |p| p.x);
    let mut xmax = fold(f64::max, f64::NEG_INFINITY, |p| p.x);
    if xmax == xmin {
        // Un seul jour : le point au milieu, sous une seule date.
        xmin -= DAY_MS as f64;
        xmax += DAY_MS as f64;
    }
    let y_ticks = std::array::from_fn(|i| {
        let v = ymin + (ymax - ymin) * i as f64 / 3.0;
        (v, n(v))
    });
    let mut x_ticks = [xmin, (xmin + xmax) / 2.0, xmax].map(|v| (v, format::date(v as i64, zone, true)));
    if points.iter().all(|p| p.x == points[0].x) {
        x_ticks[0].1.clear();
        x_ticks[2].1.clear();
    }
    // Période courte : pas deux fois la même date sous l'axe.
    for i in 1..x_ticks.len() {
        if x_ticks[i].1 == x_ticks[i - 1].1 {
            x_ticks[i].1.clear();
        }
    }
    Item::Line(Box::new(LineChart { points, color, unit, height, label, xmin, xmax, ymin, ymax, y_ticks, x_ticks, partial_last: false }))
}

fn scatter(points: Vec<Point>, x_unit: &'static str, y_unit: &'static str) -> Item {
    if points.len() < 2 {
        return Item::Empty("Au moins deux jours avec les deux mesures sont nécessaires.".into());
    }
    let (mut xmin, mut xmax, mut ymin, mut ymax) = (f64::INFINITY, f64::NEG_INFINITY, f64::INFINITY, f64::NEG_INFINITY);
    for p in &points {
        xmin = xmin.min(p.x);
        xmax = xmax.max(p.x);
        ymin = ymin.min(p.y);
        ymax = ymax.max(p.y);
    }
    if xmin == xmax {
        xmin -= 1.0;
        xmax += 1.0;
    }
    if ymin == ymax {
        ymin -= 1.0;
        ymax += 1.0;
    }
    let x_ticks = std::array::from_fn(|i| {
        let v = xmin + (xmax - xmin) * i as f64 / 3.0;
        (v, n(v))
    });
    let y_ticks = std::array::from_fn(|i| {
        let v = ymin + (ymax - ymin) * i as f64 / 3.0;
        (v, n(v))
    });
    Item::Scatter(Box::new(Scatter { points, x_unit, y_unit, xmin, xmax, ymin, ymax, x_ticks, y_ticks }))
}

fn bars(rows: impl IntoIterator<Item = (String, f64)>, unit: &str) -> Item {
    let rows: Vec<(String, f64)> = rows.into_iter().collect();
    if rows.is_empty() {
        return Item::Muted("Aucune donnée.".into());
    }
    let max = rows.iter().map(|r| r.1).fold(1.0, f64::max);
    Item::Bars(
        rows.into_iter()
            .enumerate()
            .map(|(i, (name, v))| Bar {
                name,
                value: format!("{} {}", n(v), unit_for(v, unit)),
                frac: (v / max) as f32,
                color: COLORS[i % COLORS.len()],
            })
            .collect(),
    )
}

fn day_noon(day: i32) -> f64 {
    (i64::from(day) * DAY_MS + DAY_MS / 2) as f64
}

impl Builder<'_> {
    fn zone(&self) -> &time::Zone {
        self.data.zone()
    }

    fn current(&mut self, state: &ViewState) -> Arc<Analysis> {
        self.cache.get(self.data, self.data_id, state, state.from, state.to)
    }

    pub fn build(&mut self, state: &mut ViewState) -> Page {
        let a = self.current(state);
        let mut blocks = match state.page {
            PageId::Overview => self.overview(state, &a),
            PageId::Exercises => self.exercises(state, &a),
            PageId::Sessions => self.sessions(state, &a),
            PageId::Volume => self.volume(state, &a),
            PageId::Activity => self.activity(&a),
            PageId::Compare => self.compare(state),
            PageId::Goals => self.goals(),
            PageId::Lab => self.lab(state, &a),
            PageId::Records => self.journal(state, &a),
            PageId::Methods => self.methods(state, &a),
        };
        if let Some(text) = self.empty_period(state, &a) {
            blocks.insert(0, Block::Control(Control::EmptyPeriod { text }));
        }
        Page { id: state.page, blocks }
    }

    /// Un historique qui s'arrête avant la période affichée (12 semaines au premier import)
    /// donnait des pages vides sans explication.
    fn empty_period(&self, state: &ViewState, a: &Analysis) -> Option<String> {
        if a.sets > 0 || matches!(state.page, PageId::Compare | PageId::Goals | PageId::Methods) {
            return None;
        }
        let in_group = |r: &&crate::data::Record| state.category.is_empty() || *self.data.exercises[r.ex as usize].category == *state.category;
        let last = self.data.records.iter().rev().find(in_group)?;
        let first = self.data.records.iter().find(in_group)?;
        let (from, to) = (format::day(state.from, false), format::day(state.to, false));
        let group = if state.category.is_empty() { String::new() } else { format!(" en {}", state.category) };
        let when = if last.day < state.from {
            format!("Ta dernière série{group} date du {}.", format::day(last.day, false))
        } else if first.day > state.to {
            format!("Ta première série{group} date du {}.", format::day(first.day, false))
        } else {
            format!("Ton historique{group} va du {} au {}.", format::day(first.day, false), format::day(last.day, false))
        };
        Some(format!("Aucune série{group} du {from} au {to}. {when}"))
    }

    fn spark(&self, e: &ExerciseStat) -> Option<Spark> {
        let values: Vec<f64> = e.daily.iter().filter(|d| d.best > 0.0).map(|d| d.best).collect();
        if values.len() < 2 {
            return None;
        }
        let up = values[values.len() - 1] >= values[0];
        Some(Spark { values, up })
    }

    fn exercise_table(&self, a: &Analysis, limit: usize) -> Item {
        let rows = a
            .exercises
            .iter()
            .filter(|e| e.sets > 0)
            .take(limit)
            .enumerate()
            .map(|(i, e)| {
                let ex = &self.data.exercises[e.ex as usize];
                vec![
                    Cell {
                        text: ex.name.to_string(),
                        small: Some(ex.category.to_string()),
                        link: Some(ex.id),
                        rank: Some(format!("{:02}", i + 1)),
                        strong: true,
                        ..Cell::default()
                    },
                    Cell::text(n(e.sets as f64)),
                    Cell::text(kg(e.best)),
                    match self.spark(e) {
                        Some(s) => Cell { spark: Some(s), ..Cell::default() },
                        None => Cell::muted("—"),
                    },
                    delta(e.change),
                ]
            })
            .collect();
        Item::Table(Table {
            headers: vec![
                "EXERCICE".into(),
                "SÉRIES".into(),
                "MEILLEUR 1RM EST.".into(),
                "TENDANCE".into(),
                format!("ÉVOLUTION {w} J", w = a.trend_days),
            ],
            rows,
        })
    }

    fn calendar(&self, state: &ViewState, a: &Analysis) -> Vec<Item> {
        let (mut from, to) = (state.from, state.to);
        let span = to - from;
        if span > 370 {
            from = to - 370;
        }
        let start = time::week_start(from);
        let mut counts = Vec::with_capacity(((to - start) / 7 + 1) as usize * 7);
        let mut cursor = start;
        while cursor <= to {
            for d in 0..7 {
                counts.push(a.day_count(cursor + d));
            }
            cursor += 7;
        }
        vec![Item::Calendar(Box::new(Calendar {
            start,
            to,
            counts,
            from_label: format::day(from, true),
            to_label: format::day(to, true),
            caption: format!("{} jours actifs{}", a.training_days, if span > 370 { " · calendrier limité aux 371 derniers jours" } else { "" }),
        }))]
    }

    /// Courbe hebdomadaire ; la dernière semaine est marquée incomplète si la période s'arrête
    /// avant son dimanche.
    fn weekly_chart(
        &self,
        state: &ViewState,
        a: &Analysis,
        get: fn(&analysis::WeekStat) -> f64,
        color: u32,
        unit: &'static str,
        height: f32,
    ) -> Item {
        let points = self.weekly_points(a, get);
        let partial = points.last().is_some_and(|p| p.day + 6 > state.to);
        let mut item = line_chart(points, self.zone(), color, unit, height, true, PointLabel::Week);
        if let Item::Line(chart) = &mut item {
            chart.partial_last = partial && chart.points.len() > 1;
        }
        item
    }

    /// Semaines civiles, intermédiaires vides comprises (`fillWeeks`).
    fn weekly_points(&self, a: &Analysis, get: fn(&analysis::WeekStat) -> f64) -> Vec<Point> {
        let (Some(first), Some(last)) = (a.weekly.first(), a.weekly.last()) else { return Vec::new() };
        let mut out = Vec::with_capacity(((last.week - first.week) / 7 + 1) as usize);
        let mut it = a.weekly.iter().peekable();
        let mut d = first.week;
        while d <= last.week {
            let y = match it.peek() {
                Some(w) if w.week == d => get(it.next().unwrap()),
                _ => 0.0,
            };
            out.push(Point { x: day_noon(d), y, day: d });
            d += 7;
        }
        out
    }

    fn overview(&mut self, state: &ViewState, a: &Analysis) -> Vec<Block> {
        let practiced = a.exercises.iter().filter(|e| e.sets > 0).count();
        let mut blocks = vec![Block::Metrics(vec![
            metric("Jours d’entraînement", n(a.training_days as f64), "jours", format!("{} jours / semaine sur la période", n(a.frequency)), true),
            metric("Volume total", n(a.volume / 1000.0), "tonnes", format!("{} répétitions enregistrées", n(a.reps as f64)), false),
            metric("Séries enregistrées", n(a.sets as f64), "séries", format!("{practiced} exercices pratiqués"), false),
            metric("Nouveaux records estimés", n(a.prs.len() as f64), "PR", "Après le premier repère de chaque exercice", false),
        ])];
        blocks.push(Block::Grid(
            Cols::Main,
            vec![
                card_with(
                    "Le travail s’accumule",
                    "Tonnage hebdomadaire · charge effective × répétitions",
                    {
                        let chart = self.weekly_chart(state, a, |w| w.volume, COLORS[0], "kg", 205.0);
                        let caption = if matches!(&chart, Item::Line(l) if l.partial_last) {
                            "Chaque point représente une semaine civile ; pointillés : semaine incomplète."
                        } else {
                            "Chaque point représente une semaine civile."
                        };
                        vec![chart, Item::Caption(caption.into(), "Survole les points pour les détails".into())]
                    },
                    pill("VOLUME · KG", true),
                ),
                card_with(
                    "Répartition de l’effort",
                    "Séries enregistrées par groupe musculaire",
                    vec![
                        bars(a.muscles.iter().take(7).map(|m| (m.name.to_string(), m.sets as f64)), "séries"),
                        Item::Note("Catégories Track. Chaque série compte une fois, sans pondération des muscles secondaires.".into()),
                    ],
                    pill("SÉRIES", false),
                ),
            ],
        ));
        blocks.push(Block::SectionTitle("CE QUE TES DONNÉES RACONTENT".into(), "OBSERVATIONS CALCULÉES".into()));
        blocks.push(Block::Insights(
            insights(self.data, a)
                .into_iter()
                .take(3)
                .map(|i| InsightCard {
                    label: match i.kind {
                        InsightKind::Good => "↗ PROGRESSION",
                        InsightKind::Attention => "◈ À EXPLORER",
                        InsightKind::Info => "⌁ PERSPECTIVE",
                    }
                    .into(),
                    kind: Some(i.kind),
                    title: i.title,
                    text: i.text,
                })
                .collect(),
        ));
        blocks.push(Block::Card(card_with(
            "Tes mouvements, en perspective",
            "Le 1RM estimé est calculé sur les séries de 1 à 12 répétitions.",
            vec![Item::Control(Control::TrendWindow), self.exercise_table(a, 6)],
            HeadExtra::Link("Explorer les exercices ↗".into(), PageId::Exercises),
        )));
        blocks.push(Block::Spacer);
        blocks.push(Block::Card(card_with(
            "La régularité fait son chemin",
            "Un carré = un jour. L’intensité représente le nombre de séries.",
            self.calendar(state, a),
            pill("HISTORIQUE", false),
        )));
        blocks
    }

    fn exercises(&mut self, state: &mut ViewState, a: &Analysis) -> Vec<Block> {
        let data = self.data;
        let name = |e: &ExerciseStat| &*data.exercises[e.ex as usize].name;
        // La recherche se fait dans le champ lui-même (liste de suggestions) : toute la liste est fournie.
        let available: Vec<&ExerciseStat> = a.exercises.iter().collect();
        let selected = state
            .exercise
            .and_then(|id| a.exercises.iter().find(|e| data.exercises[e.ex as usize].id == id))
            .or_else(|| available.iter().find(|e| e.sets > 0).copied())
            .or_else(|| available.first().copied());
        let Some(e) = selected else {
            return vec![Block::Card(card("Aucun exercice", "Essaie un autre groupe musculaire.", vec![]))];
        };
        let ex = &data.exercises[e.ex as usize];
        state.exercise = Some(ex.id);
        let zone = self.zone();
        let mut blocks = vec![Block::Control(Control::ExerciseToolbar {
            options: available.iter().map(|x| (data.exercises[x.ex as usize].id, format!("{} ({} séries)", name(x), x.sets))).collect(),
            selected: ex.id,
            selected_name: format!("{} ({} séries)", ex.name, e.sets),
        })];
        let max_weight = e.records.iter().map(|&i| data.records[i as usize].weight).fold(f64::NEG_INFINITY, f64::max);
        blocks.push(Block::Metrics(vec![
            metric("Meilleur 1RM estimé", num(e.best), "kg", "Séries de 1 à 12 répétitions", true),
            metric(
                "Meilleure charge",
                if e.records.is_empty() { "—".into() } else { n(max_weight) },
                "kg",
                if ex.is_bodyweight { "Charge ajoutée ou assistance" } else { "Charge réellement enregistrée" },
                false,
            ),
            metric("Volume cumulé", n(e.volume / 1000.0), "t", "Charge effective × répétitions", false),
            metric(
                "Évolution récente",
                match e.change {
                    None => "—".into(),
                    Some(c) => format!("{}{}", if c >= 0.0 { "+" } else { "" }, n(c)),
                },
                "%",
                format!("Moyenne des {w} derniers jours / {w} précédents", w = a.trend_days),
                false,
            ),
        ]));
        let m = state.metric;
        let unit = ChartMetric::ALL.iter().find(|x| x.0 == m).map_or("kg", |x| x.2);
        let points: Vec<Point> = e
            .daily
            .iter()
            .filter(|d| m != ChartMetric::Best || d.best > 0.0)
            .map(|d| Point {
                x: d.date as f64,
                y: match m {
                    ChartMetric::Best => d.best,
                    ChartMetric::Weight => d.weight,
                    ChartMetric::Volume => d.volume,
                    ChartMetric::Sets => d.sets as f64,
                    ChartMetric::Reps => d.reps as f64,
                },
                day: d.day,
            })
            .collect();
        let zero = matches!(m, ChartMetric::Volume | ChartMetric::Sets | ChartMetric::Reps);
        let trend = match &e.trend {
            Some(t) if t.span_days >= 14.0 => {
                format!("{} kg / semaine · R² {} · {} jours. Tendance descriptive, sans prévision garantie.", n(t.slope * 7.0), n(t.r2), t.n)
            }
            _ => "Au moins 3 jours répartis sur 14 jours sont nécessaires pour afficher une tendance.".into(),
        };
        blocks.push(Block::Card(card_with(
            ex.name.to_string(),
            format!("{}{}", ex.category, if ex.is_bodyweight { " · poids du corps + charge ajoutée" } else { "" }),
            vec![line_chart(points, zone, COLORS[0], unit, 205.0, zero, PointLabel::Long), Item::Note(trend)],
            HeadExtra::Control(Control::ExerciseMetric),
        )));
        let rep_table = Item::Table(Table {
            headers: vec!["RÉPÉTITIONS".into(), if ex.is_bodyweight { "CHARGE AJOUTÉE" } else { "CHARGE" }.into()],
            rows: e.rep_bests.iter().map(|(r, w)| vec![Cell::text(r.to_string()), Cell::text(kg(Some(*w)))]).collect(),
        });
        let prs = if e.prs.is_empty() {
            Item::Prose("Aucun nouveau record après le premier repère sur cette période.".into())
        } else {
            Item::Table(Table {
                headers: ["DATE", "SÉRIE", "1RM EST."].map(String::from).to_vec(),
                rows: e
                    .prs
                    .iter()
                    .rev()
                    .take(12)
                    .map(|p| {
                        let r = &data.records[p.record as usize];
                        vec![
                            Cell::text(format::day(r.day, true)),
                            Cell::text(format!("{} kg × {}", n(r.weight), r.reps)),
                            Cell::text(kg(Some(p.performance))).tone(Tone::Positive),
                        ]
                    })
                    .collect(),
            })
        };
        blocks.push(Block::Spacer);
        blocks.push(Block::Grid(
            Cols::Equal,
            vec![
                card("Records par nombre de répétitions", "Charge maximale réellement enregistrée à chaque nombre de répétitions.", vec![rep_table]),
                card("Chronologie des records estimés", "Chaque nouvelle meilleure performance après la première série de référence.", vec![prs]),
            ],
        ));
        blocks.push(Block::Card(card(
            "Détail des derniers jours",
            "Sélection actuelle · jusqu’à 30 jours d’entraînement.",
            vec![Item::Table(Table {
                headers: ["DATE", "SÉRIES", "REPS", "VOLUME", "1RM EST."].map(String::from).to_vec(),
                rows: e
                    .daily
                    .iter()
                    .rev()
                    .take(30)
                    .map(|d| {
                        vec![
                            Cell::text(format::day(d.day, true)),
                            Cell::text(d.sets.to_string()),
                            Cell::text(d.reps.to_string()),
                            Cell::text(kg(Some(d.volume))),
                            Cell::text(if d.best != 0.0 { kg(Some(d.best)) } else { "—".into() }),
                        ]
                    })
                    .collect(),
            })],
        )));
        blocks.push(Block::Spacer);
        blocks.push(Block::Card(card(
            "Tous les mouvements",
            "Clique sur un exercice pour ouvrir son analyse.",
            vec![Item::Control(Control::TrendWindow), self.exercise_table(a, usize::MAX)],
        )));
        blocks
    }

    fn sessions(&mut self, state: &ViewState, a: &Analysis) -> Vec<Block> {
        let data = self.data;
        let zone = self.zone();
        let minutes: Vec<f64> = a.sessions.iter().filter(|s| s.end > s.start).map(|s| (s.end - s.start) as f64 / 60000.0).collect();
        let mut blocks = vec![
            Block::Control(Control::SessionGap),
            Block::Metrics(vec![
                metric("Séances estimées", n(a.sessions.len() as f64), "", "Regroupées par intervalle horaire", true),
                metric("Jours actifs", n(a.training_days as f64), "jours", format!("{} jours / semaine", n(a.frequency)), false),
                metric("Écart médian", num(a.median_gap), "jours", "Entre deux jours avec saisie", false),
                metric("Fenêtre de saisie médiane", num(median(&minutes)), "min", "Première → dernière série ; pas une durée mesurée", false),
            ]),
            Block::Card(card("Ton calendrier d’entraînement", "Lundi en haut, dimanche en bas.", self.calendar(state, a))),
            Block::Spacer,
            Block::Grid(
                Cols::Equal,
                vec![
                    card(
                        "Les rendez-vous avec la barre",
                        "Heure de début des séances estimées, dans le fuseau de l’export.",
                        vec![Item::Heat(Box::new(a.slots))],
                    ),
                    card(
                        "Jours d’entraînement par semaine",
                        "Semaines civiles ; les semaines aux extrémités peuvent être partielles.",
                        vec![self.weekly_chart(state, a, |w| w.days as f64, COLORS[1], "jours", 180.0)],
                    ),
                ],
            ),
        ];
        let rows: Vec<SessionRow> = a
            .sessions
            .iter()
            .rev()
            .take(60)
            .map(|s| {
                let records: Vec<u32> = a.records[s.from as usize..s.to as usize].to_vec();
                let mut names: Vec<&str> = Vec::new();
                for &i in &records {
                    let name = &*data.exercise(&data.records[i as usize]).name;
                    if !names.contains(&name) {
                        names.push(name);
                    }
                }
                SessionRow {
                    date: format::date(s.start, zone, false),
                    time: format!(" · {}–{}", format::hour_minute(s.start, zone), format::hour_minute(s.end, zone)),
                    sets: format!("{} séries", records.len()),
                    exercises: format!(" · {} exercices", names.len()),
                    names: names.join(" · "),
                    records,
                }
            })
            .collect();
        blocks.push(Block::Card(card(
            "Remonter le fil des séances",
            format!("Les {} dernières séances estimées. Ouvre une ligne pour voir les séries.", a.sessions.len().min(60)),
            vec![if rows.is_empty() { Item::Prose("Aucune séance sur cette période.".into()) } else { Item::Sessions(rows) }],
        )));
        blocks
    }

    fn volume(&mut self, state: &ViewState, a: &Analysis) -> Vec<Block> {
        let weeks = self.weekly_points(a, |w| w.sets as f64);
        let average = mean(&weeks.iter().map(|p| p.y).collect::<Vec<_>>());
        let weeks_per = (a.span / 7.0).max(1.0);
        vec![
            Block::Metrics(vec![
                metric("Tonnage", n(a.volume / 1000.0), "t", "Somme charge effective × répétitions", true),
                metric("Séries / semaine", num(average), "", "Moyenne des semaines civiles affichées", false),
                metric("Répétitions totales", n(a.reps as f64), "reps", "Toutes les séries valides sélectionnées", false),
                metric(
                    "Charge effective moyenne",
                    num((a.reps > 0).then_some(a.volume / a.reps as f64)),
                    "kg / rep",
                    "Partielle si poids du corps manquant",
                    false,
                ),
            ]),
            Block::Grid(
                Cols::Equal,
                vec![
                    card(
                        "Le volume au fil du temps",
                        "Tonnage hebdomadaire, incluant le poids du corps lorsqu’il est renseigné.",
                        vec![self.weekly_chart(state, a, |w| w.volume, COLORS[0], "kg", 205.0)],
                    ),
                    card(
                        "Combien de séries ?",
                        "Volume de pratique hebdomadaire, sans qualification de « séries efficaces ».",
                        vec![self.weekly_chart(state, a, |w| w.sets as f64, COLORS[1], "séries", 205.0)],
                    ),
                ],
            ),
            Block::Grid(
                Cols::Equal,
                vec![
                    card(
                        "L’équilibre entre les groupes",
                        "Nombre de séries attribuées à chaque catégorie Track.",
                        vec![bars(a.muscles.iter().map(|m| (m.name.to_string(), m.sets as f64)), "séries")],
                    ),
                    card(
                        "Les plages de répétitions",
                        "Répartition des séries. La proximité de l’échec n’est pas enregistrée.",
                        vec![bars(a.rep_zones.iter().map(|(name, v)| ((*name).to_owned(), *v as f64)), "séries")],
                    ),
                ],
            ),
            Block::Card(card(
                "Répartition détaillée",
                "Le tonnage ne permet pas de comparer directement des exercices ou des machines différents.",
                vec![Item::Table(Table {
                    headers: ["GROUPE", "SÉRIES", "PART", "SÉRIES / 7 JOURS", "JOURS ACTIFS", "TONNAGE"].map(String::from).to_vec(),
                    rows: a
                        .muscles
                        .iter()
                        .map(|g| {
                            vec![
                                Cell::text(g.name.to_string()),
                                Cell::text(g.sets.to_string()),
                                Cell::text(format!("{} %", n(if a.sets > 0 { g.sets as f64 / a.sets as f64 * 100.0 } else { 0.0 }))),
                                Cell::text(n(g.sets as f64 / weeks_per)),
                                Cell::text(g.days.to_string()),
                                Cell::text(format!("{} t", n(g.volume / 1000.0))),
                            ]
                        })
                        .collect(),
                })],
            )),
            Block::Info(format!(
                "{}Une variation de tonnage peut venir d’un changement de choix d’exercices, de répétitions, de charge ou de saisie. Elle ne mesure pas directement une prise de muscle.",
                if a.quality.missing_bodyweight > 0 {
                    format!("{} série(s) au poids du corps sans mesure historique sont exclues du tonnage. ", a.quality.missing_bodyweight)
                } else {
                    String::new()
                }
            )),
        ]
    }

    fn activity(&mut self, a: &Analysis) -> Vec<Block> {
        let data = self.data;
        let zone = self.zone();
        let body = &a.body_days;
        let first = body.first().map(|b| b.1);
        let last = body.last().map(|b| b.1);
        let activity: Vec<&crate::data::Activity> = a.activity.iter().map(|&i| &data.daily_activity[i as usize]).collect();
        let steps = mean(&activity.iter().map(|d| d.steps).collect::<Vec<_>>());
        let calories: Vec<f64> = activity.iter().filter_map(|d| d.calories_kcal).collect();
        let cal = mean(&calories);
        let truthy = |x: Option<f64>| x.is_some_and(|v| v != 0.0 && !v.is_nan());
        vec![
            Block::Metrics(vec![
                metric(
                    "Dernier poids historique",
                    num(last),
                    "kg",
                    match body.last() {
                        Some(b) => format::day(b.0, false),
                        None => "Aucun poids enregistré dans les séries".into(),
                    },
                    true,
                ),
                metric(
                    "Évolution sur la période",
                    if truthy(first) && truthy(last) { n(last.unwrap() - first.unwrap()) } else { "—".into() },
                    "kg",
                    format!("{} jours de mesure · médiane par jour", body.len()),
                    false,
                ),
                metric("Pas moyens", num(steps), "pas / jour", format!("{} jours renseignés", activity.len()), false),
                metric("Calories disponibles", num(cal), "kcal / jour", "Moyenne des valeurs positives fournies par Track", false),
            ]),
            Block::Card(card(
                "Le poids du corps dans le temps",
                "Médiane des poids enregistrés dans les séries de chaque jour. Aucun remplissage des jours manquants.",
                vec![line_chart(
                    body.iter().map(|&(day, y)| Point { x: day_noon(day), y, day }).collect(),
                    zone,
                    COLORS[1],
                    "kg",
                    205.0,
                    false,
                    PointLabel::Short,
                )],
            )),
            Block::Spacer,
            Block::Grid(
                Cols::Equal,
                vec![
                    card(
                        "Les pas, jour après jour",
                        "Historique d’activité fourni par l’export local.",
                        vec![line_chart(
                            activity.iter().map(|d| Point { x: day_noon(d.day), y: d.steps, day: d.day }).collect(),
                            zone,
                            COLORS[0],
                            "pas",
                            205.0,
                            true,
                            PointLabel::Short,
                        )],
                    ),
                    card(
                        "Calories enregistrées",
                        "Le fichier ne distingue pas toujours calories actives et totales.",
                        vec![line_chart(
                            activity
                                .iter()
                                .filter_map(|d| d.calories_kcal.map(|y| Point { x: day_noon(d.day), y, day: d.day }))
                                .collect(),
                            zone,
                            COLORS[3],
                            "kcal",
                            205.0,
                            true,
                            PointLabel::Short,
                        )],
                    ),
                ],
            ),
            Block::Grid(
                Cols::Equal,
                vec![
                    card(
                        "Activité et entraînement",
                        "Corrélation de Pearson entre pas et nombre de séries, sur les jours ayant les deux mesures.",
                        match &a.activity_correlation {
                            Some(c) => vec![
                                Item::BigNumber(n(c.r), "r de Pearson".into()),
                                Item::Prose(format!(
                                    "{} jours communs. Une corrélation ne démontre pas de causalité et ne permet pas d’expliquer les performances.",
                                    c.n
                                )),
                            ],
                            None => vec![Item::Prose(
                                "Il faut au moins 7 jours avec activité et entraînement, et des valeurs variables, pour calculer une corrélation.".into(),
                            )],
                        },
                    ),
                    card(
                        "Ce qui est disponible",
                        "Données effectivement présentes dans la source.",
                        vec![
                            Item::StatLine("Poids actuel fourni par Track".into(), kg(data.current_bodyweight_kg)),
                            Item::StatLine("Jours de poids historique".into(), body.len().to_string()),
                            Item::StatLine("Jours d’activité".into(), activity.len().to_string()),
                            Item::Note("Le cloud contient les exercices, séries et objectifs. Pour les pas, calories, favoris et le poids actuel, importe un fichier Track. Le poids actuel n’est jamais appliqué aux séries passées.".into()),
                        ],
                    ),
                ],
            ),
        ]
    }

    fn compare(&mut self, state: &mut ViewState) -> Vec<Block> {
        let length = state.compare_length;
        let a_start = *state.compare_a.get_or_insert(state.to - length * 2 + 1);
        let b_start = *state.compare_b.get_or_insert(state.to - length + 1);
        let (a_end, b_end) = (a_start + length - 1, b_start + length - 1);
        let a = self.cache.get(self.data, self.data_id, state, a_start, a_end);
        let b = self.cache.get(self.data, self.data_id, state, b_start, b_end);
        let rows: [(&str, f64, f64, &str); 6] = [
            ("Jours actifs", a.training_days as f64, b.training_days as f64, "jours"),
            ("Séances estimées", a.sessions.len() as f64, b.sessions.len() as f64, ""),
            ("Séries", a.sets as f64, b.sets as f64, ""),
            ("Tonnage", a.volume / 1000.0, b.volume / 1000.0, "t"),
            ("Répétitions", a.reps as f64, b.reps as f64, ""),
            ("Nouveaux records estimés", a.prs.len() as f64, b.prs.len() as f64, ""),
        ];
        let unit = |v: f64, u: &str| if u.is_empty() { n(v) } else { format!("{} {u}", n(v)) };
        let overlap = a_start <= b_end && b_start <= a_end;
        let summary = format!(
            "A : {} → {} · B : {} → {}{}",
            format::day(a_start, true),
            format::day(a_end, true),
            format::day(b_start, true),
            format::day(b_end, true),
            if overlap { " · Attention : ces périodes se chevauchent." } else { "" }
        );
        let grid = Table {
            headers: ["INDICATEUR", "PÉRIODE A", "PÉRIODE B", "ÉVOLUTION B / A"].map(String::from).to_vec(),
            rows: rows
                .iter()
                .map(|&(name, x, y, u)| vec![Cell::text(name), Cell::text(unit(x, u)), Cell::text(unit(y, u)), delta(pct(y, x))])
                .collect(),
        };
        let data = self.data;
        let ex_rows = a
            .exercises
            .iter()
            .filter_map(|e| {
                let eb = b.exercises.iter().find(|x| x.ex == e.ex)?;
                (e.sets > 0 || eb.sets > 0).then(|| {
                    vec![
                        Cell::text(data.exercises[e.ex as usize].name.to_string()),
                        Cell::text(format!("{} / {}", e.sets, eb.sets)),
                        Cell::text(kg(e.best)),
                        Cell::text(kg(eb.best)),
                        delta(match (e.best, eb.best) {
                            (Some(x), Some(y)) => pct(y, x),
                            _ => None,
                        }),
                    ]
                })
            })
            .collect();
        vec![
            Block::Card(Card {
                title: String::new(),
                subtitle: String::new(),
                extra: None,
                body: vec![Item::Control(Control::Compare { summary }), Item::Compare(grid)],
            }),
            Block::Spacer,
            Block::Card(card(
                "Même exercice, deux périodes",
                "Meilleur 1RM estimé dans chaque période. Une hausse ne prouve pas à elle seule une adaptation.",
                vec![Item::Table(Table {
                    headers: ["EXERCICE", "SÉRIES A / B", "1RM A", "1RM B", "ÉVOLUTION"].map(String::from).to_vec(),
                    rows: ex_rows,
                })],
            )),
            Block::Note(
                "Les filtres de groupe restent actifs. La durée est identique pour les deux périodes ; aucun changement n’est calculé lorsque la référence vaut zéro.".into(),
            ),
        ]
    }

    fn goals(&mut self) -> Vec<Block> {
        let data = self.data;
        let mut blocks = vec![Block::Info(
            "Les objectifs sont évalués sur l’historique complet importé, indépendamment du filtre de dates. La progression compare les charges réellement effectuées au nombre de répétitions demandé ; elle n’utilise pas une conversion de 1RM.".into(),
        )];
        if data.goals.is_empty() {
            blocks.push(Block::Card(card("Aucun objectif dans cette source", "Ajoute un objectif dans Track puis actualise la source.", vec![])));
            return blocks;
        }
        for i in 0..data.goals.len() {
            let g = goal_progress(data, i);
            let goal = &data.goals[i].parsed;
            let ex = g.exercise.map(|e| &data.exercises[e as usize]);
            blocks.push(Block::Goal(GoalCard {
                name: goal.name.clone(),
                detail: format!("{} · {}", ex.map_or("Aucun exercice associé", |e| &e.name), g.label),
                pill: if g.achieved {
                    "Cible observée"
                } else if goal.is_completed {
                    "Marqué terminé dans Track"
                } else {
                    "En progression"
                }
                .into(),
                achieved: g.achieved,
                progress: g.progress.map(|p| {
                    (
                        p,
                        format!(
                            "{} % de la charge cible{}. {}",
                            n(p),
                            if ex.is_some_and(|e| e.is_bodyweight) { " · charge ajoutée uniquement" } else { "" },
                            if goal.is_completed && !g.achieved {
                                "Track indique un objectif terminé ; aucune série importée ne vérifie actuellement la cible."
                            } else {
                                ""
                            }
                        ),
                    )
                }),
            }));
        }
        blocks
    }

    fn journal(&mut self, state: &mut ViewState, a: &Analysis) -> Vec<Block> {
        let data = self.data;
        let q = state.record_query.to_lowercase();
        let names: Vec<String> = if q.is_empty() { Vec::new() } else { data.exercises.iter().map(|e| e.name.to_lowercase()).collect() };
        let mut rows: Vec<u32> = a
            .records
            .iter()
            .copied()
            .filter(|&i| {
                let r = &data.records[i as usize];
                (q.is_empty() || {
                    let name = &names[r.ex as usize];
                    let note = data.note(r);
                    name.contains(&q)
                        || (!note.is_empty() && note.to_lowercase().contains(&q))
                        || (q.contains(' ') && format!("{name} {}", note.to_lowercase()).contains(&q))
                }) && (!state.only_favorites || data.is_favorite(r.id))
            })
            .collect();
        let rec = |i: &u32| &data.records[*i as usize];
        match state.record_sort {
            RecordSort::DateDesc => rows.sort_by_key(|x| std::cmp::Reverse(rec(x).date)),
            RecordSort::DateAsc => rows.sort_by_key(|x| rec(x).date),
            RecordSort::WeightDesc => rows.sort_by(|x, y| rec(y).weight.partial_cmp(&rec(x).weight).unwrap_or(std::cmp::Ordering::Equal)),
            RecordSort::RepsDesc => rows.sort_by_key(|x| std::cmp::Reverse(rec(x).reps)),
        }
        let total = rows.len().div_ceil(RECORD_PAGE_SIZE).max(1);
        state.record_page = state.record_page.min(total - 1);
        let page = state.record_page;
        let slice = &rows[(page * RECORD_PAGE_SIZE).min(rows.len())..((page + 1) * RECORD_PAGE_SIZE).min(rows.len())];
        vec![Block::Card(Card {
            title: String::new(),
            subtitle: String::new(),
            extra: None,
            body: vec![
                Item::Control(Control::Journal),
                Item::Table(record_table(data, slice, true)),
                Item::Control(Control::Pagination {
                    text: format!("{} séries · page {} / {}", n(rows.len() as f64), page + 1, total),
                    prev: page > 0,
                    next: page + 1 < total,
                }),
            ],
        })]
    }

    fn lab(&mut self, state: &mut ViewState, a: &Analysis) -> Vec<Block> {
        let data = self.data;
        let zone = self.zone();
        let selected = state
            .lab_exercise
            .and_then(|id| a.exercises.iter().find(|e| data.exercises[e.ex as usize].id == id))
            .or_else(|| a.exercises.iter().find(|e| e.sets > 0))
            .or_else(|| a.exercises.first());
        let Some(e) = selected else {
            return vec![Block::Card(card("Aucun exercice", "Choisis un autre groupe.", vec![]))];
        };
        let ex = &data.exercises[e.ex as usize];
        state.lab_exercise = Some(ex.id);
        let factors = performance_factors(data, e.ex, &a.records);
        let factor = state.factor;
        let points: Vec<Point> = factors
            .iter()
            .filter_map(|d| {
                let x = match factor {
                    Factor::Gap => d.gap,
                    Factor::Bodyweight => d.bodyweight,
                    Factor::Previous7Sets => Some(d.previous7_sets as f64),
                    Factor::Sets => Some(d.sets as f64),
                }?;
                Some(Point { x, y: d.best?, day: d.day })
            })
            .collect();
        let corr = correlation(&points.iter().map(|p| (p.x, p.y)).collect::<Vec<_>>());
        let retention = session_retention(data, e.ex, &a.records, state.gap);
        let relative: Vec<Point> = factors.iter().filter_map(|d| d.relative.map(|y| Point { x: d.date as f64, y, day: d.day })).collect();
        let valid_days = factors.iter().filter(|d| d.best.is_some()).count();
        let changes: Vec<f64> = retention.iter().filter_map(|r| r.change).collect();
        let options: Vec<(i64, String)> =
            a.exercises.iter().map(|x| (data.exercises[x.ex as usize].id, data.exercises[x.ex as usize].name.to_string())).collect();
        let mut blocks = vec![
            Block::Control(Control::LabToolbar { options, selected: ex.id, selected_name: ex.name.to_string() }),
            Block::Metrics(vec![
                metric("Jours de performance", n(valid_days as f64), "jours", "Au moins un 1RM estimable par jour", true),
                metric(
                    "Corrélation observée",
                    num(corr.as_ref().map(|c| c.r)),
                    "r de Pearson",
                    match &corr {
                        Some(c) => format!("{} jours avec les deux mesures", c.n),
                        None => "Minimum 7 paires avec variance".into(),
                    },
                    false,
                ),
                metric("Force relative récente", num(relative.last().map(|p| p.y)), "× PDC", "Meilleur 1RM / médiane du poids du jour", false),
                metric(
                    "Écart première → dernière",
                    num(mean(&changes)),
                    "%",
                    format!("{} séances à répétitions identiques", retention.len()),
                    false,
                ),
            ]),
            Block::Card(card_with(
                format!("{} · explorer une association", ex.name),
                format!("{} ({}) → meilleur 1RM estimé du jour (kg)", factor.label(), factor.unit()),
                vec![
                    scatter(points, factor.unit(), "kg"),
                    Item::Note("Chaque point est un jour. Plus le point est clair, plus il est récent. Une tendance commune dans le temps peut créer une corrélation sans lien causal.".into()),
                ],
                pill("EXPLORATOIRE", false),
            )),
            Block::Spacer,
            Block::Grid(
                Cols::Equal,
                vec![
                    card(
                        "Force relative au poids du corps",
                        "Meilleur 1RM estimé quotidien / médiane des masses historiques du jour.",
                        vec![line_chart(relative, zone, COLORS[1], "× PDC", 205.0, false, PointLabel::Short)],
                    ),
                    card(
                        "Première et dernière série d’une séance",
                        "Comparaison de charge effective à nombre de répétitions identique.",
                        vec![
                            line_chart(
                                retention
                                    .iter()
                                    .filter_map(|r| r.change.map(|y| Point { x: r.date as f64, y, day: zone.day(r.date) }))
                                    .collect(),
                                zone,
                                COLORS[3],
                                "%",
                                205.0,
                                false,
                                PointLabel::Short,
                            ),
                            Item::Note("Cette variation n’est pas un score de fatigue : échauffement, séries dégressives, ordre et intention peuvent l’expliquer. Regroupement identique au seuil choisi dans Séances.".into()),
                        ],
                    ),
                ],
            ),
        ];
        let loads = match e.best.filter(|b| *b != 0.0) {
            Some(best) => vec![
                Item::Table(Table {
                    headers: ["RÉPÉTITIONS", "CHARGE EFFECTIVE ESTIMÉE"].map(String::from).to_vec(),
                    rows: [1, 3, 5, 6, 8, 10, 12]
                        .iter()
                        .map(|&reps| {
                            let v = if reps == 1 { best } else { best / (1.0 + f64::from(reps) / 30.0) };
                            vec![Cell::text(reps.to_string()), Cell::text(kg(Some(v)))]
                        })
                        .collect(),
                }),
                Item::Note("Modèle mathématique, sans prise en compte du RIR, de la technique ou du jour de forme. Pour le poids du corps, ces valeurs représentent la charge totale, pas uniquement le lest.".into()),
            ],
            None => vec![Item::Prose("Aucun 1RM estimable sur cette période.".into())],
        };
        blocks.push(Block::Grid(
            Cols::Equal,
            vec![
                card("Repères de charge théoriques", "Charges calculées en inversant Epley à partir du meilleur 1RM observé.", loads),
                card(
                    "Lire ces résultats",
                    "Les associations décrivent ton historique ; elles n’établissent pas une cause.",
                    vec![
                        Item::Prose("L’écart entre jours concerne cet exercice, pas le repos global. Le volume précédent ne compte que cet exercice et les jours présents dans la période choisie ; ses premiers jours peuvent être incomplets.".into()),
                        Item::Prose("Les associations ne contrôlent pas la progression au fil des mois, les différences de répétitions, le sommeil ou l’alimentation. Elles ne permettent pas d’identifier une durée de récupération optimale.".into()),
                    ],
                ),
            ],
        ));
        blocks
    }

    fn methods(&mut self, state: &ViewState, a: &Analysis) -> Vec<Block> {
        let data = self.data;
        let zone = self.zone().name();
        let sections = vec![
            (
                "Une série ≠ une séance".to_owned(),
                format!("Chaque entrée records est une série. Les séances sont des regroupements estimés : une pause de plus de {} minutes sépare deux séances. La fenêtre de saisie n’est pas la durée réelle de l’entraînement. Les filtres sont appliqués avant le regroupement.", state.gap),
            ),
            (
                "1RM estimé, formule d’Epley".to_owned(),
                "Pour 2 à 12 répétitions : charge × (1 + répétitions / 30). Pour une répétition : charge réelle. Au-delà de 12 répétitions, aucun 1RM n’est calculé. Il ne s’agit pas d’un maximum testé.".to_owned(),
            ),
            (
                "Poids du corps & assistance".to_owned(),
                "Charge effective = poids historique du corps + charge ajoutée, avec un minimum de zéro. Les charges négatives représentent une assistance. Sans poids historique, 1RM et tonnage sont exclus ; les séries et répétitions restent comptées.".to_owned(),
            ),
            (
                "Tendance et records".to_owned(),
                "La tendance est une régression linéaire des meilleurs 1RM de chaque jour. R² décrit la qualité d’ajustement, sans garantir le futur. L’évolution récente compare la moyenne des meilleurs 1RM journaliers des N derniers jours de calendrier (14 par défaut ; 3, 7 ou 30 au choix) à celle des N jours précédents. Le premier repère n’est pas compté comme nouveau record.".to_owned(),
            ),
            (
                "Volume et catégories".to_owned(),
                "Tonnage = somme de la charge effective × répétitions. Les catégories proviennent de Track ; aucun muscle secondaire n’est inféré. Les séries ne sont pas qualifiées d’efficaces : RIR, RPE, amplitude et technique ne sont pas enregistrés.".to_owned(),
            ),
            (
                "Dates et données absentes".to_owned(),
                format!("Les journées et semaines sont calculées dans {zone}. Les semaines commencent le lundi. Les jours sans saisie ne sont pas remplis, sauf les semaines intermédiaires sans séries, affichées à zéro. Les semaines de bord peuvent être partielles."),
            ),
            (
                "Activité et corrélation".to_owned(),
                "Le poids quotidien est la médiane des poids des séries de la journée. Les calories nulles ou égales à zéro ne sont pas interprétées comme une mesure. La corrélation exige au moins 7 jours communs ; aucune causalité n’est déduite.".to_owned(),
            ),
            (
                "Confidentialité et sauvegarde".to_owned(),
                if self.source.encrypted {
                    "Les analyses s’exécutent sur ce PC. Une copie locale chiffrée est conservée pour la réouverture hors ligne ; sa clé et les jetons Google sont protégés par le trousseau du système (Gestionnaire d’identification sous Windows). Le cloud est lu via les droits de ton compte ; aucune donnée d’entraînement n’est écrite dans Firebase."
                } else {
                    "Les analyses s’exécutent sur ce PC. Le trousseau du système est indisponible : la copie locale conservée pour la réouverture hors ligne n’est pas chiffrée (seule une somme de contrôle la protège) et la connexion Google n’est pas mémorisée. Le cloud est lu via les droits de ton compte ; aucune donnée d’entraînement n’est écrite dans Firebase."
                }
                .to_owned(),
            ),
        ];
        let exported = match data.exported_at.as_deref() {
            None => "date non renseignée".to_owned(),
            Some(s) => {
                let ms = s.trim().parse::<f64>().ok().filter(|v| v.is_finite()).map(|v| v as i64).or_else(|| time::parse_iso(s));
                ms.map_or_else(|| s.to_owned(), format::date_time)
            }
        };
        let warnings = data.warnings();
        vec![
            Block::Metrics(vec![
                metric("Historique valide", n(data.records.len() as f64), "séries", "Source complète, avant filtres", true),
                metric("Exercices", n(data.exercises.len() as f64), "", "Catalogue de la source", false),
                metric("Séries exclues", n(f64::from(data.rejected)), "", "Données invalides ou orphelines", false),
                metric("Séries annotées", n(a.quality.notes as f64), "", "Sur la période sélectionnée", false),
            ]),
            Block::Methods(sections),
            Block::Info(format!(
                "Source : {}. Export / sauvegarde : {exported}.{}",
                self.source.name,
                if warnings.is_empty() { String::new() } else { format!(" {}", warnings.join(" ")) }
            )),
        ]
    }
}

/// Tableau de séries (`recordTable`).
pub fn record_table(data: &Dataset, records: &[u32], include_exercise: bool) -> Table {
    let zone = data.zone();
    let mut headers = vec!["DATE".to_owned()];
    if include_exercise {
        headers.push("EXERCICE".into());
    }
    headers.extend(["CHARGE", "REPS", "PDC", "1RM EST.", "NOTE"].map(String::from));
    let rows = records
        .iter()
        .map(|&i| {
            let r: &Record = &data.records[i as usize];
            let e = data.exercise(r);
            let mut row = vec![Cell::text(format::day(r.day, true)).small(format::hour_minute(r.date, zone))];
            if include_exercise {
                row.push(Cell { text: e.name.to_string(), small: Some(e.category.to_string()), link: Some(e.id), ..Cell::default() });
            }
            let mut charge = Cell::text(kg(Some(r.weight)));
            if e.is_bodyweight {
                charge = charge.small("ajout / assistance");
            }
            row.push(charge);
            row.push(Cell::text(r.reps.to_string()));
            row.push(if r.bodyweight_kg != 0.0 { Cell::text(kg(Some(r.bodyweight_kg))) } else { Cell::text("—") });
            row.push(Cell::text(kg(e1rm(e, r))));
            let note = data.note(r);
            row.push(Cell {
                text: if note.is_empty() { "—".into() } else { note.to_owned() },
                tone: if note.is_empty() { Tone::Muted } else { Tone::Normal },
                star: data.is_favorite(r.id),
                ..Cell::default()
            });
            row
        })
        .collect();
    Table { headers, rows }
}

/// Texte affichable d'une page (contrôles et tests).
/// Répartition des colonnes d'un tableau (algorithme automatique des navigateurs) : largeur
/// naturelle si elle tient, sinon interpolation entre largeurs minimale et naturelle. `pad` :
/// marges intérieures d'une cellule (gauche + droite), à retirer pour placer le texte.
pub fn column_widths(avail: f32, natural: &[f32], minimal: &[f32], pad: f32) -> Vec<f32> {
    let max: Vec<f32> = natural.iter().map(|w| w + pad).collect();
    let min: Vec<f32> = minimal.iter().map(|w| w + pad).collect();
    let (smax, smin): (f32, f32) = (max.iter().sum(), min.iter().sum());
    if smax <= avail {
        let extra = avail - smax;
        max.iter().map(|w| w + extra * w / smax).collect()
    } else if smin >= avail {
        min
    } else {
        let k = (avail - smin) / (smax - smin);
        min.iter().zip(&max).map(|(a, b)| a + (b - a) * k).collect()
    }
}

pub fn page_text(page: &Page) -> String {
    let mut s = String::new();
    let mut push = |t: &str| {
        s.push_str(t);
        s.push('\n');
    };
    fn table_text(t: &Table, push: &mut dyn FnMut(&str)) {
        for h in &t.headers {
            push(h);
        }
        for row in &t.rows {
            for c in row {
                push(&c.text);
                if let Some(sm) = &c.small {
                    push(sm);
                }
            }
        }
    }
    fn card_text(c: &Card, push: &mut dyn FnMut(&str)) {
        push(&c.title);
        push(&c.subtitle);
        for item in &c.body {
            match item {
                Item::Table(t) | Item::Compare(t) => table_text(t, push),
                Item::Prose(t) | Item::Muted(t) | Item::Note(t) | Item::Empty(t) => push(t),
                Item::Caption(a, b) | Item::BigNumber(a, b) | Item::StatLine(a, b) => {
                    push(a);
                    push(b);
                }
                Item::Bars(bars) => bars.iter().for_each(|b| {
                    push(&b.name);
                    push(&b.value);
                }),
                Item::Line(l) => l.y_ticks.iter().map(|t| &t.1).chain(l.x_ticks.iter().map(|t| &t.1)).filter(|t| !t.is_empty()).for_each(|t| push(t)),
                Item::Scatter(sc) => sc.x_ticks.iter().chain(sc.y_ticks.iter()).for_each(|t| push(&t.1)),
                Item::Calendar(c) => {
                    push(&c.from_label);
                    push(&c.to_label);
                    push(&c.caption);
                }
                Item::Sessions(rows) => rows.iter().for_each(|r| {
                    push(&r.date);
                    push(&r.time);
                    push(&r.sets);
                    push(&r.names);
                }),
                Item::Control(Control::Compare { summary }) => push(summary),
                Item::Control(Control::Pagination { text, .. }) => push(text),
                Item::Heat(_) | Item::Control(_) => {}
            }
        }
    }
    for b in &page.blocks {
        match b {
            Block::Metrics(ms) => ms.iter().for_each(|m| {
                push(&m.label);
                push(&m.value);
                push(&m.unit);
                push(&m.detail);
            }),
            Block::Grid(_, cards) => cards.iter().for_each(|c| card_text(c, &mut push)),
            Block::Card(c) => card_text(c, &mut push),
            Block::SectionTitle(a, b) => {
                push(a);
                push(b);
            }
            Block::Insights(is) => is.iter().for_each(|i| {
                push(&i.label);
                push(&i.title);
                push(&i.text);
            }),
            Block::Info(t) | Block::Note(t) => push(t),
            Block::Goal(g) => {
                push(&g.name);
                push(&g.detail);
                push(&g.pill);
                if let Some((_, note)) = &g.progress {
                    push(note);
                }
            }
            Block::Methods(sections) => sections.iter().for_each(|(h, p)| {
                push(h);
                push(p);
            }),
            Block::Control(Control::ExerciseToolbar { selected_name, .. } | Control::LabToolbar { selected_name, .. }) => push(selected_name),
            Block::Control(Control::EmptyPeriod { text }) => push(text),
            Block::Control(_) | Block::Spacer => {}
        }
    }
    s
}
