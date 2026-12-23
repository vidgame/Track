// Monthly Rewind (MonthlyRewindScreen.kt): a full-screen story of the month just finished, offered once on the first
// launch of a new month, and kept in "Mes rewinds" from the profile. The phone's steps page needs its pedometer: the
// site shows the five other pages.
import { buildMonthlyRewind, hasActivity, isEligible, lengthOfMonth, pendingRewindMonth, rewindMonths, type MonthlyRewind, type YearMonth } from "../domain/rewind.ts";
import { buildYearRewind, isYearEligible, rewindYears, yearRewindSeason } from "../domain/yearRewind.ts";
import { dayKey } from "../domain/history.ts";
import * as store from "../store.ts";
import * as cloud from "../cloud/session.ts";
import { pref, setPref } from "../storage.ts";
import { openDialog } from "./dialogs.ts";
import { $, esc, icon } from "./dom.ts";
import { weightLabel } from "./exercise.ts";
import { yearRewindCard, yearRewindDialog } from "./yearRewind.ts";

const ACCENTS = ["#C3FF74", "#B5A0FF", "#FFC56E", "#76D9FF", "#C3FF74"];
const CATEGORY_COLORS = ["#B5A0FF", "#76D9FF", "#FF96BF", "#FFC56E"];
const PAGES = 5;
const PAGE_MS = 10_000;
const whole = new Intl.NumberFormat("fr-FR", { maximumFractionDigits: 0 });
const decimal = new Intl.NumberFormat("fr-FR", { maximumFractionDigits: 1 });
const monthName = (month: YearMonth) => new Intl.DateTimeFormat("fr-FR", { month: "long", year: "numeric", timeZone: "UTC" }).format(Date.parse(`${month}-01`));
const capitalized = (text: string) => text.charAt(0).toLocaleUpperCase("fr-FR") + text.slice(1);
const plural = (n: number, one: string, other: string) => n < 2 ? one : other;

const owner = () => cloud.currentAccount()?.uid ?? "guest";
const viewedKey = () => `rewind.viewed.${owner()}`;
const viewedYearsKey = () => `rewind.years.${owner()}`;
const today = () => dayKey(Date.now());

function summary(month: YearMonth) {
  const s = store.data();
  return buildMonthlyRewind(s.exercises, s.records, month, today());
}

/** At launch: the year from December 25 to January 30, then the month just finished. */
export function offerRewinds() {
  if (!offerYearRewind()) offerMonthlyRewind();
}

/** The rewind of the holidays, once per account and browser; tells whether it is shown. */
function offerYearRewind() {
  const key = viewedYearsKey(), viewed = pref<number[]>(key, []);
  const year = yearRewindSeason(today());
  if (year == null || viewed.includes(year) || document.querySelector("dialog[open]")) return false;
  const s = store.data();
  const data = buildYearRewind(s.exercises, s.records, year, today());
  if (!isYearEligible(data)) return false;
  const screen = location.hash;
  yearRewindDialog(data, () => setPref(key, [...viewed, year].slice(-24)))
    // In January, the rewind of December follows, unless the user went to another screen (browser's back button).
    .addEventListener("close", () => { if (location.hash === screen) offerMonthlyRewind(); });
  return true;
}

/** On the first launch of a month, the month just finished, once per account and browser (as on the phone). */
function offerMonthlyRewind() {
  const viewed = pref<YearMonth[]>(viewedKey(), []);
  const month = pendingRewindMonth(today(), viewed);
  if (!month || document.querySelector("dialog[open]")) return;
  const data = summary(month);
  if (!isEligible(data, today()) || !hasActivity(data)) return;
  rewindStory(data, () => setPref(viewedKey(), [...viewed, month].slice(-24)));
}

/** "Mes rewinds": the years, then every completed month with sustained training, most recent first. */
export function rewindLibrary() {
  const s = store.data();
  const months = rewindMonths(s.exercises, s.records, today()).slice(0, 36);
  const years = rewindYears(s.exercises, s.records, today());
  openDialog(`<div class="rewind-library">
      <div class="rewind-library-top"><h3>Mes rewinds</h3><button type="button" class="icon-btn plain" data-close aria-label="Fermer mes rewinds">${icon("close")}</button></div>
      <p class="muted">Tes bilans, mois après mois.</p>
      ${months.length || years.length ? `<div class="rewind-months">${years.map((year, i) => yearRewindCard(year, i === 0)).join("")}${months.map(m => `<button type="button" class="rewind-month" data-month="${m}">${icon("sparkle")}<span>${esc(capitalized(monthName(m)))}</span>${icon("chevron")}</button>`).join("")}</div>`
        : `<p class="muted rewind-empty">Ton premier rewind apparaîtra ici après un mois d’entraînement régulier (au moins 4 jours sur deux semaines).</p>`}
    </div>`, (d, close) => {
    d.classList.add("rewind-library-dialog");
    d.addEventListener("click", event => {
      const target = event.target as Element;
      const month = target.closest<HTMLElement>("[data-month]")?.dataset.month;
      const year = target.closest<HTMLElement>("[data-year]")?.dataset.year;
      const screen = location.hash;
      if (year) {
        close();
        yearRewindDialog(years.find(y => y.year === Number(year))!)
          .addEventListener("close", () => { if (location.hash === screen) rewindLibrary(); });
      }
      if (month) { close(); rewindStory(summary(month), () => rewindLibrary()); }
    });
  });
}

// ---------- graphics ----------

function orbit(accent: string, size: number, center = "") {
  const r = 45;
  const dots = Array.from({ length: 36 }, (_, i) => {
    const a = i * 10 * Math.PI / 180, big = i % 3 === 0;
    return `<circle cx="${(50 + Math.cos(a) * r).toFixed(2)}" cy="${(50 + Math.sin(a) * r).toFixed(2)}" r="${big ? 1.6 : 0.6}" fill="${accent}" fill-opacity="${big ? 0.8 : 0.25}"/>`;
  }).join("");
  return `<span class="rewind-orbit" style="width:${size}px;height:${size}px" aria-hidden="true">
    <svg viewBox="0 0 100 100"><circle cx="50" cy="50" r="${r}" fill="${accent}" fill-opacity=".06" stroke="${accent}" stroke-opacity=".3" stroke-width=".5"/>
      <circle cx="50" cy="50" r="${r * 0.77}" fill="none" stroke="${accent}" stroke-opacity=".14" stroke-width=".5"/>
      <g class="spin">${dots}</g><g class="spin-back"><circle cx="${50 + r}" cy="50" r="3" fill="#F6F4ED"/></g></svg>${center}</span>`;
}

function calendar(d: MonthlyRewind) {
  const days = lengthOfMonth(d.month);
  const offset = (new Date(Date.parse(`${d.month}-01`)).getUTCDay() + 6) % 7;
  const trained = new Set(d.trainingDays);
  const cells: string[] = [];
  for (let i = 0; i < offset; i++) cells.push(`<span></span>`);
  for (let day = 1; day <= days; day++) {
    const future = `${d.month}-${String(day).padStart(2, "0")}` > d.through;
    cells.push(`<span class="day${trained.has(day) ? " on" : ""}${future ? " future" : ""}">${day}</span>`);
  }
  return `<div class="rewind-calendar" role="img" aria-label="${d.trainingDays.length} jours d’entraînement sur ${days}">
    ${["L", "M", "M", "J", "V", "S", "D"].map(l => `<b>${l}</b>`).join("")}${cells.join("")}</div>`;
}

function volumeBars(d: MonthlyRewind) {
  const max = Math.max(d.previousVolumeKg, d.volumeKg, 1);
  return `<div class="rewind-volume" role="img" aria-label="Volume : ${whole.format(d.previousVolumeKg)} kg le mois précédent, ${whole.format(d.volumeKg)} kg ce mois-ci">
    ${[[d.previousVolumeKg, "MOIS PRÉCÉDENT", false], [d.volumeKg, "CE BILAN", true]].map(([v, label, current]) => `<div class="${current ? "current" : ""}">
      <span>${whole.format(v as number)} kg</span><i style="--h:${(110 * (v as number) / max + 3).toFixed(1)}px"></i><small>${label}</small></div>`).join("")}</div>`;
}

function categoryBar(d: MonthlyRewind, accent: string) {
  const colors = [accent, ...CATEGORY_COLORS];
  return `<div class="rewind-split" aria-hidden="true">${d.categories.map(([, n], i) => `<i style="flex:${n};background:${colors[i % colors.length]}"></i>`).join("")}</div>
    <ul class="rewind-legend">${d.categories.map(([name, n], i) => `<li><i style="background:${colors[i % colors.length]}"></i><span>${esc(name)}</span><em>${whole.format(n / d.setCount * 100)} %</em></li>`).join("")}</ul>`;
}

const title = (text: string) => `<h2 class="rewind-title">${text.split("\n").map(esc).join("<br>")}</h2>`;
const big = (value: string, label: string) => `<p class="rewind-big"><b>${esc(value)}</b><span>${esc(label)}</span></p>`;
const note = (text: string) => `<p class="rewind-note">${esc(text)}</p>`;
const pill = (text: string) => `<span class="rewind-pill">${esc(text)}</span>`;
const stats = (items: [string, string][]) => `<div class="rewind-stats">${items.map(([v, l]) => `<p><b>${esc(v)}</b><span>${esc(l)}</span></p>`).join("")}</div>`;

function page(d: MonthlyRewind, index: number, accent: string) {
  const name = monthName(d.month);
  const kicker = ["", "01 / LA RÉGULARITÉ", "02 / LES RECORDS", "03 / LE TRAVAIL ACCOMPLI", "04 / TON EMPREINTE"][index] || name.toLocaleUpperCase("fr-FR");
  const head = `<p class="rewind-kicker">${esc(kicker)}</p>`;
  switch (index) {
    case 0: return `${head}${title("Un mois.\nTa progression.")}
      <div class="rewind-hero">${orbit(accent, 255, `<span class="rewind-logo"><b>RE</b><b>WIND</b></span>`)}</div>
      <p class="rewind-lead">Chaque série compte.<br>Voici ce que tu as construit.</p>
      <div class="rewind-pills">${pill(`${d.trainingDays.length} ${plural(d.trainingDays.length, "jour", "jours")} d’entraînement`)}${pill(`${d.records.length} PR`)}</div>
      ${note("Ton bilan mensuel")}`;
    case 1: return `${head}${title(d.trainingDays.length ? "Tu as répondu\nprésent." : "Tout commence\npar une séance.")}
      ${big(whole.format(d.trainingDays.length), "jours d’entraînement")}${calendar(d)}
      ${stats([[String(d.setCount), "séries enregistrées"], [String(d.longestStreak), "jours consécutifs max."]])}
      ${note(`Un jour coloré = au moins une série. ${d.previousTrainingDays} ${plural(d.previousTrainingDays, "jour", "jours")} d’entraînement le mois précédent.`)}`;
    case 2: {
      const top = d.records.slice(0, 3);
      return `${head}${title(d.records.length ? "Tes limites ont\nbougé." : "Les bases\nde tes futurs PR.")}
        <div class="rewind-pr-head">${orbit(accent, 125, `<span class="rewind-trophy">${icon("trophy")}</span>`)}${big(String(d.records.length), "exercices avec un nouveau PR")}</div>
        ${d.records.length ? `${top.map(pr => `<div class="rewind-pr"><span><b>${esc(pr.exercise.name)}</b><small>${esc(pr.exercise.isBodyweight
            // Same label as the history: "PDC 82,5 kg − 10 kg" for an assisted set (not "+ -10 kg").
            ? `${weightLabel(pr.exercise, pr.record)} × ${pr.record.reps}`
            : `${decimal.format(pr.record.weight)} kg × ${pr.record.reps} reps`)}</small></span>
          <em>${pr.gainPercent == null ? "PR" : `+${pr.gainPercent.toLocaleString("fr-FR", { minimumFractionDigits: 1, maximumFractionDigits: 1 })} %`}</em></div>`).join("")}
          ${note(`Progression de la performance · les ${top.length} plus fortes hausses${d.records.length > 3 ? ` sur ${d.records.length} exercices` : ""}.`)}`
        : note("Les PR comparent ta meilleure performance du mois (Epley) à tout ton historique précédent. Les premiers résultats posent ta référence.")}`;
    }
    case 3: {
      const change = d.previousVolumeKg > 0 ? (d.volumeKg / d.previousVolumeKg - 1) * 100 : null;
      return `${head}${title("Du travail.\nDu concret.")}
        ${big(decimal.format(d.volumeKg / 1000), "tonnes de volume cumulé")}${volumeBars(d)}
        ${stats([[whole.format(d.reps), "répétitions"], [String(d.exerciseCount), "exercices pratiqués"]])}
        ${change == null ? "" : `<div class="rewind-pills">${pill(`${change >= 0 ? "+" : ""}${whole.format(change)} % de volume vs mois précédent`)}</div>`}
        ${note("Volume = charge × répétitions, poids du corps inclus s’il est renseigné. Comparaison avec le mois précédent.")}`;
    }
    default: return `${head}${title("C’est ton mois.\nSois-en fier.")}
      ${stats([[String(d.trainingDays.length), "jours actifs en salle"], [String(d.records.length), "nouveaux PR"]])}
      <p class="rewind-label">TA RÉPARTITION</p>
      ${d.categories.length ? categoryBar(d, accent) : note("Ton premier entraînement donnera ses couleurs à ce graphique.")}
      <p class="rewind-outro">${d.setCount ? "La suite s’écrit<br>une série à la fois." : "La prochaine page<br>s’écrit à la salle."}</p>
      ${note(`TRACK REWIND · ${name.toLocaleUpperCase("fr-FR")}`)}`;
  }
}

/** The story itself: five pages that advance every 10 s, hold or pause to read, swipe or use the arrows. */
export function rewindStory(d: MonthlyRewind, onClosed: () => void = () => {}) {
  let index = 0, paused = false, holding = false, elapsed = 0, last = performance.now(), frame = 0;
  openDialog(`<div class="rewind-story">
      <div class="rewind-progress">${Array.from({ length: PAGES }, () => `<span><i></i></span>`).join("")}</div>
      <div class="rewind-bar">
        <p><b>TRACK</b><span> / REWIND</span></p>
        <button type="button" class="icon-btn plain" data-pause></button>
        <button type="button" class="icon-btn plain" data-finish aria-label="Fermer le rewind">${icon("close")}</button>
      </div>
      <p class="rewind-source">Tes séries enregistrées · ${esc(capitalized(monthName(d.month)))}</p>
      <section class="rewind-page" aria-live="polite"></section>
      <div class="rewind-nav">
        <button type="button" class="icon-btn round" data-prev aria-label="Page précédente">${icon("back")}</button>
        <button type="button" class="rewind-next" data-next></button>
        <span class="rewind-count"></span>
      </div>
    </div>`, dialog => {
    dialog.classList.add("rewind-dialog");
    const pageHost = $(".rewind-page", dialog);
    const fills = [...dialog.querySelectorAll<HTMLElement>(".rewind-progress i")];
    const reduced = matchMedia("(prefers-reduced-motion: reduce)").matches;

    const draw = () => {
      const accent = ACCENTS[index];
      dialog.style.setProperty("--accent", accent);
      pageHost.innerHTML = page(d, index, accent);
      pageHost.scrollTop = 0;
      if (!reduced) { pageHost.classList.remove("reveal"); void pageHost.offsetWidth; pageHost.classList.add("reveal"); }
      $<HTMLButtonElement>("[data-prev]", dialog).hidden = index === 0;
      $("[data-next]", dialog).innerHTML = `${index === PAGES - 1 ? "C’est parti pour la suite" : index === 0 ? "Voir mon mois" : "La suite"} ${icon("chevron")}`;
      $(".rewind-count", dialog).textContent = `${index + 1} / ${PAGES}`;
      drawPause();
      elapsed = 0;
      paint();
    };
    const drawPause = () => {
      const button = $("[data-pause]", dialog);
      button.innerHTML = icon(paused ? "play" : "pause");
      button.setAttribute("aria-label", paused ? "Reprendre le défilement" : "Mettre en pause");
    };
    const paint = () => fills.forEach((fill, i) => {
      fill.style.width = `${i < index || (i === index && index === PAGES - 1) ? 100 : i === index ? Math.min(elapsed / PAGE_MS, 1) * 100 : 0}%`;
    });
    // Recorded at once, not on the "close" event, which the browser fires a moment later (a reload could lose it).
    let done = false;
    const finish = () => {
      if (done) return;
      done = true;
      cancelAnimationFrame(frame);
      onClosed();
    };
    const go = (next: number) => {
      if (next >= PAGES) { finish(); dialog.close(); return; }
      index = Math.max(0, next);
      draw();
    };
    const tick = (now: number) => {
      const running = !paused && !holding && !document.hidden && index < PAGES - 1;
      if (running) elapsed += now - last;
      last = now;
      if (elapsed >= PAGE_MS) go(index + 1); else paint();
      frame = requestAnimationFrame(tick);
    };

    $("[data-pause]", dialog).addEventListener("click", () => { paused = !paused; drawPause(); });
    $("[data-next]", dialog).addEventListener("click", () => go(index + 1));
    $("[data-prev]", dialog).addEventListener("click", () => go(index - 1));
    // Holding the page pauses it (to read); a horizontal swipe turns it.
    let start: { x: number; y: number } | null = null;
    pageHost.addEventListener("pointerdown", e => { holding = true; start = { x: e.clientX, y: e.clientY }; });
    const release = (e: PointerEvent) => {
      holding = false;
      if (!start) return;
      const dx = e.clientX - start.x, dy = e.clientY - start.y;
      start = null;
      if (Math.abs(dx) > 60 && Math.abs(dx) > Math.abs(dy) * 1.5) go(index + (dx < 0 ? 1 : -1));
    };
    pageHost.addEventListener("pointerup", release);
    pageHost.addEventListener("pointercancel", () => { holding = false; start = null; });
    dialog.addEventListener("keydown", e => {
      if (e.key === "ArrowRight") { e.preventDefault(); go(index + 1); }
      else if (e.key === "ArrowLeft") { e.preventDefault(); go(index - 1); }
    });
    $("[data-finish]", dialog).addEventListener("click", () => { finish(); dialog.close(); });
    dialog.addEventListener("close", finish);
    draw();
    frame = requestAnimationFrame(tick);
  });
}
