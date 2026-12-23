// Entry point: hash routes, bottom navigation (GymBottomBar), redraw on every data change.
//   #        home              #e/<id>   one exercise
//   #r       goals and score   #r/best   best sets
//   #t       rest timer        #p        profile           #p/s      settings and data
//   #e       the exercises (tablets and computers, whose screens are in src/desk)
import "./styles.css";
import * as store from "./store.ts";
import { onTimer } from "./timer.ts";
import { persist } from "./storage.ts";
import { $, icon } from "./ui/dom.ts";
import { homeView } from "./ui/home.ts";
import { exerciseView } from "./ui/exercise.ts";
import { recordsView } from "./ui/records.ts";
import { timerTab, timerView } from "./ui/timerView.ts";
import { profileView } from "./ui/profile.ts";
import * as cloud from "./cloud/session.ts";
import { showSyncConflict } from "./ui/dialogs.ts";
import { offerRewinds } from "./ui/rewind.ts";
import { drawAvatar, drawRest, drawShell, isDesk, onLayoutChange, pageHead } from "./desk/shell.ts";
import { dashboardView } from "./desk/dashboard.ts";
import { exercisesView } from "./desk/exercises.ts";
import { goalsView, personalBestView } from "./desk/records.ts";
import { drawAccount } from "./desk/account.ts";
import { keepLoadedFiles, watchForUpdates } from "./update.ts";
import { acceptFiles } from "./ui/fileOpen.ts";
import { askForTerms } from "./ui/terms.ts";

const nav = $("nav.bottom");
// GymBottomBar: one colour per tab (Accueil cyan, Records purple, Pause orange).
nav.innerHTML = [["#", "home", "Accueil", "var(--blue)"], ["#r", "trophy", "Records", "var(--purple)"], ["#t", "timer", "Pause", "var(--orange)"]]
  .map(([href, name, label, color]) => `<a href="${href}" data-tab="${href}" style="--tab:${color}">${icon(name as "home")}<span>${label}</span></a>`).join("");

let dispose: (() => void) | void;
let lastRoute = "";

function phoneScreen(main: HTMLElement, route: string, arg: string | undefined) {
  main.dataset.route = route || "home"; // per-screen layout (styles.css, responsive layout)
  if (route === "e" && arg) dispose = exerciseView(main, Number(arg));
  else if (route === "r") recordsView(main, arg === "best" ? "best" : "goals");
  else if (route === "t") dispose = timerView(main);
  else if (route === "p") dispose = profileView(main, arg === "s" ? "settings" : "profile");
  else homeView(main);
}

function deskScreen(main: HTMLElement, route: string, arg: string | undefined): (() => void) | void {
  if (route === "e") return exercisesView(main, arg ? Number(arg) : null);
  if (route === "r") return arg === "best" ? personalBestView(main) : goalsView(main);
  if (route === "p") return profileView(main, "profile", drawAccount);
  if (route !== "t") return dashboardView(main);
  main.innerHTML = `${pageHead("Minuteur")}<section class="d-panel d-timer"></section>`;
  return timerView($(".d-timer", main));
}

function render() {
  const hash = location.hash || "#";
  const [route, arg] = hash.slice(1).split("/");
  const main = document.createElement("main");
  dispose?.();
  dispose = undefined;
  drawShell(route, arg);
  if (isDesk()) {
    main.dataset.page = route || "home";
    dispose = deskScreen(main, route, arg);
  } else phoneScreen(main, route, arg);
  const tab = route === "r" ? "#r" : route === "t" ? "#t" : "#";
  nav.querySelectorAll<HTMLElement>("a").forEach(a => {
    a.classList.toggle("on", a.dataset.tab === tab);
    if (a.dataset.tab === tab) a.setAttribute("aria-current", "page"); else a.removeAttribute("aria-current");
  });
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
// Left open, a set form stayed over the home screen. The sync conflict and the terms are not about the screen: they stay.
addEventListener("hashchange", () => {
  document.querySelectorAll<HTMLDialogElement>("dialog[open]:not([data-conflict], [data-terms])").forEach(dialog => dialog.close());
  render();
});
store.onChange(() => { if (!document.querySelector("dialog[open]")) render(); else queueRedraw(); });
onTimer(() => { timerTab(); drawRest(); });
// A window resized, a tablet turned: the other screens take over (once an open form is closed).
onLayoutChange(() => { if (document.querySelector("dialog[open]")) queueRedraw(); else render(); });

/** A change made from a dialog is drawn once the dialog closes, so an open form is never replaced. */
function queueRedraw() {
  const dialog = document.querySelector("dialog[open]");
  dialog?.addEventListener("close", () => setTimeout(render), { once: true });
}

store.load().catch(() => {
  document.body.insertAdjacentHTML("afterbegin", `<p class="card notice" style="margin:16px">Ce navigateur refuse le stockage local (navigation privée ?) : tes données ne seront pas conservées.</p>`);
}).finally(() => {
  render();
  const session = cloud.resume().catch(() => {});
  // Nothing is opened over the terms: a file or the rewind waits for the agreement.
  const known = !!cloud.guestAcceptance() || cloud.usedHere(), agreed = askForTerms(session);
  if (known) acceptFiles(); else void agreed.then(acceptFiles);
  document.documentElement.dataset.ready = ""; // data loaded and drawn (end-to-end tests wait for it)
  // The rewinds of the holidays and of the month just finished wait for the account, whose rewinds are kept apart.
  void Promise.all([session, agreed]).then(offerRewinds);
});
persist();
// The cloud session of a previous visit, and the choice to make when both sides changed the same data.
let shownConflict: string | null = null;
let signedIn = false;
cloud.onChange(() => {
  // Signed out: from now on a guest, whose agreement this browser may not have.
  const was = signedIn;
  signedIn = !!cloud.currentAccount();
  if (was && !signedIn) setTimeout(() => void askForTerms(Promise.resolve()));
  drawAvatar();
  const conflict = cloud.sync()?.conflict;
  if (conflict && conflict.revision !== shownConflict) { shownConflict = conflict.revision; showSyncConflict(); }
});


if ("serviceWorker" in navigator && import.meta.env.PROD) {
  addEventListener("load", () => navigator.serviceWorker.register("sw.js").then(keepLoadedFiles, () => {}));
  watchForUpdates();
}
