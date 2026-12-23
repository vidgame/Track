// "Rewind des fêtes" (YearRewindScreen.kt): the year as an advent calendar in a winter setting, the opposite of the
// monthly stories (black, neon). A window swings open, then its content fills the screen: serious statistics on the
// snow, silly ones on wrapping paper. No steps here: the site has no pedometer.
import { BAUBLES_PER_TREE, MOVIE_MINUTES, REINDEER_KG, SECONDS_PER_REP, isPartialYear, isSilly, movies, partyDayLabel, reindeer, trees, yearTitle, yearWindows, type YearRewind, type YearTitle, type YearWindow } from "../domain/yearRewind.ts";
import { openDialog } from "./dialogs.ts";
import { $, esc, icon, num } from "./dom.ts";
import { weightLabel } from "./exercise.ts";

const DOOR_MS = 620;
const PAPERS = ["cranberry", "pine", "gold", "ice", "night"];
const fr = (value: number, digits = 0) => value.toLocaleString("fr-FR", { maximumFractionDigits: digits });
const plural = (n: number, one: string, other: string) => n < 2 ? one : other;
const range = (n: number) => Array.from({ length: n }, (_, i) => i);
const dateName = (options: Intl.DateTimeFormatOptions) => {
  const format = new Intl.DateTimeFormat("fr-FR", { ...options, timeZone: "UTC" });
  return (day: string) => format.format(Date.parse(day));
};
const longDate = dateName({ day: "numeric", month: "long", year: "numeric" });
const shortDate = dateName({ day: "numeric", month: "short" });
const MONTHS = range(12).map(i => dateName({ month: "long" })(`2026-${String(i + 1).padStart(2, "0")}-01`));
const WEEKDAYS = range(7).map(i => dateName({ weekday: "long" })(`2026-06-0${i + 1}`)); // June 1, 2026 is a Monday.

// ---------- texts ----------

const TITLES: Record<YearWindow, string> = {
  consistency: "Tu as tenu la cadence.",
  reindeer: "Tu as soulevé un troupeau.",
  volume: "Une année bien chargée.",
  trees: "Une rép, une boule de Noël.",
  records: "Tes records de l’année.",
  favorites: "Tes exercices fétiches.",
  partyDays: "Tout le monde fêtait. Toi, tu poussais.",
  weeks: "Semaine après semaine.",
  movies: "Des films de Noël entiers sous la barre.",
  verdict: "Le verdict du Père Noël",
};

const YEAR_TITLES: Record<YearTitle, { label: string; reason: (d: YearRewind) => string }> = {
  christmasGuard: { label: "Lutin de garde", reason: () => "Une séance le 25 décembre. Même les rennes étaient couchés." },
  metronome: { label: "Métronome des neiges", reason: d => `${d.longestWeekStreak} semaines sans en sauter une.` },
  foreman: { label: "Chef d’atelier des lutins", reason: d => `${d.trainingDays} jours d’entraînement. L’atelier tourne grâce à toi.` },
  snowplow: { label: "Déneigeuse à records", reason: d => `Un nouveau record sur ${d.recordCount} exercices. La route est dégagée.` },
  sleighEngine: { label: "Moteur du traîneau", reason: d => `${fr(d.volumeKg / 1000)} tonnes déplacées. Les rennes demandent ton programme.` },
  snowflake: { label: "Flocon prometteur", reason: () => "Toutes les avalanches commencent par un flocon." },
};

/** Number and unit shown in the open window, and in large on its page. */
function figure(window: YearWindow, d: YearRewind): [string, string] {
  const counted = (n: number, one: string, other: string): [string, string] => [fr(n), plural(n, one, other)];
  switch (window) {
    case "consistency": return counted(d.trainingDays, "jour d’entraînement", "jours d’entraînement");
    case "reindeer": return counted(reindeer(d), "renne soulevé", "rennes soulevés");
    case "volume": return [fr(d.volumeKg / 1000, 1), "tonnes de volume"];
    case "trees": return counted(trees(d), "sapin décoré", "sapins décorés");
    case "records": return counted(d.recordCount, "exercice avec un nouveau PR", "exercices avec un nouveau PR");
    case "favorites": return counted(d.exerciseCount, "exercice pratiqué", "exercices pratiqués");
    case "partyDays": return counted(d.partyDays.length, "séance un jour spécial", "séances un jour spécial");
    case "weeks": return counted(d.longestWeekStreak, "semaine d’affilée", "semaines d’affilée");
    case "movies": return [fr(movies(d), 1), plural(movies(d), "film de Noël", "films de Noël")];
    case "verdict": return [YEAR_TITLES[yearTitle(d)].label, `ton titre officiel ${d.year}`];
  }
}

// ---------- drawings ----------

const star = `<svg class="winter-star" viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="m12 2.5 2.9 6.1 6.6.9-4.8 4.6 1.2 6.6-5.9-3.2-5.9 3.2 1.2-6.6L2.5 9.5l6.6-.9z"/></svg>`;
const film = `<svg viewBox="0 0 24 24"><path fill="currentColor" d="M18 3v2h-2V3H8v2H6V3H4v18h2v-2h2v2h8v-2h2v2h2V3zM8 17H6v-2h2zm0-4H6v-2h2zm0-4H6V7h2zm10 8h-2v-2h2zm0-4h-2v-2h2zm0-4h-2V7h2z"/></svg>`;

function pine(attributes: string, { baubles = false, snow = false } = {}) {
  const tiers = range(3).map(tier => {
    const y = -14.5 - tier * 36.25, half = 50 - tier * 11;
    return `<path fill="var(--leaf, #1C5C49)" d="M${-half} ${y}H${half}L0 ${y - 58}Z"/>${snow ? `<path fill="#F3F7FC" d="M${-half * 0.45} ${y - 31.9}H${half * 0.45}L0 ${y - 58}Z"/>` : ""}
      ${baubles ? `<circle cx="${-half * 0.55}" cy="${y - 7}" r="5.5" fill="#F0B94D"/><circle cx="${half * 0.35}" cy="${y - 10}" r="5.5" fill="${tier % 2 ? "#BFDDF2" : "#FF6B7D"}"/>` : ""}`;
  });
  return `<svg ${attributes} viewBox="-52 -147 104 149"><path fill="#6B4226" d="M-7 0V-18H7V0Z"/>${tiers.join("")}</svg>`;
}

function reindeerHead(red: boolean, index: number) {
  const sides = [-1, 1].map(s => `<path d="M${3.5 * s} -7L${9 * s} -14.5M${6.3 * s} -10.8L${10.7 * s} -10" stroke="#F7E3C4" stroke-width="1.3" stroke-linecap="round"/><ellipse cx="${7.2 * s}" cy="-5.6" rx="2.8" ry="1.6" fill="#7A4A2B"/>`);
  return `<svg style="--i:${index}" viewBox="-13 -16 26 27">${sides.join("")}<ellipse cy="0.3" rx="5.5" ry="8.8" fill="#7A4A2B"/><ellipse cy="5.1" rx="4.2" ry="3.6" fill="#D9B48F"/>
    <circle cx="-2.6" cy="-2.2" r="1" fill="#16264A"/><circle cx="2.6" cy="-2.2" r="1" fill="#16264A"/><circle cy="3.5" r="${red ? 2.2 : 1.6}" fill="${red ? "#FF4B4B" : "#16264A"}"/></svg>`;
}

/** Overhead press: the bar goes up and down (still, at the top, with the system's reduce motion), its plates are baubles. */
function snowman() {
  const still = matchMedia("(prefers-reduced-motion: reduce)").matches;
  const timing = `dur="3.7s" repeatCount="indefinite" calcMode="spline" keyTimes="0;.1;.5;.6;1" keySplines="0 0 1 1;.4 0 .2 1;0 0 1 1;.4 0 .2 1"`;
  const arm = (s: number) => {
    const up = `M${6 * s} -26L${12.5 * s} -37L${11.5 * s} -48`, down = `M${6 * s} -26L${15 * s} -23.25L${11.5 * s} -28.5`;
    return `<path d="${up}" fill="none" stroke="#6B4226" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round">${still ? "" : `<animate attributeName="d" values="${[down, down, up, up, down].join(";")}" ${timing}/>`}</path>`;
  };
  const ball = (y: number, r: number) => `<circle cy="${y}" r="${r}" fill="url(#winter-ball)"/>`;
  const plate = (x: number, r: number, color: string) => `<circle cx="${x}" cy="-48" r="${r}" fill="${color}"/><circle cx="${x - r * 0.35}" cy="${-48 - r * 0.35}" r="${r * 0.24}" fill="#fff" fill-opacity=".55"/>`;
  return `<svg class="winter-snowman" viewBox="-28 -55 56 58">
    <defs><radialGradient id="winter-ball" cx=".32" cy=".3" r=".85"><stop stop-color="#fff"/><stop offset="1" stop-color="#D3E1F0"/></radialGradient></defs>
    <ellipse cy=".5" rx="13" ry="2" fill="#4C6AA8" fill-opacity=".25"/>${ball(-9.5, 10)}${ball(-24, 7.4)}${arm(-1)}${arm(1)}${ball(-35, 5.6)}
    <path fill="#B4233C" d="M-5.3 -38.6H5.3V-36.8H-5.3Z"/><circle cx="-2" cy="-35.2" r=".65" fill="#16264A"/><circle cx="2" cy="-35.2" r=".65" fill="#16264A"/>
    <path fill="#E8792B" d="M0 -34.6L5.5 -33.4L0 -33Z"/><path d="M-5 -29.8H5M3.2 -29.5L4.2 -23.5" stroke="#1C5C49" stroke-width="2.3" stroke-linecap="round"/>
    <circle cy="-14" r=".7" fill="#16264A"/><circle cy="-10" r=".7" fill="#16264A"/>
    <g>${still ? "" : `<animateTransform attributeName="transform" type="translate" values="0 19.5;0 19.5;0 0;0 0;0 19.5" ${timing}/>`}
      <path d="M-23.5 -48H23.5" stroke="#16264A" stroke-width="1.1" stroke-linecap="round"/>${[-1, 1].map(s => `${plate(17.5 * s, 5.2, "#B4233C")}${plate(22.5 * s, 3.6, "#F0B94D")}<circle cx="${11.5 * s}" cy="-48" r="1.6" fill="#D3E1F0"/>`).join("")}</g></svg>`;
}

/** Shared by the cover and the card: garland, mountains, pines, falling snow and a snowman training. */
function scene(withFigure: boolean, figureX = 50) {
  const G = 84; // Height of the horizon, in % of the picture.
  const land = (paths: string) => `<svg class="winter-land" viewBox="0 0 100 100" preserveAspectRatio="none">${paths}</svg>`;
  // On the card, the pines leave room for the year written on the left.
  const pines = ([[5, 10], [16, 14], [27, 8.5], [74, 9.4], [86, 15], [97, 10.6]] as const).filter(([x]) => Math.abs(x - figureX) > 15 && (figureX <= 50 || x > 50));
  const bulbs = range(9).map(i => {
    const t = (i + 0.5) / 9;
    return `<i class="winter-bulb" style="left:${(t * 100).toFixed(1)}%;top:${(4 * t * (1 - t) * 16).toFixed(1)}px;--n:${i}"></i>`;
  });
  const flakes = range(withFigure ? 44 : 16).map(i => `<i class="winter-flake" style="left:${(i * 73) % 101}%;--y:${(i * 47) % 100};--s:${1 + i % 3}"></i>`);
  return `<div class="winter-scene" aria-hidden="true">
    ${land(`<path fill="#4C6AA8" fill-opacity=".55" d="M0 ${G}V${G * 0.84}L22 ${G * 0.66}L42 ${G * 0.85}L66 ${G * 0.62}L100 ${G * 0.86}V${G}Z"/>
      <path fill="#BFDDF2" d="M0 ${G * 0.95}Q30 ${G * 0.84} 62 ${G * 0.95}Q85 ${G * 1.01} 100 ${G * 0.9}V100H0Z"/>`)}
    ${withFigure ? pines.map(([x, h]) => pine(`class="winter-pine" style="left:${x}%;--h:${h * 1.45}"`, { snow: true })).join("") : ""}
    ${land(`<path fill="#F3F7FC" d="M0 ${G + 1}Q50 ${G - 3} 100 ${G + 2}V100H0Z"/>`)}
    ${withFigure ? `<div class="winter-figure" style="left:${figureX}%">${snowman()}</div>
      <svg class="winter-wire" viewBox="0 0 100 100" preserveAspectRatio="none"><path d="M0 0Q50 100 100 0"/></svg>${bulbs.join("")}` : ""}
    ${flakes.join("")}</div>`;
}

// ---------- pages ----------

const lead = (text: string) => `<p class="winter-lead">${esc(text)}</p>`;
const note = (text: string) => `<p class="winter-note">${esc(text)}</p>`;
const stats = (items: [string, string][]) => `<div class="winter-stats">${items.map(([value, label]) => `<p><b>${esc(value)}</b><span>${esc(label)}</span></p>`).join("")}</div>`;
/** Podium row: a gold bauble, then cranberry, then pine. */
const row = (rank: number, title: string, subtitle: string, value: string) => `<li><i class="${["gold", "cranberry", "pine"][rank]}">${rank + 1}</i>
  <span><b>${esc(title)}</b><small>${esc(subtitle)}</small></span><em>${esc(value)}</em></li>`;
const bar = (label: string, value: string, share: number, className: string) => `<div class="winter-bar ${className}"><p><b>${esc(label)}</b><span>${esc(value)}</span></p><div><i style="width:${(share * 100).toFixed(1)}%"></i></div></div>`;

/** Bars drawn as candles: the tallest one is lit. */
function candles(values: number[], names: string[], label: string) {
  const max = Math.max(...values, 1), best = values.indexOf(Math.max(...values));
  return `<div class="winter-candles" role="img" aria-label="${esc(`${label} : ${names.map((name, i) => `${name} ${values[i]}`).join(", ")}`)}">
    ${values.map((value, i) => `<div${i === best ? ` class="lit"` : ""}>${i === best ? `<svg viewBox="0 0 12 20"><path fill="#E8792B" d="M6 0Q13.2 13 6 17Q-1.2 13 6 0"/></svg>` : ""}<span>${value}</span><i style="--h:${(value / max).toFixed(3)}"></i><b>${names[i][0].toLocaleUpperCase("fr-FR")}</b></div>`).join("")}</div>`;
}

function body(window: YearWindow, d: YearRewind): string {
  switch (window) {
    case "consistency": return candles(d.monthlyDays, MONTHS, "Jours d’entraînement par mois")
      + lead(`Ton mois le plus actif : ${MONTHS[d.monthlyDays.indexOf(Math.max(...d.monthlyDays))]}.`);
    case "reindeer": return `<div class="winter-herd" aria-hidden="true">${range(Math.min(reindeer(d), 12)).map(i => reindeerHead(i === 0, i)).join("")}</div>`
      + lead("Un par un, à la main, sans en vexer aucun.")
      + note(`1 renne = ${REINDEER_KG} kg. Volume de l’année : ${fr(d.volumeKg)} kg.`);
    case "volume": {
      const max = Math.max(d.volumeKg, d.previousVolumeKg), change = (d.volumeKg / d.previousVolumeKg - 1) * 100;
      return (d.previousVolumeKg > 0 ? bar(String(d.year - 1), `${fr(d.previousVolumeKg)} kg`, d.previousVolumeKg / max, "thick before") + bar(String(d.year), `${fr(d.volumeKg)} kg`, d.volumeKg / max, "thick")
          + lead(`${change >= 0 ? "+" : ""}${fr(change)} % par rapport à ${d.year - 1}, à la même date.`) : "")
        + stats([[fr(d.setCount), plural(d.setCount, "série enregistrée", "séries enregistrées")], [fr(d.reps), plural(d.reps, "répétition", "répétitions")]])
        + note("Volume = charge × répétitions, poids du corps inclus s’il est renseigné.");
    }
    case "trees": return `<div class="winter-forest" aria-hidden="true">${range(Math.min(trees(d), 14)).map(i => pine(`style="--i:${i}"`, { baubles: true })).join("")}</div>`
      + lead("À ce rythme, c’est toi qui décores la forêt.")
      + note(`1 répétition = 1 boule, ${BAUBLES_PER_TREE} boules par sapin. Tu as fait ${fr(d.reps)} répétitions.`);
    case "records": return `<ol class="winter-podium">${d.records.map((pr, i) => row(i, pr.exercise.name,
        pr.exercise.isBodyweight ? `${weightLabel(pr.exercise, pr.record)} × ${pr.record.reps}` : `${num(pr.record.weight)} kg × ${pr.record.reps} reps`,
        pr.gainPercent == null ? "PR" : `+${fr(pr.gainPercent, 1)} %`)).join("")}</ol>`
      + note("Meilleure performance de l’année (Epley) comparée à tout ce que tu avais fait avant.");
    case "favorites": return `<ol class="winter-podium">${d.topExercises.map(([name, sets], i) => row(i, name, `${sets} ${plural(sets, "série", "séries")}`, `${fr(sets * 100 / d.setCount)} %`)).join("")}</ol>
      <h3>Ta répartition</h3>${d.categories.map(([name, sets], i) => bar(name, `${fr(sets * 100 / d.setCount)} %`, sets / d.categories[0][1], i ? "other" : "")).join("")}`;
    case "partyDays": return `<ul class="winter-parties">${d.partyDays.map(day => `<li>${star}<b>${esc(partyDayLabel(day))}</b><span>${esc(shortDate(day))}</span></li>`).join("")}</ul>`
      + lead("La salle devait être très calme.");
    case "weeks": return candles(d.weekdayDays, WEEKDAYS, "Jours d’entraînement par jour de la semaine")
      + lead(`Ton jour préféré : ${WEEKDAYS[d.weekdayDays.indexOf(Math.max(...d.weekdayDays))]}.`)
      + note("Une semaine compte dès qu’elle contient au moins une séance.");
    case "movies": return `<div class="winter-films" aria-hidden="true">${range(Math.min(Math.max(Math.floor(movies(d)), 1), 18)).map(i => `<i style="--i:${i}">${film}</i>`).join("")}</div>`
      + lead("Même intrigue à chaque fois : ça descend, ça remonte, et tout finit bien.")
      + note(`${fr(d.reps)} répétitions × ${SECONDS_PER_REP} s d’effort, pour un film de ${MOVIE_MINUTES} min.`);
    case "verdict": {
      const title = YEAR_TITLES[yearTitle(d)];
      return `<div class="winter-medal">${star}<b>${esc(title.label)}</b><p>${esc(title.reason(d))}</p></div>`
        + (d.setCount ? stats([figure("consistency", d), figure("volume", d), [fr(d.recordCount), plural(d.recordCount, "nouveau PR", "nouveaux PR")], figure("weeks", d)]) : "")
        + lead(`Repose-toi, mange une clémentine, et rendez-vous en ${d.year + 1}.`);
    }
  }
}

/** Serious statistics on the snow, silly ones on wrapping paper (never the night, kept for the verdict). */
const paper = (window: YearWindow, index: number) => window === "verdict" ? "night" : !isSilly(window) ? "snow" : PAPERS[index % PAPERS.length].replace("night", "cranberry");

function page(window: YearWindow, index: number, d: YearRewind, last: boolean) {
  const [value, unit] = figure(window, d);
  return `<div class="winter-page-top"><span class="winter-kind">${window === "verdict" ? "Dernière fenêtre" : isSilly(window) ? "Statistique loufoque" : "Statistique sérieuse"}</span>
      <button type="button" class="winter-close" data-back aria-label="Revenir au calendrier">${icon("close")}</button></div>
    <div class="winter-page-scroll"><div class="winter-page-content">
      <div class="winter-page-head"><h2 id="winter-title" tabindex="-1">${esc(TITLES[window])}</h2>
        ${window === "verdict" ? "" : `<p class="winter-big${value.length > 7 ? " long" : ""}"><b>${esc(value)}</b><span>${esc(unit)}</span></p>`}</div>
      <div class="winter-page-body">${body(window, d)}</div></div></div>
    <div class="winter-page-nav"><button type="button" class="winter-link" data-back>Calendrier</button>
      <button type="button" class="winter-next" data-next>${last ? "Bonne année !" : `Fenêtre suivante ${icon("chevron")}`}</button></div>`;
}

function door(window: YearWindow, index: number, d: YearRewind) {
  const [value, unit] = figure(window, d), last = window === "verdict";
  return `<li${last ? ` class="wide"` : ""}><button type="button" class="winter-door" data-door="${index}" aria-label="${last ? "Le verdict" : `Fenêtre ${index + 1}`}, à ouvrir">
    <span class="winter-inside${value.length > 6 ? " long" : value.length > 4 ? " medium" : ""}"><span class="sr-only">${esc(TITLES[window])}</span> <b>${esc(value)}</b> <small>${esc(unit)}</small></span>
    <span aria-hidden="true" class="winter-flap ${PAPERS[index % PAPERS.length]}">${last ? `${star}<b>Le verdict</b>` : `<b>${index + 1}</b>`}</span></button></li>`;
}

/** Card of "Mes rewinds": `featured` for the most recent one, much larger than the months. */
export const yearRewindCard = (d: YearRewind, featured: boolean) => `<button type="button" class="winter-card${featured ? " featured" : ""}" data-year="${d.year}">
  ${scene(featured, 80)}<span>${featured ? `<em>ÉDITION SPÉCIALE</em>` : ""}<strong>Rewind des fêtes</strong><b>${d.year}</b></span></button>`;

/** The calendar itself. `onSeen` runs as soon as the user closes it; the returned dialog tells when it is gone. */
export function yearRewindDialog(d: YearRewind, onSeen: () => void = () => {}) {
  const windows = yearWindows(d);
  return openDialog(`<div class="winter-calendar">
      <button type="button" class="winter-close" data-finish aria-label="Fermer le rewind">${icon("close")}</button>
      <div class="winter-cover">${scene(true)}<h2 tabindex="-1" autofocus>Le rewind des fêtes <b>${d.year}</b></h2></div>
      <div class="winter-panel"><div>
        <h3>Ton année, une fenêtre à la fois.</h3>
        <p>Un vrai bilan et quelques calculs dont personne n’avait besoin.</p>
        <ol class="winter-doors">${windows.map((window, i) => door(window, i, d)).join("")}</ol>
        <p class="winter-note">${isPartialYear(d) ? `Du 1er janvier au ${longDate(d.through)}. Les derniers jours de l’année s’ajouteront ensuite.` : "Du 1er janvier au 31 décembre, d’après tes séries enregistrées."}</p>
      </div></div>
    </div>
    <section class="winter-page" aria-labelledby="winter-title" hidden></section>`, dialog => {
    dialog.classList.add("winter-dialog");
    const calendar = $(".winter-calendar", dialog), host = $(".winter-page", dialog);
    const doors = [...dialog.querySelectorAll<HTMLElement>("[data-door]")];
    let shown = -1, opening: number | undefined;

    const show = (index: number) => {
      clearTimeout(opening);
      opening = undefined;
      shown = index;
      open(index);
      host.className = `winter-page ${paper(windows[index], index)}`;
      host.dataset.window = windows[index];
      host.innerHTML = page(windows[index], index, d, index === windows.length - 1);
      host.hidden = false;
      calendar.inert = true;
      $("h2", host).focus({ preventScroll: true });
    };
    const open = (index: number) => {
      doors[index].classList.add("open");
      doors[index].removeAttribute("aria-label"); // Its title and its number are now readable.
    };
    const back = () => {
      const last = shown;
      shown = -1;
      host.hidden = true;
      calendar.inert = false;
      doors[last].focus();
    };
    // Recorded at once, not on the "close" event, which the browser fires a moment later (a reload could lose it).
    let done = false;
    const finish = () => {
      if (done) return;
      done = true;
      clearTimeout(opening);
      onSeen();
    };
    const close = () => { finish(); dialog.close(); };
    const go = (index: number) => { if (index < 0) back(); else if (index >= windows.length) close(); else show(index); };

    dialog.addEventListener("click", event => {
      const target = event.target as Element, index = target.closest<HTMLElement>("[data-door]")?.dataset.door;
      if (index != null && opening == null) {
        const wasOpen = doors[+index].classList.contains("open");
        open(+index);
        // The window swings first, then its content fills the screen.
        if (wasOpen || matchMedia("(prefers-reduced-motion: reduce)").matches) show(+index);
        else opening = window.setTimeout(() => show(+index), DOOR_MS + 120);
      } else if (target.closest("[data-next]")) go(shown + 1);
      else if (target.closest("[data-back]")) back();
      else if (target.closest("[data-finish]")) close();
    });
    dialog.addEventListener("keydown", event => {
      const step = { ArrowRight: 1, ArrowLeft: -1, ArrowDown: 3, ArrowUp: -3 }[event.key];
      if (shown >= 0) {
        if (event.key === "Escape") { event.preventDefault(); back(); }
        else if (step === 1 || step === -1) { event.preventDefault(); if (shown + step < windows.length) go(shown + step); }
      } else if (step) {
        const from = doors.indexOf(document.activeElement as HTMLElement);
        if (from < 0) return;
        event.preventDefault();
        doors[Math.min(Math.max(from + step, 0), doors.length - 1)].focus();
      }
    });
    // Android's back gesture in a page: back to the calendar.
    dialog.addEventListener("cancel", event => { if (shown >= 0) { event.preventDefault(); back(); } });
    dialog.addEventListener("close", finish);
  });
}
