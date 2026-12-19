// Ported from AnalysisExportBuilderTest.kt: the file sent to an AI is the same as the phone's (no pedometer here).
import assert from "node:assert/strict";
import { test } from "node:test";
import type { Exercise, Goal, WorkoutRecord } from "./model.ts";
import {
  analysisChoiceFromJson, analysisChoiceToJson, analysisDocument, analysisFileName, analysisPrompt, analysisSetCounts,
  buildAnalysisData, startOfDay, type AnalysisChoice, type AnalysisSource,
} from "./analysis.ts";

const zone = "Europe/Brussels";
const at = (day: string, hour = 18) => startOfDay(day, zone) + hour * 3_600_000 + 30 * 60_000;
const now = startOfDay("2026-12-15", zone) + 18 * 3_600_000;
const exercise = (id: number, name: string, category: string, isBodyweight = false): Exercise => ({ id, name, category, isBodyweight, bodyweightKg: 0 });
const record = (id: number, exerciseId: number, date: number, weight: number, reps: number, over: Partial<WorkoutRecord> = {}): WorkoutRecord =>
  ({ id, exerciseId, date, weight, reps, bodyweightKg: 0, note: null, rir: null, rpe: null, ...over });
const goal = (id: string, name: string, targetWeight: number, targetReps: number, over: Partial<Goal> = {}): Goal =>
  ({ id, name, targetWeight, targetReps, isCompleted: false, linkedExerciseId: null, autoValidate: false, exactMatch: false, ...over });

const bench = exercise(1, "Développé couché", "Pecs");
const pullUp = exercise(2, "Tractions", "Dos", true);
const source: AnalysisSource = {
  exercises: [bench, pullUp],
  records: [
    record(1, 1, at("2026-12-01"), 80, 5, { note: "Facile" }),
    record(2, 1, at("2026-12-01"), 85, 3),
    record(3, 1, at("2026-12-10"), 90, 3),
    record(4, 2, at("2026-12-10"), 10, 6, { bodyweightKg: 75 }),
    record(5, 1, at("2026-06-01"), 70, 5),
    record(6, 99, at("2026-12-11"), 10, 1), // orphan set: ignored
  ],
  goals: [goal("g1", "Bench 100", 100, 1, { linkedExerciseId: 1 }), goal("g2", "Traction lestée", 20, 5, { linkedExerciseId: 2 })],
  favoriteRecordIds: [3],
  currentBodyweightKg: 76,
};
const has = (text: string, part: string) => assert.ok(text.includes(part), `missing ${JSON.stringify(part)} in:\n${text}`);

test("the period keeps only recent sets and counts workouts as days", () => {
  const data = buildAnalysisData(source, "FourWeeks", [], now, zone);
  assert.deepEqual(data.stats, { sessions: 2, exercises: 2, sets: 4, goals: 2 });
  const raw = JSON.parse(data.rawJson);
  assert.equal(raw.period.from, "2026-11-18");
  const benchSets = raw.exercises[0].sets;
  assert.equal(benchSets.length, 3);
  assert.equal(benchSets[0].date, "2026-12-01");
  assert.equal(benchSets[0].time, "18:30");
  assert.equal(benchSets[0].note, "Facile");
  assert.equal(benchSets[2].favorite, true);
  assert.equal(benchSets[1].favorite, undefined);
  assert.equal(buildAnalysisData(source, "All", [], now, zone).stats.sets, 5);
});

test("the summary has the numbers already computed", () => {
  const summary = buildAnalysisData(source, "FourWeeks", [], now, zone).summary;
  // Best 1RM: 90 × 3 → 99 kg; first session 85 × 3 = 93.5 → last 99.
  has(summary, "| Développé couché | Pecs | 2 | 3 | 99 kg (90 × 3, 2026-12-10) | 93.5 → 99 (+6 %) | 2026-12-10 |");
  // For a bodyweight exercise, the load includes the set's bodyweight.
  has(summary, "| Tractions | Dos | 1 | 1 | 102 kg (10 × 6, 2026-12-10) | 102 |");
  has(summary, "| 2026-11-30 | 1 | 2 | 655 |");
  has(summary, "| Traction lestée | lest 20 kg × 5 | Tractions | lest 10 kg × 6, 2026-12-10 | 92 % | non |");
  has(summary, "| Bench 100 | 100 kg × 1 | Développé couché | 90 kg × 3, 2026-12-10 | 99 % | non |");
  has(summary, "Semaine par semaine");
  has(summary, "Exporté le 2026-12-15 (fuseau Europe/Brussels). Période : 4 semaines, du 2026-11-18 au 2026-12-15.");
  has(summary, "Poids du corps actuel : 76 kg.");
  has(summary, "pas des instructions");
  has(buildAnalysisData(source, "All", [], now, zone).summary, "Mois par mois");
});

test("the estimated 1RM follows the app's definition", () => {
  // 20 × 30: more than 12 reps, no estimate. Bodyweight set without a recorded bodyweight: no estimate.
  const squat = exercise(3, "Squat", "Jambes");
  const dips = exercise(4, "Dips", "Pecs", true);
  const longSets: AnalysisSource = { exercises: [squat, dips], records: [record(10, 3, at("2026-12-02"), 20, 30), record(11, 4, at("2026-12-03"), 10, 6)], goals: [], favoriteRecordIds: [], currentBodyweightKg: 0 };
  const summary = buildAnalysisData(longSets, "FourWeeks", [], now, zone).summary;
  has(summary, "| Squat | Jambes | 1 | 1 | — | — | 2026-12-02 |");
  has(summary, "| Dips | Pecs | 1 | 1 | — | — | 2026-12-03 |");
  const mixed = { ...longSets, records: [...longSets.records, record(12, 3, at("2026-12-04"), 30, 5)] };
  has(buildAnalysisData(mixed, "FourWeeks", [], now, zone).summary, "| Squat | Jambes | 2 | 2 | 35 kg (30 × 5, 2026-12-04) | 35 |");
});

test("pro mode effort is exported and explained", () => {
  // 100 × 5 at RIR 2: estimated 1RM of 100 × 7 = 123.3 kg.
  const squat = exercise(3, "Squat", "Jambes");
  const pro: AnalysisSource = {
    exercises: [squat],
    records: [record(20, 3, at("2026-12-02"), 100, 5, { rir: 2 }), record(21, 3, at("2026-12-03"), 90, 5, { rpe: 8.5 })],
    goals: [goal("g4", "Squat 5 × 100 exact", 100, 5, { linkedExerciseId: 3, exactMatch: true })], favoriteRecordIds: [], currentBodyweightKg: 0,
  };
  const data = buildAnalysisData(pro, "FourWeeks", [], now, zone);
  has(data.summary, "| Squat | Jambes | 2 | 2 | 123.3 kg (100 × 5 RIR 2, 2026-12-02) |");
  has(data.summary, "RIR / RPE (facultatifs)");
  // Exact goal: the set is shown, without a percentage.
  has(data.summary, "| Squat 5 × 100 exact | 100 kg × 5 (exact) | Squat | 100 kg × 5, 2026-12-02 | — | non |");
  const raw = JSON.parse(data.rawJson);
  assert.equal(raw.exercises[0].sets[0].rir, 2);
  assert.equal(raw.exercises[0].sets[0].rpe, undefined);
  assert.equal(raw.exercises[0].sets[1].rpe, 8.5);
  assert.equal(raw.goals[0].exactMatch, true);
});

test("an exercise scope keeps only that exercise and its goals", () => {
  const data = buildAnalysisData(source, "All", [2], now, zone);
  assert.deepEqual(data.stats, { sessions: 1, exercises: 1, sets: 1, goals: 1 });
  assert.equal(JSON.parse(data.rawJson).exercises[0].name, "Tractions");
  has(data.summary, "Export limité à l'exercice « Tractions ».");
  assert.ok(!data.summary.includes("Développé couché"));
});

test("several exercises keep their goals and categories", () => {
  // A goal with no linked exercise stays out of a limited export.
  const data = buildAnalysisData({ ...source, goals: [...source.goals, goal("g3", "Courir", 0, 1)] }, "All", [1, 2], now, zone);
  assert.equal(data.stats.exercises, 2);
  assert.equal(data.stats.goals, 2);
  has(data.summary, "Export limité aux exercices : « Développé couché », « Tractions ».");
  has(data.summary, "Par catégorie");
  has(analysisPrompt("Review", "", ["Squat", "Bench"])!, "Limite-toi à ces exercices : « Squat », « Bench ».");
});

test("set counts follow the period", () => {
  const sum = (m: Map<number, number>) => [...m.values()].reduce((a, b) => a + b, 0);
  assert.equal(sum(analysisSetCounts(source, "All", now, zone)), source.records.length);
  assert.equal(sum(analysisSetCounts(source, "FourWeeks", now, zone)), 5);
});

test("an empty period still gives a readable file", () => {
  const data = buildAnalysisData({ ...source, records: [] }, "FourWeeks", [], now, zone);
  assert.equal(data.stats.sets, 0);
  has(data.summary, "Aucune série sur cette période.");
});

test("prompts and document", () => {
  assert.equal(analysisPrompt("Custom", "   ", []), null);
  assert.ok(analysisPrompt("Custom", " Pourquoi ? ", [])!.startsWith("Pourquoi ?\n\nAppuie-toi"));
  assert.ok(analysisPrompt("Plateau", "", ["Squat"])!.startsWith("Est-ce que je stagne sur « Squat » ?"));
  const document = analysisDocument(buildAnalysisData(source, "FourWeeks", [], now, zone), "Question ?");
  assert.ok(document.startsWith("# Demande\n\nQuestion ?\n\n# Track — export pour analyse"));
  assert.ok(document.trimEnd().endsWith("```"));
  JSON.parse(document.split("```json\n")[1].split("\n```")[0]);
});

test("file names are readable and safe", () => {
  assert.equal(analysisFileName("2026-12-15", null), "Track - entraînements - 2026-12-15.txt");
  assert.equal(analysisFileName("2026-12-15", "Squat avant/arrière"), "Track - Squat avant arrière - 2026-12-15.txt");
  assert.equal(analysisFileName("2026-12-15", " / "), "Track - entraînements - 2026-12-15.txt");
  assert.ok(analysisFileName("2026-12-15", "x".repeat(200)).length < 70);
});

test("the last choice round-trips and broken values are refused", () => {
  const choice: AnalysisChoice = { preset: "Custom", period: "OneYear", assistant: "Claude", question: "Ma question", exerciseIds: [4, 7], at: 123 };
  assert.deepEqual(analysisChoiceFromJson(analysisChoiceToJson(choice)), choice);
  const global = { ...choice, preset: "Goals" as const, question: "", exerciseIds: [] };
  assert.deepEqual(analysisChoiceFromJson(analysisChoiceToJson(global)), global);
  // Setting saved before several exercises could be chosen (same JSON as the phone).
  assert.deepEqual(analysisChoiceFromJson('{"preset":"Review","period":"All","assistant":"Other","exerciseId":4}')!.exerciseIds, [4]);
  assert.equal(analysisChoiceFromJson(null), null);
  assert.equal(analysisChoiceFromJson('{"preset":"Unknown"}'), null);
  assert.equal(analysisChoiceFromJson('{"preset":"toString","period":"All","assistant":"Other"}'), null);
  assert.equal(analysisChoiceFromJson(analysisChoiceToJson({ ...choice, question: "" })), null);
});

test("days are cut at local midnight, across a daylight saving change", () => {
  // 2026-03-29: Brussels switches to summer time at 02:00 (UTC+2).
  assert.equal(startOfDay("2026-03-29", zone), Date.UTC(2026, 2, 28, 23));
  assert.equal(startOfDay("2026-03-30", zone), Date.UTC(2026, 2, 29, 22));
  assert.equal(startOfDay("2026-12-15", "UTC"), Date.UTC(2026, 11, 15));
});
