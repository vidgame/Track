// Rest timer (TimerManager.kt): an end time rather than a countdown, so it survives a reload or a sleeping tab.
// The web cannot ring with the page closed (no alarm without a push server): it rings while Track is open, and shows
// a notification if the user allowed them.
import { remainingTimerSeconds } from "./domain/workout.ts";
import { pref, setPref } from "./storage.ts";

export interface TimerState {
  /** Total of the current run, in seconds (0: no timer chosen). */
  total: number;
  /** End time while running, null when paused or stopped. */
  endAt: number | null;
  /** Seconds left while paused. */
  pausedLeft: number;
  /** The end of this run has already rung. */
  rang: boolean;
}

const STOPPED: TimerState = { total: 0, endAt: null, pausedLeft: 0, rang: false };
/** The saved timer, or a stopped one when it is missing or unreadable. */
function saved(): TimerState {
  const t = pref<Partial<TimerState> | null>("timer", null);
  const n = (v: unknown) => typeof v === "number" && Number.isFinite(v) && v >= 0;
  return t && n(t.total) && (t.endAt === null || n(t.endAt)) && n(t.pausedLeft) && typeof t.rang === "boolean" ? t as TimerState : STOPPED;
}

let state: TimerState = saved();
const listeners = new Set<() => void>();
const save = () => { setPref("timer", state); listeners.forEach(l => l()); };

// One timer for all the tabs (and the installed app next to a tab): started, paused or changed in one, the others
// show it at once.
addEventListener("storage", event => {
  if (event.key === "track.timer") {
    const before = state;
    state = saved();
    // Another tab saw the end first: this tab is a candidate to ring as well (ringOnce picks one).
    if (!before.rang && before.endAt != null && state.rang) ringOnce();
    listeners.forEach(l => l());
  }
  else if (event.key === "track.timerMuted") listeners.forEach(l => l());
});

export const timer = () => state;
export const onTimer = (listener: () => void) => { listeners.add(listener); return () => listeners.delete(listener); };
export const remaining = (now = Date.now()) => state.endAt != null ? remainingTimerSeconds(state.endAt, now) : state.pausedLeft;
export const running = () => state.endAt != null && remaining() > 0;
export const muted = () => pref("timerMuted", false);
export const setMuted = (value: boolean) => { setPref("timerMuted", value); listeners.forEach(l => l()); };

export function start(seconds: number) {
  state = { total: seconds, endAt: Date.now() + seconds * 1000, pausedLeft: 0, rang: false };
  save();
}
/** Presets and custom duration (TimerManager.setTimer): the time is set, paused, and starts with the play button. */
export function set(seconds: number) {
  if (seconds <= 0) return;
  state = { total: seconds, endAt: null, pausedLeft: seconds, rang: false };
  save();
}
/** Exact fraction left, for a ring that moves smoothly between the seconds. */
export const fractionLeft = (now = Date.now()) => state.total <= 0 ? 0
  : state.endAt != null ? Math.min(1, Math.max(0, (state.endAt - now) / (state.total * 1000))) : state.pausedLeft / state.total;
export function toggle() {
  if (state.endAt != null) state = { ...state, pausedLeft: remaining(), endAt: null };
  else if (state.pausedLeft > 0) state = { ...state, endAt: Date.now() + state.pausedLeft * 1000, pausedLeft: 0 };
  else if (state.total > 0) { start(state.total); return; }
  save();
}
export function reset() { state = { total: state.total, endAt: null, pausedLeft: state.total, rang: false }; save(); }
/** ±10 s buttons: never below zero, the total follows. */
export function add(seconds: number) {
  const left = Math.max(0, remaining() + seconds);
  state = state.endAt != null
    ? { ...state, endAt: Date.now() + left * 1000, total: Math.max(state.total + seconds, left) }
    : { ...state, pausedLeft: left, total: Math.max(state.total + seconds, left) };
  save();
}

let audio: AudioContext | undefined;
function ring() {
  navigator.vibrate?.([300, 150, 300, 150, 600]);
  if (!muted()) {
    try {
      audio ??= new AudioContext();
      const at = audio.currentTime;
      for (let i = 0; i < 3; i++) {
        const osc = audio.createOscillator(), gain = audio.createGain();
        osc.frequency.value = 880;
        gain.gain.setValueAtTime(0.0001, at + i * 0.4);
        gain.gain.exponentialRampToValueAtTime(0.4, at + i * 0.4 + 0.02);
        gain.gain.exponentialRampToValueAtTime(0.0001, at + i * 0.4 + 0.3);
        osc.connect(gain).connect(audio.destination);
        osc.start(at + i * 0.4); osc.stop(at + i * 0.4 + 0.32);
      }
    } catch { /* no sound available */ }
  }
  if (document.hidden && "Notification" in window && Notification.permission === "granted") {
    navigator.serviceWorker?.ready.then(r => r.showNotification("Repos terminé", { body: "C’est reparti !", tag: "track-timer", icon: "icon-192.png" }))
      .catch(() => {});
  }
}

/** Whether this tab can be heard: shown, and its sound allowed by a tap (or muted: then sound does not matter). */
const audible = () => !document.hidden && (muted() || audio?.state === "running");

/**
 * Every open tab is a candidate when the run ends (its own clock, or the end saved by another tab): only one rings,
 * the first to take the lock. A tab that can be heard asks at once; the others wait a moment, so the tab in front of
 * the user, where sound was unlocked by a tap, rings rather than a background tab that would ring silently. When no
 * tab can be heard, one of them still rings (vibration, notification).
 */
function ringOnce() {
  if (!navigator.locks) return ring();
  const locks = navigator.locks;
  setTimeout(() => {
    locks.request("track-timer-ring", { ifAvailable: true }, async lock => {
      if (!lock) return;
      ring();
      await new Promise(done => setTimeout(done, 5000)); // longer than the wait of the tabs that cannot be heard
    }).catch(() => ring());
  }, audible() ? 0 : 1500);
}

/** Browsers only allow sound after a user gesture: the AudioContext is created on the first tap. */
export function unlockAudio() {
  try { audio ??= new AudioContext(); if (audio.state === "suspended") audio.resume(); } catch { /* ignored */ }
}

// One clock for the whole app: rings once at the end and redraws whatever shows the time.
setInterval(() => {
  if (state.endAt == null) return;
  if (remaining() === 0) {
    if (!state.rang) { state = { ...state, rang: true, endAt: null, pausedLeft: 0 }; ringOnce(); }
    else state = { ...state, endAt: null };
    save();
  } else listeners.forEach(l => l());
}, 250);
