import { test } from "node:test";
import assert from "node:assert/strict";
import { progressionLabelIndices, relativeTime, workoutChartScale, workoutChartTangents } from "./chart.ts";

test("scale: every sample inside, evenly spaced ticks (WorkoutChartCurveTest)", () => {
  for (const values of [[6.6, 6.6, 11.7], [0], [100], [0.01, 0.02], [0, 500], [99, 100]]) {
    const scale = workoutChartScale(values);
    assert.ok(scale.minimum >= 0 && scale.minimum <= Math.min(...values) && scale.maximum > Math.max(...values));
    assert.equal(scale.ticks[0], scale.minimum);
    assert.equal(scale.ticks.at(-1), scale.maximum);
    assert.ok(scale.ticks.length >= 3 && scale.ticks.length <= 6, String(scale.ticks));
    const step = scale.ticks[1] - scale.ticks[0];
    for (let i = 1; i < scale.ticks.length; i++) assert.ok(Math.abs(scale.ticks[i] - scale.ticks[i - 1] - step) < 1e-4);
  }
  assert.deepEqual(workoutChartScale([6.6, 6.6, 11.7]).ticks, [4, 6, 8, 10, 12, 14]);
});

const valueAt = (v: number[], s: number[], i: number, t: number) => {
  const u = 1 - t;
  return u * u * u * v[i] + 3 * u * u * t * (v[i] + s[i] / 3) + 3 * u * t * t * (v[i + 1] - s[i + 1] / 3) + t * t * t * v[i + 1];
};

test("tangents: the curve passes through every value without inventing peaks", () => {
  const series = [[6, 6, 11], [20, 80, 22], [5, 5, 5], [0, 0.01, 120, 120.01, 0],
    Array.from({ length: 20 }, (_, i) => 40 / (1 + i / 30)), Array.from({ length: 501 }, (_, i) => i % 17)];
  for (const values of series) {
    const slopes = workoutChartTangents(values);
    for (let i = 0; i < values.length - 1; i++) {
      const [a, b] = [values[i], values[i + 1]];
      assert.ok(Math.abs(valueAt(values, slopes, i, 0) - a) < 1e-4 && Math.abs(valueAt(values, slopes, i, 1) - b) < 1e-4);
      for (let step = 0; step <= 100; step++) {
        const v = valueAt(values, slopes, i, step / 100);
        assert.ok(v >= Math.min(a, b) - 1e-4 && v <= Math.max(a, b) + 1e-4, `${v} outside ${a}..${b}`);
      }
    }
  }
  assert.ok(workoutChartTangents(Array.from({ length: 20 }, (_, i) => 40 / (1 + i / 30))).every(t => t < 0));
  assert.deepEqual(workoutChartTangents([]), []);
});

test("scale: flat and tiny series still get room, never below zero", () => {
  const flat = workoutChartScale([60, 60, 60]);
  assert.ok(flat.minimum < 60 && flat.maximum > 60);
  const zero = workoutChartScale([0]);
  assert.equal(zero.minimum, 0);
  assert.ok(zero.maximum > 0);
  assert.deepEqual(workoutChartScale([]).ticks, [0, 0.25, 0.5, 0.75, 1]);
  assert.ok(workoutChartScale([72.5, 72.6]).ticks.every(t => String(t).length < 8));
});

test("tangents: flat at local extremes, harmonic mean on monotone runs", () => {
  assert.deepEqual(workoutChartTangents([1]), [0]);
  assert.deepEqual(workoutChartTangents([1, 3, 2]), [2, 0, -1]);
  assert.deepEqual(workoutChartTangents([0, 1, 3]), [1, 4 / 3, 2]);
  assert.deepEqual(workoutChartTangents([5, 5, 6]), [0, 0, 1]);
});

test("labels and relative days", () => {
  assert.deepEqual(progressionLabelIndices(2), [0, 1]);
  assert.deepEqual(progressionLabelIndices(7), [0, 3, 6]);
  const now = Date.UTC(2026, 5, 1);
  assert.equal(relativeTime(now - 3_600_000, now), "Aujourd'hui");
  assert.equal(relativeTime(now - 86_400_000, now), "Hier");
  assert.equal(relativeTime(now - 5 * 86_400_000, now), "Il y a 5 jrs");
  assert.equal(relativeTime(now - 65 * 86_400_000, now), "Il y a 2 mois");
  assert.equal(relativeTime(now - 800 * 86_400_000, now), "Il y a 2 ans");
});
