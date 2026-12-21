// Monthly "Rewind" (MonthlyRewindData.kt): the month's training summary, computed from the sets. The site has no
// pedometer, so the steps and calories of the phone version are left out; everything else follows Android.
import type { Exercise, WorkoutRecord } from "./model.ts";
import { calculatePerformance } from "./workout.ts";
import { dayKey } from "./history.ts";

/** A month as "2026-10". */
export type YearMonth = string;

export interface RewindRecord { exercise: Exercise; record: WorkoutRecord; gainPercent: number | null }

export interface MonthlyRewind {
  month: YearMonth;
  /** Last day counted ("2026-10-28" while the month is running). */
  through: string;
  /** Days of the month (1 to 31) with at least one set, ascending. */
  trainingDays: number[];
  setCount: number;
  reps: number;
  volumeKg: number;
  previousVolumeKg: number;
  previousTrainingDays: number;
  exerciseCount: number;
  /** Sets per category, most worked first. */
  categories: [string, number][];
  /** One all-time record per exercise, biggest gain first. */
  records: RewindRecord[];
  longestStreak: number;
}

const monthOf = (day: string): YearMonth => day.slice(0, 7);
export function addMonths(month: YearMonth, n: number): YearMonth {
  const [y, m] = month.split("-").map(Number);
  const d = new Date(Date.UTC(y, m - 1 + n, 1));
  return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, "0")}`;
}
export function lengthOfMonth(month: YearMonth) {
  const [y, m] = month.split("-").map(Number);
  return new Date(Date.UTC(y, m, 0)).getUTCDate();
}
const lastDay = (month: YearMonth) => `${month}-${String(lengthOfMonth(month)).padStart(2, "0")}`;

/** The month just finished, unless it was already seen: a new rewind is offered from the 1st. */
export function pendingRewindMonth(today: string, viewed: Iterable<YearMonth>): YearMonth | null {
  const previous = addMonths(monthOf(today), -1);
  return new Set(viewed).has(previous) ? null : previous;
}

export function buildMonthlyRewind(exercises: Exercise[], records: WorkoutRecord[], month: YearMonth, today: string, timeZone?: string): MonthlyRewind {
  const through = lastDay(month) < today ? lastDay(month) : today;
  const byId = new Map(exercises.map(e => [e.id, e]));
  const date = (r: WorkoutRecord) => dayKey(r.date, timeZone);
  const valid = records.filter(r => byId.has(r.exerciseId) && r.reps > 0 && Number.isFinite(r.weight)
    // A negative load (assistance): a real bodyweight set, counted as the others.
    && (r.weight >= 0 || byId.get(r.exerciseId)!.isBodyweight) && Number.isFinite(r.bodyweightKg) && date(r) <= through);
  const current = valid.filter(r => monthOf(date(r)) === month);
  const previousMonth = addMonths(month, -1);
  const previous = valid.filter(r => monthOf(date(r)) === previousMonth);
  const volume = (rows: WorkoutRecord[]) => rows.reduce((sum, row) => {
    const bodyweight = byId.get(row.exerciseId)!.isBodyweight ? Math.max(row.bodyweightKg, 0) : 0;
    // Without a recorded bodyweight, an assistance does not make the volume negative.
    return sum + Math.max(row.weight + bodyweight, 0) * row.reps;
  }, 0);
  const days = [...new Set(current.map(r => Number(date(r).slice(8))))].sort((a, b) => a - b);
  let streak = 0, longest = 0, last = -2;
  for (const day of days) {
    streak = day === last + 1 ? streak + 1 : 1;
    longest = Math.max(longest, streak);
    last = day;
  }
  // One all-time record per exercise. A first observation is a baseline, not a PR.
  const firstOfMonth = `${month}-01`;
  const groups = new Map<number, WorkoutRecord[]>();
  for (const r of current) { const g = groups.get(r.exerciseId); if (g) g.push(r); else groups.set(r.exerciseId, [r]); }
  const prs: RewindRecord[] = [];
  for (const [id, rows] of groups) {
    const exercise = byId.get(id)!;
    const perf = (r: WorkoutRecord) => calculatePerformance(exercise, r);
    const before = valid.filter(r => r.exerciseId === id && date(r) < firstOfMonth);
    const earliest = rows.reduce((a, b) => b.date < a.date || (b.date === a.date && b.id < a.id) ? b : a);
    const baseline = before.length ? Math.max(...before.map(perf)) : perf(earliest);
    const best = rows.reduce((a, b) => perf(b) > perf(a) ? b : a);
    const performance = perf(best);
    if (performance > baseline && Number.isFinite(performance)) {
      prs.push({ exercise, record: best, gainPercent: baseline > 0 ? (performance / baseline - 1) * 100 : null });
    }
  }
  prs.sort((a, b) => (b.gainPercent ?? 0) - (a.gainPercent ?? 0));
  const categories = new Map<string, number>();
  for (const r of current) { const c = byId.get(r.exerciseId)!.category; categories.set(c, (categories.get(c) ?? 0) + 1); }
  return {
    month, through, trainingDays: days, setCount: current.length,
    reps: current.reduce((sum, r) => sum + r.reps, 0),
    volumeKg: volume(current), previousVolumeKg: volume(previous),
    previousTrainingDays: new Set(previous.map(date)).size,
    exerciseCount: new Set(current.map(r => r.exerciseId)).size,
    categories: [...categories].sort((a, b) => b[1] - a[1]),
    records: prs,
    longestStreak: longest,
  };
}

export const hasActivity = (d: MonthlyRewind) => d.setCount > 0;

/** A completed month with sustained training: at least 4 days spread over two weeks or more (as on Android). */
export function isEligible(d: MonthlyRewind, today: string) {
  if (d.month >= monthOf(today)) return false;
  return d.trainingDays.length >= 4 && d.trainingDays.at(-1)! - d.trainingDays[0] >= 13;
}

/** Completed months worth a rewind, most recent first. */
export function rewindMonths(exercises: Exercise[], records: WorkoutRecord[], today: string, timeZone?: string): YearMonth[] {
  const months = [...new Set(records.map(r => monthOf(dayKey(r.date, timeZone))))].filter(m => m < monthOf(today)).sort().reverse();
  return months.filter(m => isEligible(buildMonthlyRewind(exercises, records, m, today, timeZone), today));
}
