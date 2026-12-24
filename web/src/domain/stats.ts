// Figures of the computer screens (src/desk): totals of a period, week by week, and how far a goal is.
import { groupBy, type Exercise, type Goal, type WorkoutRecord } from "./model.ts";
import { dayKey } from "./history.ts";
import { calculatePerformance } from "./workout.ts";

export interface Totals { sessions: number; sets: number; volumeKg: number }
export interface Week extends Totals { start: number }

/** Load moved by a set, in kg: body mass included for a bodyweight exercise, never negative (as the monthly rewind). */
export const setVolume = (exercise: Exercise, r: WorkoutRecord) =>
  Math.max(r.weight + (exercise.isBodyweight ? Math.max(r.bodyweightKg, 0) : 0), 0) * r.reps;

function totals(byId: Map<number, Exercise>, records: WorkoutRecord[], timeZone?: string): Totals {
  const known = records.filter(r => byId.has(r.exerciseId));
  return {
    sessions: new Set(known.map(r => dayKey(r.date, timeZone))).size,
    sets: known.length,
    volumeKg: known.reduce((sum, r) => sum + setVolume(byId.get(r.exerciseId)!, r), 0),
  };
}

/** Totals of [from, to[. A session is a day with at least one set. */
export const periodTotals = (exercises: Exercise[], records: WorkoutRecord[], from: number, to: number, timeZone?: string): Totals =>
  totals(new Map(exercises.map(e => [e.id, e])), records.filter(r => r.date >= from && r.date < to), timeZone);

/** Monday 0:00 (local time) of the week of an instant, `offset` weeks away. */
export function weekStart(millis: number, offset = 0): number {
  const d = new Date(millis);
  d.setHours(0, 0, 0, 0);
  d.setDate(d.getDate() - (d.getDay() + 6) % 7 + offset * 7);
  return d.getTime();
}

/** The last `count` weeks, oldest first; the last one is the current week. */
export function weeklyTotals(exercises: Exercise[], records: WorkoutRecord[], count: number, now = Date.now()): Week[] {
  const byId = new Map(exercises.map(e => [e.id, e]));
  const byWeek = groupBy(records, r => weekStart(r.date));
  return Array.from({ length: count }, (_, i) => {
    const start = weekStart(now, i - count + 1);
    return { start, ...totals(byId, byWeek.get(start) ?? []) };
  });
}

/** Rounded top of an axis starting at zero, and its step: at most 4 intervals of 1, 2, 2.5 or 5 × 10ⁿ. */
export function axis(maximum: number): { top: number; step: number } {
  if (!(maximum > 0)) return { top: 4, step: 1 };
  const unit = 10 ** Math.floor(Math.log10(maximum / 4));
  const step = [1, 2, 2.5, 5, 10].map(m => m * unit).find(s => s * 4 >= maximum * (1 - 1e-9))!;
  return { top: Math.ceil(maximum / step - 1e-9) * step, step };
}

export interface GoalProgress { best: number; target: number; fraction: number }

/** Best performance of the linked exercise against the performance the goal asks for; null when nothing compares. */
export function goalProgress(goal: Goal, exercise: Exercise | undefined, records: WorkoutRecord[]): GoalProgress | null {
  if (!exercise) return null;
  let best: WorkoutRecord | undefined, bestValue = 0;
  for (const r of records) {
    if (r.exerciseId !== exercise.id) continue;
    const value = calculatePerformance(exercise, r);
    if (value > bestValue) { best = r; bestValue = value; }
  }
  if (!best) return null;
  const target = calculatePerformance(exercise, { ...best, weight: goal.targetWeight, reps: goal.targetReps, rir: null, rpe: null });
  return target > 0 ? { best: bestValue, target, fraction: Math.min(1, bestValue / target) } : null;
}

/** How the record of an exercise was built: every day that beat all the days before it, oldest first. */
export function recordSteps(exercise: Exercise, records: WorkoutRecord[], timeZone?: string): { date: number; value: number }[] {
  const days = [...groupBy(records.filter(r => r.exerciseId === exercise.id), r => dayKey(r.date, timeZone))].sort((a, b) => a[0].localeCompare(b[0]));
  const steps: { date: number; value: number }[] = [];
  for (const [, sets] of days) {
    const value = Math.max(...sets.map(r => calculatePerformance(exercise, r)));
    if (value > (steps.at(-1)?.value ?? 0)) steps.push({ date: sets[0].date, value });
  }
  return steps;
}
