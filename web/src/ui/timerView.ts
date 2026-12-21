// Rest timer screen (TimerScreen.kt): ring (tap it for a custom time), ±10 s (double tap: ±30 s), play / pause,
// presets 1 min 30, 2 min, 3 min, reset. Orange while resting, green once the rest is over.
import { parseTimerDuration } from "../domain/workout.ts";
import * as t from "../timer.ts";
import { openDialog } from "./dialogs.ts";
import { $, icon } from "./dom.ts";

const mmss = (s: number) => `${String(Math.floor(s / 60)).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}`;
const R = 113, C = 2 * Math.PI * R;
const SOUND_ON = '<path d="M4 9v6h4l5 4V5L8 9z"/><path d="M16 9a4 4 0 0 1 0 6M18.5 6.5a7.5 7.5 0 0 1 0 11"/>';
const SOUND_OFF = '<path d="M4 9v6h4l5 4V5L8 9z"/><path d="m17 9 5 6M22 9l-5 6"/>';
const REWIND = '<path fill="currentColor" stroke="none" d="M11 6v12l-8.5-6zM21 6v12l-8.5-6z"/>';
const FORWARD = '<path fill="currentColor" stroke="none" d="M13 6v12l8.5-6zM3 6v12l8.5-6z"/>';
const svg = (paths: string) => `<svg class="i" viewBox="0 0 24 24" aria-hidden="true">${paths}</svg>`;

/** Returns the function that stops the screen's updates (called by the router when it leaves the screen). */
export function timerView(main: HTMLElement): () => void {
  main.innerHTML = `
    <header class="top center">
      <span class="icon-btn ghost" aria-hidden="true"></span><h1>Minuteur</h1>
      <button class="icon-btn ghost" data-mute></button>
    </header>
    <div class="card notice timer-notice">
      <p>Le minuteur sonne tant que Track est ouvert : sur le web, il ne peut pas sonner une fois l’onglet fermé.</p>
      <button class="link orange" data-notify hidden>Me notifier si l’onglet est en arrière-plan</button>
    </div>
    <div class="timer-card">
      <button class="ring" data-custom>
        <svg viewBox="0 0 254 254" aria-hidden="true"><circle class="track" cx="127" cy="127" r="${R}"/><circle class="value" cx="127" cy="127" r="${R}" stroke-dasharray="${C}"/></svg>
        <span class="time" role="timer" aria-live="off"><b></b><span></span></span><span class="sr-only"> : choisir un temps personnalisé</span>
      </button>
    </div>
    <div class="timer-controls">
      <button class="adjust" data-adjust="-1" aria-label="Moins 10 secondes (double appui : moins 30)">${svg(REWIND)}</button>
      <button class="play" data-toggle></button>
      <button class="adjust" data-adjust="1" aria-label="Plus 10 secondes (double appui : plus 30)">${svg(FORWARD)}</button>
      <small>-10s / -30s</small><span></span><small>+10s / +30s</small>
    </div>
    <div class="presets">
      <button class="btn" data-set="90">1m 30s</button><button class="btn" data-set="120">2 min</button><button class="btn" data-set="180">3 min</button>
    </div>
    <button class="btn wide outline" data-reset>Réinitialiser</button>`;

  const ring = main.querySelector<SVGCircleElement>(".value")!;
  const draw = () => {
    const left = t.remaining(), state = t.timer();
    const done = state.total > 0 && left === 0;
    $(".time b", main).textContent = mmss(left);
    $(".time span", main).textContent = state.total === 0 ? "Choisis un temps" : done ? "Terminé" : t.running() ? "En cours" : "En pause";
    main.classList.toggle("timer-done", done);
    ring.setAttribute("stroke-dashoffset", String(C * (1 - t.fractionLeft())));
    const toggle = $("[data-toggle]", main);
    toggle.innerHTML = svg(done ? '<path d="M20 11a8 8 0 1 0-2.3 5.7"/><path d="M20 4v7h-7"/>' : t.running() ? '<path d="M8 5v14M16 5v14"/>' : '<path fill="currentColor" d="M7 4v16l13-8z"/>');
    toggle.setAttribute("aria-label", done ? "Relancer" : t.running() ? "Pause" : "Démarrer");
    const mute = $("[data-mute]", main);
    mute.innerHTML = svg(t.muted() ? SOUND_OFF : SOUND_ON);
    mute.classList.toggle("orange", !t.muted());
    mute.setAttribute("aria-label", t.muted() ? "Remettre le son" : "Couper le son");
    mute.setAttribute("aria-pressed", String(t.muted()));
    $<HTMLElement>("[data-notify]", main).hidden = !("Notification" in window) || Notification.permission !== "default";
  };
  draw();

  // A smooth ring between the ticks, as on the phone; only while the screen shows and the timer runs.
  let frame = 0;
  const animate = () => {
    ring.setAttribute("stroke-dashoffset", String(C * (1 - t.fractionLeft())));
    frame = t.running() ? requestAnimationFrame(animate) : 0;
  };
  const kick = () => { if (!frame && t.running()) frame = requestAnimationFrame(animate); };
  kick();

  // Single tap ±10 s, double tap ±30 s (detectTapGestures waits for a possible second tap).
  let pending: { direction: number; timer: number } | null = null;
  const adjust = (direction: number) => {
    if (pending && pending.direction === direction) {
      clearTimeout(pending.timer); pending = null; t.add(30 * direction);
      return;
    }
    if (pending) { clearTimeout(pending.timer); t.add(10 * pending.direction); }
    pending = { direction, timer: window.setTimeout(() => { pending = null; t.add(10 * direction); }, 250) };
  };

  main.addEventListener("click", event => {
    const el = (event.target as Element).closest<HTMLElement>("button");
    if (!el) return;
    t.unlockAudio();
    if (el.dataset.set) t.set(Number(el.dataset.set));
    else if (el.dataset.adjust) adjust(Number(el.dataset.adjust));
    else if (el.hasAttribute("data-toggle")) {
      const state = t.timer();
      if (state.total > 0 && t.remaining() === 0) t.start(state.total); else t.toggle();
    }
    else if (el.hasAttribute("data-reset")) t.reset();
    else if (el.hasAttribute("data-mute")) t.setMuted(!t.muted());
    else if (el.hasAttribute("data-notify")) Notification.requestPermission().then(draw);
    else if (el.hasAttribute("data-custom")) customDuration();
  });
  const stop = t.onTimer(() => { draw(); kick(); });
  return () => { stop(); cancelAnimationFrame(frame); if (pending) clearTimeout(pending.timer); };
}

/** ManualTimeDialog: minutes and seconds. */
function customDuration() {
  openDialog(`<h3>Temps personnalisé</h3><form method="dialog">
    <div class="grid2"><label class="field"><span>Min</span><input type="text" inputmode="numeric" name="min" autofocus></label>
    <label class="field"><span>Sec</span><input type="text" inputmode="numeric" name="sec"></label></div>
    <p class="error" hidden>Saisis une durée valide supérieure à zéro.</p>
    <div class="actions"><button type="button" class="btn" data-close>Annuler</button><button class="btn primary orange">Appliquer</button></div></form>`, (d, close) => {
    const form = $<HTMLFormElement>("form", d);
    form.addEventListener("submit", event => {
      event.preventDefault();
      const value = (n: string) => (form.elements.namedItem(n) as HTMLInputElement).value;
      const seconds = parseTimerDuration(value("min"), value("sec"));
      if (seconds == null) { $(".error", d).hidden = false; return; }
      t.set(seconds);
      close();
    });
  });
}

/** While a rest runs, the "Pause" tab of the bottom bar shows the time left (TimerBubble.kt on the phone). */
export function timerTab() {
  const label = document.querySelector<HTMLElement>("nav.bottom a[data-tab='#t'] span");
  if (!label) return;
  const live = t.running();
  label.textContent = live ? mmss(t.remaining()) : "Pause";
  label.parentElement!.classList.toggle("live", live);
}
