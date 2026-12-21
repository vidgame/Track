// Entry point: hash routes, bottom navigation (GymBottomBar), redraw on every data change.
//   #        home              #e/<id>   one exercise
//   #r       goals and score   #r/best   best sets
//   #t       rest timer        #p        profile           #p/s      settings and data
import "./styles.css";
import * as store from "./store.ts";
import { onTimer } from "./timer.ts";
import { persist } from "./storage.ts";
import { $, esc, icon } from "./ui/dom.ts";
import { homeView } from "./ui/home.ts";
import { exerciseView } from "./ui/exercise.ts";
import { recordsView } from "./ui/records.ts";
import { timerTab, timerView } from "./ui/timerView.ts";
import { profileView } from "./ui/profile.ts";
import * as cloud from "./cloud/session.ts";
import { showSyncConflict } from "./ui/dialogs.ts";
import { offerMonthlyRewind } from "./ui/rewind.ts";
import { keepLoadedFiles, watchForUpdates } from "./update.ts";
import { acceptFiles } from "./ui/fileOpen.ts";

const nav = $("nav.bottom");
// GymBottomBar: one colour per tab (Accueil cyan, Records purple, Pause orange).
nav.innerHTML = [["#", "home", "Accueil", "var(--blue)"], ["#r", "trophy", "Records", "var(--purple)"], ["#t", "timer", "Pause", "var(--orange)"]]
  .map(([href, name, label, color]) => `<a href="${href}" data-tab="${href}" style="--tab:${color}">${icon(name as "home")}<span>${label}</span></a>`).join("");

// Computers (styles.css, ≥ 1000 px): the profile stays in the top right corner on every page.
const corner = document.createElement("a");
corner.className = "avatar corner-avatar";
corner.href = "#p";
corner.setAttribute("aria-label", "Profil et données");
document.body.append(corner);
let cornerPhoto: string | null | undefined;
function drawCorner(route: string) {
  const photo = cloud.currentAccount()?.photo ?? null;
  if (photo !== cornerPhoto) {
    cornerPhoto = photo;
    corner.innerHTML = photo ? `<img src="${esc(photo)}" alt="" referrerpolicy="no-referrer">` : icon("user");
  }
  corner.classList.toggle("on", route === "p");
  if (route === "p") corner.setAttribute("aria-current", "page"); else corner.removeAttribute("aria-current");
}

let dispose: (() => void) | void;
let lastRoute = "";

function render() {
  const hash = location.hash || "#";
  const [route, arg] = hash.slice(1).split("/");
  const main = document.createElement("main");
  main.dataset.route = route || "home"; // per-screen layout (styles.css, responsive layout)
  dispose?.();
  dispose = undefined;
  if (route === "e" && arg) dispose = exerciseView(main, Number(arg));
  else if (route === "r") recordsView(main, arg === "best" ? "best" : "goals");
  else if (route === "t") dispose = timerView(main);
  else if (route === "p") dispose = profileView(main, arg === "s" ? "settings" : "profile");
  else homeView(main);
  const tab = route === "r" ? "#r" : route === "t" ? "#t" : "#";
  nav.querySelectorAll<HTMLElement>("a").forEach(a => {
    a.classList.toggle("on", a.dataset.tab === tab);
    if (a.dataset.tab === tab) a.setAttribute("aria-current", "page"); else a.removeAttribute("aria-current");
  });
  drawCorner(route);
  const old = $("main"), focus = focusOf(old), sameScreen = hash === lastRoute;
  old.replaceWith(main);
  // A new screen starts at the top; a redraw of the same screen (data changed) keeps the position.
  if (!sameScreen) scrollTo(0, 0);
  lastRoute = hash;
  if (focus) refocus(main, focus, sameScreen);
  timerTab();
}

const FOCUSABLE = "a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex='-1'])";

/** The element with the keyboard focus in a screen about to be replaced: what identifies it (its id, name and data
 * attributes) and its rank among the screen's controls. Null when the focus is elsewhere (the tab bar, a dialog). */
function focusOf(screen: Element): { selector: string; rank: number } | null {
  const active = document.activeElement;
  if (!(active instanceof HTMLElement) || !screen.contains(active)) return null;
  const marks = [...active.attributes].filter(a => a.name === "id" || a.name === "name" || a.name.startsWith("data-"));
  return {
    selector: marks.length ? active.localName + marks.map(a => `[${a.name}="${CSS.escape(a.value)}"]`).join("") : "",
    rank: [...screen.querySelectorAll(FOCUSABLE)].indexOf(active),
  };
}

/** Gives the focus back after the screen is drawn again, so the keyboard does not fall back to the top of the page:
 * to the same control when the data changed (or the one in its place, if it was deleted), or to the new screen. */
function refocus(screen: HTMLElement, was: { selector: string; rank: number }, sameScreen: boolean) {
  let target: HTMLElement | null = null;
  if (sameScreen) {
    target = was.selector ? screen.querySelector<HTMLElement>(was.selector) : null;
    if (!target) {
      const controls = [...screen.querySelectorAll<HTMLElement>(FOCUSABLE)];
      target = controls[Math.min(Math.max(was.rank, 0), controls.length - 1)] ?? null;
    }
  }
  if (!target) { screen.tabIndex = -1; target = screen; }
  target.focus({ preventScroll: true });
}

// Back while a dialog is open (browser button, Firefox for Android, swipe in Safari) shows another screen: the dialog
// goes with the screen it belongs to, unsaved, as with the phone's back gesture (Chrome for Android closes it itself).
// Left open, a set form stayed over the home screen. The sync conflict is about the data, not the screen: it stays.
addEventListener("hashchange", () => {
  document.querySelectorAll<HTMLDialogElement>("dialog[open]:not([data-conflict])").forEach(dialog => dialog.close());
  render();
});
store.onChange(() => { if (!document.querySelector("dialog[open]")) render(); else queueRedraw(); });
onTimer(timerTab);

/** A change made from a dialog is drawn once the dialog closes, so an open form is never replaced. */
function queueRedraw() {
  const dialog = document.querySelector("dialog[open]");
  dialog?.addEventListener("close", () => setTimeout(render), { once: true });
}

store.load().catch(() => {
  document.body.insertAdjacentHTML("afterbegin", `<p class="card notice" style="margin:16px">Ce navigateur refuse le stockage local (navigation privée ?) : tes données ne seront pas conservées.</p>`);
}).finally(() => {
  render();
  acceptFiles();
  document.documentElement.dataset.ready = ""; // data loaded and drawn (end-to-end tests wait for it)
  // The rewind of the month just finished waits for the account, whose rewinds are kept apart.
  void cloud.resume().catch(() => {}).finally(offerMonthlyRewind);
});
persist();
// The cloud session of a previous visit, and the choice to make when both sides changed the same data.
let shownConflict: string | null = null;
cloud.onChange(() => {
  drawCorner((location.hash || "#").slice(1).split("/")[0]);
  const conflict = cloud.sync()?.conflict;
  if (conflict && conflict.revision !== shownConflict) { shownConflict = conflict.revision; showSyncConflict(); }
});


if ("serviceWorker" in navigator && import.meta.env.PROD) {
  addEventListener("load", () => navigator.serviceWorker.register("sw.js").then(keepLoadedFiles, () => {}));
  watchForUpdates();
}
