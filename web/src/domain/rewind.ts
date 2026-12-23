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

/** A set kept for a rewind, with its local day and its volume (bodyweight included). */
export interface RewindSet { record: WorkoutRecord; exercise: Exercise; day: string; volumeKg: number }

export function rewindSets(exercises: Exercise[], records: WorkoutRecord[], through: string, timeZone?: string): RewindSet[] {
  const byId = new Map(exercises.map(e => [e.id, e]));
  return records.flatMap(record => {
    const exercise = byId.get(record.exerciseId);
    // A negative load (assistance): a real bodyweight set, counted as the others.
    if (!exercise || record.reps <= 0 || !Number.isFinite(record.weight) || (record.weight < 0 && !exercise.isBodyweight)
      || !Number.isFinite(record.bodyweightKg)) return [];
    const day = dayKey(record.date, timeZone);
    if (day > through) return [];
    const bodyweight = exercise.isBodyweight ? Math.max(record.bodyweightKg, 0) : 0;
    // Without a recorded bodyweight, an assistance does not make the volume negative.
    return [{ record, exercise, day, volumeKg: Math.max(record.weight + bodyweight, 0) * record.reps }];
  });
}

export const totalVolume = (sets: RewindSet[]) => sets.reduce((sum, s) => sum + s.volumeKg, 0);

/** Number of sets per key, the most frequent first. */
export function countBy<K>(sets: RewindSet[], key: (set: RewindSet) => K): [K, number][] {
  const counts = new Map<K, number>();
  for (const s of sets) counts.set(key(s), (counts.get(key(s)) ?? 0) + 1);
  return [...counts].sort((a, b) => b[1] - a[1]);
}

/** Records beaten since `start`, one per exercise, biggest gain first. The reference is everything done before; a first
 * observation is a baseline, not a PR. */
export function rewindRecords(sets: RewindSet[], start: string): RewindRecord[] {
  const groups = new Map<number, { exercise: Exercise; rows: WorkoutRecord[]; before: number }>();
  for (const { exercise, record, day } of sets) {
    let group = groups.get(exercise.id);
    if (!group) groups.set(exercise.id, group = { exercise, rows: [], before: -Infinity });
    if (day < start) group.before = Math.max(group.before, calculatePerformance(exercise, record)); else group.rows.push(record);
  }
  const prs: RewindRecord[] = [];
  for (const { exercise, rows, before } of groups.values()) {
    if (!rows.length) continue;
    const perf = (r: WorkoutRecord) => calculatePerformance(exercise, r);
    const earliest = rows.reduce((a, b) => b.date < a.date || (b.date === a.date && b.id < a.id) ? b : a);
    const baseline = before > -Infinity ? before : perf(earliest);
    const best = rows.reduce((a, b) => perf(b) > perf(a) ? b : a);
    const performance = perf(best);
    if (performance > baseline && Number.isFinite(performance)) {
      prs.push({ exercise, record: best, gainPercent: baseline > 0 ? (performance / baseline - 1) * 100 : null });
    }
  }
  return prs.sort((a, b) => (b.gainPercent ?? 0) - (a.gainPercent ?? 0));
}

export function buildMonthlyRewind(exercises: Exercise[], records: WorkoutRecord[], month: YearMonth, today: string, timeZone?: string): MonthlyRewind {
  const through = lastDay(month) < today ? lastDay(month) : today;
  const valid = rewindSets(exercises, records, through, timeZone);
  const current = valid.filter(s => monthOf(s.day) === month);
  const previousMonth = addMonths(month, -1);
  const previous = valid.filter(s => monthOf(s.day) === previousMonth);
  const days = [...new Set(current.map(s => Number(s.day.slice(8))))].sort((a, b) => a - b);
  let streak = 0, longest = 0, last = -2;
  for (const day of days) {
    streak = day === last + 1 ? streak + 1 : 1;
    longest = Math.max(longest, streak);
    last = day;
  }
  return {
    month, through, trainingDays: days, setCount: current.length,
    reps: current.reduce((sum, s) => sum + s.record.reps, 0),
    volumeKg: totalVolume(current), previousVolumeKg: totalVolume(previous),
    previousTrainingDays: new Set(previous.map(s => s.day)).size,
    exerciseCount: new Set(current.map(s => s.exercise.id)).size,
    categories: countBy(current, s => s.exercise.category),
    records: rewindRecords(valid, `${month}-01`),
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
