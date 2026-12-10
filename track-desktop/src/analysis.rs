//! Moteur d'analyse pur, partagé par l'interface, les exports et les tests.
//!
//! Même définitions que la version Electron (`analysis.mjs`), mêmes ordres de sommation pour des
//! résultats identiques au bit près, mais en un seul passage indexé sur les séries : aucun
//! regroupement par chaîne de date, aucune copie des séries.

use crate::data::{Dataset, Exercise, Record, e1rm, load_for};
use crate::time::{self, DAY_MS};

pub fn sum(xs: impl IntoIterator<Item = f64>) -> f64 {
    xs.into_iter().fold(0.0, |a, b| a + b)
}

pub fn mean(xs: &[f64]) -> Option<f64> {
    if xs.is_empty() { None } else { Some(sum(xs.iter().copied()) / xs.len() as f64) }
}

pub fn median(xs: &[f64]) -> Option<f64> {
    if xs.is_empty() {
        return None;
    }
    let mut a = xs.to_vec();
    a.sort_by(f64::total_cmp);
    let n = a.len() - 1;
    Some((a[n / 2] + a[n.div_ceil(2)]) / 2.0)
}

pub fn pct(a: f64, b: f64) -> Option<f64> {
    if b > 0.0 { Some(((a - b) / b) * 100.0) } else { None }
}

/// Options d'analyse : bornes incluses en millisecondes (`None` : illimitée).
#[derive(Clone, Debug, PartialEq)]
pub struct Options {
    pub from: Option<i64>,
    pub to: Option<i64>,
    pub category: Option<String>,
    pub exercise_id: Option<i64>,
    pub gap_minutes: i64,
    /// Évolution récente : jours de calendrier comparés aux jours précédents (3, 7, 14 ou 30).
    pub trend_days: i32,
}

/// Fenêtres proposées pour l'évolution récente.
pub const TREND_WINDOWS: [i32; 4] = [3, 7, 14, 30];

impl Default for Options {
    fn default() -> Self {
        Options { from: None, to: None, category: None, exercise_id: None, gap_minutes: 120, trend_days: 14 }
    }
}

/// Séance estimée : intervalle `[from, to)` dans une liste ordonnée d'index de séries.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Session {
    pub start: i64,
    pub end: i64,
    pub from: u32,
    pub to: u32,
}

impl Session {
    pub fn len(&self) -> usize {
        (self.to - self.from) as usize
    }
    pub fn is_empty(&self) -> bool {
        self.to == self.from
    }
}

/// Regroupe des séries (index triés par date) en séances séparées par une pause > `gap`.
pub fn sessions(data: &Dataset, records: &[u32], gap_minutes: i64) -> Vec<Session> {
    let mut out: Vec<Session> = Vec::new();
    for (i, &ri) in records.iter().enumerate() {
        let date = data.records[ri as usize].date;
        match out.last_mut() {
            Some(s) if date - s.end <= gap_minutes * 60_000 => {
                s.end = date;
                s.to = i as u32 + 1;
            }
            _ => out.push(Session { start: date, end: date, from: i as u32, to: i as u32 + 1 }),
        }
    }
    out
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Regression {
    pub slope: f64,
    pub intercept: f64,
    pub r2: f64,
    pub first: f64,
    pub n: usize,
    pub span_days: f64,
}

/// Régression linéaire (pente par jour) ; au moins 3 points et des abscisses distinctes.
pub fn regression(points: &[(f64, f64)]) -> Option<Regression> {
    if points.len() < 3 {
        return None;
    }
    let first = points[0].0;
    let day = DAY_MS as f64;
    let xs: Vec<f64> = points.iter().map(|p| (p.0 - first) / day).collect();
    let ys: Vec<f64> = points.iter().map(|p| p.1).collect();
    let mx = mean(&xs)?;
    let my = mean(&ys)?;
    let xx = sum(xs.iter().map(|x| (x - mx) * (x - mx)));
    if xx == 0.0 {
        return None;
    }
    let slope = sum(xs.iter().zip(&ys).map(|(x, y)| (x - mx) * (y - my))) / xx;
    let intercept = my - slope * mx;
    let total = sum(ys.iter().map(|y| (y - my) * (y - my)));
    let res = sum(xs.iter().zip(&ys).map(|(x, y)| {
        let e = y - intercept - slope * x;
        e * e
    }));
    Some(Regression {
        slope,
        intercept,
        r2: if total != 0.0 { (1.0 - res / total).max(0.0) } else { 1.0 },
        first,
        n: points.len(),
        span_days: (points[points.len() - 1].0 - first) / day,
    })
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Correlation {
    pub r: f64,
    pub n: usize,
}

/// Corrélation de Pearson : au moins 7 paires et une variance non nulle sur chaque mesure.
pub fn correlation(pairs: &[(f64, f64)]) -> Option<Correlation> {
    if pairs.len() < 7 {
        return None;
    }
    let xs: Vec<f64> = pairs.iter().map(|p| p.0).collect();
    let ys: Vec<f64> = pairs.iter().map(|p| p.1).collect();
    let (mx, my) = (mean(&xs)?, mean(&ys)?);
    let xx = sum(xs.iter().map(|x| (x - mx) * (x - mx)));
    let yy = sum(ys.iter().map(|y| (y - my) * (y - my)));
    if xx == 0.0 || yy == 0.0 {
        return None;
    }
    Some(Correlation { r: sum(pairs.iter().map(|p| (p.0 - mx) * (p.1 - my))) / (xx * yy).sqrt(), n: pairs.len() })
}

#[derive(Clone, Debug, PartialEq)]
pub struct WeekStat {
    pub week: i32,
    pub sets: usize,
    pub reps: u64,
    pub volume: f64,
    pub days: usize,
}

#[derive(Clone, Debug, PartialEq)]
pub struct GroupStat {
    pub name: Box<str>,
    pub sets: usize,
    pub volume: f64,
    pub days: usize,
}

#[derive(Clone, Debug, PartialEq)]
pub struct DailyStat {
    pub day: i32,
    pub date: i64,
    pub sets: usize,
    pub volume: f64,
    pub best: f64,
    pub weight: f64,
    pub reps: u64,
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Pr {
    /// Index de la série dans `Dataset::records`.
    pub record: u32,
    pub ex: u32,
    pub performance: f64,
    pub improvement: f64,
}

#[derive(Clone, Debug, PartialEq)]
pub struct ExerciseStat {
    pub ex: u32,
    /// Séries filtrées de l'exercice (index dans `Dataset::records`).
    pub records: Vec<u32>,
    pub daily: Vec<DailyStat>,
    pub trend: Option<Regression>,
    pub change: Option<f64>,
    pub rep_bests: Vec<(u16, f64)>,
    pub prs: Vec<Pr>,
    pub best: Option<f64>,
    pub sets: usize,
    pub volume: f64,
    pub last: Option<i64>,
    pub missing_bodyweight: usize,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Quality {
    pub missing_bodyweight: usize,
    pub high_reps: usize,
    pub notes: usize,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Analysis {
    /// Fenêtre de l'évolution récente, en jours de calendrier.
    pub trend_days: i32,
    /// Séries filtrées, triées par date.
    pub records: Vec<u32>,
    pub sessions: Vec<Session>,
    /// (jour, nombre de séries), trié par jour.
    pub days: Vec<(i32, u32)>,
    pub weekly: Vec<WeekStat>,
    pub muscles: Vec<GroupStat>,
    pub exercises: Vec<ExerciseStat>,
    /// Séances par jour de semaine (lundi = 0) et heure de début.
    pub slots: [[u32; 24]; 7],
    pub rep_zones: [(&'static str, usize); 4],
    pub quality: Quality,
    /// (jour, médiane du poids du corps).
    pub body_days: Vec<(i32, f64)>,
    /// Index dans `Dataset::daily_activity`.
    pub activity: Vec<u32>,
    pub activity_correlation: Option<Correlation>,
    pub sets: usize,
    pub training_days: usize,
    pub frequency: f64,
    pub span: f64,
    pub volume: f64,
    pub reps: u64,
    pub median_gap: Option<f64>,
    pub max_gap: Option<f64>,
    pub prs: Vec<Pr>,
}

impl Analysis {
    pub fn day_count(&self, day: i32) -> u32 {
        self.days.binary_search_by_key(&day, |d| d.0).map_or(0, |i| self.days[i].1)
    }

    pub fn exercise(&self, id: i64, data: &Dataset) -> Option<&ExerciseStat> {
        self.exercises.iter().find(|e| data.exercises[e.ex as usize].id == id)
    }
}

fn volume_of(data: &Dataset, rs: impl Iterator<Item = u32>) -> f64 {
    sum(rs.map(|i| {
        let r = &data.records[i as usize];
        load_for(data.exercise(r), r).unwrap_or(0.0) * f64::from(r.reps)
    }))
}

/// Groupes consécutifs d'éléments partageant la même clé (les séries sont triées par date, donc par
/// jour local).
fn runs<T: PartialEq>(xs: &[u32], key: impl Fn(u32) -> T) -> Vec<(T, std::ops::Range<usize>)> {
    let mut out: Vec<(T, std::ops::Range<usize>)> = Vec::new();
    for (i, &x) in xs.iter().enumerate() {
        let k = key(x);
        match out.last_mut() {
            Some((last, range)) if *last == k => range.end = i + 1,
            _ => out.push((k, i..i + 1)),
        }
    }
    out
}

fn distinct_days(data: &Dataset, rs: &[u32]) -> usize {
    let mut last = None;
    let mut n = 0;
    for &i in rs {
        let d = data.records[i as usize].day;
        if last != Some(d) {
            n += 1;
            last = Some(d);
        }
    }
    n
}

pub fn analyze(data: &Dataset, o: &Options) -> Analysis {
    let in_range = |r: &Record| o.from.is_none_or(|f| r.date >= f) && o.to.is_none_or(|t| r.date <= t);
    let category = o.category.as_deref().filter(|c| !c.is_empty());
    let exercise_id = o.exercise_id.filter(|&id| id != 0);
    let keep_ex = |e: &Exercise| category.is_none_or(|c| *e.category == *c) && exercise_id.is_none_or(|id| e.id == id);

    // Séries filtrées : la plage de dates est trouvée par dichotomie (séries triées par date).
    let lo = o.from.map_or(0, |f| data.records.partition_point(|r| r.date < f));
    let hi = o.to.map_or(data.records.len(), |t| data.records.partition_point(|r| r.date <= t));
    let ex_ok: Vec<bool> = data.exercises.iter().map(keep_ex).collect();
    let records: Vec<u32> = (lo..hi.max(lo))
        .filter(|&i| {
            let r = &data.records[i];
            ex_ok[r.ex as usize] && in_range(r)
        })
        .map(|i| i as u32)
        .collect();
    let rec = |i: u32| &data.records[i as usize];

    let ss = sessions(data, &records, o.gap_minutes);
    let days: Vec<(i32, u32)> = runs(&records, |i| rec(i).day).into_iter().map(|(d, r)| (d, r.len() as u32)).collect();

    // Semaines civiles (lundi).
    let weekly: Vec<WeekStat> = runs(&records, |i| time::week_start(rec(i).day))
        .into_iter()
        .map(|(week, range)| {
            let rs = &records[range];
            WeekStat {
                week,
                sets: rs.len(),
                reps: rs.iter().map(|&i| u64::from(rec(i).reps)).sum(),
                volume: volume_of(data, rs.iter().copied()),
                days: distinct_days(data, rs),
            }
        })
        .collect();

    // Par catégorie (ordre de première apparition, puis tri stable par séries).
    let mut groups: Vec<(Box<str>, Vec<u32>)> = Vec::new();
    for &i in &records {
        let cat = &data.exercise(rec(i)).category;
        match groups.iter_mut().find(|g| g.0 == *cat) {
            Some(g) => g.1.push(i),
            None => groups.push((cat.clone(), vec![i])),
        }
    }
    let mut muscles: Vec<GroupStat> = groups
        .iter()
        .map(|(name, rs)| GroupStat {
            name: name.clone(),
            sets: rs.len(),
            volume: volume_of(data, rs.iter().copied()),
            days: {
                // Séries chronologiques : jours croissants.
                let mut d: Vec<i32> = rs.iter().map(|&i| rec(i).day).collect();
                d.dedup();
                d.len()
            },
        })
        .collect();
    muscles.sort_by_key(|m| std::cmp::Reverse(m.sets));

    // Par exercice.
    let mut by_ex: Vec<Vec<u32>> = vec![Vec::new(); data.exercises.len()];
    for &i in &records {
        by_ex[rec(i).ex as usize].push(i);
    }
    // Meilleur 1RM antérieur à la période, pour ne pas compter de faux records.
    let mut prior_best = vec![0.0f64; data.exercises.len()];
    if let Some(from) = o.from {
        for r in data.records.iter().take_while(|r| r.date < from) {
            let e = data.exercise(r);
            let v = e1rm(e, r).unwrap_or(0.0);
            let b = &mut prior_best[r.ex as usize];
            *b = b.max(v);
        }
    }
    // Fin de la comparaison récente : fin de la période, sinon dernier jour enregistré.
    let end_day = o.to.map(|t| data.zone().day(t)).or_else(|| records.last().map(|&i| rec(i).day)).unwrap_or(0);
    let mut exercises: Vec<ExerciseStat> = data
        .exercises
        .iter()
        .enumerate()
        .filter(|(i, _)| ex_ok[*i])
        .map(|(ei, e)| {
            let rs = std::mem::take(&mut by_ex[ei]);
            exercise_stat(data, e, ei as u32, rs, prior_best[ei], end_day, o.trend_days)
        })
        .collect();
    exercises.sort_by_key(|e| std::cmp::Reverse(e.sets));

    let span = if records.is_empty() {
        0.0
    } else {
        let bf = o.from.unwrap_or_else(|| rec(records[0]).date);
        let bt = o.to.unwrap_or_else(|| rec(records[records.len() - 1]).date);
        let zone = data.zone();
        f64::from(zone.day(bt) - zone.day(bf) + 1).max(1.0)
    };
    let gaps: Vec<f64> = days.windows(2).map(|w| f64::from(w[1].0 - w[0].0)).collect();

    let mut slots = [[0u32; 24]; 7];
    for s in &ss {
        let r = rec(records[s.from as usize]);
        slots[time::weekday(r.day) as usize][r.hour as usize] += 1;
    }

    let mut rep_zones = [("1–5 reps", 0), ("6–12 reps", 0), ("13–20 reps", 0), ("21+ reps", 0)];
    let mut high_reps = 0;
    let mut notes = 0;
    for &i in &records {
        let r = rec(i);
        let z = match r.reps {
            0..=5 => 0,
            6..=12 => 1,
            13..=20 => 2,
            _ => 3,
        };
        rep_zones[z].1 += 1;
        high_reps += usize::from(r.reps > 12);
        notes += usize::from(r.note != 0);
    }
    let quality = Quality { missing_bodyweight: exercises.iter().map(|e| e.missing_bodyweight).sum(), high_reps, notes };

    let with_bw: Vec<u32> = records.iter().copied().filter(|&i| rec(i).bodyweight_kg > 0.0).collect();
    let body_days: Vec<(i32, f64)> = runs(&with_bw, |i| rec(i).day)
        .into_iter()
        .map(|(d, range)| {
            let v: Vec<f64> = with_bw[range].iter().map(|&i| rec(i).bodyweight_kg).collect();
            (d, median(&v).unwrap_or(0.0))
        })
        .collect();

    // Activité : la journée est rattachée à midi UTC, comme la version Electron.
    let activity: Vec<u32> = data
        .daily_activity
        .iter()
        .enumerate()
        .filter(|(_, a)| {
            let noon = i64::from(a.day) * DAY_MS + DAY_MS / 2;
            o.from.is_none_or(|f| noon >= f) && o.to.is_none_or(|t| noon <= t)
        })
        .map(|(i, _)| i as u32)
        .collect();
    let pairs: Vec<(f64, f64)> = activity
        .iter()
        .filter_map(|&i| {
            let a = &data.daily_activity[i as usize];
            let n = days.binary_search_by_key(&a.day, |d| d.0).ok()?;
            Some((a.steps, f64::from(days[n].1)))
        })
        .collect();

    let volume = sum(exercises.iter().map(|e| e.volume));
    let mut prs: Vec<Pr> = exercises.iter().flat_map(|e| e.prs.iter().copied()).collect();
    prs.sort_by_key(|p| std::cmp::Reverse(rec(p.record).date));

    Analysis {
        trend_days: o.trend_days,
        sets: records.len(),
        training_days: days.len(),
        frequency: if span > 0.0 { (days.len() as f64 / span) * 7.0 } else { 0.0 },
        span,
        volume,
        reps: records.iter().map(|&i| u64::from(rec(i).reps)).sum(),
        median_gap: median(&gaps),
        max_gap: gaps.iter().copied().reduce(f64::max),
        activity_correlation: correlation(&pairs),
        records,
        sessions: ss,
        days,
        weekly,
        muscles,
        exercises,
        slots,
        rep_zones,
        quality,
        body_days,
        activity,
        prs,
    }
}

fn exercise_stat(data: &Dataset, e: &Exercise, ei: u32, rs: Vec<u32>, prior: f64, end_day: i32, window: i32) -> ExerciseStat {
    let rec = |i: u32| &data.records[i as usize];
    let daily: Vec<DailyStat> = runs(&rs, |i| rec(i).day)
        .into_iter()
        .map(|(day, range)| {
            let g = &rs[range];
            DailyStat {
                day,
                date: rec(g[0]).date,
                sets: g.len(),
                volume: sum(g.iter().map(|&i| load_for(e, rec(i)).unwrap_or(0.0) * f64::from(rec(i).reps))),
                best: g.iter().map(|&i| e1rm(e, rec(i)).unwrap_or(0.0)).fold(0.0, f64::max),
                weight: g.iter().map(|&i| rec(i).weight).fold(f64::NEG_INFINITY, f64::max),
                reps: g.iter().map(|&i| u64::from(rec(i).reps)).sum(),
            }
        })
        .collect();
    let valid: Vec<&DailyStat> = daily.iter().filter(|d| d.best > 0.0).collect();
    let trend = regression(&valid.iter().map(|d| (d.date as f64, d.best)).collect::<Vec<_>>());
    // Évolution récente : moyenne des meilleurs 1RM journaliers sur les `window` derniers jours de
    // calendrier, comparée aux `window` jours précédents. Il faut au moins un jour dans chaque bloc.
    let window = window.max(1);
    let block = |from: i32, to: i32| -> Vec<f64> { valid.iter().filter(|d| d.day > from && d.day <= to).map(|d| d.best).collect() };
    let recent = block(end_day - window, end_day);
    let previous = block(end_day - 2 * window, end_day - window);
    let change = match (mean(&recent), mean(&previous)) {
        (Some(r), Some(p)) => pct(r, p),
        _ => None,
    };
    let mut rep_bests: Vec<(u16, f64)> = Vec::new();
    for &i in &rs {
        let r = rec(i);
        match rep_bests.iter_mut().find(|x| x.0 == r.reps) {
            Some(x) => x.1 = x.1.max(r.weight),
            None => rep_bests.push((r.reps, r.weight)),
        }
    }
    rep_bests.sort_by_key(|x| x.0);
    let mut best = prior;
    let mut period_best = 0.0f64;
    let mut prs = Vec::new();
    for &i in &rs {
        let v = e1rm(e, rec(i));
        period_best = period_best.max(v.unwrap_or(0.0));
        if let Some(v) = v
            && v > best
        {
            if best > 0.0 {
                prs.push(Pr { record: i, ex: ei, performance: v, improvement: v - best });
            }
            best = v;
        }
    }
    ExerciseStat {
        ex: ei,
        trend,
        change,
        rep_bests,
        prs,
        best: if period_best != 0.0 { Some(period_best) } else { None },
        sets: rs.len(),
        volume: sum(daily.iter().map(|d| d.volume)),
        last: rs.last().map(|&i| rec(i).date),
        missing_bodyweight: if e.is_bodyweight { rs.iter().filter(|&&i| rec(i).bodyweight_kg == 0.0).count() } else { 0 },
        daily,
        records: rs,
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Factor {
    pub day: i32,
    pub date: i64,
    pub best: Option<f64>,
    pub sets: usize,
    pub bodyweight: Option<f64>,
    pub gap: Option<f64>,
    pub previous7_sets: usize,
    pub relative: Option<f64>,
    pub change: Option<f64>,
}

/// Facteurs quotidiens associés aux performances d'un exercice (laboratoire).
pub fn performance_factors(data: &Dataset, ex: u32, records: &[u32]) -> Vec<Factor> {
    let e = &data.exercises[ex as usize];
    let rs: Vec<u32> = records.iter().copied().filter(|&i| data.records[i as usize].ex == ex).collect();
    let rec = |i: u32| &data.records[i as usize];
    // (jour, première date, meilleur 1RM, séries, poids du corps médian)
    type Day = (i32, i64, Option<f64>, usize, Option<f64>);
    let days: Vec<Day> = runs(&rs, |i| rec(i).day)
        .into_iter()
        .map(|(day, range)| {
            let g = &rs[range];
            let best = g.iter().filter_map(|&i| e1rm(e, rec(i))).filter(|v| *v > 0.0).reduce(f64::max);
            let bw: Vec<f64> = g.iter().map(|&i| rec(i).bodyweight_kg).filter(|b| *b > 0.0).collect();
            (day, rec(g[0]).date, best, g.len(), median(&bw))
        })
        .collect();
    let mut out = Vec::with_capacity(days.len());
    let mut window_start = 0;
    let mut window_sets = 0usize;
    for (i, d) in days.iter().enumerate() {
        // Jours antérieurs dans les 7 jours précédents (fenêtre glissante).
        while window_start < i && d.0 - days[window_start].0 > 7 {
            window_sets -= days[window_start].3;
            window_start += 1;
        }
        let prior = i.checked_sub(1).map(|p| &days[p]);
        out.push(Factor {
            day: d.0,
            date: d.1,
            best: d.2,
            sets: d.3,
            bodyweight: d.4,
            gap: prior.map(|p| f64::from(d.0 - p.0)),
            previous7_sets: window_sets,
            relative: match (d.4, d.2) {
                (Some(bw), Some(best)) if bw != 0.0 && best != 0.0 => Some(best / bw),
                _ => None,
            },
            change: match (prior.and_then(|p| p.2), d.2) {
                (Some(pb), Some(b)) if pb != 0.0 && b != 0.0 => pct(b, pb),
                _ => None,
            },
        });
        window_sets += d.3;
    }
    out
}

#[derive(Clone, Debug, PartialEq)]
pub struct Retention {
    pub date: i64,
    pub first: f64,
    pub last: f64,
    pub reps: u16,
    pub change: Option<f64>,
    pub sets: usize,
}

/// Première et dernière série d'une séance à répétitions identiques.
pub fn session_retention(data: &Dataset, ex: u32, records: &[u32], gap_minutes: i64) -> Vec<Retention> {
    let e = &data.exercises[ex as usize];
    let rs: Vec<u32> = records.iter().copied().filter(|&i| data.records[i as usize].ex == ex).collect();
    sessions(data, &rs, gap_minutes)
        .into_iter()
        .filter_map(|s| {
            if s.len() < 2 {
                return None;
            }
            let first = &data.records[rs[s.from as usize] as usize];
            let last = &data.records[rs[s.to as usize - 1] as usize];
            let a = load_for(e, first)?;
            let b = load_for(e, last)?;
            if first.reps != last.reps || a == 0.0 {
                return None;
            }
            Some(Retention { date: s.start, first: a, last: b, reps: first.reps, change: pct(b, a), sets: s.len() })
        })
        .collect()
}

#[derive(Clone, Debug, PartialEq)]
pub struct GoalProgress {
    pub goal: usize,
    pub exercise: Option<u32>,
    pub progress: Option<f64>,
    pub best: f64,
    pub achieved: bool,
    pub label: String,
}

/// Progression d'un objectif sur l'historique complet, à partir des séries réelles.
pub fn goal_progress(data: &Dataset, goal: usize) -> GoalProgress {
    let g = &data.goals[goal].parsed;
    let none = |label: &str| GoalProgress { goal, exercise: None, progress: None, best: 0.0, achieved: false, label: label.to_owned() };
    let Some(ex) = g.linked_exercise_id.and_then(|id| data.exercises.iter().position(|e| e.id as f64 == id)) else {
        return none("Objectif sans exercice lié");
    };
    let (tw, tr) = (g.target_weight, g.target_reps);
    if !tw.is_finite() || tw <= 0.0 || !(tr.is_finite() && tr.fract() == 0.0) || tr < 1.0 {
        return none("Cible non calculable");
    }
    let mut best: Option<f64> = None;
    let mut achieved = false;
    for r in data.records.iter().filter(|r| r.ex as usize == ex) {
        let reps = f64::from(r.reps);
        let eligible = if g.exact_match { reps == tr } else { reps >= tr };
        if eligible {
            best = Some(best.map_or(r.weight, |b| b.max(r.weight)));
            achieved |= if g.exact_match { r.weight == tw } else { r.weight >= tw };
        }
    }
    let best = best.unwrap_or(0.0);
    GoalProgress {
        goal,
        exercise: Some(ex as u32),
        progress: Some(((best / tw) * 100.0).clamp(0.0, 100.0)),
        best,
        achieved,
        label: format!(
            "{} / {} kg × {}{}",
            crate::format::js_number(best),
            crate::format::js_number(tw),
            crate::format::js_number(tr),
            if g.exact_match { " (exact)" } else { "+" }
        ),
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum InsightKind {
    Good,
    Attention,
    Info,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Insight {
    pub kind: InsightKind,
    pub title: String,
    pub text: String,
}

/// Observations descriptives calculées sur la période.
pub fn insights(data: &Dataset, a: &Analysis) -> Vec<Insight> {
    use crate::format::fixed1;
    if a.sets == 0 {
        return vec![Insight {
            kind: InsightKind::Info,
            title: "Aucune série sur cette période".into(),
            text: "Élargis la période ou importe ton historique Track.".into(),
        }];
    }
    let name = |e: &ExerciseStat| data.exercises[e.ex as usize].name.to_string();
    let mut out = Vec::new();
    let mut rising: Vec<&ExerciseStat> = a.exercises.iter().filter(|e| e.change.is_some_and(|c| c > 2.0)).collect();
    rising.sort_by(|x, y| y.change.unwrap().total_cmp(&x.change.unwrap()));
    let mut falling: Vec<&ExerciseStat> = a.exercises.iter().filter(|e| e.change.is_some_and(|c| c < -2.0)).collect();
    falling.sort_by(|x, y| x.change.unwrap().total_cmp(&y.change.unwrap()));
    if let Some(e) = rising.first() {
        out.push(Insight {
            kind: InsightKind::Good,
            title: format!("{} en progression", name(e)),
            text: format!(
                "+{} % de 1RM estimé moyen sur les {w} derniers jours, comparés aux {w} jours précédents.",
                fixed1(e.change.unwrap()),
                w = a.trend_days
            ),
        });
    }
    if let Some(e) = falling.first() {
        out.push(Insight {
            kind: InsightKind::Attention,
            title: format!("{} : baisse observée", name(e)),
            text: format!(
                "{} % entre les deux blocs de {} jours. Vérifie les charges, répétitions et notes avant de conclure à une fatigue.",
                fixed1(e.change.unwrap()),
                a.trend_days
            ),
        });
    }
    if let Some(e) = a.exercises.iter().find(|e| e.change.is_some_and(|c| c.abs() <= 2.0)) {
        out.push(Insight {
            kind: InsightKind::Info,
            title: format!("{} : performance stable", name(e)),
            text: format!(
                "Variation de moins de 2 % entre les deux blocs de {} jours. Le volume et les répétitions peuvent évoluer malgré un 1RM stable.",
                a.trend_days
            ),
        });
    }
    if a.muscles.len() > 1 {
        let m = &a.muscles[0];
        let share = (m.sets as f64 / a.sets as f64) * 100.0;
        out.push(Insight {
            kind: InsightKind::Info,
            title: format!("{} concentre {} % des séries", m.name, js_round(share)),
            text:
                "Répartition selon la catégorie Track de chaque exercice. Les muscles secondaires et la proximité de l’échec ne sont pas renseignés."
                    .into(),
        });
    }
    if a.quality.missing_bodyweight > 0 {
        out.push(Insight {
            kind: InsightKind::Attention,
            title: "Poids du corps manquant".into(),
            text: format!(
                "{} série(s) sans poids du corps historique : tonnage et 1RM exclus pour ces séries. Le poids actuel n’est pas utilisé rétroactivement.",
                a.quality.missing_bodyweight
            ),
        });
    }
    out.push(Insight {
        kind: InsightKind::Info,
        title: format!("{} jours d’entraînement par semaine", fixed1(a.frequency)),
        text: format!(
            "{} jours actifs sur {} jours observés. Les jours sans saisie ne prouvent pas une absence d’activité.",
            a.training_days,
            a.span.ceil()
        ),
    });
    out
}

/// `Math.round` (arrondi vers +∞ à égalité).
pub fn js_round(x: f64) -> f64 {
    let f = x.floor();
    if x - f >= 0.5 { f + 1.0 } else { f }
}
