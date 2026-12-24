// One exercise (ExerciseDetailScreen.kt): Progression / Rep Max charts, then the history by day with medals.
// A tap on a set (or on a point of the curve) opens its actions, as on the phone.
import type { Exercise, WorkoutRecord } from "../domain/model.ts";
import { effortLabel } from "../domain/effort.ts";
import { progressionLabelIndices, relativeTime } from "../domain/chart.ts";
import { CHART_RANGES, chartRangeForHistory, dayKey, getRangeStart, groupWorkoutHistoryByDay, type ChartRange } from "../domain/history.ts";
import { calculatePerformance, estimatedWeightForReps, formatWeightDisplay } from "../domain/workout.ts";
import * as store from "../store.ts";
import { mountPlot } from "./chart.ts";
import { analysisDialog } from "./analysis.ts";
import { confirmDialog, deleteExerciseDialog, exerciseDialog, infoDialog, recordActionDialog, recordDialog } from "./dialogs.ts";
import { clockTime, esc, icon, num } from "./dom.ts";

type Mode = "progression" | "repmax";
type Basis = "max" | "recent";
/** What the screen remembers while it is redrawn (data change), reset when another exercise is opened. */
let view: { exercise: number; mode: Mode; range: ChartRange | null; basis: Basis; open: Set<string> } =
  { exercise: 0, mode: "progression", range: null, basis: "max", open: new Set() };

/** The phone's label ("PDC 80.0kg + 10.0kg"), with French numbers: "PDC 80 kg + 10 kg". */
export const weightLabel = (e: Exercise, r: WorkoutRecord) =>
  formatWeightDisplay(e, r).replace(/\d+(\.\d+)?kg/g, m => `${num(parseFloat(m))} kg`);

const BLUE = "#06b6d4", GREEN = "#10b981";
const dayMonth = new Intl.DateTimeFormat("fr-FR", { day: "2-digit", month: "2-digit" });
const oneDecimal = (value: number) => value.toLocaleString("fr-FR", { minimumFractionDigits: 1, maximumFractionDigits: 1 });

export interface Medal { text: string; color: string }

/** Medals of the history (ExerciseDetailScreen.kt): 🏆 for the best performance, "PR 🏆" on its first occurrence. */
export function medals(exercise: Exercise, records: WorkoutRecord[]): (r: WorkoutRecord) => Medal | null {
  const perf = new Map(records.map(r => [r.id, Math.fround(calculatePerformance(exercise, r))]));
  const [first, second, third] = [...new Set(perf.values())].sort((a, b) => b - a);
  const oldestFirst = records.filter(r => perf.get(r.id) === first).reduce<WorkoutRecord | undefined>((o, r) => !o || r.date < o.date ? r : o, undefined)?.id;
  return r => {
    const p = perf.get(r.id);
    if (p === first) return r.id === oldestFirst ? { text: "PR 🏆", color: "var(--gold)" } : { text: "🏆", color: "var(--gold)" };
    if (p === second) return { text: "🥈", color: "var(--silver)" };
    if (p === third) return { text: "🥉", color: "var(--bronze)" };
    return null;
  };
}

export function exerciseView(main: HTMLElement, id: number): () => void {
  const s = store.data();
  const exercise = s.exercises.find(e => e.id === id);
  if (!exercise) {
    main.innerHTML = `<header class="top"><a class="icon-btn" href="#" aria-label="Retour">${icon("back")}</a><h1>Exercice introuvable</h1></header>
      <div class="empty"><b>Cet exercice n'existe plus</b>Il a peut-être été supprimé sur un autre appareil.</div>`;
    return () => {};
  }
  if (view.exercise !== id) view = { exercise: id, mode: "progression", range: null, basis: "max", open: new Set() };
  const records = s.records.filter(r => r.exerciseId === id).sort((a, b) => b.date - a.date || b.id - a.id);
  const perf = new Map(records.map(r => [r.id, calculatePerformance(exercise, r)]));
  const perfOf = (r: WorkoutRecord) => perf.get(r.id) ?? 0;
  const medalOf = medals(exercise, records);
  const favorites = new Set(s.favoriteRecordIds ?? []);
  const days = groupWorkoutHistoryByDay(records);
  const range = chartRangeForHistory(records, view.range);
  const start = getRangeStart(Date.now(), range);
  const chartRecords = records.filter(r => r.date >= start);
  // Best set of each day, oldest first: one point per session.
  const byDay = new Map<string, WorkoutRecord>();
  for (const r of chartRecords) {
    const key = dayKey(r.date), best = byDay.get(key);
    if (!best || perfOf(r) > perfOf(best)) byDay.set(key, r);
  }
  const points = [...byDay.entries()].sort((a, b) => a[0].localeCompare(b[0])).map(([day, record]) => ({ date: new Date(`${day}T12:00:00`).getTime(), value: perfOf(record), record }));
  const baseRecord = view.basis === "max"
    ? chartRecords.reduce<WorkoutRecord | undefined>((b, r) => !b || perfOf(r) > perfOf(b) ? r : b, undefined)
    : chartRecords[0];
  const repPoints = baseRecord ? Array.from({ length: 20 }, (_, i) => ({ reps: i + 1, weight: estimatedWeightForReps(perfOf(baseRecord), i + 1) })) : [];
  const chip = (attr: string, value: string, label: string, on: boolean, cls = "") =>
    `<button class="chip ${cls}${on ? " on" : ""}" ${attr}="${value}" aria-pressed="${on}">${esc(label)}</button>`;
  const empty = `<div class="plot-empty"><span>${records.length ? "Aucune série sur cette période" : "Aucune série enregistrée"}</span>
    ${records.length ? `<button class="link" data-range="ALL">Voir tout l'historique</button>` : ""}</div>`;
  const effort = (r: WorkoutRecord) => effortLabel(r) ? `<span class="effort">${esc(effortLabel(r))}</span>` : "";
  const medalHtml = (m: Medal | null) => m ? `<span class="medal-text" style="color:${m.color}">${m.text}</span>` : "";
  const flags = (r: WorkoutRecord) => `${r.note ? `<span class="flag" title="Note">${icon("note")}</span>` : ""}${favorites.has(r.id) ? `<span class="flag fav" title="Favori">${icon("heartOn")}</span>` : ""}`;

  main.innerHTML = `
    <header class="top center">
      <a class="icon-btn ghost" href="#" aria-label="Fermer">${icon("close")}</a>
      <h1>${esc(exercise.name)}</h1>
      <button class="icon-btn ghost accent" data-analysis aria-label="Analyser avec une IA">${icon("insights")}</button>
      <button class="icon-btn ghost accent" data-methods aria-label="Comment Track calcule">${icon("info")}</button>
      <button class="icon-btn ghost accent" data-edit aria-label="Modifier l’exercice">${icon("edit")}</button>
      <button class="icon-btn ghost danger" data-delete aria-label="Supprimer l’exercice">${icon("trash")}</button>
    </header>
    <div class="ex-body"><section class="ex-chart">
    <div class="section-head"><h2>Graphique</h2>
      <div class="chips tight">${chip("data-mode", "progression", "Progression", view.mode === "progression", "mode")}${chip("data-mode", "repmax", "Rep Max", view.mode === "repmax", "mode")}</div></div>
    ${view.mode === "progression"
      ? `<div class="chips range">${CHART_RANGES.map(r => chip("data-range", r.key, r.label, r.key === range, "ghost")).join("")}</div>
         ${points.length ? `<div data-plot="progression"></div>` : empty}`
      : `<div class="chips">${chip("data-basis", "max", "PR", view.basis === "max", "green")}${chip("data-basis", "recent", "plus récent", view.basis === "recent", "green")}</div>
         ${repPoints.length ? `<div data-plot="repmax"></div>` : empty}`}
    </section><section class="ex-history">
    <h2 class="history-title">Historique</h2>
    ${days.length ? days.map((d, index) => {
      const latest = index === 0;
      if (d.records.length === 1) {
        const r = d.records[0];
        return `<button class="log" data-record="${r.id}">
          <span class="log-when${latest ? " latest" : ""}">${esc(relativeTime(r.date))}${flags(r)}</span>
          <span class="log-set"><b>${esc(weightLabel(exercise, r))}</b><span class="x"> x ${r.reps}</span>${effort(r)}${medalHtml(medalOf(r))}</span>
          <span class="log-perf">Performance : ${Math.trunc(perfOf(r))} kg</span>
        </button>`;
      }
      const best = d.records.reduce((b, r) => perfOf(r) > perfOf(b) ? r : b);
      const medal = medalOf(best), open = view.open.has(d.day);
      return `<div class="daycard" style="--accent:${medal?.color ?? "var(--blue)"}">
        <button class="daycard-head" data-day="${d.day}" aria-expanded="${open}">
          <span class="grow">
            <span class="daycard-top"><span class="log-when${latest ? " latest" : ""}">${esc(relativeTime(d.records[0].date))}</span><span class="pill">${d.records.length} séries</span></span>
            <span class="daycard-label">MEILLEURE SÉRIE</span>
            <span class="log-set"><b>${esc(weightLabel(exercise, best))}</b><span class="x"> x ${best.reps}</span>${effort(best)}${medalHtml(medal)}</span>
          </span>
          <span class="expand">${icon("chevron")}</span>
        </button>
        ${open ? d.records.map(r => `<button class="setrow" data-record="${r.id}">
          <span class="grow"><span class="log-when small">${esc(clockTime(r.date))}${flags(r)}</span>
            <span class="log-set"><b>${esc(weightLabel(exercise, r))} x ${r.reps}</b>${effort(r)}${medalHtml(medalOf(r))}</span>
            <span class="log-perf">Performance : ${Math.trunc(perfOf(r))} kg</span></span>${icon("chevron")}</button>`).join("") : ""}
      </div>`;
    }).join("") : `<div class="empty"><b>Aucune série enregistrée</b>Ajoute ta première série avec le bouton +.</div>`}
    </section></div>
    <button class="fab" data-add aria-label="Nouvelle série">${icon("plus")}<span class="fab-label">Nouvelle série</span></button>`;

  const openRecord = (record: WorkoutRecord | undefined) => {
    if (!record) return;
    const medal = medalOf(record);
    recordActionDialog(exercise, record, {
      label: `${weightLabel(exercise, record)} x ${record.reps}`,
      personalRecord: medal?.text.startsWith("PR") || medal?.text === "🏆",
      onEdit: () => recordDialog(exercise, record),
      onDelete: async () => {
        if (await confirmDialog("Supprimer ce record ?", "Voulez-vous vraiment effacer cette performance ?")) store.deleteRecord(record.id);
      },
    });
  };
  const stops: (() => void)[] = [];
  const progressionHost = main.querySelector<HTMLElement>('[data-plot="progression"]');
  if (progressionHost) {
    const change = points.at(-1)!.value - points[0].value;
    const one = (v: number) => num(v, 1);
    stops.push(mountPlot(progressionHost, {
      values: points.map(p => p.value),
      labels: new Map(progressionLabelIndices(points.length).map(i => [i, dayMonth.format(points[i].date)])),
      accent: BLUE,
      seriesLabel: "Performance",
      footer: "Touchez un point pour voir la séance",
      header: selected => selected == null ? `Dernière séance · ${dayMonth.format(points.at(-1)!.date)}` : `Séance du ${dayMonth.format(points[selected].date)}`,
      valueLabel: i => `${one(points[i].value)} kg`,
      summary: points.length > 1 ? `${change > 0 ? "+" : ""}${one(change)} kg sur la période` : undefined,
      onSelect: i => { if (i != null) openRecord(points[i].record); },
      testId: "workout-progression-chart",
    }));
  }
  const repHost = main.querySelector<HTMLElement>('[data-plot="repmax"]');
  if (repHost) stops.push(mountPlot(repHost, {
    values: repPoints.map(p => p.weight),
    labels: new Map([0, 4, 9, 14, 19].filter(i => i < repPoints.length).map(i => [i, String(repPoints[i].reps)])),
    accent: GREEN,
    seriesLabel: "Poids estimé",
    footer: "Répétitions · Touchez la courbe pour explorer",
    header: selected => selected == null ? "1 répétition" : `${repPoints[selected].reps} reps`,
    valueLabel: i => `${oneDecimal(repPoints[i].weight)} kg`,
    defaultIndex: 0,
    testId: "workout-repmax-chart",
  }));

  main.addEventListener("click", async event => {
    const t = event.target as Element;
    const pick = (attr: string) => t.closest<HTMLElement>(`[${attr}]`)?.getAttribute(attr);
    // Redrawn by the router (same route: the scroll position is kept), which also stops this screen's charts.
    // Keyboard focus stays on the control that was used.
    const redraw = (attr: string) => {
      const value = pick(attr);
      dispatchEvent(new HashChangeEvent("hashchange"));
      document.querySelector<HTMLElement>(`main [${attr}="${value}"]`)?.focus();
    };
    if (t.closest("[data-add]")) recordDialog(exercise);
    else if (t.closest("[data-edit]")) exerciseDialog(exercise);
    else if (t.closest("[data-analysis]")) analysisDialog(exercise);
    else if (t.closest("[data-methods]")) infoDialog("Comment Track calcule", [
      "Performance (records, médailles, objectifs, courbe Progression) : formule d'Epley, charge × (1 + répétitions ÷ 30), quel que soit le nombre de répétitions. En mode pro, le RIR ou le RPE noté s'ajoute aux répétitions faites (4 au plus, sans dépasser 12 au total).",
      "Rep Max : poids estimé pour 1 à 20 répétitions à partir de ta meilleure performance (PR) ou de ta série la plus récente sur la période.",
      "1RM estimé (score de progression) : même formule, mais seulement de 1 à 12 répétitions ; en mode pro, le RIR ou le RPE compte de la même façon.",
      "Exercices au poids du corps : charge = poids du corps enregistré dans la série + lest.",
    ]);
    else if (pick("data-mode")) { view.mode = pick("data-mode") as Mode; redraw("data-mode"); }
    else if (pick("data-range")) { view.range = pick("data-range") as ChartRange; redraw("data-range"); }
    else if (pick("data-basis")) { view.basis = pick("data-basis") as Basis; redraw("data-basis"); }
    else if (pick("data-day")) {
      const day = pick("data-day")!;
      if (!view.open.delete(day)) view.open.add(day);
      redraw("data-day");
    } else if (pick("data-record")) openRecord(records.find(r => r.id === Number(pick("data-record"))));
    else if (t.closest("[data-delete]")) {
      if (await deleteExerciseDialog(exercise)) {
        await store.deleteExercise(id);
        location.hash = "#";
      }
    }
  });
  return () => stops.forEach(stop => stop());
}
