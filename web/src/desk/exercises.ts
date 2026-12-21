// Exercises: the list on one side, the chosen exercise on the other (one after the other on a tablet held upright).
// Every set of the history shows at once, day by day in a table; a click on one opens its actions.
import { CATEGORIES, catalogSearchKey } from "../domain/catalog.ts";
import { progressionLabelIndices, relativeTime } from "../domain/chart.ts";
import { effortLabel } from "../domain/effort.ts";
import { CHART_RANGES, buildDashboardExerciseRows, chartRangeForHistory, dayKey, estimateSmoothedExerciseProgressPercent, getRangeStart, groupWorkoutHistoryByDay, type ChartRange } from "../domain/history.ts";
import { groupBy, type Exercise, type WorkoutRecord } from "../domain/model.ts";
import { setVolume } from "../domain/stats.ts";
import { calculatePerformance, estimatedWeightForReps } from "../domain/workout.ts";
import * as store from "../store.ts";
import { analysisDialog } from "../ui/analysis.ts";
import { mountPlot } from "../ui/chart.ts";
import { confirmDialog, exerciseDialog, recordActionDialog, recordDialog } from "../ui/dialogs.ts";
import { $, esc, icon, num } from "../ui/dom.ts";
import { medals, weightLabel } from "../ui/exercise.ts";
import { methodsDialog } from "../ui/records.ts";
import { dot } from "./dashboard.ts";
import { emptyPanel, pageHead, segmented, strip, trend } from "./shell.ts";

const SORTS = [["recent", "Récents"], ["name", "Nom"], ["trend", "Progression"]] as const;
const DAYS_SHOWN = 20;
/** The list keeps its search, order and position from one exercise to the next. */
const list = { query: "", category: "", sort: "recent" as typeof SORTS[number][0], scroll: 0 };
let view = { exercise: 0, mode: "progression", range: null as ChartRange | null, basis: "max", all: false };

const dayMonth = new Intl.DateTimeFormat("fr-FR", { day: "2-digit", month: "2-digit" });
const dayLabel = new Intl.DateTimeFormat("fr-FR", { weekday: "short", day: "numeric", month: "short", year: "numeric" });

/** "75 kg × 9"; the added load alone for a bodyweight exercise ("+15 kg × 10", "PDC × 10"). */
const setLabel = (e: Exercise, r: WorkoutRecord) => `${loadLabel(e, r)} × ${r.reps}`;
export const loadLabel = (e: Exercise, r: WorkoutRecord) =>
  !e.isBodyweight ? `${num(r.weight)} kg` : r.weight ? `${r.weight > 0 ? "+" : "−"}${num(Math.abs(r.weight))} kg` : "PDC";

export function exercisesView(main: HTMLElement, id: number | null): () => void {
  const { exercises, records } = store.data();
  const add = `<button class="d-btn${exercises.length ? "" : " primary"}" data-add-exercise>${icon("plus")} Ajouter un exercice</button>`;
  const onAdd = () => exerciseDialog(undefined, created => { location.hash = `#e/${created.id}`; });
  if (!exercises.length) {
    main.innerHTML = `${pageHead("Exercices")}<section class="d-panel">${emptyPanel("Aucun exercice", "Ajoute un exercice pour noter tes séries et suivre ta progression.", add)}</section>`;
    $("[data-add-exercise]", main).addEventListener("click", onAdd);
    return () => {};
  }
  const byExercise = groupBy(records, r => r.exerciseId);
  const rows = buildDashboardExerciseRows(exercises, records)
    .map(r => ({ ...r, percent: estimateSmoothedExerciseProgressPercent(r.exercise, byExercise.get(r.exercise.id) ?? []) }));
  // Without a choice, the exercise trained last is shown beside the list (on a narrow screen, the list alone).
  const exercise = id == null ? rows[0].exercise : exercises.find(e => e.id === id);
  main.classList.add("d-split");
  main.classList.toggle("chosen", id != null);
  main.innerHTML = `
    <section class="d-list" aria-label="Liste des exercices">
      <div class="d-list-only">${pageHead("Exercices", `${exercises.length} exercice${exercises.length > 1 ? "s" : ""}`, `<button class="d-btn primary" data-add-exercise>${icon("plus")} Ajouter un exercice</button>`)}</div>
      <div class="d-list-head"><h2>Exercices<small>${exercises.length}</small></h2><button class="d-btn square" data-add-exercise aria-label="Ajouter un exercice" title="Ajouter un exercice">${icon("plus")}</button></div>
      <label class="d-search">${icon("search")}<input type="search" placeholder="Rechercher" aria-label="Rechercher un exercice" value="${esc(list.query)}"></label>
      <div class="d-selects">
        <select aria-label="Groupe musculaire" data-category><option value="">Tous les groupes</option>${CATEGORIES.map(c => `<option${c.name === list.category ? " selected" : ""}>${esc(c.name)}</option>`).join("")}</select>
        <select aria-label="Trier par" data-sort>${SORTS.map(([key, label]) => `<option value="${key}"${key === list.sort ? " selected" : ""}>${label}</option>`).join("")}</select>
      </div>
      <nav class="d-items" aria-label="Exercices"></nav>
    </section>
    <div class="d-detail"></div>`;

  const items = $(".d-items", main);
  const drawList = () => {
    const q = catalogSearchKey(list.query.trim());
    const shown = rows.filter(r => (!list.category || r.exercise.category === list.category) && (!q || catalogSearchKey(r.exercise.name).includes(q)));
    if (list.sort === "name") shown.sort((a, b) => a.exercise.name.localeCompare(b.exercise.name, "fr"));
    else if (list.sort === "trend") shown.sort((a, b) => (b.percent ?? -Infinity) - (a.percent ?? -Infinity) || 0);
    items.innerHTML = shown.map(({ exercise: e, percent, latestDate }) => `<a href="#e/${e.id}"${e === exercise ? ` aria-current="${id == null ? "true" : "page"}"` : ""}>
      ${dot(e.category)}<span><b>${esc(e.name)}</b><small>${esc(e.category)} · ${Number.isFinite(latestDate) ? esc(relativeTime(latestDate)) : "Aucune série"}</small></span>${trend(percent)}</a>`).join("")
      || `<p class="d-nothing">Aucun exercice trouvé.</p>`;
  };
  drawList();
  items.scrollTop = list.scroll;
  items.addEventListener("scroll", () => { list.scroll = items.scrollTop; }, { passive: true });
  $("input[type=search]", main).addEventListener("input", event => { list.query = (event.target as HTMLInputElement).value; drawList(); });
  main.addEventListener("change", event => {
    const select = event.target as HTMLSelectElement;
    if (select.matches("[data-category]")) { list.category = select.value; drawList(); }
    else if (select.matches("[data-sort]")) { list.sort = select.value as typeof list.sort; drawList(); }
  });
  main.addEventListener("click", event => { if ((event.target as Element).closest("[data-add-exercise]")) onAdd(); });

  const detail = $(".d-detail", main);
  if (!exercise) {
    detail.innerHTML = `${pageHead("Exercice introuvable")}<section class="d-panel">${emptyPanel("Cet exercice n’existe plus", "Il a peut-être été supprimé sur un autre appareil.")}</section>`;
    return () => {};
  }
  return drawDetail(detail, exercise, byExercise.get(exercise.id) ?? []);
}

function drawDetail(root: HTMLElement, exercise: Exercise, own: WorkoutRecord[]): () => void {
  if (view.exercise !== exercise.id) view = { exercise: exercise.id, mode: "progression", range: null, basis: "max", all: false };
  const records = own.toSorted((a, b) => b.date - a.date || b.id - a.id);
  const perf = new Map(records.map(r => [r.id, calculatePerformance(exercise, r)]));
  const perfOf = (r: WorkoutRecord) => perf.get(r.id) ?? 0;
  const strongest = (rs: WorkoutRecord[]) => rs.reduce((b, r) => perfOf(r) > perfOf(b) ? r : b);
  const medalOf = medals(exercise, records), isRecord = (r: WorkoutRecord) => !!medalOf(r)?.text.startsWith("PR");
  const favorites = new Set(store.data().favoriteRecordIds ?? []);
  const days = groupWorkoutHistoryByDay(records);
  const range = chartRangeForHistory(records, view.range), start = getRangeStart(Date.now(), range);
  const inRange = records.filter(r => r.date >= start);
  const points = [...groupBy(inRange, r => dayKey(r.date))].sort((a, b) => a[0].localeCompare(b[0]))
    .map(([day, rs]) => { const record = strongest(rs); return { date: new Date(`${day}T12:00:00`).getTime(), value: perfOf(record), record }; });
  const base = view.basis === "max" ? (inRange.length ? strongest(inRange) : undefined) : inRange[0];
  const reps = base ? Array.from({ length: 20 }, (_, i) => estimatedWeightForReps(perfOf(base), i + 1)) : [];
  const best = records.length ? strongest(records.toReversed()) : undefined; // the first time it was reached, as in the records
  const tool = (attr: string, name: Parameters<typeof icon>[0], label: string) => `<button class="d-btn square quiet" ${attr} aria-label="${label}" title="${label}">${icon(name)}</button>`;

  root.innerHTML = `<a class="d-back" href="#e">${icon("back")} Exercices</a>
    ${pageHead(exercise.name, `${exercise.category}${exercise.isBodyweight ? " · Poids du corps" : ""}`, `
      ${tool("data-analysis", "insights", "Analyser avec une IA")}${tool("data-methods", "info", "Comment Track calcule")}${tool("data-edit", "edit", "Modifier l’exercice")}${tool("data-delete", "trash", "Supprimer l’exercice")}
      <button class="d-btn primary" data-add>${icon("plus")} Nouvelle série</button>`)}
    ${best ? `${strip([
      { label: "Record", value: esc(setLabel(exercise, best)), note: dayLabel.format(best.date) },
      { label: "Meilleure performance", value: `${num(perfOf(best), 1)}<small>kg</small>`, note: "Charge × (1 + reps ÷ 30)" },
      { label: "Progression", value: trend(estimateSmoothedExerciseProgressPercent(exercise, records)), note: "Sur 30 jours" },
      { label: "Séances", value: num(days.length), note: `${num(records.length)} séries, dernière ${relativeTime(records[0].date).toLowerCase()}` },
    ])}
    <section class="d-panel"><div class="d-panel-head"><h2>Évolution</h2>
        ${segmented("Graphique", "data-mode", [["progression", "Progression"], ["repmax", "Rep max"]], view.mode)}
        ${segmented("Période", "data-range", CHART_RANGES.map(r => [r.key, r.key === "ALL" ? "Tout" : r.label] as const), range)}
        ${view.mode === "repmax" ? segmented("Série de référence", "data-basis", [["max", "Record"], ["recent", "Plus récente"]], view.basis) : ""}</div>
      ${points.length ? `<div data-plot></div>` : emptyPanel("Aucune série sur cette période", "Choisis une période plus longue.")}</section>
    <section class="d-panel"><div class="d-panel-head"><h2>Historique</h2></div>
      <table class="d-table d-history"><thead><tr><th>Date</th><th>Séries</th><th class="n extra">Volume</th><th class="n">Performance</th></tr></thead><tbody>
      ${days.slice(0, view.all ? undefined : DAYS_SHOWN).map(d => `<tr><td class="soft">${esc(dayLabel.format(d.records[0].date))}</td><td><div class="d-sets">${d.records.toReversed().map(r => {
        const effort = effortLabel(r);
        return `<button data-record="${r.id}">${esc(setLabel(exercise, r))}${effort ? `<small>${esc(effort)}</small>` : ""}${isRecord(r) ? `<em>Record</em>` : ""}${favorites.has(r.id) ? `<span class="sr-only">Favori</span>${icon("heartOn")}` : ""}${r.note ? `<span class="sr-only">Note</span>${icon("note")}` : ""}</button>`;
      }).join("")}</div></td><td class="n soft extra">${num(Math.round(d.records.reduce((s, r) => s + setVolume(exercise, r), 0)))} kg</td><td class="n">${num(perfOf(strongest(d.records)), 1)} kg</td></tr>`).join("")}
      </tbody></table>
      ${!view.all && days.length > DAYS_SHOWN ? `<button class="d-more" data-all>Afficher les ${num(days.length)} séances</button>` : ""}</section>`
    : `<section class="d-panel">${emptyPanel("Aucune série enregistrée", "Note ta première série pour voir ta progression ici.")}</section>`}`;

  const openRecord = (record: WorkoutRecord | undefined) => record && recordActionDialog(exercise, record, {
    label: `${weightLabel(exercise, record)} x ${record.reps}`,
    personalRecord: isRecord(record) || medalOf(record)?.text === "🏆",
    onEdit: () => recordDialog(exercise, record),
    onDelete: async () => { if (await confirmDialog("Supprimer ce record ?", "Voulez-vous vraiment effacer cette performance ?")) store.deleteRecord(record.id); },
  });
  const host = root.querySelector<HTMLElement>("[data-plot]");
  let stop = () => {};
  if (host && view.mode === "progression") {
    const change = points.at(-1)!.value - points[0].value;
    stop = mountPlot(host, {
      values: points.map(p => p.value),
      labels: new Map(progressionLabelIndices(points.length).map(i => [i, dayMonth.format(points[i].date)])),
      accent: "#06b6d4", seriesLabel: "Performance", footer: "Clique sur un point pour ouvrir la séance",
      header: i => i == null ? `Dernière séance, ${dayMonth.format(points.at(-1)!.date)}` : `Séance du ${dayMonth.format(points[i].date)}`,
      valueLabel: i => `${num(points[i].value, 1)} kg`,
      summary: points.length > 1 ? `${change > 0 ? "+" : ""}${num(change, 1)} kg sur la période` : undefined,
      onSelect: i => { if (i != null) openRecord(points[i].record); },
      testId: "workout-progression-chart",
    });
  } else if (host) stop = mountPlot(host, {
    values: reps, labels: new Map([0, 4, 9, 14, 19].map(i => [i, String(i + 1)])),
    accent: "#06b6d4", seriesLabel: "Poids estimé", footer: "Nombre de répétitions. Clique sur la courbe pour lire une valeur",
    header: i => i == null ? "1 répétition" : `${i + 1} répétition${i ? "s" : ""}`, valueLabel: i => `${num(reps[i], 1)} kg`,
    defaultIndex: 0, testId: "workout-repmax-chart",
  });

  root.addEventListener("click", async event => {
    const button = (event.target as Element).closest<HTMLElement>("button");
    if (!button) return;
    const { mode, range: period, basis, record } = button.dataset, redraw = () => dispatchEvent(new HashChangeEvent("hashchange"));
    if (mode) { view.mode = mode; redraw(); }
    else if (period) { view.range = period as ChartRange; redraw(); }
    else if (basis) { view.basis = basis; redraw(); }
    else if (record) openRecord(records.find(r => r.id === Number(record)));
    else if (button.hasAttribute("data-all")) { view.all = true; redraw(); }
    else if (button.hasAttribute("data-add")) recordDialog(exercise);
    else if (button.hasAttribute("data-edit")) exerciseDialog(exercise);
    else if (button.hasAttribute("data-analysis")) analysisDialog(exercise);
    else if (button.hasAttribute("data-methods")) methodsDialog();
    else if (button.hasAttribute("data-delete") && await confirmDialog("Supprimer l'exercice ?", "Cette action effacera tout l'historique associé.")) {
      await store.deleteExercise(exercise.id);
      location.hash = "#e";
    }
  });
  return () => stop();
}
