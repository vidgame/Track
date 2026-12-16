// Records (PerformanceScreen.kt, RecordsScreen.kt): goals with the progression score, and the best set of each exercise.
import { CATEGORIES } from "../domain/catalog.ts";
import { calculateProgressionScore, PROGRESSION_LEVELS } from "../domain/progression.ts";
import { calculatePerformance } from "../domain/workout.ts";
import type { Goal } from "../domain/model.ts";
import * as store from "../store.ts";
import { confirmDialog, goalDialog, infoDialog } from "./dialogs.ts";
import { $, esc, icon, inputNum, num, shortDay } from "./dom.ts";
import { categoryThumb } from "./home.ts";
import { weightLabel } from "./exercise.ts";

let recordsFilter: string | null = null;

export function recordsView(main: HTMLElement, tab: "goals" | "best") {
  main.innerHTML = `
    <header class="top"><h1>Records</h1></header>
    <nav class="tabs"><a href="#r"${tab === "goals" ? ' class="on" aria-current="page"' : ""}>Objectifs</a><a href="#r/best"${tab === "best" ? ' class="on" aria-current="page"' : ""}>Mes records</a></nav>
    <div class="content"></div>`;
  const content = $(".content", main);
  if (tab === "goals") goalsTab(content); else bestTab(content);
}

function goalsTab(root: HTMLElement) {
  const s = store.data();
  const score = calculateProgressionScore(s.exercises, s.records);
  const open = s.goals.filter(g => !g.isCompleted), done = s.goals.filter(g => g.isCompleted);
  const exerciseName = (g: Goal) => s.exercises.find(e => e.id === g.linkedExerciseId)?.name;
  const goalRow = (g: Goal) => `<div class="row goal${g.isCompleted ? " done" : ""}">
      <button class="check" data-toggle="${esc(g.id)}" aria-pressed="${g.isCompleted}" aria-label="${g.isCompleted ? "Marquer comme non atteint" : "Marquer comme atteint"}">${g.isCompleted ? icon("check") : ""}</button>
      <span class="grow">${esc(g.name)}<small>${num(g.targetWeight)} kg × ${g.targetReps}${exerciseName(g) ? ` · ${esc(exerciseName(g))}` : ""} · ${g.autoValidate ? "Auto" : "Manuel"} · ${g.exactMatch ? "Précise" : "Équivalente"}</small></span>
      <button class="icon-btn accent" data-edit-goal="${esc(g.id)}" aria-label="Modifier l’objectif">${icon("edit")}</button>
      <button class="icon-btn danger" data-delete-goal="${esc(g.id)}" aria-label="Supprimer l’objectif">${icon("trash")}</button></div>`;
  root.innerHTML = `
    <section class="card level">
      <small class="muted">TON NIVEAU</small>
      <div style="display:flex;align-items:baseline;gap:12px"><span class="points">${score.points}</span><span class="muted">pts</span><b style="margin-left:auto;font-size:20px">${esc(score.level.title)}</b></div>
      <div class="bar"><i style="width:${(score.progress * 100).toFixed(1)}%"></i></div>
      <small class="muted">${score.nextLevel ? `${esc(score.level.title)} · ${score.level.minimumPoints} pts → ${esc(score.nextLevel.title)} · ${score.nextLevel.minimumPoints} pts` : "Dernier niveau atteint"}</small>
      <div style="margin-top:10px"><button class="btn wide" data-levels>Comment ça marche ?</button></div>
      ${score.exercises.length ? `<details><summary class="muted">Tes exercices (${score.exercises.length})</summary>
        ${score.exercises.map(p => `<div class="row" style="padding:8px 0;min-height:0"><span class="grow">${esc(p.exercise.name)}</span><span class="end up">+${num(p.points, 1)} pts</span></div>`).join("")}</details>`
        : `<p class="hint">Enregistre un exercice sur deux jours pour voir tes progrès.</p>`}
    </section>
    <h2>Mes objectifs <span class="count">${open.length}</span></h2>
    ${open.length ? `<div class="card flat">${open.map(goalRow).join("")}</div>`
      : `<div class="empty"><b>Aucun objectif pour le moment</b>Ajoute un objectif de poids ou de répétitions pour fixer ton prochain cap.</div>`}
    ${done.length ? `<h2>Objectifs atteints <span class="count">${done.length}</span></h2><div class="card flat">${done.map(goalRow).join("")}</div>` : ""}
    <button class="fab" data-add-goal aria-label="Nouvel objectif">${icon("plus")}</button>`;
  root.addEventListener("click", async event => {
    const t = event.target as Element;
    const pick = (attr: string) => t.closest<HTMLElement>(`[${attr}]`)?.getAttribute(attr);
    const goal = (id: string | null | undefined) => s.goals.find(g => g.id === id);
    if (t.closest("[data-add-goal]")) goalDialog();
    else if (t.closest("[data-levels]")) infoDialog("Ta progression", [
      "1 % de progrès en 1RM estimé = 1 point, jusqu’à 100 pts par exercice.",
      "On compare ton meilleur résultat au meilleur du premier jour.",
      "2 jours distincts · 1 à 12 reps · poids du corps renseigné si nécessaire.",
      `Niveaux : ${PROGRESSION_LEVELS.map(l => `${l.title} (${l.minimumPoints} pts)`).join(", ")}.`,
    ]);
    else if (pick("data-toggle")) store.toggleGoal(pick("data-toggle")!);
    else if (pick("data-edit-goal")) { const g = goal(pick("data-edit-goal")); if (g) goalDialog(g); }
    else if (pick("data-delete-goal")) {
      const g = goal(pick("data-delete-goal"));
      if (g && await confirmDialog("Supprimer l'objectif ?", `« ${g.name} » (${inputNum(g.targetWeight)} kg × ${g.targetReps}) sera supprimé.`)) store.deleteGoal(g.id);
    }
  });
}

function bestTab(root: HTMLElement) {
  const s = store.data();
  const byExercise = new Map<number, typeof s.records>();
  for (const r of s.records) byExercise.set(r.exerciseId, [...byExercise.get(r.exerciseId) ?? [], r]);
  const rows = s.exercises
    .filter(e => recordsFilter == null || e.category === recordsFilter)
    .map(e => {
      const list = byExercise.get(e.id) ?? [];
      const best = list.reduce<typeof list[number] | undefined>((b, r) => !b || calculatePerformance(e, r) > calculatePerformance(e, b) ? r : b, undefined);
      return { e, best, perf: best ? calculatePerformance(e, best) : 0 };
    })
    .filter(x => x.best)
    .sort((a, b) => b.perf - a.perf);
  root.innerHTML = `
    <h2>Meilleures séries <span class="count">${rows.length}</span></h2>
    <div class="chips"><button class="chip${recordsFilter == null ? " on" : ""}" data-filter="">Tout</button>
      ${CATEGORIES.map(c => `<button class="chip${recordsFilter === c.name ? " on" : ""}" data-filter="${esc(c.name)}">${esc(c.name)}</button>`).join("")}</div>
    ${rows.length ? `<div class="card flat">${rows.map(({ e, best, perf }) => `
      <a class="row" href="#e/${e.id}">${categoryThumb(e.category)}
        <span class="grow">${esc(e.name)}<small>${esc(weightLabel(e, best!))} × ${best!.reps} · ${esc(shortDay(best!.date))}</small></span>
        <span class="end"><b style="color:var(--blue)">${num(perf, 1)} kg</b><br><small class="muted">Performance</small></span></a>`).join("")}</div>`
      : `<div class="empty"><b>Aucun record enregistré.</b>Tes meilleures séries apparaîtront ici. Tu peux aussi essayer un autre filtre.</div>`}`;
  root.addEventListener("click", event => {
    const f = (event.target as Element).closest<HTMLElement>("[data-filter]");
    if (f) { recordsFilter = f.dataset.filter || null; bestTab(root); }
  });
}
