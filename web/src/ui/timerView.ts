// Rest timer screen (TimerScreen.kt): ring, ±10 s, presets and a custom duration.
import { parseTimerDuration } from "../domain/workout.ts";
import * as t from "../timer.ts";
import { openDialog } from "./dialogs.ts";
import { $, icon } from "./dom.ts";

const PRESETS = [30, 60, 90, 120, 150, 180, 240, 300];
const mmss = (s: number) => `${String(Math.floor(s / 60)).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}`;
const R = 120, C = 2 * Math.PI * R;

/** Returns the function that stops the screen's updates (called by the router when it leaves the screen). */
export function timerView(main: HTMLElement): () => void {
  main.innerHTML = `
    <header class="top"><h1>Minuteur</h1>
      <button class="icon-btn" data-mute aria-pressed="${t.muted()}"></button></header>
    <div class="ring" data-custom role="timer" aria-live="off">
      <svg viewBox="0 0 280 280"><circle class="track" cx="140" cy="140" r="${R}"/><circle class="value" cx="140" cy="140" r="${R}" stroke-dasharray="${C}"/></svg>
      <div class="time"><b></b><span></span></div>
    </div>
    <div class="controls">
      <button class="btn" data-add="-10" aria-label="Moins 10 secondes">−10 s</button>
      <button class="btn primary" data-toggle></button>
      <button class="btn" data-add="10" aria-label="Plus 10 secondes">+10 s</button>
    </div>
    <div class="presets">${PRESETS.map(s => `<button class="btn" data-start="${s}">${s < 60 ? `${s} s` : s % 60 ? `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}` : `${s / 60} min`}</button>`).join("")}</div>
    <button class="btn wide" data-reset style="margin-top:12px">${icon("reset")} Réinitialiser</button>
    <button class="btn wide" data-notify hidden>${icon("bell")} Notifier la fin du repos</button>
    <p class="hint">Le minuteur sonne tant que Track est ouvert. Sur le web, il ne peut pas sonner une fois l’app fermée.</p>`;

  const draw = () => {
    const left = t.remaining(), state = t.timer();
    const done = state.total > 0 && left === 0 && state.rang;
    $(".time b", main).textContent = mmss(left);
    $(".time span", main).textContent = state.total === 0 ? "Choisis un temps" : done ? "Terminé" : t.running() ? "En cours" : "En pause";
    $(".ring", main).classList.toggle("done", done);
    main.querySelector(".value")!.setAttribute("stroke-dashoffset", String(C * (1 - (state.total ? left / state.total : 0))));
    $("[data-toggle]", main).innerHTML = t.running() ? `${icon("pause")} Pause` : done ? `${icon("play")} Relancer` : `${icon("play")} Démarrer`;
    $("[data-mute]", main).innerHTML = t.muted() ? "🔇" : "🔔";
    $("[data-mute]", main).setAttribute("aria-label", t.muted() ? "Remettre le son" : "Couper le son");
    $<HTMLElement>("[data-notify]", main).hidden = !("Notification" in window) || Notification.permission !== "default";
  };
  draw();

  main.addEventListener("click", event => {
    const el = (event.target as Element).closest<HTMLElement>("button, [data-custom]");
    if (!el) return;
    t.unlockAudio();
    if (el.dataset.start) t.start(Number(el.dataset.start));
    else if (el.dataset.add) t.add(Number(el.dataset.add));
    else if (el.hasAttribute("data-toggle")) t.toggle();
    else if (el.hasAttribute("data-reset")) t.reset();
    else if (el.hasAttribute("data-mute")) t.setMuted(!t.muted());
    else if (el.hasAttribute("data-notify")) Notification.requestPermission().then(draw);
    else if (el.hasAttribute("data-custom")) customDuration();
  });
  const stop = t.onTimer(draw);
  return () => { stop(); };
}

function customDuration() {
  openDialog(`<h3>Temps personnalisé</h3><form method="dialog">
    <div class="grid2"><label class="field"><span>Min</span><input type="text" inputmode="numeric" name="min"></label>
    <label class="field"><span>Sec</span><input type="text" inputmode="numeric" name="sec"></label></div>
    <p class="error" hidden>Saisis une durée valide supérieure à zéro.</p>
    <div class="actions"><button type="button" class="btn" data-close>Annuler</button><button class="btn primary">Appliquer</button></div></form>`, (d, close) => {
    const form = $<HTMLFormElement>("form", d);
    form.addEventListener("submit", event => {
      event.preventDefault();
      const value = (n: string) => (form.elements.namedItem(n) as HTMLInputElement).value;
      const seconds = parseTimerDuration(value("min"), value("sec"));
      if (seconds == null) { $(".error", d).hidden = false; return; }
      t.start(seconds);
      close();
    });
  });
}

/** While a rest runs, the "Minuteur" tab of the bottom bar shows the time left (TimerBubble.kt on the phone). */
export function timerTab() {
  const label = document.querySelector<HTMLElement>("nav.bottom a[data-tab='#t'] span");
  if (!label) return;
  const live = t.running();
  label.textContent = live ? mmss(t.remaining()) : "Minuteur";
  label.parentElement!.classList.toggle("live", live);
}
