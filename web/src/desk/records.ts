// Goals (what is asked, how far it is) as tables, and records (the best set of each exercise) as cards.
import { CATEGORIES, catalogSearchKey, categoryOf } from "../domain/catalog.ts";
import { relativeTime } from "../domain/chart.ts";
import { groupBy, type Exercise, type Goal, type WorkoutRecord } from "../domain/model.ts";
import { calculateProgressionScore } from "../domain/progression.ts";
import { goalProgress, recordSteps } from "../domain/stats.ts";
import * as store from "../store.ts";
import { goalDialog } from "../ui/dialogs.ts";
import { esc, icon, num } from "../ui/dom.ts";
import { goalMenu, goalModeLabel, goalTargetLabel, levelsDialog, methodsDialog, personalRecords, recordSheet } from "../ui/records.ts";
import { dot } from "./dashboard.ts";
import { loadLabel } from "./exercises.ts";
import { emptyPanel, pageHead } from "./shell.ts";

export function goalsView(main: HTMLElement) {
  const { exercises, records, goals } = store.data();
  const byId = new Map(exercises.map(e => [e.id, e])), byExercise = groupBy(records, r => r.exerciseId);
  const score = calculateProgressionScore(exercises, records);
  const open = goals.filter(g => !g.isCompleted), done = goals.filter(g => g.isCompleted);
  const row = (g: Goal) => {
    const e = byId.get(g.linkedExerciseId ?? -1), p = goalProgress(g, e, byExercise.get(e?.id ?? -1) ?? []);
    return `<tr${g.isCompleted ? ' class="done"' : ""}><td class="check"><button class="d-check" data-toggle="${esc(g.id)}" aria-pressed="${g.isCompleted}" aria-label="${esc(`${g.name} : ${g.isCompleted ? "marquer comme non atteint" : "marquer comme atteint"}`)}">${icon("check")}</button></td>
      <td><b>${esc(g.name)}</b><small>${esc(e?.name ?? "Objectif personnel")}</small></td><td class="fix">${esc(goalTargetLabel(g, e))}</td>
      <td class="reach">${g.isCompleted ? `<span class="soft">Atteint</span>` : p ? `<div class="d-bar"><i style="width:${p.fraction * 100}%"></i></div><small>${Math.floor(p.fraction * 100)} %, performance ${num(p.best, 1)} sur ${num(p.target, 1)} kg</small>` : `<span class="soft">Pas encore de série</span>`}</td>
      <td class="soft wide">${esc(goalModeLabel(g).replace(" • ", ", "))}</td>
      <td class="n"><button class="d-btn square quiet" data-goal-menu="${esc(g.id)}" aria-label="Options de ${esc(g.name)}" title="Options">${icon("more")}</button></td></tr>`;
  };
  const table = (list: Goal[]) => `<table class="d-table"><thead><tr><th class="check"><span class="sr-only">Atteint</span></th><th>Objectif</th><th>Cible</th><th class="reach">Avancement</th><th class="wide">Validation</th><th><span class="sr-only">Options</span></th></tr></thead><tbody>${list.map(row).join("")}</tbody></table>`;
  const add = (primary = true) => `<button class="d-btn${primary ? " primary" : ""}" data-add-goal>${icon("plus")} Nouvel objectif</button>`;
  main.innerHTML = `${pageHead("Objectifs", goals.length ? `${done.length} sur ${goals.length} atteint${done.length > 1 ? "s" : ""}` : "", goals.length ? add() : "")}
    <div class="d-cols">
      <div class="d-stack">
        <section class="d-panel"><div class="d-panel-head"><h2>En cours</h2></div>${open.length ? table(open)
          : emptyPanel(goals.length ? "Tous tes objectifs sont atteints" : "Aucun objectif", "Fixe une charge et un nombre de répétitions à atteindre sur un exercice.", goals.length ? "" : add())}</section>
        ${done.length ? `<section class="d-panel"><div class="d-panel-head"><h2>Atteints</h2></div>${table(done)}</section>` : ""}
      </div>
      <section class="d-panel d-level"><div class="d-panel-head"><h2>Niveau</h2><button class="d-link" data-levels>Détails</button></div>
        <p class="d-big">${esc(score.level.title)}</p>
        <div class="d-bar"><i style="width:${score.progress * 100}%"></i></div>
        <p class="soft">${score.nextLevel ? `${num(score.points)} points sur ${num(score.nextLevel.minimumPoints)} pour passer ${esc(score.nextLevel.title)}` : `${num(score.points)} points, dernier niveau atteint`}</p>
        ${score.exercises.length ? `<h3>Exercices qui rapportent le plus</h3><ul>${score.exercises.slice(0, 5).map(p => `<li><a href="#e/${p.exercise.id}">${esc(p.exercise.name)}</a><span>${num(p.points, 0)} pts</span></li>`).join("")}</ul>`
          : `<p class="soft">Enregistre un exercice sur deux jours pour mesurer tes progrès.</p>`}</section>
    </div>`;
  main.addEventListener("click", event => {
    const button = (event.target as Element).closest<HTMLElement>("button");
    if (!button) return;
    if (button.hasAttribute("data-add-goal")) goalDialog();
    else if (button.hasAttribute("data-levels")) levelsDialog(score);
    else if (button.dataset.toggle) void store.toggleGoal(button.dataset.toggle);
    else if (button.dataset.goalMenu) { const g = goals.find(x => x.id === button.dataset.goalMenu); if (g) goalMenu(g); }
  });
}

const SORTS = [["group", "Par muscle"], ["recent", "Plus récents"], ["best", "Meilleures performances"], ["name", "Nom"]] as const;
const DAY = 86_400_000;
/** What the page shows, kept from one visit to the next. */
const shown = { query: "", category: "", sort: "group" as typeof SORTS[number][0] };

interface Best { exercise: Exercise; record: WorkoutRecord; performance: number; steps: { date: number; value: number }[] }

/** The climb of a record, step by step up to today, as a small curve in the colour of its muscle group. */
function climb(steps: Best["steps"], now: number) {
  if (steps.length < 2) return "";
  const from = steps[0].date, span = Math.max(1, now - from), low = steps[0].value, range = steps.at(-1)!.value - low;
  const x = (date: number) => ((date - from) / span * 100).toFixed(1), y = (value: number) => (30 - (value - low) / range * 26).toFixed(1);
  const line = steps.map((s, i) => i ? `H${x(s.date)}V${y(s.value)}` : `M0 ${y(s.value)}`).join("") + "H100";
  return `<svg class="d-climb" viewBox="0 0 100 34" preserveAspectRatio="none" aria-hidden="true"><path class="area" d="${line}V34H0Z"/><path class="line" d="${line}"/></svg>`;
}

const art = (category: string) => { const c = categoryOf(category); return c ? `<img src="img/${c.image}.webp" alt="">` : icon("dumbbell"); };
const accent = (category: string) => `--accent:${categoryOf(category)?.color ?? "var(--gray)"}`;
/** "200<small>kg</small>": the figure large, its unit small. */
const load = (x: Best) => esc(loadLabel(x.exercise, x.record)).replace(/\s?kg$/, "<small>kg</small>");
const reps = (x: Best) => `× ${x.record.reps} répétition${x.record.reps > 1 ? "s" : ""}${x.exercise.isBodyweight && x.record.weight ? ` ${x.record.weight > 0 ? "lestée" : "assistée"}${x.record.reps > 1 ? "s" : ""}` : ""}`;
const gain = (x: Best) => x.steps.length > 1 ? x.steps.at(-1)!.value - x.steps.at(-2)!.value : null;

function card(x: Best, favorite: boolean, now: number) {
  return `<button class="d-pr" data-pr="${x.record.id}" style="${accent(x.exercise.category)}">
    <span class="d-pr-top"><span class="d-art">${art(x.exercise.category)}</span><b>${esc(x.exercise.name)}</b>${favorite ? `<span class="sr-only">Favori</span><span class="heart">${icon("heartOn")}</span>` : `<span class="cup">${icon("trophy")}</span>`}</span>
    <span class="d-pr-mid"><span><strong>${load(x)}</strong><small>${esc(reps(x))}</small></span>${climb(x.steps, now)}</span>
    <span class="d-pr-foot"><span>${esc(relativeTime(x.record.date))}</span>${x.record.note?.trim() ? `<span class="sr-only">Note</span>${icon("note")}` : ""}<span>Performance ${num(x.performance, 1)} kg</span></span>
  </button>`;
}

/** The latest record, or the two next to it: larger, with the muscle group drawn and what it gained on the one before. */
function highlight(x: Best) {
  const up = gain(x);
  return `<button class="d-hero" data-pr="${x.record.id}" style="${accent(x.exercise.category)}">
    <span class="d-hero-text"><span class="when">${icon("trophy")} ${esc(relativeTime(x.record.date))}</span><b>${esc(x.exercise.name)}</b><strong>${load(x)}</strong><small>${esc(reps(x))}</small>
      <span class="gain">${up ? `+${num(up, up < 1 ? 2 : 1)} kg de performance sur le précédent` : "Premier record"}</span></span>
    <span class="d-hero-art">${art(x.exercise.category)}</span></button>`;
}

export function personalBestView(main: HTMLElement) {
  const { exercises, records, favoriteRecordIds } = store.data();
  const favorites = new Set(favoriteRecordIds ?? []), now = Date.now(), byExercise = groupBy(records, r => r.exerciseId);
  const all: Best[] = personalRecords(exercises, records).map(x => ({ ...x, steps: recordSteps(x.exercise, byExercise.get(x.exercise.id) ?? []) }));
  const recent = all.toSorted((a, b) => b.record.date - a.record.date || b.record.id - a.record.id);
  const month = all.filter(x => now - x.record.date < 30 * DAY).length;
  const info = `<button class="d-btn square quiet" data-methods aria-label="Comment Track calcule les records" title="Comment Track calcule">${icon("info")}</button>`;
  if (!all.length) {
    main.innerHTML = `${pageHead("Records", "", info)}<section class="d-panel">${emptyPanel("Aucun record", "Tes meilleures séries apparaîtront ici dès la première série enregistrée.", `<a class="d-btn primary" href="#e">Voir les exercices</a>`)}</section>`;
  } else {
    const groups = [...groupBy(all, x => x.exercise.category)];
    const rank = (name: string) => { const i = CATEGORIES.findIndex(c => c.name === name); return i < 0 ? 99 : i; };
    groups.sort((a, b) => rank(a[0]) - rank(b[0]));
    if (!groups.some(([name]) => name === shown.category)) shown.category = "";
    main.innerHTML = `${pageHead("Records", `${all.length} exercice${all.length > 1 ? "s" : ""}, ${month ? `${month} record${month > 1 ? "s" : ""}` : "aucun record"} ces 30 derniers jours`, info)}
      ${all.length > 3 ? `<section class="d-latest" aria-label="Derniers records">${recent.slice(0, 3).map(highlight).join("")}</section>` : ""}
      <div class="d-pr-tools">
        <div class="d-chips" role="group" aria-label="Groupe musculaire">
          <button data-group="" aria-pressed="${!shown.category}">Tous<small>${all.length}</small></button>
          ${groups.map(([name, list]) => `<button data-group="${esc(name)}" aria-pressed="${shown.category === name}">${dot(name)}${esc(name)}<small>${list.length}</small></button>`).join("")}</div>
        <label class="d-search">${icon("search")}<input type="search" placeholder="Rechercher" aria-label="Rechercher un record" value="${esc(shown.query)}"></label>
        <select aria-label="Trier par">${SORTS.map(([key, label]) => `<option value="${key}"${key === shown.sort ? " selected" : ""}>${label}</option>`).join("")}</select>
      </div><div class="d-prs"></div>`;
    const draw = () => {
      const q = catalogSearchKey(shown.query.trim());
      const keep = (x: Best) => (!shown.category || x.exercise.category === shown.category) && (!q || catalogSearchKey(x.exercise.name).includes(q));
      const grid = (list: Best[]) => `<div class="d-pr-grid">${list.map(x => card(x, favorites.has(x.record.id), now)).join("")}</div>`;
      const heavy = (list: Best[]) => list.toSorted((a, b) => b.performance - a.performance);
      let html: string;
      if (shown.sort === "group") html = groups.map(([name, list]) => [name, heavy(list.filter(keep))] as const).filter(([, list]) => list.length)
        .map(([name, list]) => `<section style="${accent(name)}"><h2>${esc(name)}<small>${list.length}</small></h2>${grid(list)}</section>`).join("");
      else {
        const list = (shown.sort === "recent" ? recent : shown.sort === "best" ? heavy(all) : all.toSorted((a, b) => a.exercise.name.localeCompare(b.exercise.name, "fr"))).filter(keep);
        html = list.length ? grid(list) : "";
      }
      main.querySelector(".d-prs")!.innerHTML = html || `<p class="d-nothing">Aucun record trouvé.</p>`;
      main.querySelectorAll<HTMLElement>("[data-group]").forEach(b => b.setAttribute("aria-pressed", String(b.dataset.group === shown.category)));
    };
    draw();
    main.addEventListener("input", event => {
      const field = event.target as HTMLInputElement | HTMLSelectElement;
      if (field.type === "search") shown.query = field.value; else shown.sort = field.value as typeof shown.sort;
      draw();
    });
    main.addEventListener("click", event => { const b = (event.target as Element).closest<HTMLElement>("[data-group]"); if (b) { shown.category = b.dataset.group!; draw(); } });
  }
  main.addEventListener("click", event => {
    const target = event.target as Element;
    if (target.closest("[data-methods]")) return methodsDialog();
    const id = Number(target.closest<HTMLElement>("[data-pr]")?.dataset.pr), pr = all.find(x => x.record.id === id);
    if (pr) recordSheet(pr.exercise, pr.record, pr.performance);
  });
}
