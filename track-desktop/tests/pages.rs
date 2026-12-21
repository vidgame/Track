//! Pages construites sur la démonstration (équivalent de `runSmokeTest` de la version Electron).

use track_desktop::demo::demo_data;
use track_desktop::page::*;
use track_desktop::time;

fn build(data: &track_desktop::data::Dataset, cache: &mut AnalysisCache, state: &mut ViewState) -> Page {
    Builder { data, data_id: 1, source: SourceInfo { name: "Démonstration · données fictives", encrypted: true }, cache }.build(state)
}

#[test]
fn every_page_has_content() {
    let data = demo_data();
    let mut cache = AnalysisCache::default();
    let mut state = ViewState::default();
    state.set_dates(Some(&data), time::now_ms());
    for page in PageId::NAV {
        state.page = page;
        let p = build(&data, &mut cache, &mut state);
        let text = page_text(&p);
        assert!(text.len() >= 100, "{}: contenu manquant ({} caractères)", page.key(), text.len());
        for token in text.split(|c: char| c.is_whitespace() || c == '(' || c == ')') {
            let t = token.trim_start_matches(['-', '+']);
            assert!(!["NaN", "undefined", "inf", "null", "Infinity"].contains(&t), "{}: valeur invalide « {token} »\n{text}", page.key());
        }
    }
    for period in [Period::Days28, Period::Days180, Period::All] {
        state.period = period;
        state.set_dates(Some(&data), time::now_ms());
        state.page = PageId::Overview;
        assert!(page_text(&build(&data, &mut cache, &mut state)).contains("Le travail s’accumule"));
    }
}

#[test]
fn exercise_metric_and_journal_search() {
    let data = demo_data();
    let mut cache = AnalysisCache::default();
    let mut state = ViewState::default();
    state.set_dates(Some(&data), time::now_ms());
    state.page = PageId::Exercises;
    state.exercise = Some(3);
    state.metric = ChartMetric::Volume;
    let p = build(&data, &mut cache, &mut state);
    assert_eq!(state.exercise, Some(3));
    let chart = p.blocks.iter().find_map(|b| match b {
        Block::Card(c) => c.body.iter().find_map(|i| if let Item::Line(l) = i { Some(l.clone()) } else { None }),
        _ => None,
    });
    let chart = chart.expect("graphique de l'exercice");
    assert_eq!(chart.unit, "kg");
    assert_eq!(chart.ymin, 0.0);

    state.page = PageId::Records;
    state.record_query = "technique".into();
    let text = page_text(&build(&data, &mut cache, &mut state));
    assert!(text.contains("technique"), "recherche dans le journal échouée");
    assert!(text.contains("séries · page 1 / "));
    state.only_favorites = true;
    let _ = build(&data, &mut cache, &mut state);
    state.record_page = 999;
    let _ = build(&data, &mut cache, &mut state);
    assert!(state.record_page < 999);
}

#[test]
fn compare_defaults_and_cache() {
    let data = demo_data();
    let mut cache = AnalysisCache::default();
    let mut state = ViewState::default();
    state.set_dates(Some(&data), time::now_ms());
    state.page = PageId::Compare;
    let p = build(&data, &mut cache, &mut state);
    assert_eq!(state.compare_b, Some(state.to - 27));
    assert_eq!(state.compare_a, Some(state.to - 55));
    assert!(page_text(&p).contains("ÉVOLUTION B / A"));
    // Même filtre : même analyse partagée.
    let a1 = cache.get(&data, 1, &state, state.from, state.to);
    let a2 = cache.get(&data, 1, &state, state.from, state.to);
    assert!(std::sync::Arc::ptr_eq(&a1, &a2));
}

fn first_line(p: &Page) -> LineChart {
    p.blocks
        .iter()
        .find_map(|b| match b {
            Block::Grid(_, cards) => cards.iter().flat_map(|c| &c.body).find_map(|i| if let Item::Line(l) = i { Some((**l).clone()) } else { None }),
            Block::Card(c) => c.body.iter().find_map(|i| if let Item::Line(l) = i { Some((**l).clone()) } else { None }),
            _ => None,
        })
        .expect("courbe")
}

#[test]
fn unfinished_last_week_is_marked() {
    let data = demo_data();
    let mut cache = AnalysisCache::default();
    let mut state = ViewState::default();
    state.set_dates(Some(&data), time::now_ms());
    let monday = time::week_start(state.to) - 7;
    for (to, partial) in [(monday + 2, true), (monday + 6, false)] {
        state.period = Period::Custom;
        state.from = to - 83;
        state.to = to;
        for page in [PageId::Overview, PageId::Volume] {
            state.page = page;
            let chart = first_line(&build(&data, &mut cache, &mut state));
            assert_eq!(chart.partial_last, partial, "{} jusqu'au jour {to}", page.key());
            let last = chart.points.last().unwrap();
            assert_eq!(chart.tooltip(last).contains("semaine incomplète"), partial);
            assert!(!chart.tooltip(&chart.points[0]).contains("semaine incomplète"));
        }
    }
}

#[test]
fn custom_period_is_kept() {
    let data = demo_data();
    let mut state = ViewState { period: Period::Custom, from: 100, to: 200, ..Default::default() };
    state.set_dates(Some(&data), time::now_ms());
    assert_eq!((state.from, state.to), (100, 200));
    state.period = Period::All;
    state.set_dates(Some(&data), time::now_ms());
    assert_eq!(state.from, data.records[0].day);
}

#[test]
fn every_page_renders_to_pdf() {
    let data = demo_data();
    let mut cache = AnalysisCache::default();
    let mut state = ViewState::default();
    state.set_dates(Some(&data), time::now_ms());
    let out = std::env::var_os("TRACK_PDF_DIR").map(std::path::PathBuf::from);
    for page in PageId::NAV {
        state.page = page;
        let p = build(&data, &mut cache, &mut state);
        let report = track_desktop::pdf::Report { page: p, notices: vec!["Avertissement de test.".into()], footer: "Europe/Brussels".into() };
        let bytes = track_desktop::pdf::render(&report).unwrap();
        assert!(bytes.starts_with(b"%PDF-1.7"), "{}", page.key());
        assert!(bytes.ends_with(b"%%EOF\n") || bytes.ends_with(b"%%EOF"), "{}", page.key());
        if let Some(dir) = &out {
            std::fs::write(dir.join(format!("{}.pdf", page.key())), bytes).unwrap();
        }
    }
}
