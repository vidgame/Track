// History and dashboard helpers: WorkoutHistory.kt, ChartHistory.kt, DashboardExercises.kt and the 30-day
// category progress of GymViewModel.kt (estimateSmoothedExerciseProgressPercent).
import { groupBy, type Exercise, type WorkoutRecord } from "./model.ts";
import { calculatePerformance } from "./workout.ts";
import { CATEGORIES } from "./catalog.ts";

const DAY_MS = 24 * 60 * 60 * 1000;
const dayFormats = new Map<string, Intl.DateTimeFormat>();

/** Local calendar day "YYYY-MM-DD" of an instant, in the given time zone (the browser's by default). */
export function dayKey(millis: number, timeZone?: string): string {
  const key = timeZone ?? "";
  let format = dayFormats.get(key);
  if (!format) {
    format = new Intl.DateTimeFormat("en-CA", { timeZone, year: "numeric", month: "2-digit", day: "2-digit" });
    dayFormats.set(key, format);
  }
  return format.format(millis);
}

/** One exercise's sets of one local day, the most recent first. */
export interface WorkoutHistoryDay { day: string; records: WorkoutRecord[] }

export function groupWorkoutHistoryByDay(records: WorkoutRecord[], timeZone?: string): WorkoutHistoryDay[] {
  return [...groupBy(records, r => dayKey(r.date, timeZone))]
    .map(([day, list]) => ({ day, records: list.toSorted((a, b) => b.date - a.date || b.id - a.id) }))
    .sort((a, b) => (a.day < b.day ? 1 : a.day > b.day ? -1 : 0));
}

export const CHART_RANGES = [
  { key: "WEEK", label: "1 sem." }, { key: "MONTH", label: "1 mois" }, { key: "THREE_MONTHS", label: "3 mois" },
  { key: "SIX_MONTHS", label: "6 mois" }, { key: "YEAR", label: "1 an" }, { key: "ALL", label: "Depuis tjs" },
] as const;
export type ChartRange = typeof CHART_RANGES[number]["key"];

export function getRangeStart(now: number, range: ChartRange): number {
  if (range === "ALL") return -Infinity;
  const d = new Date(now);
  if (range === "WEEK") d.setDate(d.getDate() - 7);
  else if (range === "MONTH") d.setMonth(d.getMonth() - 1);
  else if (range === "THREE_MONTHS") d.setMonth(d.getMonth() - 3);
  else if (range === "SIX_MONTHS") d.setMonth(d.getMonth() - 6);
  else d.setFullYear(d.getFullYear() - 1);
  return d.getTime();
}

/** Default chart range: the shortest of 3 months, 6 months and 1 year that still shows the latest set. */
export function chartRangeForHistory(records: WorkoutRecord[], selected: ChartRange | null = null, now = Date.now()): ChartRange {
  if (selected) return selected;
  if (!records.length) return "THREE_MONTHS";
  const mostRecent = Math.max(...records.map(r => r.date));
  return (["THREE_MONTHS", "SIX_MONTHS", "YEAR"] as const).find(r => mostRecent >= getRangeStart(now, r)) ?? "ALL";
}

export interface DashboardExerciseRow { exercise: Exercise; progress: number; latestDate: number }

/** Exercises with their progress between the last two sets, the most recently trained first. */
export function buildDashboardExerciseRows(exercises: Exercise[], records: WorkoutRecord[]): DashboardExerciseRow[] {
  const latest = new Map<number, WorkoutRecord>(), previous = new Map<number, WorkoutRecord>();
  const later = (a: WorkoutRecord, b: WorkoutRecord) => a.date - b.date || a.id - b.id;
  for (const record of records) {
    const last = latest.get(record.exerciseId);
    if (!last || later(record, last) > 0) {
      if (last) previous.set(record.exerciseId, last);
      latest.set(record.exerciseId, record);
    } else {
      const before = previous.get(record.exerciseId);
      if (!before || later(record, before) > 0) previous.set(record.exerciseId, record);
    }
  }
  return exercises.map(exercise => {
    const last = latest.get(exercise.id), before = previous.get(exercise.id);
    let progress = 0;
    if (last && before) {
      const old = Math.fround(calculatePerformance(exercise, before));
      const current = Math.fround(calculatePerformance(exercise, last));
      progress = old > 0 ? Math.round((current - old) / old * 100) || 0 : 0;
    }
    return { exercise, progress, latestDate: last?.date ?? -Infinity };
  }).sort((a, b) => b.latestDate - a.latestDate || b.exercise.id - a.exercise.id);
}

/** Trend of one exercise over the last 30 days (linear regression of the performance), in %. */
export function estimateSmoothedExerciseProgressPercent(exercise: Exercise, records: WorkoutRecord[], nowMs = Date.now()): number | null {
  const recent = records.filter(r => r.exerciseId === exercise.id && r.date >= nowMs - 30 * DAY_MS).sort((a, b) => a.date - b.date);
  if (recent.length < 2) return null;
  const first = recent[0].date, last = recent.at(-1)!.date;
  const x = first === last ? recent.map((_, i) => i) : recent.map(r => (r.date - first) / DAY_MS);
  if (new Set(x).size < 2) return null;
  const y = recent.map(r => calculatePerformance(exercise, r));
  if (y.some(v => !Number.isFinite(v))) return null;
  const mean = (v: number[]) => v.reduce((s, n) => s + n, 0) / v.length;
  const xMean = mean(x), yMean = mean(y);
  const numerator = x.reduce((s, xi, i) => s + (xi - xMean) * (y[i] - yMean), 0);
  const denominator = x.reduce((s, xi) => s + (xi - xMean) ** 2, 0);
  if (denominator <= 0) return null;
  const slope = numerator / denominator, intercept = yMean - slope * xMean;
  const start = intercept + slope * x[0], end = intercept + slope * x.at(-1)!;
  const baseline = start > 0 ? start : y[0] > 0 ? y[0] : null;
  if (baseline == null) return null;
  const percent = (end - start) / baseline * 100;
  return Number.isFinite(percent) ? percent : null;
}

/** Average 30-day trend of each muscle group, null for a group with no exercise or no trend. */
export function calculateCategoryProgress(exercises: Exercise[], records: WorkoutRecord[], nowMs = Date.now()): Map<string, number | null> {
  const byExercise = groupBy(records, r => r.exerciseId);
  return new Map(CATEGORIES.map(category => {
    const percents = exercises.filter(e => e.category === category.name)
      .map(e => estimateSmoothedExerciseProgressPercent(e, byExercise.get(e.id) ?? [], nowMs))
      .filter((p): p is number => p != null && Number.isFinite(p));
    // "|| 0": no "-0 %" on screen.
    return [category.name, percents.length ? Math.round(percents.reduce((s, p) => s + p, 0) / percents.length) || 0 : null];
  }));
}
