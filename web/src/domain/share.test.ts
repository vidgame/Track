// Share card data: same rules as LiftShareData.kt (body mass, 1RM and notes never leave the device).
import assert from "node:assert/strict";
import { test } from "node:test";
import type { Exercise, WorkoutRecord } from "./model.ts";
import { liftShareData, liftShareFileName } from "./share.ts";

const exercise = (over: Partial<Exercise> = {}): Exercise => ({ id: 1, name: "Squat", category: "Jambes", isBodyweight: false, bodyweightKg: 0, ...over });
const record = (over: Partial<WorkoutRecord> = {}): WorkoutRecord =>
  ({ id: 1, exerciseId: 1, date: 1_700_000_000_000, weight: 100, reps: 5, bodyweightKg: 0, note: null, rir: null, rpe: null, ...over });

test("a loaded set shows its weight in French and its repetitions", () => {
  const data = liftShareData(exercise(), record({ weight: 102.5, reps: 1 }), true);
  assert.equal(data.load, "102,5 kg");
  assert.equal(data.repetitions, "1 répétition");
  assert.equal(data.isPersonalRecord, true);
  assert.equal(liftShareData(exercise(), record({ reps: 8 }), false).repetitions, "8 répétitions");
});

test("a bodyweight set shares only the added or assisted load, never the body mass", () => {
  const pullUp = exercise({ name: "Tractions", category: "Dos", isBodyweight: true });
  assert.equal(liftShareData(pullUp, record({ weight: 10, bodyweightKg: 80 }), false).load, "PDC + 10 kg");
  assert.equal(liftShareData(pullUp, record({ weight: -5.25, bodyweightKg: 80 }), false).load, "PDC − 5,25 kg");
  const bare = liftShareData(pullUp, record({ weight: 0, bodyweightKg: 80, note: "secret" }), false);
  assert.equal(bare.load, "PDC");
  assert.ok(!JSON.stringify(bare).includes("80"));
  assert.ok(!JSON.stringify(bare).includes("secret"));
});

test("the saved file is named after the set date", () => {
  assert.equal(liftShareFileName(liftShareData(exercise(), record(), false)), "Track-lift-1700000000000.jpg");
});
