// Home (DashboardScreen.kt): 30-day progress of each muscle group, then the exercises, the most recently trained first.
import { CATEGORIES, catalogSearchKey, categoryOf } from "../domain/catalog.ts";
import { buildDashboardExerciseRows, calculateCategoryProgress } from "../domain/history.ts";
import * as store from "../store.ts";
import { exerciseDialog } from "./dialogs.ts";
import { $, esc, icon, shortDay } from "./dom.ts";

let filter: string | null = null;
let query = "";

const percent = (p: number | null) => p == null ? `<span>–</span>` : `<span class="${p > 0 ? "up" : p < 0 ? "down" : ""}">${p > 0 ? "+" : ""}${p} %</span>`;

export function categoryThumb(name: string) {
  const c = categoryOf(name);
  return `<span class="thumb" style="background:${c ? `${c.color}22` : "var(--elevated)"}">${c ? `<img src="img/${c.image}.webp" alt="">` : icon("trophy")}</span>`;
}

export function homeView(main: HTMLElement) {
  const s = store.data();
  const progress = calculateCategoryProgress(s.exercises, s.records);
  main.innerHTML = `
    <header class="top">
      <img class="logo" src="img/logo.webp" alt="Track"><span class="badge-alpha" title="Pré-alpha : version de test, des erreurs sont possibles">Pré-alpha</span>
      <span class="grow"></span>
      <a class="icon-btn" href="#p" aria-label="Profil et données">${icon("user")}</a>
    </header>
    <h2>Progression 30 jours</h2>
    <div class="groups">${CATEGORIES.map(c => `
      <button class="group${filter === c.name ? " on" : ""}" style="--accent:${c.color}" data-filter="${esc(c.name)}" aria-pressed="${filter === c.name}">
        <img src="img/${c.image}.webp" alt=""><b>${esc(c.name)}</b>${percent(progress.get(c.name) ?? null)}</button>`).join("")}
    </div>
    <h2>Mes exercices <span class="count"></span></h2>
    <div class="search"><input type="search" placeholder="Rechercher un exercice" aria-label="Rechercher un exercice" value="${esc(query)}"></div>
    <div class="chips">
      <button class="chip${filter == null ? " on" : ""}" data-filter="">Tout</button>
      ${CATEGORIES.map(c => `<button class="chip${filter === c.name ? " on" : ""}" data-filter="${esc(c.name)}">${esc(c.name)}</button>`).join("")}
    </div>
    <div class="card flat list"></div>
    <button class="fab" data-add aria-label="Ajouter un exercice">${icon("plus")}</button>`;

  const rows = buildDashboardExerciseRows(s.exercises, s.records);
  const drawList = () => {
    const q = catalogSearchKey(query);
    const shown = rows.filter(r => (filter == null || r.exercise.category === filter) && (!q || catalogSearchKey(r.exercise.name).includes(q)));
    $(".count", main).textContent = query ? `${shown.length} résultat(s)` : `${shown.length}`;
    const counts = new Map<number, number>();
    for (const r of s.records) counts.set(r.exerciseId, (counts.get(r.exerciseId) ?? 0) + 1);
    $(".list", main).innerHTML = shown.length ? shown.map(r => `
      <a class="row" href="#e/${r.exercise.id}">${categoryThumb(r.exercise.category)}
        <span class="grow">${esc(r.exercise.name)}<small>${esc(r.exercise.category)} · ${counts.get(r.exercise.id) ?? 0} série(s)${Number.isFinite(r.latestDate) ? ` · ${esc(shortDay(r.latestDate))}` : ""}</small></span>
        <span class="end">${r.progress ? `<span class="${r.progress > 0 ? "up" : "down"}">${r.progress > 0 ? "+" : ""}${r.progress} %</span>` : ""}</span>${icon("chevron")}</a>`).join("")
      : s.exercises.length ? `<p class="empty">Aucun exercice trouvé.</p>`
      : `<div class="empty"><b>Bienvenue dans Track</b>Ajoute ton premier exercice avec le bouton +, ou importe tes données du téléphone depuis le profil.</div>`;
  };
  drawList();

  $("input[type=search]", main).addEventListener("input", event => { query = (event.target as HTMLInputElement).value; drawList(); });
  main.addEventListener("click", event => {
    const target = event.target as Element;
    const f = target.closest<HTMLElement>("[data-filter]");
    if (f) {
      const value = f.dataset.filter || null;
      filter = filter === value ? null : value;
      homeView(main);
    } else if (target.closest("[data-add]")) {
      exerciseDialog(undefined, created => { location.hash = `#e/${created.id}`; });
    }
  });
}
