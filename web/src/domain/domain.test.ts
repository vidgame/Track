// Run with: npm test (Node's built-in runner). Reference values come from the Android and PC tests, so the three
// implementations stay identical.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import type { Exercise, Goal, Snapshot, WorkoutRecord } from "./model.ts";
import { MAX_REPS, MAX_WEIGHT_KG, calculate1RM, calculatePerformance, formatWeightDisplay, parseBodyweightLoad, parseTimerDuration, parseWeight, recordMatchesGoal, remainingTimerSeconds, validNewRecord } from "./workout.ts";
import { goalProgress } from "./stats.ts";
import { calculateProgressionScore, estimatedOneRepMax } from "./progression.ts";
import { parseSetEffort, effortLabel } from "./effort.ts";
import { buildDashboardExerciseRows, chartRangeForHistory, dayKey, groupWorkoutHistoryByDay } from "./history.ts";
import { EXERCISE_CATALOG, catalogMatchRanges, filterExerciseCatalog } from "./catalog.ts";
import { fingerprint, fromExportJson, matchesStoredFingerprint, toExportJson, validate, withoutEffort } from "./snapshot.ts";

const exercise = (over: Partial<Exercise> = {}): Exercise => ({ id: 1, name: "Squat", category: "Jambes", isBodyweight: false, bodyweightKg: 0, ...over });
const record = (over: Partial<WorkoutRecord> = {}): WorkoutRecord =>
  ({ id: 1, exerciseId: 1, date: 1_700_000_000_000, weight: 100, reps: 5, bodyweightKg: 0, note: null, rir: null, rpe: null, ...over });
const snapshot = (over: Partial<Snapshot> = {}): Snapshot =>
  ({ exercises: [], records: [], goals: [], currentBodyweightKg: null, favoriteRecordIds: null, ...over });

test("estimated 1RM matches the cases shared with Android and the PC (docs/e1rm-cases.json)", () => {
  const { cases } = JSON.parse(readFileSync(new URL("../../../docs/e1rm-cases.json", import.meta.url), "utf8"));
  assert.ok(cases.length > 5);
  for (const c of cases) {
    const value = estimatedOneRepMax(exercise({ isBodyweight: c.isBodyweight }),
      record({ weight: c.weight, reps: c.reps, bodyweightKg: c.bodyweightKg, rir: c.rir ?? null, rpe: c.rpe ?? null }));
    if (c.expected == null) assert.equal(value, null, c.name);
    else assert.ok(value != null && Math.abs(value - c.expected) < 1e-3, `${c.name}: ${value}`);
  }
});

test("performance uses Epley without a rep limit, bodyweight included", () => {
  assert.equal(calculate1RM(100, 1), 100);
  assert.equal(calculate1RM(100, 0), 0);
  assert.ok(Math.abs(calculate1RM(20, 30) - 40) < 1e-9);
  assert.equal(calculatePerformance(exercise({ isBodyweight: true }), record({ weight: 10, reps: 1, bodyweightKg: 80 })), 90);
  assert.equal(formatWeightDisplay(exercise({ isBodyweight: true }), record({ weight: 10, bodyweightKg: 80 })), "PDC 80.0kg + 10.0kg");
  assert.equal(formatWeightDisplay(exercise(), record({ weight: 72.5 })), "72.5kg");
});

test("equivalent sets have the same performance, whatever the RIR or RPE (issue 113)", () => {
  const perf = (over: Partial<WorkoutRecord>) => calculatePerformance(exercise(), record({ weight: 70, ...over }));
  const atFailure = perf({ reps: 8, rpe: 10 });
  assert.ok(Math.abs(atFailure - 88.6667) < 1e-3);
  assert.equal(perf({ reps: 6, rpe: 8 }), atFailure);
  assert.equal(perf({ reps: 6, rir: 2 }), atFailure);
  assert.equal(perf({ reps: 8 }), atFailure);
  // Same figure as the estimated 1RM wherever there is one (1 to 12 reps).
  for (const over of [{ reps: 1 }, { reps: 1, rir: 1 }, { reps: 3, rpe: 8.5 }, { reps: 2, rir: 9 }, { reps: 11, rir: 4 }, { reps: 12, rpe: 7 }])
    assert.equal(perf(over), estimatedOneRepMax(exercise(), record({ weight: 70, ...over })));
  // Beyond 12 reps the reserve changes nothing.
  assert.equal(perf({ reps: 20, rir: 3 }), calculate1RM(70, 20));

  const pullUp = exercise({ isBodyweight: true });
  const set = (reps: number, rir: number | null) => record({ weight: 0, reps, rir, bodyweightKg: 80 });
  const goal: Goal = { id: "g", name: "10 tractions", targetWeight: 0, targetReps: 10, isCompleted: false, linkedExerciseId: 1, autoValidate: true, exactMatch: false };
  assert.equal(recordMatchesGoal(goal, pullUp, set(8, 2)), true);
  assert.equal(recordMatchesGoal(goal, pullUp, set(8, 1)), false);
  assert.equal(recordMatchesGoal({ ...goal, exactMatch: true }, pullUp, set(8, 2)), false);
  // The target itself has no reserve: the goal asks for 10 reps, not 10 + 2.
  assert.equal(goalProgress(goal, pullUp, [set(8, 2)])?.fraction, 1);
});

test("inputs are parsed like on the phone", () => {
  assert.equal(parseWeight("72,5"), 72.5);
  assert.equal(parseWeight("-3"), null);
  assert.equal(parseWeight("abc"), null);
  // Same limits as the phone (WorkoutRegressionTest.kt): beyond, a typing mistake.
  assert.equal(parseWeight("9999"), MAX_WEIGHT_KG);
  assert.equal(parseWeight("10000"), null);
  assert.equal(parseWeight("99999999999999999999"), null);
  // A bodyweight load can be an assistance.
  assert.equal(parseBodyweightLoad("-15"), -15);
  assert.equal(parseBodyweightLoad("−7,5"), -7.5);
  assert.equal(parseBodyweightLoad("+10"), 10);
  assert.equal(parseBodyweightLoad("-10000"), null);
  assert.equal(parseBodyweightLoad("--5"), null);
  assert.equal(parseTimerDuration("1", "30"), 90);
  assert.equal(parseTimerDuration("", ""), null);
  assert.deepEqual(parseSetEffort("RPE", "8,5"), { rir: null, rpe: 8.5 });
  assert.equal(parseSetEffort("RPE", "8,3"), null);
  assert.equal(parseSetEffort("RIR", "11"), null);
  assert.equal(effortLabel(record({ rpe: 9.5 })), "RPE 9,5");
  assert.equal(remainingTimerSeconds(10_001, 9_000), 2);
});

test("goals are reached by an equivalent or better performance, or exactly", () => {
  const goal: Goal = { id: "g", name: "100×5", targetWeight: 100, targetReps: 5, isCompleted: false, linkedExerciseId: 1, autoValidate: true, exactMatch: false };
  assert.ok(recordMatchesGoal(goal, exercise(), record({ weight: 110, reps: 3 })));
  assert.ok(!recordMatchesGoal(goal, exercise(), record({ weight: 95, reps: 5 })));
  assert.ok(!recordMatchesGoal({ ...goal, exactMatch: true }, exercise(), record({ weight: 105, reps: 5 })));
  assert.ok(recordMatchesGoal({ ...goal, exactMatch: true }, exercise(), record()));
});

test("progression score: the first day is the baseline, 100 points at most per exercise", () => {
  const day = 86_400_000;
  const records = [record({ id: 1, weight: 100, reps: 1 }), record({ id: 2, date: 1_700_000_000_000 + 3 * day, weight: 110, reps: 1 }),
    record({ id: 3, exerciseId: 2, weight: 10, reps: 1 }), record({ id: 4, exerciseId: 2, date: 1_700_000_000_000 + day, weight: 50, reps: 1 })];
  const score = calculateProgressionScore([exercise(), exercise({ id: 2, name: "Curl" })], records, "Europe/Brussels");
  assert.equal(score.points, 110);
  assert.equal(score.level.title, "Régulier");
  assert.deepEqual(score.exercises.map(e => e.exercise.name), ["Curl", "Squat"]);
});

test("history groups sets by local day, dashboard sorts by latest set", () => {
  assert.equal(dayKey(Date.parse("2026-03-01T23:30:00Z"), "Europe/Brussels"), "2026-03-02");
  const days = groupWorkoutHistoryByDay([record({ id: 1 }), record({ id: 2, date: 1_700_000_000_000 + 1000 }), record({ id: 3, date: 1_600_000_000_000 })], "UTC");
  assert.deepEqual(days.map(d => d.records.map(r => r.id)), [[2, 1], [3]]);
  const rows = buildDashboardExerciseRows([exercise(), exercise({ id: 2 })],
    [record({ id: 1, weight: 100 }), record({ id: 2, date: 1_700_000_100_000, weight: 110 })]);
  assert.deepEqual(rows.map(r => [r.exercise.id, r.progress]), [[1, 10], [2, 0]]);
  assert.equal(chartRangeForHistory([], null), "THREE_MONTHS");
});

test("the catalogue is the Android one and its search ignores accents", () => {
  assert.equal(EXERCISE_CATALOG.length, 54);
  assert.deepEqual(filterExerciseCatalog("élév", "Épaules").map(e => e.name), ["Élévations frontales", "Élévations latérales"]);
  assert.ok(filterExerciseCatalog("", "Abdos").every(e => e.category === "Abdos"));
});

// Golden values of SnapshotIntegrityTest.kt, BodyweightBackupTest.kt and track-desktop/tests/integrity.rs.
const golden = snapshot({
  exercises: [exercise({ id: 1, name: "Squat été", category: "Jambes", bodyweightKg: 72.35 })],
  records: [record({ id: 2, exerciseId: 1, date: 1_700_000_000_000, weight: 0.1, reps: 5, bodyweightKg: 72.35 })],
});

test("typed fingerprint is the phone's (UTF-8 text, binary32 floats)", async () => {
  assert.equal(await fingerprint(golden), "v2:2e6ae7247cc357b78b5b992727f11be30d1541e88d2f228137c6f41e40612c7b");
  const pullups = snapshot({
    exercises: [exercise({ id: 1, name: "Tractions", category: "Dos", isBodyweight: true, bodyweightKg: 80 })],
    records: [record({ id: 1, weight: 10, reps: 5, bodyweightKg: 80 })], currentBodyweightKg: 72.35,
  });
  assert.equal(await fingerprint(pullups), "v3:674b97b514c7ab906a2936330dfec604201f4ff776f88ed41f36e825abbea98d");
});

test("stored fingerprints of older versions still verify the data they covered", async () => {
  const pro = { ...golden, records: [{ ...golden.records[0], rir: 2 }], favoriteRecordIds: [2], currentBodyweightKg: 70 };
  const v5 = await fingerprint(pro);
  assert.ok(v5.startsWith("v5:"));
  assert.ok(await matchesStoredFingerprint(pro, v5));
  assert.ok(await matchesStoredFingerprint(pro, await fingerprint(withoutEffort(pro))));
  assert.ok(await matchesStoredFingerprint(pro, "v2:2e6ae7247cc357b78b5b992727f11be30d1541e88d2f228137c6f41e40612c7b"));
  assert.ok(!await matchesStoredFingerprint({ ...pro, records: [{ ...pro.records[0], reps: 6 }] }, v5));
  // The untyped v1 covers the workouts only, like on the phone (RIR / RPE, profile and favorites are not in it).
  assert.ok(await matchesStoredFingerprint(pro, "1238c84ee19af44aba46b45669b8808df7c8db2ada771cb951ae6dca4093e35b"));
  assert.ok(!await matchesStoredFingerprint({ ...pro, records: [{ ...pro.records[0], reps: 6 }] }, "1238c84ee19af44aba46b45669b8808df7c8db2ada771cb951ae6dca4093e35b"));
});

test("JSON export round trip keeps everything, and invalid files are refused", () => {
  const data = { ...golden, goals: [{ id: "a", name: "Squat 100", targetWeight: 100, targetReps: 1, isCompleted: false, linkedExerciseId: 1, autoValidate: true, exactMatch: false }],
    currentBodyweightKg: 70, favoriteRecordIds: [2] };
  validate(data);
  assert.deepEqual(fromExportJson(toExportJson(data)), data);
  assert.throws(() => fromExportJson("{}"), /export JSON/);
  assert.throws(() => fromExportJson(JSON.stringify({ exercises: [], records: [{ id: 1, exerciseId: 1, date: 1.5, weight: 1, reps: 1 }] })), /fractionnaire/);
});

test("progression labels (ProgressionScore.progressLabel / progressScale)", async () => {
  const { progressLabel, progressScale, PROGRESSION_LEVELS } = await import("./progression.ts");
  const score = { points: 30, exercises: [], level: PROGRESSION_LEVELS[0], nextLevel: PROGRESSION_LEVELS[1], progress: 0.4 };
  assert.equal(progressScale(score), "Débutant · 0 pts → Régulier · 75 pts");
  assert.equal(progressLabel(score), "Palier Débutant → Régulier : 30 / 75 pts · 40,0 %");
  const top = { ...score, points: 1200, level: PROGRESSION_LEVELS[4], nextLevel: null, progress: 1 };
  assert.equal(progressScale(top), "Athlète · 1000 pts");
  assert.equal(progressLabel(top), "Tous les niveaux atteints");
});

test("search matches are highlighted where they are, accents ignored (ExerciseCatalogTest)", () => {
  assert.deepEqual(catalogMatchRanges("Élévations latérales", "elev"), [[0, 4]]);
  assert.deepEqual(catalogMatchRanges("Pull-over à la poulie", "pull over"), [[0, 9]]);
  assert.deepEqual(catalogMatchRanges("Rowing T-bar rowing", "rowing"), [[0, 6], [13, 19]]);
  assert.deepEqual(catalogMatchRanges("Squat", "  "), []);
});

test("a set is valid with the phone's limits, and an assistance only at bodyweight", () => {
  const set = (over: Partial<WorkoutRecord> = {}): WorkoutRecord =>
    ({ id: 1, exerciseId: 1, date: 0, weight: 50, reps: 5, bodyweightKg: 0, note: null, rir: null, rpe: null, ...over });
  const bench: Exercise = { id: 1, name: "Développé couché", category: "Pecs", isBodyweight: false, bodyweightKg: 0 };
  const dips: Exercise = { ...bench, name: "Dips", isBodyweight: true };
  assert.equal(validNewRecord(set(), bench), true);
  assert.equal(validNewRecord(set({ reps: MAX_REPS }), bench), true);
  assert.equal(validNewRecord(set({ reps: MAX_REPS + 1 }), bench), false);
  assert.equal(validNewRecord(set({ weight: -15 }), bench), false);
  assert.equal(validNewRecord(set({ weight: -15, bodyweightKg: 80 }), dips), true);
});
