// One exercise (ExerciseDetailScreen.kt): best set, performance chart, rep max table, history by day.
import type { Exercise, WorkoutRecord } from "../domain/model.ts";
import { effortLabel } from "../domain/effort.ts";
import { CHART_RANGES, chartRangeForHistory, dayKey, getRangeStart, groupWorkoutHistoryByDay, type ChartRange } from "../domain/history.ts";
import { estimatedOneRepMax } from "../domain/progression.ts";
import { calculatePerformance, estimatedWeightForReps, formatWeightDisplay } from "../domain/workout.ts";
import * as store from "../store.ts";
import { lineChart, type Point } from "./chart.ts";
import { confirmDialog, exerciseDialog, infoDialog, recordDialog } from "./dialogs.ts";
import { $, clockTime, esc, icon, longDay, num, shortDay } from "./dom.ts";

let range: { exercise: number; value: ChartRange | null } = { exercise: 0, value: null };
const openDays = new Set<string>();

/** The phone's label ("PDC 80.0kg + 10.0kg"), with French numbers: "PDC 80 kg + 10 kg". */
export const weightLabel = (e: Exercise, r: WorkoutRecord) =>
  formatWeightDisplay(e, r).replace(/\d+(\.\d+)?kg/g, m => `${num(parseFloat(m))} kg`);

export function exerciseView(main: HTMLElement, id: number) {
  const s = store.data();
  const exercise = s.exercises.find(e => e.id === id);
  if (!exercise) { main.innerHTML = `<header class="top"><a class="icon-btn" href="#" aria-label="Retour">${icon("back")}</a><h1>Exercice introuvable</h1></header>`; return; }
  if (range.exercise !== id) { range = { exercise: id, value: null }; openDays.clear(); }
  const records = s.records.filter(r => r.exerciseId === id);
  const perf = (r: WorkoutRecord) => calculatePerformance(exercise, r);
  const best = records.reduce<WorkoutRecord | undefined>((b, r) => !b || perf(r) > perf(b) ? r : b, undefined);
  const days = groupWorkoutHistoryByDay(records);
  const selected = chartRangeForHistory(records, range.value);
  const start = getRangeStart(Date.now(), selected);
  const daily = new Map<string, Point>();
  for (const r of records) {
    if (r.date < start) continue;
    const key = dayKey(r.date), value = perf(r), point = daily.get(key);
    if (!point || value > point.value) daily.set(key, { date: r.date, value });
  }
  const points = [...daily.values()].sort((a, b) => a.date - b.date);
  const bestE1rm = Math.max(0, ...records.map(r => estimatedOneRepMax(exercise, r) ?? 0));
  const favorites = new Set(s.favoriteRecordIds ?? []);
  const rank = new Map(records.toSorted((a, b) => perf(b) - perf(a)).slice(0, 3).map((r, i) => [r.id, i]));
  const medal = (r: WorkoutRecord) => {
    const i = rank.get(r.id);
    return i == null ? "" : `<span class="medal" style="background:${["var(--gold)", "var(--silver)", "var(--bronze)"][i]}" title="${i + 1}ᵉ meilleure performance">${i + 1}</span>`;
  };
  if (days.length && !openDays.size) openDays.add(days[0].day);

  main.innerHTML = `
    <header class="top">
      <a class="icon-btn" href="#" aria-label="Retour">${icon("back")}</a>
      <h1>${esc(exercise.name)}</h1>
      <button class="icon-btn accent" data-edit aria-label="Modifier l’exercice">${icon("edit")}</button>
      <button class="icon-btn danger" data-delete aria-label="Supprimer l’exercice">${icon("trash")}</button>
    </header>
    <p class="muted" style="margin:0">${esc(exercise.category)}${exercise.isBodyweight ? " · poids du corps" : ""}</p>
    <div class="stat-row" style="margin-top:12px">
      <div class="stat"><small>Meilleure série</small><b>${best ? `${esc(weightLabel(exercise, best))} × ${best.reps}` : "–"}</b></div>
      <div class="stat"><small>Performance</small><b>${best ? `${num(perf(best), 1)} kg` : "–"}</b></div>
      <div class="stat"><small>Séries</small><b>${records.length}</b></div>
    </div>
    <h2>Graphique <button class="icon-btn" data-methods aria-label="Comment Track calcule">${icon("info")}</button></h2>
    <div class="chips">${CHART_RANGES.map(r => `<button class="chip${r.key === selected ? " on" : ""}" data-range="${r.key}">${r.label}</button>`).join("")}</div>
    <div class="card chart">${lineChart(points)}</div>
    ${bestE1rm > 0 ? `<details class="card"><summary><b>Rep Max</b> <small class="muted">· 1RM estimé ${num(bestE1rm, 1)} kg</small></summary>
      <table class="repmax">${[1, 2, 3, 4, 5, 6, 8, 10, 12].map(n => `<tr><td>${n} rép.</td><td>${num(estimatedWeightForReps(bestE1rm, n), 1)} kg</td></tr>`).join("")}</table>
      <p class="hint">Poids estimés d’après ta meilleure série de 1 à 12 répétitions (Epley).</p></details>` : ""}
    <h2>Historique <span class="count">${days.length} séance(s)</span></h2>
    ${days.length ? days.map(d => {
      const top = d.records.reduce((b, r) => perf(r) > perf(b) ? r : b);
      return `<details class="card flat day" data-day="${d.day}"${openDays.has(d.day) ? " open" : ""}>
        <summary><span class="grow" style="flex:1">${esc(longDay(d.day))}<br><small>${d.records.length} série(s) · meilleure : ${esc(weightLabel(exercise, top))} × ${top.reps}</small></span>${icon("chevron")}</summary>
        ${d.records.map(r => `<div class="set">${medal(r)}
          <div class="grow"><b>${esc(weightLabel(exercise, r))} × ${r.reps}</b>
            <small>${esc(clockTime(r.date))} · performance ${num(perf(r), 1)} kg${effortLabel(r) ? ` · ${esc(effortLabel(r))}` : ""}</small>
            ${r.note ? `<div class="note">${esc(r.note)}</div>` : ""}</div>
          <button class="icon-btn${favorites.has(r.id) ? " on" : ""}" data-fav="${r.id}" aria-pressed="${favorites.has(r.id)}" aria-label="Favori">${icon(favorites.has(r.id) ? "heartOn" : "heart")}</button>
          <button class="icon-btn accent" data-edit-set="${r.id}" aria-label="Modifier la série">${icon("edit")}</button>
          <button class="icon-btn danger" data-delete-set="${r.id}" aria-label="Supprimer la série">${icon("trash")}</button>
        </div>`).join("")}</details>`;
    }).join("") : `<div class="empty"><b>Aucune série enregistrée</b>Ajoute ta première série avec le bouton +.</div>`}
    <button class="fab" data-add aria-label="Nouvelle série">${icon("plus")}</button>`;

  main.querySelectorAll<HTMLDetailsElement>("details[data-day]").forEach(d => d.addEventListener("toggle", () => {
    if (d.open) openDays.add(d.dataset.day!); else openDays.delete(d.dataset.day!);
  }));
  main.addEventListener("click", async event => {
    const t = event.target as Element;
    const pick = (attr: string) => t.closest<HTMLElement>(`[${attr}]`)?.getAttribute(attr);
    const record = (rid: string | null | undefined) => records.find(r => r.id === Number(rid));
    if (t.closest("[data-add]")) recordDialog(exercise);
    else if (t.closest("[data-edit]")) exerciseDialog(exercise);
    else if (t.closest("[data-methods]")) infoDialog("Comment Track calcule", [
      "Performance (records, médailles, objectifs) : formule d'Epley, charge × (1 + répétitions ÷ 30), quel que soit le nombre de répétitions.",
      "1RM estimé (score de progression, Rep Max) : même formule, mais seulement de 1 à 12 répétitions ; en mode pro, le RIR ou le RPE noté s'ajoute aux répétitions faites (4 au plus, sans dépasser 12 au total).",
      "Exercices au poids du corps : charge = poids du corps enregistré dans la série + lest.",
    ]);
    else if (pick("data-range")) { range.value = pick("data-range") as ChartRange; exerciseView(main, id); }
    else if (pick("data-fav")) store.toggleFavorite(Number(pick("data-fav")));
    else if (pick("data-edit-set")) { const r = record(pick("data-edit-set")); if (r) recordDialog(exercise, r); }
    else if (pick("data-delete-set")) {
      const r = record(pick("data-delete-set"));
      if (r && await confirmDialog("Supprimer cette série ?", `${weightLabel(exercise, r)} × ${r.reps} du ${shortDay(r.date)} sera effacée.`)) store.deleteRecord(r.id);
    } else if (t.closest("[data-delete]")) {
      if (await confirmDialog("Supprimer l'exercice ?", "Cette action effacera tout l'historique associé.")) {
        await store.deleteExercise(id);
        location.hash = "#";
      }
    }
  });
}
