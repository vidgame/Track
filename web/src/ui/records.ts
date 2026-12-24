// Records (PerformanceScreen.kt, RecordsScreen.kt, RecordsUi.kt): the "Objectifs" tab (progression card and goals)
// and the "Mes records" tab (best set of each exercise, grouped by muscle group). The phone's "Amis" tab and its
// step counter card need the Android app.
import { CATEGORIES, catalogSearchKey, categoryOf } from "../domain/catalog.ts";
import { relativeTime } from "../domain/chart.ts";
import { calculateProgressionScore, progressLabel, progressScale, PROGRESSION_LEVELS, type ProgressionScore } from "../domain/progression.ts";
import { calculatePerformance } from "../domain/workout.ts";
import type { Exercise, Goal, WorkoutRecord } from "../domain/model.ts";
import * as store from "../store.ts";
import { confirmDialog, goalDialog, openDialog, recordActionDialog, recordDialog } from "./dialogs.ts";
import { $, esc, icon, num } from "./dom.ts";
import { categoryThumb } from "./home.ts";
import { weightLabel } from "./exercise.ts";

let recordsFilter: string | null = null;
let searching = false;
let query = "";
/** Goals just ticked keep their place for a moment, with a short success animation (GoalsTab). */
const celebrating = new Set<string>();

const svg = (paths: string, cls = "i") => `<svg class="${cls}" viewBox="0 0 24 24" aria-hidden="true">${paths}</svg>`;
const TROPHY = svg('<path d="M8 4h8v5a4 4 0 0 1-8 0z"/><path d="M8 6H5a3 3 0 0 0 3 4M16 6h3a3 3 0 0 1-3 4M12 13v4M8 20h8"/>');
const TREND = svg('<path d="m3 17 6-6 4 4 8-8"/><path d="M15 7h6v6"/>');
const CIRCLE = svg('<circle cx="12" cy="12" r="9"/>');
const CHECKED = svg('<circle cx="12" cy="12" r="10" fill="currentColor" stroke="none"/><path d="m7.5 12.5 3 3 6-6.5" stroke="#000"/>');
const MORE = svg('<circle cx="5" cy="12" r="1.2" fill="currentColor"/><circle cx="12" cy="12" r="1.2" fill="currentColor"/><circle cx="19" cy="12" r="1.2" fill="currentColor"/>');
const FLAG = svg('<path d="M5 21V4h11l-2 4 2 4H5"/>');
const NOTES = svg('<path d="M4 6h16M4 12h16M4 18h10"/>');

const plural = (n: number, one: string, many: string) => `${n} ${n > 1 ? many : one}`;
const formatGoalNumber = (value: number) => String(+Math.fround(value).toPrecision(7)).replace(".", ",");

/** "5 reps • 100 kg", or "1 rep • Leste +10 kg" on a bodyweight exercise (goalTargetLabel). */
export function goalTargetLabel(goal: Goal, exercise: Exercise | undefined) {
  const reps = goal.targetReps <= 1 ? "1 rep" : `${goal.targetReps} reps`;
  return exercise?.isBodyweight ? `${reps} • Leste +${formatGoalNumber(goal.targetWeight)} kg` : `${reps} • ${formatGoalNumber(goal.targetWeight)} kg`;
}
export const goalModeLabel = (goal: Goal) => `${goal.autoValidate ? "Auto" : "Manuel"} • ${goal.exactMatch ? "Précise" : "Équivalente"}`;

export function recordsView(main: HTMLElement, tab: "goals" | "best") {
  const hideHeading = tab === "best" && searching;
  main.innerHTML = `
    <header class="records-head"${hideHeading ? " hidden" : ""}>
      <div class="records-title"><h1>Records</h1>${TROPHY}</div>
      <p class="muted">Tes objectifs et tes meilleures séries</p>
      <nav class="underline-tabs" aria-label="Sections des records">
        <a href="#r"${tab === "goals" ? ' class="on" aria-current="page"' : ""}>Objectifs</a>
        <a href="#r/best"${tab === "best" ? ' class="on" aria-current="page"' : ""}>Mes records</a>
      </nav>
    </header>
    <div class="content"></div>`;
  const content = $(".content", main);
  if (tab === "goals") goalsTab(content); else bestTab(content);
}

function levelCard(score: ProgressionScore) {
  return `<section class="level-card">
    <div class="level-top">
      <span class="level-icon">${TREND}</span>
      <span class="grow"><small>TA PROGRESSION</small><b>${esc(score.level.title)}</b></span>
      <button class="link purple" data-levels>Détails ${icon("chevron")}</button>
    </div>
    <div class="level-points"><b>${score.points}</b><span> points</span><small>${score.nextLevel ? `Prochain : ${esc(score.nextLevel.title)}` : "Dernier niveau atteint"}</small></div>
    <div class="bar purple" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${Math.round(score.progress * 100)}" aria-label="Progression vers le niveau suivant"><i style="width:${(score.progress * 100).toFixed(1)}%"></i></div>
    <small class="muted">${esc(progressScale(score))}</small>
    <small class="muted">${esc(progressLabel(score))}</small>
    <small class="muted">${score.exercises.length ? `Basé sur tes meilleures performances · ${plural(score.exercises.length, "exercice comparé", "exercices comparés")}` : "Enregistre un exercice sur deux jours pour mesurer tes progrès."}</small>
  </section>`;
}

function goalCard(goal: Goal, exercise: Exercise | undefined) {
  return `<article class="goal-card${goal.isCompleted ? " done" : ""}${celebrating.has(goal.id) ? " celebrate" : ""}" data-goal="${esc(goal.id)}">
    <div class="goal-top">
      <button class="goal-check" data-toggle="${esc(goal.id)}" aria-pressed="${goal.isCompleted}"
        aria-label="${goal.isCompleted ? "Marquer l’objectif comme non atteint" : "Marquer l’objectif comme atteint"}">${goal.isCompleted ? CHECKED : CIRCLE}</button>
      <span class="grow"><b>${esc(goal.name)}</b><small>${esc(exercise?.name ?? "Objectif personnel")}</small></span>
      <button class="icon-btn ghost small" data-goal-menu="${esc(goal.id)}" aria-label="Options de l’objectif">${MORE}</button>
    </div>
    <p class="goal-target">${esc(goalTargetLabel(goal, exercise))}</p>
    <div class="goal-mode"><small>${esc(goalModeLabel(goal))}</small>${goal.isCompleted ? `<small class="reached">Atteint</small>` : ""}</div>
  </article>`;
}

const emptyState = (title: string, text: string) =>
  `<div class="records-empty"><span>${FLAG}</span><b>${esc(title)}</b><p>${esc(text)}</p></div>`;

function goalsTab(root: HTMLElement) {
  const s = store.data();
  const score = calculateProgressionScore(s.exercises, s.records);
  const byId = new Map(s.exercises.map(e => [e.id, e]));
  const active = s.goals.filter(g => !g.isCompleted || celebrating.has(g.id));
  const completed = s.goals.filter(g => g.isCompleted && !celebrating.has(g.id));
  const done = s.goals.filter(g => g.isCompleted).length;
  root.innerHTML = `
    ${levelCard(score)}
    <div class="section-title"><h2>Mes objectifs</h2><small class="muted">${done} / ${s.goals.length} atteints</small></div>
    <p class="muted section-sub">${done === s.goals.length ? "Chaque objectif compte." : plural(s.goals.length - done, "objectif en cours", "objectifs en cours")}</p>
    ${s.goals.length ? "" : emptyState("Aucun objectif pour le moment", "Ajoute un objectif de poids ou de répétitions pour fixer ton prochain cap.")}
    <div class="goal-list">${active.map(g => goalCard(g, byId.get(g.linkedExerciseId ?? -1))).join("")}</div>
    ${completed.length ? `<h3 class="completed-title">${svg('<circle cx="12" cy="12" r="10" fill="currentColor" stroke="none"/><path d="m7.5 12.5 3 3 6-6.5" stroke="#000"/>')} Objectifs atteints</h3>
      <div class="goal-list">${completed.map(g => goalCard(g, byId.get(g.linkedExerciseId ?? -1))).join("")}</div>` : ""}
    <button class="fab extended purple" data-add-goal>${icon("plus")}<span>Nouvel objectif</span></button>`;
  root.addEventListener("click", async event => {
    const t = event.target as Element;
    const pick = (attr: string) => t.closest<HTMLElement>(`[${attr}]`)?.getAttribute(attr);
    const goal = (id: string | null | undefined) => store.data().goals.find(g => g.id === id);
    if (t.closest("[data-add-goal]")) goalDialog();
    else if (t.closest("[data-levels]")) levelsDialog(score);
    else if (pick("data-toggle")) {
      const id = pick("data-toggle")!, g = goal(id);
      if (g && !g.isCompleted) {
        celebrating.add(id);
        setTimeout(() => { celebrating.delete(id); if (location.hash.startsWith("#r") && !location.hash.startsWith("#r/")) dispatchEvent(new HashChangeEvent("hashchange")); }, 650);
      }
      await store.toggleGoal(id);
      document.querySelector<HTMLElement>(`main [data-toggle="${CSS.escape(id)}"]`)?.focus();
    } else if (pick("data-goal-menu")) {
      const g = goal(pick("data-goal-menu"));
      if (g) goalMenu(g);
    }
  });
}

/** The ⋯ menu of a goal: Modifier / Supprimer. */
export function goalMenu(goal: Goal) {
  openDialog(`<h3>${esc(goal.name)}</h3>
    <button class="btn wide menu-item" data-edit>${icon("edit")} Modifier</button>
    <button class="btn wide menu-item danger-soft" data-delete>${icon("trash")} Supprimer</button>
    <div class="actions"><button class="btn text" data-close>Fermer</button></div>`, (d, close) => {
    $("[data-edit]", d).addEventListener("click", () => { close(); goalDialog(goal); });
    $("[data-delete]", d).addEventListener("click", async () => {
      close();
      if (await confirmDialog("Supprimer l'objectif ?", "Voulez-vous vraiment supprimer cet objectif ?")) store.deleteGoal(goal.id);
    });
  });
}

/** LevelsDialog: level, exercises (3 first, then all), every level and how it works. */
export function levelsDialog(score: ProgressionScore) {
  const exerciseRow = (p: ProgressionScore["exercises"][number]) =>
    `<div class="levels-row"><span>${esc(p.exercise.name)}</span><b class="purple">+${p.points.toLocaleString("fr-FR", { minimumFractionDigits: 1, maximumFractionDigits: 1 })} pts</b></div>`;
  openDialog(`<div class="levels">
    <div class="levels-head"><div><h3>Ta progression</h3><small class="muted">1 % de progrès = 1 point</small></div>${TROPHY}</div>
    <div class="levels-box">
      <div class="levels-row"><span><small>TON NIVEAU</small><b class="big">${esc(score.level.title)}</b></span><b class="purple">${score.points} pts</b></div>
      <div class="bar purple"><i style="width:${(score.progress * 100).toFixed(1)}%"></i></div>
      <small class="muted">${esc(progressScale(score))}</small>
      <small class="muted">${esc(progressLabel(score))}</small>
      <small class="muted">${score.nextLevel ? `Encore ${score.nextLevel.minimumPoints - score.points} pts pour ${esc(score.nextLevel.title)}` : "Dernier niveau atteint"}</small>
    </div>
    <small class="levels-label">TES EXERCICES</small>
    ${score.exercises.length ? `${score.exercises.slice(0, 3).map(exerciseRow).join("")}
      ${score.exercises.length > 3 ? `<div class="more-exercises" hidden>${score.exercises.slice(3).map(exerciseRow).join("")}</div>
        <button class="link purple" data-more>Voir les ${score.exercises.length} exercices</button>` : ""}`
      : `<p class="muted small">Enregistre un exercice sur deux jours pour voir tes progrès.</p>`}
    <details class="disclosure"><summary>Tous les niveaux</summary>
      ${PROGRESSION_LEVELS.map(l => `<div class="levels-row${l === score.level ? " purple" : " muted"}"><span>${esc(l.title)}${l === score.level ? " · actuel" : ""}</span><span>${l.minimumPoints} pts</span></div>`).join("")}</details>
    <details class="disclosure"><summary>Comment ça marche ?</summary>
      <p class="muted small">1 % de progrès en 1RM estimé = 1 point, jusqu’à 100 pts par exercice.</p>
      <p class="muted small">On compare ton meilleur résultat au meilleur du premier jour.</p>
      <p class="muted small">2 jours distincts · 1 à 12 reps · poids du corps renseigné si nécessaire.</p>
      <p class="muted small">Total arrondi à l’entier inférieur ; il change si tu modifies ton historique.</p></details>
    <button class="btn text purple wide" data-close>Fermer</button></div>`, d => {
    d.querySelector("[data-more]")?.addEventListener("click", event => {
      const more = $<HTMLElement>(".more-exercises", d), button = event.currentTarget as HTMLElement;
      more.hidden = !more.hidden;
      button.textContent = more.hidden ? `Voir les ${score.exercises.length} exercices` : "Voir moins";
    });
  });
}

export function methodsDialog() {
  openDialog(`<h3>Comment Track calcule</h3>
    <p><b>Performance (records, médailles, objectifs)</b></p>
    <p class="muted">Formule d'Epley : charge × (1 + répétitions ÷ 30), quel que soit le nombre de répétitions. Ainsi, un exercice fait uniquement en séries longues a quand même un record. En mode pro, le RIR ou le RPE noté s'ajoute aux répétitions faites (4 au plus, sans dépasser 12 au total) : 100 kg × 5 à RIR 2 compte comme 100 kg × 7.</p>
    <p><b>1RM estimé (score de progression, analyse PC)</b></p>
    <p class="muted">Même formule, mais seulement de 1 à 12 répétitions : au-delà, l'estimation est trop imprécise. Un record de 15 répétitions ou plus n'entre donc pas dans le score de progression. En mode pro, le RIR ou le RPE compte de la même façon.</p>
    <p><b>Exercices au poids du corps</b></p>
    <p class="muted">Charge = poids du corps enregistré dans la série + lest. Sans poids du corps enregistré, la performance ne compte que le lest et la série n'a pas de 1RM estimé. Renseigne ton poids dans le profil pour que tes séries soient comparables.</p>
    <div class="actions"><button class="btn text purple" data-close>Fermer</button></div>`);
}

/** Best set of every exercise that has one (GymViewModel.exerciseRecords: highest performance, first one on a tie). */
export function personalRecords(exercises: Exercise[], records: WorkoutRecord[]) {
  const byExercise = new Map<number, WorkoutRecord[]>();
  for (const r of records) { const list = byExercise.get(r.exerciseId); if (list) list.push(r); else byExercise.set(r.exerciseId, [r]); }
  return exercises.flatMap(exercise => {
    let best: WorkoutRecord | undefined, bestPerf = -Infinity;
    for (const r of byExercise.get(exercise.id) ?? []) {
      const perf = calculatePerformance(exercise, r);
      if (perf > bestPerf) { best = r; bestPerf = perf; }
    }
    return best ? [{ exercise, record: best, performance: bestPerf }] : [];
  });
}

function bestTab(root: HTMLElement) {
  const s = store.data();
  const favorites = new Set(s.favoriteRecordIds ?? []);
  const all = personalRecords(s.exercises, s.records);
  root.innerHTML = `
    ${searching ? `<div class="records-search">
        <button class="icon-btn small purple" data-close-search aria-label="Fermer la recherche">${icon("search")}</button>
        <label class="search-field purple">${icon("search")}<input type="search" placeholder="Rechercher un record" aria-label="Rechercher un record" value="${esc(query)}" enterkeyhint="search">
          <button class="clear" data-clear aria-label="${query ? "Effacer la recherche" : "Fermer la recherche"}">${icon("close")}</button></label>
      </div><p class="hint results"></p>`
    : `<div class="section-title best"><div><h2>Meilleures séries</h2><small class="muted count"></small></div>
        <button class="icon-btn ghost small" data-methods aria-label="Comment Track calcule les records">${icon("info")}</button>
        <button class="icon-btn small" data-search aria-label="Rechercher">${icon("search")}</button></div>
      <div class="chips filters">
        <button class="chip rec${recordsFilter == null ? " on" : ""}" style="--accent:var(--purple)" data-filter="" aria-pressed="${recordsFilter == null}">Tout</button>
        ${CATEGORIES.map(c => `<button class="chip rec${recordsFilter === c.name ? " on" : ""}" style="--accent:${c.color}" data-filter="${esc(c.name)}" aria-pressed="${recordsFilter === c.name}">${esc(c.name)}</button>`).join("")}
      </div>`}
    <div class="pr-list"></div>`;

  const drawList = () => {
    const q = catalogSearchKey(query.trim());
    const visible = all.filter(x => (searching || recordsFilter == null || x.exercise.category === recordsFilter) && (!q || catalogSearchKey(x.exercise.name).includes(q)));
    const groups = new Map<string, typeof visible>();
    for (const x of visible) { const list = groups.get(x.exercise.category); if (list) list.push(x); else groups.set(x.exercise.category, [x]); }
    const order = (name: string) => { const i = CATEGORIES.findIndex(c => c.name === name); return i < 0 ? Infinity : i; };
    const count = root.querySelector(".count");
    if (count) count.textContent = `${plural(visible.length, "record", "records")} · par groupe musculaire`;
    const results = root.querySelector(".results");
    if (results) results.textContent = query.trim() ? `${visible.length} résultat(s)` : "Tous les records";
    $(".pr-list", root).innerHTML = visible.length ? [...groups].sort((a, b) => order(a[0]) - order(b[0])).map(([category, list]) => `
      <div class="group-title"><i style="background:${categoryOf(category)?.color ?? "var(--gray)"}"></i><b>${esc(category)}</b><small>${list.length}</small></div>
      ${list.sort((a, b) => b.performance - a.performance).map(({ exercise, record }) => `
        <button class="pr-card" data-pr="${record.id}">
          <span class="pr-top">${categoryThumb(exercise.category)}<b>${esc(exercise.name)}</b>
            ${favorites.has(record.id) ? `<span class="pr-fav" title="Série favorite">${icon("heartOn")}</span>` : `<span class="pr-trophy">${TROPHY}</span>`}</span>
          <span class="pr-mid"><span class="grow"><b>${esc(weightLabel(exercise, record))}</b><small>× ${plural(record.reps, "répétition", "répétitions")}</small></span>${icon("chevron")}</span>
          <span class="pr-foot"><small>${esc(relativeTime(record.date))}</small>${record.note ? `${NOTES}<small>Note</small>` : ""}</span>
        </button>`).join("")}`).join("")
      : emptyState("Aucun record enregistré.", "Tes meilleures séries apparaîtront ici. Tu peux aussi essayer un autre filtre.");
  };
  drawList();

  const redraw = () => dispatchEvent(new HashChangeEvent("hashchange"));
  const input = root.querySelector<HTMLInputElement>("input[type=search]");
  if (input) {
    input.addEventListener("input", () => { query = input.value; drawList(); $("[data-clear]", root).setAttribute("aria-label", query ? "Effacer la recherche" : "Fermer la recherche"); });
    input.addEventListener("keydown", event => { if (event.key === "Escape") { searching = false; query = ""; redraw(); } });
  }
  root.addEventListener("click", event => {
    const t = event.target as Element;
    const f = t.closest<HTMLElement>("[data-filter]");
    if (f) {
      const value = f.dataset.filter || null;
      recordsFilter = recordsFilter === value ? null : value;
      redraw();
      document.querySelector<HTMLElement>(`main [data-filter="${CSS.escape(f.dataset.filter ?? "")}"]`)?.focus();
    } else if (t.closest("[data-methods]")) methodsDialog();
    else if (t.closest("[data-search]")) { searching = true; query = ""; redraw(); document.querySelector<HTMLInputElement>("main input[type=search]")?.focus(); }
    else if (t.closest("[data-close-search]")) { searching = false; query = ""; redraw(); }
    else if (t.closest("[data-clear]")) {
      if (query) { query = ""; input!.value = ""; drawList(); input!.focus(); }
      else { searching = false; redraw(); }
    } else if (t.closest("[data-pr]")) {
      const id = Number(t.closest<HTMLElement>("[data-pr]")!.dataset.pr);
      const pr = all.find(x => x.record.id === id);
      if (pr) recordSheet(pr.exercise, pr.record, pr.performance);
    }
  });
}

/** PersonalRecordSheet: the record, its performance and date, favourite, share, and a way to its exercise. */
export function recordSheet(exercise: Exercise, record: WorkoutRecord, performance: number) {
  recordActionDialog(exercise, record, {
    label: `${weightLabel(exercise, record)} x ${record.reps}`,
    personalRecord: true,
    performance: `${num(performance, 1)} kg`,
    category: exercise.category,
    title: exercise.name,
    onEdit: () => recordDialog(exercise, record),
    onDelete: async () => {
      if (await confirmDialog("Supprimer ce record ?", "Voulez-vous vraiment effacer cette performance ?")) store.deleteRecord(record.id);
    },
    onOpenExercise: () => { location.hash = `#e/${exercise.id}`; },
  });
}
