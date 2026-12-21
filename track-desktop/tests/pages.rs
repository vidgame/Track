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
        for page in [PageId::Overview, PageId::Volume, PageId::Sessions] {
            state.page = page;
            // Toutes les courbes hebdomadaires de la page (Volume : tonnage et séries).
            let built = build(&data, &mut cache, &mut state);
            let weekly: Vec<&LineChart> = items(&built)
                .into_iter()
                .filter_map(|i| if let Item::Line(l) = i { Some(&**l) } else { None })
                .filter(|l| l.label == PointLabel::Week)
                .collect();
            assert_eq!(weekly.len(), if page == PageId::Volume { 2 } else { 1 }, "{}", page.key());
            for chart in weekly {
                assert_eq!(chart.partial_last, partial, "{} ({}) jusqu'au jour {to}", page.key(), chart.unit);
                let last = chart.points.last().unwrap();
                assert_eq!(chart.tooltip(last).contains("semaine incomplète"), partial);
                assert!(!chart.tooltip(&chart.points[0]).contains("semaine incomplète"));
            }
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

/// Graphiques d'une page : tous les éléments des cartes.
fn items(p: &Page) -> Vec<&Item> {
    p.blocks
        .iter()
        .flat_map(|b| match b {
            Block::Grid(_, cards) => cards.iter().flat_map(|c| &c.body).collect::<Vec<_>>(),
            Block::Card(c) => c.body.iter().collect(),
            _ => Vec::new(),
        })
        .collect()
}

#[test]
fn every_chart_has_a_spoken_summary() {
    let data = demo_data();
    let mut cache = AnalysisCache::default();
    let mut state = ViewState::default();
    state.set_dates(Some(&data), time::now_ms());
    let mut seen = [0usize; 4];
    for page in PageId::NAV {
        state.page = page;
        let p = build(&data, &mut cache, &mut state);
        for item in items(&p) {
            let (kind, summary) = match item {
                Item::Line(l) => (0, l.summary()),
                Item::Scatter(s) => (1, s.summary()),
                Item::Calendar(c) => (2, c.summary()),
                Item::Heat(h) => (3, heat_summary(h)),
                _ => continue,
            };
            seen[kind] += 1;
            assert!(summary.len() > 30, "{}: résumé trop court « {summary} »", page.key());
            for bad in ["NaN", "inf", "null"] {
                assert!(!summary.contains(bad), "{}: « {summary} »", page.key());
            }
        }
    }
    assert!(seen.iter().all(|&n| n > 0), "chaque sorte de graphique est vérifiée : {seen:?}");

    // Le résumé d'une courbe dit ses bornes et son dernier point, comme l'infobulle.
    state.page = PageId::Overview;
    let chart = first_line(&build(&data, &mut cache, &mut state));
    let summary = chart.summary();
    assert!(summary.starts_with(&format!("Courbe, {} semaines du ", chart.points.len())), "{summary}");
    assert!(summary.to_lowercase().ends_with(&chart.tooltip(chart.points.last().unwrap()).to_lowercase()), "{summary}");
    let empty = LineChart { points: Vec::new(), ..chart };
    assert_eq!(empty.summary(), "Courbe sans données");
    let mut slots = [[0u32; 24]; 7];
    assert!(heat_summary(&slots).ends_with("aucune séance"));
    slots[2][18] = 5;
    slots[0][7] = 5;
    // À égalité, le premier créneau de la semaine.
    assert!(heat_summary(&slots).contains("le lundi à 7 h (5 séances estimées)"), "{}", heat_summary(&slots));
}

#[test]
fn a_single_day_chart_shows_its_date_once() {
    let day = 20_443; // 21 déc. 2025
    let x = day as f64 * 86_400_000.0 + 43_200_000.0;
    let Item::Line(one) = line_chart(vec![Point { x, y: 500.0, day }], &time::Zone::utc(), 0, "kg", 200.0, true, PointLabel::Short) else {
        panic!("courbe attendue")
    };
    let labels: Vec<&str> = one.x_ticks.iter().map(|t| t.1.as_str()).collect();
    assert_eq!(labels.iter().filter(|l| !l.is_empty()).count(), 1, "{labels:?}");
    assert!(one.xmin < x && x < one.xmax && ((x - one.xmin) - (one.xmax - x)).abs() < 1.0, "le point est au milieu");
    // Deux jours : pas deux fois la même date sous l'axe.
    let two = vec![Point { x, y: 1.0, day }, Point { x: x + 86_400_000.0, y: 2.0, day: day + 1 }];
    let Item::Line(two) = line_chart(two, &time::Zone::utc(), 0, "kg", 200.0, true, PointLabel::Short) else { panic!("courbe attendue") };
    let labels: Vec<&str> = two.x_ticks.iter().map(|t| t.1.as_str()).filter(|l| !l.is_empty()).collect();
    let mut unique = labels.clone();
    unique.dedup();
    assert_eq!(labels, unique);
}

#[test]
fn an_empty_period_explains_itself_and_offers_the_whole_history() {
    let now = time::now_ms();
    let day = 86_400_000;
    let records: Vec<_> =
        (0..5).map(|i| serde_json::json!({ "id": i + 1, "exerciseId": 1, "date": now - 400 * day + i * day, "weight": 80 + i, "reps": 5 })).collect();
    let raw =
        serde_json::json!({ "exercises": [{ "id": 1, "name": "Squat", "category": "Jambes" }], "records": records, "timezone": "Europe/Brussels" });
    let data = track_desktop::data::normalize(&track_desktop::raw::RawExport::from_value(&raw)).unwrap();
    let mut cache = AnalysisCache::default();
    let mut state = ViewState::default();
    state.set_dates(Some(&data), now);
    for page in [PageId::Overview, PageId::Records, PageId::Exercises] {
        state.page = page;
        let p = build(&data, &mut cache, &mut state);
        let Some(Block::Control(Control::EmptyPeriod { text })) = p.blocks.first() else { panic!("{page:?} : pas d'explication") };
        assert!(text.starts_with("Aucune série du ") && text.contains("Ta dernière série date du "), "{text}");
        assert!(page_text(&p).contains(text.as_str()));
    }
    // Pas de message là où les dates du filtre ne s'appliquent pas, ni une fois tout affiché.
    state.page = PageId::Goals;
    assert!(!matches!(build(&data, &mut cache, &mut state).blocks.first(), Some(Block::Control(Control::EmptyPeriod { .. }))));
    state.page = PageId::Overview;
    state.period = Period::All;
    state.set_dates(Some(&data), now);
    assert!(!matches!(build(&data, &mut cache, &mut state).blocks.first(), Some(Block::Control(Control::EmptyPeriod { .. }))));
    // La démonstration, elle, a des séries dans la période : aucun message.
    let demo = demo_data();
    let mut cache = AnalysisCache::default();
    let mut state = ViewState::default();
    state.set_dates(Some(&demo), now);
    assert!(!matches!(build(&demo, &mut cache, &mut state).blocks.first(), Some(Block::Control(Control::EmptyPeriod { .. }))));
}

#[test]
fn back_and_forward_walk_the_pages_visited() {
    let at = |page, exercise| Place { page, exercise };
    let mut h = History::default();
    h.visit(at(PageId::Overview, None));
    assert!(!h.can_go_back());
    h.visit(at(PageId::Records, None));
    // A set's exercise opened from the journal; the page first shows no exercise, then the one asked for.
    h.visit(at(PageId::Exercises, None));
    h.visit(at(PageId::Exercises, Some(3)));
    h.visit(at(PageId::Exercises, Some(5)));
    assert_eq!(h.back(), Some(at(PageId::Exercises, Some(3))));
    assert_eq!(h.back(), Some(at(PageId::Records, None)));
    assert!(h.can_go_forward());
    // The app shows what back() returned: no new visit, the way forward is kept.
    h.visit(at(PageId::Records, None));
    assert_eq!(h.forward(), Some(at(PageId::Exercises, Some(3))));
    assert_eq!(h.back(), Some(at(PageId::Records, None)));
    assert_eq!(h.back(), Some(at(PageId::Overview, None)));
    assert_eq!(h.back(), None);
    // A new page from there forgets the way forward, as in a browser.
    h.visit(at(PageId::Goals, None));
    assert!(!h.can_go_forward());
    assert_eq!(h.back(), Some(at(PageId::Overview, None)));
    h.clear();
    assert!(!h.can_go_back() && !h.can_go_forward());
}
