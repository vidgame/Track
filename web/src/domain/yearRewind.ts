// "Rewind des fêtes" (YearRewindData.kt): the year's summary, offered from December 25 to January 30. Computed from the
// sets each time, so nothing is archived. The site has no pedometer: the three windows about steps and calories, and
// the title they give, are left out; everything else follows Android.
import type { Exercise, WorkoutRecord } from "./model.ts";
import { dayKey } from "./history.ts";
import { countBy, rewindRecords, rewindSets, totalVolume, type RewindRecord } from "./rewind.ts";

/** Year of the rewind offered on `today` ("2026-12-25"): from December 25 to January 30, otherwise none. */
export function yearRewindSeason(today: string): number | null {
  const year = Number(today.slice(0, 4)), monthDay = today.slice(5);
  if (monthDay >= "12-25") return year;
  return monthDay <= "01-30" ? year - 1 : null;
}

export interface YearRewind {
  year: number;
  /** Last day counted ("2026-12-28" while the year is running). */
  through: string;
  trainingDays: number;
  /** Days between the first and the last session of the year. */
  trainingSpanDays: number;
  /** Training days from January to December. */
  monthlyDays: number[];
  /** Training days from Monday to Sunday. */
  weekdayDays: number[];
  /** Weeks in a row (Monday to Sunday) with at least one session. */
  longestWeekStreak: number;
  setCount: number;
  reps: number;
  volumeKg: number;
  /** Volume of the year before, up to the same day of the calendar. */
  previousVolumeKg: number;
  exerciseCount: number;
  /** Most practised exercises, with their number of sets. */
  topExercises: [string, number][];
  /** Sets per category, most worked first. */
  categories: [string, number][];
  recordCount: number;
  /** The three biggest gains. */
  records: RewindRecord[];
  /** Holidays (or Fridays 13th) spent training. */
  partyDays: string[];
}

/** Days since 1970: day arithmetic without time zones or daylight saving. */
const dayNumber = (day: string) => Date.parse(day) / 86_400_000;
/** 0 for Monday, 6 for Sunday (January 1, 1970 was a Thursday). */
const weekday = (day: string) => (dayNumber(day) + 3) % 7;

export function buildYearRewind(exercises: Exercise[], records: WorkoutRecord[], year: number, today: string, timeZone?: string): YearRewind {
  const start = `${year}-01-01`, end = `${year}-12-31`;
  const through = end < today ? end : today;
  const valid = rewindSets(exercises, records, through, timeZone);
  const current = valid.filter(s => s.day >= start);
  const previousStart = `${year - 1}-01-01`, previousEnd = `${year - 1}${through.slice(4).replace("02-29", "02-28")}`;
  const previous = valid.filter(s => s.day >= previousStart && s.day <= previousEnd);
  const days = [...new Set(current.map(s => s.day))].sort();
  const weeks = [...new Set(days.map(day => dayNumber(day) - weekday(day)))];
  let streak = 0, longest = 0;
  weeks.forEach((week, i) => {
    streak = i > 0 && weeks[i - 1] + 7 === week ? streak + 1 : 1;
    longest = Math.max(longest, streak);
  });
  const prs = rewindRecords(valid, start);
  const names = new Map(exercises.map(e => [e.id, e.name]));
  const perExercise = countBy(current, s => s.exercise.id);
  return {
    year, through, trainingDays: days.length,
    trainingSpanDays: days.length ? dayNumber(days.at(-1)!) - dayNumber(days[0]) : 0,
    monthlyDays: Array.from({ length: 12 }, (_, i) => days.filter(day => Number(day.slice(5, 7)) === i + 1).length),
    weekdayDays: Array.from({ length: 7 }, (_, i) => days.filter(day => weekday(day) === i).length),
    longestWeekStreak: longest,
    setCount: current.length,
    reps: current.reduce((sum, s) => sum + s.record.reps, 0),
    volumeKg: totalVolume(current), previousVolumeKg: totalVolume(previous),
    exerciseCount: perExercise.length,
    topExercises: perExercise.slice(0, 3).map(([id, n]) => [names.get(id)!, n]),
    categories: countBy(current, s => s.exercise.category),
    recordCount: prs.length, records: prs.slice(0, 3),
    partyDays: days.filter(day => partyDayLabel(day) != null),
  };
}

/** The year was not over when the summary was computed. */
export const isPartialYear = (d: YearRewind) => d.through < `${d.year}-12-31`;

/** Same requirement as the monthly rewind: sustained training, not a trial of a few days. */
export const isYearEligible = (d: YearRewind) => d.trainingDays >= 4 && d.trainingSpanDays >= 13;

/** Years worth a rewind, most recent first: the finished ones, and the current one from December 25. */
export function rewindYears(exercises: Exercise[], records: WorkoutRecord[], today: string, timeZone?: string): YearRewind[] {
  const season = yearRewindSeason(today), current = Number(today.slice(0, 4));
  const years = [...new Set(records.map(r => Number(dayKey(r.date, timeZone).slice(0, 4))))];
  return years.filter(year => year < current || year === season).sort((a, b) => b - a)
    .map(year => buildYearRewind(exercises, records, year, today, timeZone)).filter(isYearEligible);
}

const PARTY_DAYS: Record<string, string> = {
  "01-01": "Jour de l’An", "02-14": "Saint-Valentin", "04-01": "Poisson d’avril", "05-01": "Fête du Travail",
  "10-31": "Halloween", "12-24": "Réveillon de Noël", "12-25": "Noël", "12-31": "Réveillon du Nouvel An",
};
/** Name of the holiday on `day`, null on an ordinary day. */
export const partyDayLabel = (day: string): string | null =>
  PARTY_DAYS[day.slice(5)] ?? (day.endsWith("-13") && weekday(day) === 4 ? "Vendredi 13" : null);

// Silly conversions: each scale is recalled under the number on the screen.
export const REINDEER_KG = 150;
export const BAUBLES_PER_TREE = 100;
export const SECONDS_PER_REP = 3;
export const MOVIE_MINUTES = 90;

export const reindeer = (d: YearRewind) => Math.floor(d.volumeKg / REINDEER_KG);
export const trees = (d: YearRewind) => Math.floor(d.reps / BAUBLES_PER_TREE);
export const movies = (d: YearRewind) => d.reps * SECONDS_PER_REP / 60 / MOVIE_MINUTES;

/** The windows of the calendar in their order, serious and silly ones taking turns. The verdict comes last. */
const WINDOWS = ["consistency", "reindeer", "volume", "trees", "records", "favorites", "partyDays", "weeks", "movies", "verdict"] as const;
export type YearWindow = typeof WINDOWS[number];
export const isSilly = (window: YearWindow) => ["reindeer", "trees", "partyDays", "movies"].includes(window);

/** Windows to show: none opens on a zero or on missing data. */
export function yearWindows(d: YearRewind): YearWindow[] {
  const shown: Record<YearWindow, boolean> = {
    consistency: d.trainingDays > 0, favorites: d.trainingDays > 0, weeks: d.trainingDays > 0,
    reindeer: reindeer(d) > 0, volume: d.volumeKg > 0, trees: trees(d) > 0, records: d.recordCount > 0,
    partyDays: d.partyDays.length > 0, movies: movies(d) >= 0.5, verdict: true,
  };
  return WINDOWS.filter(window => shown[window]);
}

export type YearTitle = "christmasGuard" | "metronome" | "foreman" | "snowplow" | "sleighEngine" | "snowflake";

/** Honorary title of the year: the first one deserved, from the rarest to the most common. */
export function yearTitle(d: YearRewind): YearTitle {
  if (d.partyDays.includes(`${d.year}-12-25`)) return "christmasGuard";
  if (d.longestWeekStreak >= 20) return "metronome";
  if (d.trainingDays >= 120) return "foreman";
  if (d.recordCount >= 10) return "snowplow";
  if (d.volumeKg >= 300_000) return "sleighEngine";
  return "snowflake";
}
