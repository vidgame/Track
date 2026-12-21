// Dashboard: the last 30 days in figures, the work week by week, the trend of each muscle group, then the exercises and
// goals to go back to. Without data: how to start.
import { CATEGORIES, categoryOf } from "../domain/catalog.ts";
import { relativeTime } from "../domain/chart.ts";
import { buildDashboardExerciseRows, calculateCategoryProgress, estimateSmoothedExerciseProgressPercent } from "../domain/history.ts";
import { groupBy } from "../domain/model.ts";
import { calculateProgressionScore } from "../domain/progression.ts";
import { axis, goalProgress, periodTotals, weeklyTotals, type Week } from "../domain/stats.ts";
import * as store from "../store.ts";
import * as cloud from "../cloud/session.ts";
import { exerciseDialog, goalDialog } from "../ui/dialogs.ts";
import { esc, icon, num, shortDay } from "../ui/dom.ts";
import { weightLabel } from "../ui/exercise.ts";
import { goalTargetLabel, personalRecords } from "../ui/records.ts";
import { pageHead, segmented, strip, trend } from "./shell.ts";

const DAY = 86_400_000, WEEKS = 12;
const METRICS = [["volumeKg", "Volume"], ["sets", "Séries"], ["sessions", "Séances"]] as const;
type Metric = typeof METRICS[number][0];
let metric: Metric = "volumeKg";

export const dot = (category: string) => `<i class="d-dot" style="background:${categoryOf(category)?.color ?? "var(--gray)"}"></i>`;
const count = (n: number, one: string, many = `${one}s`) => `${num(n)} ${n > 1 ? many : one}`;
const tonnes = (kg: number) => `${num(kg / 1000, 1)} t`;
const measured = (w: Week, m: Metric) => m === "volumeKg" ? tonnes(w.volumeKg) : m === "sets" ? count(w.sets, "série") : count(w.sessions, "séance");

function weekChart(weeks: Week[], m: Metric) {
  const { top, step } = axis(Math.max(...weeks.map(w => w[m])));
  const ticks = Array.from({ length: Math.round(top / step) + 1 }, (_, i) => i * step).reverse();
  return `<div class="d-weeks">
    <div class="d-axis" aria-hidden="true">${ticks.map(v => `<span>${m === "volumeKg" ? tonnes(v) : num(v)}</span>`).join("")}</div>
    <ol>${weeks.map((w, i) => {
      const now = i === weeks.length - 1, text = `${now ? "Cette semaine" : `Semaine du ${shortDay(w.start)}`} : ${measured(w, m)}`;
      return `<li tabindex="0"${now ? ' class="now"' : ""} aria-label="${esc(text)}" style="--h:${(w[m] / top * 100).toFixed(2)}%"><i></i>
        <span class="d-tip" aria-hidden="true"><b>${esc(measured(w, m))}</b>${now ? "Cette semaine" : `Semaine du ${esc(shortDay(w.start))}`}</span>
        ${i % 2 ? "" : `<small aria-hidden="true">${esc(shortDay(w.start))}</small>`}</li>`;
    }).join("")}</ol></div>`;
}

const welcome = () => `${pageHead("Tableau de bord")}
  <section class="d-panel d-welcome">
    <div><h2>Commence ton suivi</h2>
      <p>Ajoute un premier exercice, ou retrouve ceux de ton téléphone. Tes séances, ta progression et tes objectifs s’afficheront ici.</p></div>
    <div class="d-start">
      <button data-add>${icon("plus")}<span><b>Ajouter un exercice</b><small>Depuis le catalogue ou en saisie libre</small></span>${icon("chevron")}</button>
      ${cloud.available() && !cloud.currentAccount() ? `<a href="#p">${icon("cloud")}<span><b>Se connecter avec Google</b><small>Synchronise ce navigateur avec l’app Android</small></span>${icon("chevron")}</a>` : ""}
      <a href="#p/s">${icon("upload")}<span><b>Importer un export</b><small>Le fichier JSON exporté depuis le téléphone</small></span>${icon("chevron")}</a>
    </div>
  </section>`;

export function dashboardView(main: HTMLElement) {
  const { exercises, records, goals } = store.data();
  main.addEventListener("click", event => {
    const target = event.target as Element;
    const pressed = target.closest<HTMLElement>("[data-metric]"), row = target.closest<HTMLElement>("tr[data-href]");
    if (pressed) { metric = pressed.dataset.metric as Metric; dispatchEvent(new HashChangeEvent("hashchange")); }
    else if (target.closest("[data-add]")) exerciseDialog(undefined, created => { location.hash = `#e/${created.id}`; });
    else if (target.closest("[data-add-goal]")) goalDialog();
    else if (row && !target.closest("a")) location.hash = row.dataset.href!;
  });
  if (!exercises.length) { main.innerHTML = welcome(); return; }

  const now = Date.now();
  const last = periodTotals(exercises, records, now - 30 * DAY, now + 1), before = periodTotals(exercises, records, now - 60 * DAY, now - 30 * DAY);
  const score = calculateProgressionScore(exercises, records);
  const weeks = weeklyTotals(exercises, records, WEEKS, now);
  const muscles = calculateCategoryProgress(exercises, records, now);
  const widest = Math.max(10, ...[...muscles.values()].map(p => Math.abs(p ?? 0)));
  const byExercise = groupBy(records, r => r.exerciseId);
  const best = new Map(personalRecords(exercises, records).map(x => [x.exercise.id, x.record]));
  const byId = new Map(exercises.map(e => [e.id, e]));
  const open = goals.filter(g => !g.isCompleted);

  main.innerHTML = `${pageHead("Tableau de bord", "Les 30 derniers jours", `<button class="d-btn primary" data-add>${icon("plus")} Ajouter un exercice</button>`)}
    ${strip([
      { label: "Séances", value: num(last.sessions), note: `${num(before.sessions)} les 30 jours d’avant` },
      { label: "Séries", value: num(last.sets), note: `${num(before.sets)} les 30 jours d’avant` },
      { label: "Volume", value: `${num(last.volumeKg / 1000, 1)}<small>t</small>`, note: `${tonnes(before.volumeKg)} les 30 jours d’avant` },
      { label: "Niveau", value: esc(score.level.title), note: score.nextLevel ? `${num(score.points)} points, ${esc(score.nextLevel.title)} à ${num(score.nextLevel.minimumPoints)}` : `${num(score.points)} points` },
    ])}
    <div class="d-cols">
      <section class="d-panel"><div class="d-panel-head"><h2>Par semaine</h2>${segmented("Mesure", "data-metric", METRICS, metric)}</div>${weekChart(weeks, metric)}</section>
      <section class="d-panel"><div class="d-panel-head"><h2>Progression par groupe</h2></div>
        <ul class="d-muscles">${CATEGORIES.map(c => {
          const p = muscles.get(c.name) ?? null;
          return `<li>${dot(c.name)}<span>${esc(c.name)}</span><div class="d-bar${(p ?? 0) < 0 ? " down" : ""}"><i style="width:${Math.abs(p ?? 0) / widest * 100}%"></i></div>${trend(p)}</li>`;
        }).join("")}</ul></section>
      <section class="d-panel"><div class="d-panel-head"><h2>Derniers exercices</h2><a class="d-link" href="#e">Tous les exercices</a></div>
        <table class="d-table"><thead><tr><th>Exercice</th><th class="extra">Groupe</th><th>Dernière séance</th><th>Record</th><th class="n">30 jours</th></tr></thead><tbody>
        ${buildDashboardExerciseRows(exercises, records).slice(0, 6).map(({ exercise: e, latestDate }) => {
          const pr = best.get(e.id);
          return `<tr data-href="#e/${e.id}"><td><a href="#e/${e.id}">${esc(e.name)}</a></td><td class="soft extra">${dot(e.category)}${esc(e.category)}</td>
            <td class="soft">${Number.isFinite(latestDate) ? esc(relativeTime(latestDate)) : "–"}</td><td class="fix">${pr ? `${esc(weightLabel(e, pr))} × ${pr.reps}` : "–"}</td>
            <td class="n">${trend(estimateSmoothedExerciseProgressPercent(e, byExercise.get(e.id) ?? [], now))}</td></tr>`;
        }).join("")}</tbody></table></section>
      <section class="d-panel"><div class="d-panel-head"><h2>Objectifs en cours</h2><a class="d-link" href="#r">Tous les objectifs</a></div>
        ${open.length ? `<ul class="d-goals">${open.slice(0, 4).map(g => {
          const e = byId.get(g.linkedExerciseId ?? -1), p = goalProgress(g, e, byExercise.get(e?.id ?? -1) ?? []);
          return `<li><div><b>${esc(g.name)}</b><small>${p ? `${Math.floor(p.fraction * 100)} %` : ""}</small></div>
            <div class="d-bar"><i style="width:${(p?.fraction ?? 0) * 100}%"></i></div><small>${esc(goalTargetLabel(g, e))}</small></li>`;
        }).join("")}</ul>` : `<div class="d-none"><p>Aucun objectif en cours.</p><button class="d-btn" data-add-goal>${icon("plus")} Nouvel objectif</button></div>`}</section>
    </div>`;
}
