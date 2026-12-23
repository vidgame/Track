// Tablets and computers: their own screens (this folder), not the phone's enlarged. A side bar with every page and the
// rest timer, a heading with the page's actions and the profile, then tables and panels sized for a mouse or a large
// touch screen. Phones, upright or sideways, keep src/ui.
import "./desk.css";
import * as cloud from "../cloud/session.ts";
import * as t from "../timer.ts";
import { $, esc, icon, siteLinks, type IconName } from "../ui/dom.ts";

const query = matchMedia("(min-width: 700px) and (min-height: 541px), (min-width: 1000px)");
export const isDesk = () => query.matches;
export const onLayoutChange = (listener: () => void) => query.addEventListener("change", listener);

const PAGES: [string, IconName, string][] = [
  ["#", "grid", "Tableau de bord"], ["#e", "dumbbell", "Exercices"], ["#r", "flag", "Objectifs"], ["#r/best", "trophy", "Records"], ["#t", "timer", "Minuteur"],
];
const mmss = (s: number) => `${String(Math.floor(s / 60)).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}`;

let side: HTMLElement | undefined;

/** Shows the side bar with its current page, or takes it away on a phone. */
export function drawShell(route: string, arg: string | undefined) {
  document.documentElement.dataset.layout = isDesk() ? "desk" : "phone";
  $("nav.bottom").hidden = isDesk();
  if (!isDesk()) { side?.remove(); side = undefined; return; }
  if (!side) {
    side = document.createElement("aside");
    side.className = "d-side";
    side.innerHTML = `
      <div class="d-brand"><a href="#" aria-label="Track, tableau de bord"><img src="img/logo.webp" alt=""></a>
        <a class="badge-stage" href="#p/s" title="Version candidate 1.0 : dernières vérifications avant la version finale">Bêta</a></div>
      <nav aria-label="Navigation principale">${PAGES.map(([href, name, label]) =>
        `<a href="${href}" title="${label}">${icon(name)}<span>${label}</span></a>`).join("")}</nav>
      <section class="d-rest" aria-label="Repos">
        <div class="d-rest-time"><span>Repos</span><b role="timer" aria-live="off"></b></div>
        <div class="d-bar"><i></i></div>
        <div class="d-rest-run"><button class="d-btn" data-rest-toggle></button><button class="d-btn square" data-rest-reset aria-label="Réinitialiser le repos" title="Réinitialiser">${icon("reset")}</button></div>
        <div class="d-rest-presets">${[[90, "1:30"], [120, "2:00"], [180, "3:00"]].map(([s, l]) => `<button data-rest="${s}" aria-label="Lancer un repos de ${l}">${l}</button>`).join("")}</div>
      </section>
      ${siteLinks("d-legal")}`;
    side.addEventListener("click", event => {
      const button = (event.target as Element).closest<HTMLElement>("button");
      if (!button) return;
      t.unlockAudio();
      if (button.dataset.rest) t.start(Number(button.dataset.rest));
      else if (button.hasAttribute("data-rest-reset")) t.reset();
      else if (t.timer().total > 0) t.toggle();
      else t.start(90);
    });
    $("nav.bottom").after(side);
  }
  const page = route === "" ? "#" : route === "e" ? "#e" : route === "r" ? (arg === "best" ? "#r/best" : "#r") : route === "t" ? "#t" : "";
  side.querySelectorAll<HTMLAnchorElement>("nav:not(.d-legal) a").forEach(a => {
    if (a.getAttribute("href") === page) a.setAttribute("aria-current", "page"); else a.removeAttribute("aria-current");
  });
  side.classList.toggle("no-rest", route === "t"); // the timer's own page shows it
  drawRest();
}

/** Time left, in the side bar (its narrow form shows it in place of "Minuteur"). */
export function drawRest() {
  if (!side) return;
  const left = t.remaining(), live = t.running();
  $(".d-rest b", side).textContent = mmss(left);
  $(".d-rest i", side).style.width = `${t.fractionLeft() * 100}%`;
  $("[data-rest-toggle]", side).innerHTML = live ? `${icon("pause")} Pause` : `${icon("play")} ${left > 0 && left < t.timer().total ? "Reprendre" : "Démarrer"}`;
  const tab = $("nav a[href='#t']", side);
  tab.classList.toggle("live", live);
  $("span", tab).textContent = live ? mmss(left) : "Minuteur";
}

const face = () => {
  const photo = cloud.currentAccount()?.photo;
  return photo ? `<img src="${esc(photo)}" alt="" referrerpolicy="no-referrer">` : icon("user");
};
export function drawAvatar() {
  document.querySelectorAll(".d-avatar").forEach(avatar => { avatar.innerHTML = face(); });
}

/** Heading of a page: title, a line of context, its actions, and the profile in the top right corner. */
export const pageHead = (title: string, sub = "", actions = "") => `<header class="d-head">
  <div class="d-title"><h1>${esc(title)}</h1>${sub ? `<p>${esc(sub)}</p>` : ""}</div>
  <div class="d-actions">${actions}</div>
  <a class="d-avatar" href="#p" aria-label="Profil et données" title="Profil et données"${location.hash.startsWith("#p") ? ' aria-current="page"' : ""}>${face()}</a></header>`;

/** The figures of a page in one strip: label, value, context. `value` is HTML. */
export const strip = (cells: { label: string; value: string; note?: string }[]) =>
  `<dl class="d-strip">${cells.map(c => `<div><dt>${esc(c.label)}</dt><dd>${c.value}</dd>${c.note ? `<dd class="note">${esc(c.note)}</dd>` : ""}</div>`).join("")}</dl>`;

export const emptyPanel = (title: string, text: string, action = "") =>
  `<div class="d-empty"><b>${esc(title)}</b><p>${esc(text)}</p>${action}</div>`;

/** "+4 %", coloured and signed; a dash without enough data. */
export const trend = (percent: number | null) => {
  if (percent == null) return `<span class="d-trend">–</span>`;
  const p = Math.round(percent) || 0;
  return `<span class="d-trend${p > 0 ? " up" : p < 0 ? " down" : ""}">${p > 0 ? "+" : p < 0 ? "−" : ""}${Math.abs(p)} %</span>`;
};

export const segmented = (label: string, attr: string, options: readonly (readonly [string, string])[], value: string) =>
  `<div class="d-seg" role="group" aria-label="${esc(label)}">${options.map(([key, text]) =>
    `<button ${attr}="${esc(key)}" aria-pressed="${key === value}">${esc(text)}</button>`).join("")}</div>`;
