// Ported from YearRewindTest.kt (the parts that do not depend on the phone's step history or on its archive).
import assert from "node:assert/strict";
import { test } from "node:test";
import type { Exercise, WorkoutRecord } from "./model.ts";
import { startOfDay } from "./analysis.ts";
import { buildYearRewind, isPartialYear, isSilly, isYearEligible, movies, partyDayLabel, reindeer, rewindYears, trees, yearRewindSeason, yearTitle, yearWindows } from "./yearRewind.ts";

const zone = "Europe/Brussels";
const exercise = (id: number, name: string, category: string): Exercise => ({ id, name, category, isBodyweight: false, bodyweightKg: 0 });
const squat = exercise(1, "Squat", "Jambes"), bench = exercise(2, "Développé couché", "Pecs");
const set = (day: string, { exerciseId = 1, weight = 100, reps = 10 } = {}): WorkoutRecord =>
  ({ id: 1, exerciseId, date: startOfDay(day, zone) + 18 * 3_600_000, weight, reps, bodyweightKg: 0, note: null, rir: null, rpe: null });
const plusDays = (day: string, n: number) => new Date(Date.parse(day) + n * 86_400_000).toISOString().slice(0, 10);
const weekly = (from: string, weeks: number) => Array.from({ length: weeks }, (_, i) => plusDays(from, i * 7));
const build = (rows: WorkoutRecord[], today = "2026-12-25") => buildYearRewind([squat, bench], rows, 2026, today, zone);

test("the season runs from December 25 to January 30", () => {
  assert.equal(yearRewindSeason("2026-12-24"), null);
  assert.equal(yearRewindSeason("2026-12-25"), 2026);
  assert.equal(yearRewindSeason("2026-12-31"), 2026);
  assert.equal(yearRewindSeason("2027-01-01"), 2026);
  assert.equal(yearRewindSeason("2027-01-30"), 2026);
  assert.equal(yearRewindSeason("2027-01-31"), null);
  assert.equal(yearRewindSeason("2027-07-01"), null);
});

test("a year counts only its own sets and compares the same period", () => {
  const data = build([
    set("2025-03-01"), set("2025-12-28", { weight: 500 }), // After December 25, 2025: not compared.
    set("2026-01-01"), set("2026-01-05", { exerciseId: 2, weight: 50 }), set("2026-03-13"), set("2026-03-13"), set("2026-12-26")]);
  assert.equal(data.trainingDays, 3);
  assert.equal(data.setCount, 4);
  assert.equal(data.reps, 40);
  assert.equal(data.volumeKg, 3500);
  assert.equal(data.previousVolumeKg, 1000);
  assert.deepEqual(data.monthlyDays, [2, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0]);
  assert.deepEqual(data.weekdayDays, [1, 0, 0, 1, 1, 0, 0]);
  assert.deepEqual(data.topExercises, [["Squat", 3], ["Développé couché", 1]]);
  assert.deepEqual(data.partyDays, ["2026-01-01", "2026-03-13"]);
  assert.equal(isPartialYear(data), true);
  assert.equal(isPartialYear(build([], "2027-01-10")), false);
});

test("the same period of the year before stops on February 28 after a leap day", () => {
  const rows = [set("2027-02-28"), set("2027-03-01")];
  assert.equal(buildYearRewind([squat], rows, 2028, "2028-02-29", zone).previousVolumeKg, 1000);
});

test("records need an earlier reference and weeks chain across months", () => {
  const data = build([set("2025-06-01"), set("2026-01-28", { weight: 110 }), set("2026-02-04", { exerciseId: 2, weight: 40 }),
    set("2026-02-09", { exerciseId: 2, weight: 40 }), set("2026-03-02")]);
  assert.equal(data.recordCount, 1);
  assert.equal(data.records[0].exercise.name, "Squat");
  assert.ok(Math.abs(data.records[0].gainPercent! - 10) < 0.1);
  assert.equal(data.longestWeekStreak, 3);
});

test("every window needs its data and the verdict comes last", () => {
  assert.deepEqual(yearWindows(build([])), ["verdict"]);
  const rows = weekly("2026-01-01", 40).flatMap(day => Array.from({ length: 6 }, () => set(day)));
  assert.equal(yearWindows(build(rows)).includes("records"), false);
  const full = yearWindows(build([...rows, set("2025-01-05", { weight: 50 })]));
  assert.deepEqual(full, ["consistency", "reindeer", "volume", "trees", "records", "favorites", "partyDays", "weeks", "movies", "verdict"]);
  // As many silly windows as serious ones, give or take one (the verdict mixes both).
  assert.equal(full.filter(isSilly).length, 4);
  assert.equal(full.slice(0, -1).filter(w => !isSilly(w)).length, 5);
});

test("the conversions keep their announced scale", () => {
  const data = build(Array.from({ length: 300 }, () => set("2026-05-01")));
  assert.equal(reindeer(data), 2000); // 300 t / 150 kg
  assert.equal(trees(data), 30);
  assert.ok(Math.abs(movies(data) - 1.67) < 0.01); // 3,000 × 3 s = 2 h 30
});

test("titles reward the rarest feat", () => {
  assert.equal(yearTitle(build([set("2026-05-04")])), "snowflake");
  assert.equal(yearTitle(build([set("2026-12-25")])), "christmasGuard");
  assert.equal(yearTitle(build(weekly("2026-02-02", 20).map(day => set(day)))), "metronome");
  assert.equal(yearTitle(build(Array.from({ length: 300 }, () => set("2026-05-04")))), "sleighEngine");
});

test("holidays and Fridays 13th have a name, other days do not", () => {
  assert.equal(partyDayLabel("2026-12-25"), "Noël");
  assert.equal(partyDayLabel("2026-11-13"), "Vendredi 13");
  assert.equal(partyDayLabel("2026-10-13"), null);
  assert.equal(partyDayLabel("2026-07-01"), null);
});

test("short trials do not make a year", () => {
  assert.equal(isYearEligible(build(["2026-05-01", "2026-05-02", "2026-05-03", "2026-05-04"].map(d => set(d)))), false);
  assert.equal(isYearEligible(build(["2026-05-01", "2026-05-05", "2026-05-09", "2026-05-14"].map(d => set(d)))), true);
});

test("the library lists the finished years, and the current one from December 25", () => {
  const history = ["2024-05-01", "2025-08-01", "2025-08-08", "2025-08-15", "2025-08-22", "2026-05-01", "2026-05-08", "2026-05-15", "2026-05-22"].map(d => set(d));
  const years = (today: string) => rewindYears([squat], history, today, zone).map(d => d.year);
  assert.deepEqual(years("2026-12-23"), [2025]);
  assert.deepEqual(years("2026-12-25"), [2026, 2025]);
  assert.deepEqual(years("2027-03-01"), [2026, 2025]);
});
