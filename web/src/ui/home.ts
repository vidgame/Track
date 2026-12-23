// Home (DashboardScreen.kt): logo and profile avatar, 30-day progress of each muscle group as a row of cards,
// then the exercises (most recently trained first) with a category filter, or a search that replaces it.
import { CATEGORIES, catalogSearchKey, categoryOf } from "../domain/catalog.ts";
import { buildDashboardExerciseRows, calculateCategoryProgress } from "../domain/history.ts";
import * as store from "../store.ts";
import * as cloud from "../cloud/session.ts";
import { exerciseDialog } from "./dialogs.ts";
import { $, esc, icon, siteLinks } from "./dom.ts";

let filter: string | null = null;
let searching = false;
let query = "";

const TREND_UP = '<svg class="i trend up" viewBox="0 0 24 24" aria-hidden="true"><path d="m3 17 6-6 4 4 8-8"/><path d="M15 7h6v6"/></svg>';
const TREND_DOWN = '<svg class="i trend down" viewBox="0 0 24 24" aria-hidden="true"><path d="m3 7 6 6 4-4 8 8"/><path d="M15 17h6v-6"/></svg>';

export function categoryThumb(name: string) {
  const c = categoryOf(name);
  return `<span class="thumb" style="background:${c ? `${c.color}14` : "var(--elevated)"}">${c ? `<img src="img/${c.image}.webp" alt="">` : icon("trophy")}</span>`;
}

const exerciseCount = (n: number) => `${n} exercice${n > 1 ? "s" : ""}`;

export function homeView(main: HTMLElement) {
  const s = store.data();
  const progress = calculateCategoryProgress(s.exercises, s.records);
  const account = cloud.currentAccount();
  main.innerHTML = `
    <h1 class="sr-only">Mes exercices</h1>
    <header class="home-top"${searching ? " hidden" : ""}>
      <img class="home-logo" src="img/logo.webp" alt="Track">
      <a class="badge-stage" href="#p/s" title="Version candidate 1.0 : dernières vérifications avant la version finale">Bêta</a>
      <a class="avatar" href="#p" aria-label="Profil et données">${account?.photo ? `<img src="${esc(account.photo)}" alt="" referrerpolicy="no-referrer">` : icon("user")}</a>
    </header>
    <div class="home-stats"${searching ? " hidden" : ""}>
      <h2>Progression 30 jours</h2>
      <div class="stat-cards">${CATEGORIES.map(c => {
        const p = progress.get(c.name) ?? null;
        const tone = p == null ? "" : p > 0 ? "up" : p < 0 ? "down" : "";
        return `<button class="stat-card${filter === c.name ? " on" : ""}" style="--accent:${c.color}" data-filter="${esc(c.name)}" aria-pressed="${filter === c.name}"
          aria-label="${esc(`${c.name} : ${p == null ? "pas assez de données" : `${p > 0 ? "+" : ""}${p} % sur 30 jours`}. Filtrer les exercices.`)}">
          <span class="stat-card-top"><img src="img/${c.image}.webp" alt="">${p == null ? "" : p > 0 ? TREND_UP : TREND_DOWN}</span>
          <span><small>${esc(c.name)}</small><b class="${tone}">${p == null ? "--" : `${p > 0 ? "+" : ""}${p}%`}</b></span>
        </button>`;
      }).join("")}</div>
    </div>
    <div class="list-head">
      <div><h2>Mes exercices</h2><small class="muted count"></small></div>
      <button class="icon-btn small${searching ? " accent" : ""}" data-search aria-pressed="${searching}" aria-label="Rechercher">${icon("search")}</button>
    </div>
    ${searching ? `<label class="search-field">${icon("search")}<input type="search" placeholder="Rechercher un exercice" aria-label="Rechercher un exercice" value="${esc(query)}" enterkeyhint="search">
        <button class="clear" data-clear aria-label="${query ? "Effacer la recherche" : "Fermer la recherche"}">${icon("close")}</button></label>
        <p class="hint results"></p>`
      : `<div class="chips filters">
        <button class="chip${filter == null ? " on" : ""}" data-filter="">Tout</button>
        ${CATEGORIES.map(c => `<button class="chip cat${filter === c.name ? " on" : ""}" style="--accent:${c.color}" data-filter="${esc(c.name)}" aria-pressed="${filter === c.name}">${esc(c.name)}</button>`).join("")}
      </div>`}
    <div class="exercise-list"></div>
    ${searching ? "" : `${siteLinks("site-links")}<button class="fab" data-add aria-label="Ajouter">${icon("plus")}<span class="fab-label">Ajouter un exercice</span></button>`}`;

  const rows = buildDashboardExerciseRows(s.exercises, s.records);
  const drawList = () => {
    const q = catalogSearchKey(query.trim());
    // While searching, the category filter is ignored (the whole list is searched), as on the phone.
    const shown = rows.filter(r => (searching || filter == null || r.exercise.category === filter) && (!q || catalogSearchKey(r.exercise.name).includes(q)));
    $(".count", main).textContent = exerciseCount(shown.length);
    const results = main.querySelector(".results");
    if (results) results.textContent = query.trim() ? `${shown.length} résultat(s)` : "Tous les exercices";
    $(".exercise-list", main).innerHTML = shown.length ? shown.map(r => {
      const c = categoryOf(r.exercise.category);
      const trend = r.progress > 0 ? "up" : "down";
      return `<a class="exercise-card" href="#e/${r.exercise.id}" style="--accent:${c?.color ?? "var(--blue)"}">
        ${categoryThumb(r.exercise.category)}
        <span class="grow"><b>${esc(r.exercise.name)}</b><small>${esc(r.exercise.category)}</small></span>
        ${r.progress ? `<span class="trend-pill ${trend}">${r.progress > 0 ? TREND_UP : TREND_DOWN}${r.progress > 0 ? "+" : ""}${r.progress}%</span>` : `<span class="chev">${icon("chevron")}</span>`}
      </a>`;
    }).join("")
      : s.exercises.length ? `<p class="empty">Aucun exercice trouvé.</p>`
      : `<div class="empty"><b>Bienvenue dans Track</b>Ajoute ton premier exercice avec le bouton +, ou importe tes données du téléphone depuis le profil.</div>`;
  };
  drawList();

  const redraw = () => dispatchEvent(new HashChangeEvent("hashchange"));
  const input = main.querySelector<HTMLInputElement>("input[type=search]");
  if (input) {
    input.addEventListener("input", () => {
      const hadText = !!query; query = input.value; drawList();
      if (hadText !== !!query) $("[data-clear]", main).setAttribute("aria-label", query ? "Effacer la recherche" : "Fermer la recherche");
    });
    input.addEventListener("keydown", event => { if (event.key === "Escape") { searching = false; query = ""; redraw(); } });
    if (document.activeElement === document.body || document.activeElement?.closest("[data-search]") || !document.activeElement) input.focus();
  }
  main.addEventListener("click", event => {
    const target = event.target as Element;
    const f = target.closest<HTMLElement>("[data-filter]");
    if (f) {
      const value = f.dataset.filter || null;
      filter = filter === value ? null : value;
      const index = [...main.querySelectorAll("[data-filter]")].indexOf(f);
      redraw();
      document.querySelectorAll<HTMLElement>("main [data-filter]")[index]?.focus();
    } else if (target.closest("[data-search]")) {
      searching = !searching; query = "";
      redraw();
      if (searching) document.querySelector<HTMLInputElement>("main input[type=search]")?.focus();
      else document.querySelector<HTMLElement>("main [data-search]")?.focus();
    } else if (target.closest("[data-clear]")) {
      if (query) { query = ""; input!.value = ""; drawList(); input!.focus(); }
      else { searching = false; redraw(); document.querySelector<HTMLElement>("main [data-search]")?.focus(); }
    } else if (target.closest("[data-add]")) {
      exerciseDialog(undefined, created => { location.hash = `#e/${created.id}`; });
    }
  });
}
