import test from 'node:test';
import assert from 'node:assert/strict';
import {
  normalize,
  analyze,
  e1rm,
  loadFor,
  sessions,
  goalProgress,
  regression,
  correlation,
  dayKey,
  weekKey,
  demoData,
  DAY,
  performanceFactors,
  sessionRetention,
} from '../src/analysis.mjs';
const base = Date.parse('2026-10-01T10:00Z');
const exercise = { id: 1, name: 'Test', category: 'Dos' };
const record = (id, extra = {}) => ({
  id,
  exerciseId: 1,
  date: base + (id - 1) * DAY,
  weight: 60,
  reps: 10,
  ...extra,
});
const data = (records, exercises = [exercise], extra = {}) => normalize({ exercises, records, ...extra });
test('Epley uses actual single and excludes long sets', () => {
  assert.equal(e1rm(exercise, record(1)), 80);
  assert.equal(e1rm(exercise, record(1, { reps: 1 })), 60);
  assert.equal(e1rm(exercise, record(1, { reps: 13 })), null);
});
test('bodyweight uses historical mass and assistance, never current mass', () => {
  const e = { ...exercise, isBodyweight: true, bodyweightKg: 90 };
  assert.equal(loadFor(e, record(1, { weight: -20, bodyweightKg: 80 })), 60);
  assert.equal(e1rm(e, record(1, { weight: 10, bodyweightKg: 80, reps: 1 })), 90);
  assert.equal(loadFor(e, record(1)), null);
  const a = analyze(data([record(1)], [e], { currentBodyweightKg: 100 }));
  assert.equal(a.volume, 0);
  assert.equal(a.sets, 1);
  assert.equal(a.quality.missingBodyweight, 1);
});
test('invalid historical entries are excluded without breaking valid ones', () => {
  const d = data([
    record(1),
    record(2, { exerciseId: 99 }),
    record(3, { reps: 0 }),
    record(4, { weight: -10 }),
  ]);
  assert.equal(d.records.length, 1);
  assert.equal(d.rejected, 3);
  assert.equal(d.warnings.length, 1);
});
test('duplicate IDs and malformed exports are rejected', () => {
  assert.throws(() => data([record(1), record(1)]), /dupliqué/);
  assert.throws(() => normalize({ records: [] }), /export Track/);
  assert.throws(() => data([], [exercise, exercise]), /dupliqué/);
  assert.throws(() => data([], [exercise], { schemaVersion: 2 }), /Version/);
  assert.throws(() => data([], [exercise], { weightUnit: 'lb' }), /kg/);
});
test('zero load remains a valid series, not a false missing record', () => {
  const a = analyze(data([record(1, { weight: 0 })]));
  assert.equal(a.sets, 1);
  assert.equal(a.volume, 0);
  assert.equal(a.reps, 10);
});
test('sessions sorted by timestamps, with exact gap boundary and crossing midnight', () => {
  const rs = [
    record(3, { date: base + 121 * 60000 }),
    record(1, { date: base }),
    record(2, { date: base + 120 * 60000 }),
  ];
  assert.equal(sessions(rs, 120).length, 1);
  assert.equal(sessions([rs[0], rs[1]], 120).length, 2);
});
test('daily timezone and Monday week key across DST boundary', () => {
  assert.equal(dayKey(Date.parse('2026-10-24T22:30Z'), 'Europe/Brussels'), '2026-10-25');
  assert.equal(weekKey(Date.parse('2026-10-25T23:30Z'), 'Europe/Brussels'), '2026-10-26');
});
test('analytics match hand-calculated counts and tonnage', () => {
  const a = analyze(
    data(
      [record(1), record(2, { weight: 70, reps: 5 }), record(3, { exerciseId: 2, weight: 20, reps: 8 })],
      [exercise, { id: 2, name: 'Curl', category: 'Biceps' }],
    ),
  );
  assert.equal(a.volume, 1110);
  assert.equal(a.sets, 3);
  assert.equal(a.reps, 23);
  assert.equal(a.trainingDays, 3);
  assert.equal(a.muscles.find((m) => m.name === 'Dos').sets, 2);
});
test('filters are inclusive and isolate exercises/categories', () => {
  const d = data(
    [record(1), record(2), record(3, { exerciseId: 2 })],
    [exercise, { id: 2, name: 'Curl', category: 'Biceps' }],
  );
  assert.equal(analyze(d, { from: base, to: base }).sets, 1);
  assert.equal(analyze(d, { category: 'Biceps' }).sets, 1);
  assert.equal(analyze(d, { exerciseId: 1 }).sets, 2);
});
test('first baseline is not a PR, only strictly greater estimates count', () => {
  const a = analyze(data([record(1), record(2), record(3, { weight: 70 }), record(4, { weight: 65 })]));
  assert.equal(a.prs.length, 1);
  assert.equal(a.prs[0].weight, 70);
});
test('period records never erase an earlier all-time reference', () => {
  const d = data([
    record(1, { weight: 100, reps: 1 }),
    record(2, { weight: 60, reps: 1 }),
    record(3, { weight: 70, reps: 1 }),
  ]);
  const a = analyze(d, { from: base + DAY });
  assert.equal(a.prs.length, 0);
  assert.equal(a.exercises[0].best, 70);
});
test('recent comparison uses two separate groups of three training days', () => {
  const a = analyze(
    data(Array.from({ length: 6 }, (_, i) => record(i + 1, { weight: i < 3 ? 60 : 66, reps: 1 }))),
  );
  assert.ok(Math.abs(a.exercises[0].change - 10) < 1e-8);
});
test('goals require a real set at required reps and respect exact matching', () => {
  const d = data([record(1, { weight: 100, reps: 3 }), record(2, { weight: 80, reps: 10 })]);
  const g = { linkedExerciseId: 1, targetWeight: 90, targetReps: 8 };
  assert.equal(goalProgress(g, d).best, 80);
  assert.equal(goalProgress(g, d).achieved, false);
  assert.equal(goalProgress({ ...g, targetWeight: 80 }, d).achieved, true);
  assert.equal(goalProgress({ ...g, targetWeight: 80, exactMatch: true }, d).achieved, false);
  assert.equal(goalProgress({ ...g, linkedExerciseId: 4 }, d).progress, null);
});
test('regression reports known slope and requires distinct dates', () => {
  const r = regression([0, 1, 2].map((i) => ({ x: base + i * DAY, y: 10 + i * 2 })));
  assert.equal(r.slope, 2);
  assert.equal(r.r2, 1);
  assert.equal(
    regression([
      { x: 0, y: 1 },
      { x: 0, y: 2 },
      { x: 0, y: 3 },
    ]),
    null,
  );
});
test('correlations require paired data, minimum seven and variance', () => {
  assert.equal(
    correlation([
      [1, 1],
      [2, 2],
    ]),
    null,
  );
  assert.equal(correlation(Array.from({ length: 7 }, () => [1, 1])), null);
  assert.equal(correlation(Array.from({ length: 7 }, (_, i) => [i, 2 * i])).r, 1);
});
test('activity is deduplicated and zero calories are unknown', () => {
  const d = data([], [exercise], {
    dailyActivity: [
      { day: '2026-10-01', steps: 5, caloriesKcal: 0 },
      { day: '2026-10-01', steps: 10, caloriesKcal: 0 },
    ],
  });
  assert.equal(d.dailyActivity.length, 1);
  assert.equal(d.dailyActivity[0].steps, 10);
  assert.equal(d.dailyActivity[0].caloriesKcal, null);
});
test('empty history is analyzable without NaN', () => {
  const a = analyze(data([]));
  assert.equal(a.frequency, 0);
  assert.equal(a.volume, 0);
  assert.equal(a.medianGap, null);
});
test('calendar frequency counts inclusive days, not an extra elapsed day', () => {
  const a = analyze(data([record(1)]), {
    from: Date.parse('2026-10-01T00:00Z'),
    to: Date.parse('2026-10-28T21:59:59Z'),
  });
  assert.equal(a.span, 28);
  assert.equal(a.frequency, 0.25);
});
test('demo is deterministic, broad and distinct from user data', () => {
  const d = demoData();
  assert.ok(d.records.length > 1000);
  assert.equal(d.exercises.length, 8);
  assert.equal(d.dailyActivity.length, 168);
  assert.equal(demoData().records[0].weight, d.records[0].weight);
  assert.ok(analyze(d).prs.length > 0);
});
test('performance factors exclude same-day sets from previous seven days', () => {
  const rows = [
    record(1, { bodyweightKg: 80 }),
    record(2, { bodyweightKg: 80 }),
    record(3, { date: base + 8 * DAY, bodyweightKg: 80 }),
  ];
  const p = performanceFactors(exercise, rows);
  assert.equal(p[0].gap, null);
  assert.equal(p[1].previous7Sets, 1);
  assert.equal(p[2].gap, 7);
  assert.equal(p[2].previous7Sets, 1);
  assert.equal(p[0].relative, 1);
});
test('session retention requires identical reps and nonzero first effective load', () => {
  const rows = [record(1, { weight: 100, reps: 8 }), record(2, { date: base + 60000, weight: 90, reps: 8 })];
  assert.equal(sessionRetention(exercise, rows)[0].change, -10);
  assert.equal(sessionRetention(exercise, [rows[0], { ...rows[1], reps: 7 }]).length, 0);
});

// Cas partagés avec le test Android (EstimatedOneRepMaxTest.kt) : une seule définition du 1RM estimé.
test('estimated 1RM matches the shared Android/PC reference cases', async () => {
  const { readFile } = await import('node:fs/promises');
  const { cases } = JSON.parse(
    await readFile(new URL('../../docs/e1rm-cases.json', import.meta.url), 'utf8'),
  );
  for (const c of cases) {
    const actual = e1rm(
      { id: 1, isBodyweight: c.isBodyweight },
      { exerciseId: 1, weight: c.weight, reps: c.reps, bodyweightKg: c.bodyweightKg },
    );
    if (c.expected === null) assert.equal(actual, null, c.name);
    else assert.ok(Math.abs(actual - c.expected) < 0.001, `${c.name}: ${actual}`);
  }
});
