// Ported from MonthlyRewindTest.kt (the parts that do not depend on the phone's step history).
import assert from "node:assert/strict";
import { test } from "node:test";
import type { Exercise, WorkoutRecord } from "./model.ts";
import { startOfDay } from "./analysis.ts";
import { buildMonthlyRewind, hasActivity, isEligible, lengthOfMonth, pendingRewindMonth, rewindMonths } from "./rewind.ts";

const zone = "Europe/Brussels";
const month = "2026-10";
const today = "2026-10-28";
const exercise: Exercise = { id: 1, name: "Squat", category: "Jambes", isBodyweight: false, bodyweightKg: 0 };
const record = (day: string, weight = 50, reps = 5, over: Partial<WorkoutRecord> = {}): WorkoutRecord =>
  ({ id: 1, exerciseId: 1, date: startOfDay(day, zone), weight, reps, bodyweightKg: 0, note: null, rir: null, rpe: null, ...over });
const build = (rows: WorkoutRecord[] = []) => buildMonthlyRewind([exercise], rows, month, today, zone);

test("a new rewind is offered on the 1st and a seen month does not come back", () => {
  assert.equal(pendingRewindMonth("2026-10-31", ["2026-09"]), null);
  assert.equal(pendingRewindMonth("2026-11-01", ["2026-09"]), "2026-10");
  assert.equal(pendingRewindMonth("2026-11-18", ["2026-09", "2026-10"]), null);
  assert.equal(pendingRewindMonth("2027-01-01", []), "2026-12");
});

test("empty months and previous months alone have no activity", () => {
  assert.equal(hasActivity(build()), false);
  assert.equal(hasActivity(build([record("2026-09-20")])), false);
  assert.equal(hasActivity(build([record("2026-10-01", 0)])), true);
});

test("eligibility needs sustained training in a completed month", () => {
  const closed = "2026-11-01";
  assert.equal(isEligible(build([record("2026-10-27"), record("2026-10-28")]), closed), false);
  const sustained = build([1, 5, 10, 14].map(d => record(`2026-10-${String(d).padStart(2, "0")}`)));
  assert.equal(isEligible(sustained, closed), true);
  // The running month is never offered.
  assert.equal(isEligible(sustained, today), false);
  // Four days within less than two weeks are not enough.
  assert.equal(isEligible(build([1, 2, 3, 13].map(d => record(`2026-10-${String(d).padStart(2, "0")}`))), closed), false);
});

test("calendar boundaries and future sets are respected", () => {
  const summary = build([record("2026-09-30"), record("2026-10-01"), record("2026-10-28"), record("2026-10-29"), record("2026-11-01")]);
  assert.deepEqual(summary.trainingDays, [1, 28]);
  assert.equal(summary.setCount, 2);
  assert.equal(summary.previousTrainingDays, 1);
  assert.equal(summary.volumeKg, 500);
});

test("a PR must beat all previous history and counts each exercise once", () => {
  const summary = build([record("2026-08-01", 100), record("2026-09-01", 50), record("2026-10-01", 80), record("2026-10-02", 110), record("2026-10-03", 120)]);
  assert.equal(summary.records.length, 1);
  assert.equal(summary.records[0].record.weight, 120);
  assert.ok(Math.abs(summary.records[0].gainPercent! - 20) < 0.001);
  assert.equal(build([record("2026-09-01", 100), record("2026-10-01", 100)]).records.length, 0);
});

test("the first set is a baseline but later improvements are PRs", () => {
  assert.equal(build([record("2026-10-01", 50)]).records.length, 0);
  assert.equal(build([record("2026-10-01", 50), record("2026-10-03", 60)]).records.length, 1);
});

test("training days are deduplicated and streaks follow the calendar", () => {
  const summary = build([record("2026-10-01"), record("2026-10-01"), record("2026-10-02"), record("2026-10-04")]);
  assert.equal(summary.trainingDays.length, 3);
  assert.equal(summary.longestStreak, 2);
  assert.equal(summary.setCount, 4);
});

test("bodyweight volume uses the weight recorded on the set", () => {
  const summary = buildMonthlyRewind([{ ...exercise, isBodyweight: true }], [record("2026-10-01", 10, 5, { bodyweightKg: 70 })], month, today, zone);
  assert.equal(summary.volumeKg, 400);
});

test("assisted bodyweight sets count, but not on other exercises", () => {
  const dips: Exercise = { id: 2, name: "Dips", category: "Pecs", isBodyweight: true, bodyweightKg: 0 };
  const assisted = record("2026-10-05", -20, 10, { id: 2, exerciseId: 2, bodyweightKg: 80 });
  const summary = buildMonthlyRewind([exercise, dips], [assisted, record("2026-10-06", -20)], month, today, zone);
  assert.equal(summary.setCount, 1);
  assert.deepEqual(summary.trainingDays, [5]);
  assert.equal(summary.volumeKg, 600);
  // Without a recorded bodyweight, the assistance does not make the volume negative.
  assert.equal(buildMonthlyRewind([dips], [{ ...assisted, bodyweightKg: 0 }], month, today, zone).volumeKg, 0);
});

test("invalid, assisted and orphan sets do not pollute the summary", () => {
  const summary = build([record("2026-10-01", NaN), record("2026-10-01", 50, 0), record("2026-10-01", 50, 5, { exerciseId: 99 }), record("2026-10-01", -5)]);
  assert.equal(summary.setCount, 0);
  assert.deepEqual(summary.categories, []);
});

test("a completed month handles leap years and local midnight", () => {
  const leap = buildMonthlyRewind([exercise], [record("2024-02-29"), record("2024-03-01")], "2024-02", today, zone);
  assert.deepEqual(leap.trainingDays, [29]);
  assert.equal(lengthOfMonth("2024-02"), 29);
  assert.equal(leap.through, "2024-02-29");
});

test("rewind months lists completed, sustained months, most recent first", () => {
  const days = (m: string, list: number[]) => list.map(d => record(`${m}-${String(d).padStart(2, "0")}`));
  const rows = [...days("2026-08", [1, 8, 15, 22]), ...days("2026-09", [1, 2]), ...days("2026-10", [1, 8, 15, 22]), ...days("2026-11", [1, 8, 15, 22])];
  assert.deepEqual(rewindMonths([exercise], rows, "2026-11-25", zone), ["2026-10", "2026-08"]);
});
