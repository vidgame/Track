// Goals (what is asked, how far it is) and records (the best set of each exercise), as tables.
import { CATEGORIES, catalogSearchKey } from "../domain/catalog.ts";
import { relativeTime } from "../domain/chart.ts";
import { groupBy, type Goal } from "../domain/model.ts";
import { calculateProgressionScore } from "../domain/progression.ts";
import { goalProgress } from "../domain/stats.ts";
import * as store from "../store.ts";
import { goalDialog } from "../ui/dialogs.ts";
import { esc, icon, num } from "../ui/dom.ts";
import { weightLabel } from "../ui/exercise.ts";
import { goalMenu, goalModeLabel, goalTargetLabel, levelsDialog, methodsDialog, personalRecords, recordSheet } from "../ui/records.ts";
import { dot } from "./dashboard.ts";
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

const COLUMNS = [["name", "Exercice"], ["category", "Groupe"], ["weight", "Record"], ["performance", "Performance"], ["date", "Date"]] as const;
type Column = typeof COLUMNS[number][0];
const table = { query: "", category: "", column: "date" as Column, descending: true };

export function recordsTableView(main: HTMLElement) {
  const { exercises, records, favoriteRecordIds } = store.data();
  const favorites = new Set(favoriteRecordIds ?? []), all = personalRecords(exercises, records);
  const order = (category: string) => { const i = CATEGORIES.findIndex(c => c.name === category); return i < 0 ? 99 : i; };
  main.innerHTML = `${pageHead("Records", all.length ? "La meilleure série de chaque exercice" : "", `<button class="d-btn square quiet" data-methods aria-label="Comment Track calcule les records" title="Comment Track calcule">${icon("info")}</button>`)}
    <section class="d-panel">${all.length ? `<div class="d-tools"><label class="d-search">${icon("search")}<input type="search" placeholder="Rechercher un exercice" aria-label="Rechercher un record" value="${esc(table.query)}"></label>
        <select aria-label="Groupe musculaire"><option value="">Tous les groupes</option>${CATEGORIES.map(c => `<option${c.name === table.category ? " selected" : ""}>${esc(c.name)}</option>`).join("")}</select></div>
      <table class="d-table d-records"><thead><tr>${COLUMNS.map(([key, label]) => `<th data-column="${key}"${key === "performance" || key === "date" ? ' class="n"' : ""}><button data-sort="${key}">${label}${icon("chevron")}</button></th>`).join("")}</tr></thead><tbody></tbody></table>`
      : emptyPanel("Aucun record", "Tes meilleures séries apparaîtront ici dès la première série enregistrée.", `<a class="d-btn primary" href="#e">Voir les exercices</a>`)}</section>`;
  const draw = () => {
    const body = main.querySelector("tbody");
    if (!body) return;
    const q = catalogSearchKey(table.query.trim()), by = table.column;
    const rows = all.filter(x => (!table.category || x.exercise.category === table.category) && (!q || catalogSearchKey(x.exercise.name).includes(q)))
      .sort((a, b) => (by === "name" ? a.exercise.name.localeCompare(b.exercise.name, "fr") : by === "category" ? order(a.exercise.category) - order(b.exercise.category)
        : by === "weight" ? a.record.weight - b.record.weight : by === "performance" ? a.performance - b.performance : a.record.date - b.record.date) * (table.descending ? -1 : 1));
    main.querySelectorAll<HTMLElement>("th[data-column]").forEach(th => th.dataset.column === by ? th.setAttribute("aria-sort", table.descending ? "descending" : "ascending") : th.removeAttribute("aria-sort"));
    body.innerHTML = rows.map(({ exercise: e, record: r, performance }) => `<tr data-pr="${r.id}"><td><button data-open>${esc(e.name)}</button>${favorites.has(r.id) ? `<span class="d-fav"><span class="sr-only">Favori</span>${icon("heartOn")}</span>` : ""}</td>
      <td class="soft">${dot(e.category)}${esc(e.category)}</td><td class="fix">${esc(weightLabel(e, r))} × ${r.reps}</td><td class="n">${num(performance, 1)} kg</td><td class="n soft">${esc(relativeTime(r.date))}</td></tr>`).join("")
      || `<tr class="none"><td colspan="5">Aucun record trouvé.</td></tr>`;
  };
  draw();
  main.addEventListener("input", event => { const field = event.target as HTMLInputElement; if (field.type === "search") table.query = field.value; else table.category = field.value; draw(); });
  main.addEventListener("click", event => {
    const target = event.target as Element, sort = target.closest<HTMLElement>("[data-sort]")?.dataset.sort as Column | undefined;
    if (sort) {
      table.descending = sort === table.column ? !table.descending : sort !== "name" && sort !== "category";
      table.column = sort;
      draw();
    } else if (target.closest("[data-methods]")) methodsDialog();
    else {
      const id = Number(target.closest<HTMLElement>("[data-pr]")?.dataset.pr), pr = all.find(x => x.record.id === id);
      if (pr) recordSheet(pr.exercise, pr.record, pr.performance);
    }
  });
}
