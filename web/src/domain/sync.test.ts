// Synchronization rules, with the cases of the Android tests of the same name (SyncDecisionTest, SnapshotMergeTest,
// CloudBackupDeltaTest, CloudCompatibilityTest, SnapshotIntegrityTest, FavoritesSyncTest, AbandonedPreparationTest).
import assert from "node:assert/strict";
import { test } from "node:test";
import type { Exercise, Goal, Snapshot, WorkoutRecord } from "./model.ts";
import { fingerprint, fromFields, javaFloat, legacyFingerprint, matchesStoredFingerprint, withCloudProfile } from "./snapshot.ts";
import {
  abandonedPreparations, backupMetadata, canReclaimBackup, canUpdateBackupInPlace, checkAppVersion, cloudBackup, cloudFavoritesToAdopt,
  cloudRevision, cloudRowChanges, decideSync, minAppVersionUpdate, newPreparationId, preparationStartedAt, preservedFavoriteIds,
  profileBackupFields, recordCloudFields, restoredFavoriteIds, selectCloudBackup, AppUpdateRequiredError, ABANDONED_PREPARATION_MS,
} from "./sync.ts";
import { mergeSnapshots } from "./merge.ts";

const ex = (id: number, name: string, category: string, over: Partial<Exercise> = {}): Exercise =>
  ({ id, name, category, isBodyweight: false, bodyweightKg: 0, ...over });
const rec = (id: number, exerciseId: number, date: number, weight: number, reps: number, over: Partial<WorkoutRecord> = {}): WorkoutRecord =>
  ({ id, exerciseId, date, weight, reps, bodyweightKg: 0, note: null, rir: null, rpe: null, ...over });
const goal = (id: string, name: string, targetWeight: number, over: Partial<Goal> = {}): Goal =>
  ({ id, name, targetWeight, targetReps: 1, isCompleted: false, linkedExerciseId: null, autoValidate: true, exactMatch: false, ...over });
const snap = (over: Partial<Snapshot> = {}): Snapshot =>
  ({ exercises: [], records: [], goals: [], currentBodyweightKg: null, favoriteRecordIds: null, ...over });

// ---------- SnapshotIntegrityTest ----------

const integrity = snap({
  exercises: [ex(1, "Squat été", "Jambes", { bodyweightKg: 72.35 })],
  records: [rec(2, 1, 1700000000000, 0.1, 5, { bodyweightKg: 72.35 })],
});

test("typed and legacy fingerprints match the Android and PC goldens (UTF-8, binary floats)", async () => {
  assert.equal(await fingerprint(integrity), "v2:2e6ae7247cc357b78b5b992727f11be30d1541e88d2f228137c6f41e40612c7b");
  assert.equal(await legacyFingerprint(integrity), "1238c84ee19af44aba46b45669b8808df7c8db2ada771cb951ae6dca4093e35b");
});

test("null and a literal \"<null>\" note differ, without changing the legacy reader", async () => {
  const literal = { ...integrity, records: [{ ...integrity.records[0], note: "<null>" }] };
  assert.notEqual(await fingerprint(integrity), await fingerprint(literal));
  assert.equal(await legacyFingerprint(integrity), await legacyFingerprint(literal));
  assert.ok(await matchesStoredFingerprint(integrity, await legacyFingerprint(integrity)));
  assert.ok(await matchesStoredFingerprint(integrity, await fingerprint(integrity)));
  assert.ok(!await matchesStoredFingerprint(integrity, await fingerprint(literal)));
});

test("the old revision stays stable while the new legacy marker detects the note change", async () => {
  const changed = { ...integrity, records: [{ ...integrity.records[0], note: "<null>" }] };
  const old = await selectCloudBackup(integrity, integrity, "active", 1000, await legacyFingerprint(integrity));
  assert.equal(old.revision, cloudRevision("active", 1000, await legacyFingerprint(integrity)));
  const current = await selectCloudBackup(integrity, changed, "active", 1000, await fingerprint(integrity));
  assert.ok(current.requiresLegacyReview);
  assert.equal(await decideSync(integrity, current, null, null), "CONFLICT");
});

test("an ambiguous legacy baseline never allows an automatic download", async () => {
  const changed = { ...integrity, records: [{ ...integrity.records[0], note: "<null>" }] };
  assert.equal(await decideSync(changed, cloudBackup(integrity, "new"), "old", await legacyFingerprint(integrity)), "CONFLICT");
});

test("Java's Float.toString is reproduced exactly", () => {
  const cases: [number, string][] = [
    [0, "0.0"], [-0, "-0.0"], [1, "1.0"], [0.1, "0.1"], [72.35, "72.35"], [82.5, "82.5"], [100, "100.0"], [-5, "-5.0"],
    [1e7, "1.0E7"], [1.5e7, "1.5E7"], [0.001, "0.001"], [0.0001, "1.0E-4"], [123456.7, "123456.7"], [3.4028235e38, "3.4028235E38"],
    [1.4e-45, "1.4E-45"], [16777216, "1.6777216E7"], [9999999, "9999999.0"], [1 / 3, "0.33333334"],
  ];
  for (const [value, expected] of cases) assert.equal(javaFloat(value), expected, String(value));
});

// ---------- SyncDecisionTest ----------

const squat = ex(1, "Squat", "Jambes");
const local = snap({ exercises: [squat], records: [rec(1, 1, 1000, 50, 5)] });
const changed = { ...local, records: [{ ...local.records[0], weight: 60 }] };
const remote = cloudBackup(local, "revision-1");
const empty = snap();

test("decision: equal content, new installation, local and remote changes", async () => {
  assert.equal(await decideSync(local, remote, null, null), "UP_TO_DATE");
  assert.equal(await decideSync(empty, remote, null, null), "DOWNLOAD");
  assert.equal(await decideSync(changed, remote, "revision-1", await fingerprint(local)), "UPLOAD");
  assert.equal(await decideSync(empty, remote, "revision-1", await fingerprint(local)), "UPLOAD");
  assert.equal(await decideSync(local, cloudBackup(changed, "revision-2"), "revision-1", await fingerprint(local)), "DOWNLOAD");
});

test("decision: divergent data never overwrites silently, and consent is bound to the reviewed revision", async () => {
  assert.equal(await decideSync(changed, remote, null, null), "CONFLICT");
  assert.equal(await decideSync(changed, cloudBackup(local, "revision-2"), "revision-1", "older-content"), "CONFLICT");
  assert.equal(await decideSync(changed, remote, null, null, "revision-1"), "UPLOAD");
  assert.equal(await decideSync(changed, remote, null, null, "outdated-revision"), "CONFLICT");
});

test("decision: an old backup without profile or favorites is upgraded, not a conflict", async () => {
  assert.equal(await decideSync({ ...local, currentBodyweightKg: 80 }, remote, null, null), "UPLOAD");
  assert.equal(await decideSync({ ...local, favoriteRecordIds: [1] }, remote, null, null), "UPLOAD");
  const oldBaseline = await fingerprint(local);
  assert.equal(await decideSync({ ...local, favoriteRecordIds: [1] }, cloudBackup(changed, "r2"), "r1", oldBaseline), "DOWNLOAD");
});

// ---------- CloudCompatibilityTest ----------

const original = snap({ exercises: [squat], records: [rec(1, 1, 1000, 50, 5)] });
const added = { ...original, records: [...original.records, rec(2, 1, 2000, 60, 5)] };

test("legacy writes stay visible, unmarked backups ask for a review, a choice is bound to its revision", async () => {
  const legacyWrite = await selectCloudBackup(original, added, "active", 2000, await fingerprint(original));
  assert.deepEqual(legacyWrite.snapshot, added);
  assert.ok(legacyWrite.requiresLegacyReview);
  assert.equal(await decideSync(original, legacyWrite, "previous-revision", await fingerprint(original)), "CONFLICT");
  assert.equal(await decideSync(original, legacyWrite, null, null, legacyWrite.revision), "UPLOAD");
  assert.equal(await decideSync(original, legacyWrite, null, null, "stale-choice"), "CONFLICT");
  assert.equal(await decideSync(added, legacyWrite, legacyWrite.revision, await fingerprint(added)), "UP_TO_DATE");

  const unmarked = await selectCloudBackup(original, added, "old-active", 2000, null);
  assert.ok(unmarked.requiresLegacyReview);

  const unchangedLegacy = await selectCloudBackup(added, original, "active", 2000, await fingerprint(original));
  assert.ok(!unchangedLegacy.requiresLegacyReview);
  assert.deepEqual(unchangedLegacy.snapshot, added);

  const legacyOnly = await selectCloudBackup(null, original, null, 1000, null);
  assert.ok(!legacyOnly.requiresLegacyReview);
  assert.ok(legacyOnly.revision.startsWith("legacy:"));
  assert.equal(await decideSync(empty, legacyOnly, null, null), "DOWNLOAD");
});

test("the revision changes with last_sync, the legacy content and the active backup", () => {
  assert.notEqual(cloudRevision("active", 1000, "hash"), cloudRevision("active", 2000, "hash"));
  assert.notEqual(cloudRevision("active", 1000, "hash"), cloudRevision("active", 1000, "new-hash"));
  assert.notEqual(cloudRevision("first", 1000, "hash"), cloudRevision("second", 1000, "hash"));
  assert.equal(cloudRevision(null, null, "h"), "legacy:0:h");
});

test("minimum app version: raised by RIR / RPE, never lowered, checked before any sync", () => {
  const pro = { ...local, records: [{ ...local.records[0], rir: 2 }] };
  assert.deepEqual(minAppVersionUpdate(local, null), {});
  assert.deepEqual(minAppVersionUpdate(pro, null), { min_app_version: 10300 });
  assert.deepEqual(minAppVersionUpdate(pro, 10300), {});
  assert.deepEqual(minAppVersionUpdate(pro, 10400), {});
  checkAppVersion(10300);
  checkAppVersion(null);
  assert.throws(() => checkAppVersion(10400), AppUpdateRequiredError);
});

// ---------- CloudBackupDeltaTest ----------

const thousand = snap({
  exercises: [squat],
  records: Array.from({ length: 1000 }, (_, i) => rec(i + 1, 1, 1700000000000, 60, 5)),
  goals: [goal("goal", "Force", 100)],
  currentBodyweightKg: 72,
});
const active = (s = thousand) => cloudBackup(s, "revision", { activeBackupId: "active" });

test("delta: one edited set among a thousand writes one row", () => {
  const after = { ...thousand, records: thousand.records.map(r => r.id === 500 ? { ...r, note: "Progression" } : r) };
  const changes = cloudRowChanges(thousand, after);
  assert.deepEqual(changes, [{ collection: "records", id: "500", fields: recordCloudFields(after.records[499]) }]);
  assert.ok(canUpdateBackupInPlace(active(), changes));
});

test("delta: insertions and deletions stay in their collections, list order writes nothing", () => {
  const after = { ...thousand, exercises: [], records: thousand.records.slice(1), goals: [{ ...thousand.goals[0], id: "new" }] };
  const changes = cloudRowChanges(thousand, after);
  assert.deepEqual(new Set(changes.filter(c => !c.fields).map(c => `${c.collection}/${c.id}`)), new Set(["exercises/1", "records/1", "goals/goal"]));
  assert.deepEqual(changes.filter(c => c.fields).map(c => c.id), ["new"]);
  assert.equal(cloudRowChanges(thousand, { ...thousand, records: thousand.records.toReversed() }).length, 0);
  assert.equal(cloudRowChanges(thousand, { ...thousand, currentBodyweightKg: 75 }).length, 0);
});

test("delta: legacy or divergent copies and large changes use the staged publication", () => {
  assert.ok(!canUpdateBackupInPlace({ ...active(), activeBackupId: null }, []));
  assert.ok(!canUpdateBackupInPlace({ ...active(), requiresLegacyReview: true }, []));
  assert.ok(canUpdateBackupInPlace(active(), cloudRowChanges(thousand, { ...thousand, records: thousand.records.slice(400) })));
  assert.ok(!canUpdateBackupInPlace(active(), cloudRowChanges(thousand, { ...thousand, records: thousand.records.slice(401) })));
  assert.ok(!canUpdateBackupInPlace(active(), [{ collection: "records", id: "1", fields: { note: "é".repeat(3 * 1024 * 1024) } }]));
});

test("delta: applying the changes gives back exactly the intended snapshot", async () => {
  const after = {
    ...thousand,
    records: thousand.records.slice(3).map(r => r.id === 10 ? { ...r, note: null, reps: 7 } : r),
    goals: [], currentBodyweightKg: 0,
  };
  const rows: Record<string, Map<string, Record<string, unknown>>> = {
    exercises: new Map(thousand.exercises.map(e => [String(e.id), { ...e }])),
    records: new Map(thousand.records.map(r => [String(r.id), recordCloudFields(r)])),
    goals: new Map(thousand.goals.map(g => [g.id, { ...g }])),
  };
  for (const c of cloudRowChanges(thousand, after)) {
    if (c.fields) rows[c.collection].set(c.id, c.fields); else rows[c.collection].delete(c.id);
  }
  const restored = withCloudProfile(fromFields([...rows.exercises.values()], [...rows.records.values()], [...rows.goals.values()]), await profileBackupFields(after));
  assert.equal(await fingerprint(restored), await fingerprint(after));
});

test("metadata: every fingerprint an older reader may look for, and the data version", async () => {
  const pro = { ...thousand, records: thousand.records.map(r => r.id === 1 ? { ...r, rpe: 8.5 } : r), favoriteRecordIds: [2] };
  const meta = await backupMetadata(pro, cloudBackup(pro, "r", { legacyFingerprint: "l1", legacyFingerprintV2: "l2" }), 42);
  assert.equal(meta.created_at, 42);
  assert.equal(meta.app_version, 10300);
  assert.equal(meta.legacy_fingerprint, "l1");
  assert.ok(String(meta.fingerprint_v2).startsWith("v2:"));
  assert.ok(String(meta.fingerprint_v3).startsWith("v3:"));
  assert.ok(String(meta.fingerprint_v4).startsWith("v4:"));
  assert.ok(String(meta.fingerprint_v5).startsWith("v5:"));
  assert.deepEqual(meta.favorite_record_ids, [2]);
  assert.equal(typeof meta.fingerprint, "string");
  for (const key of ["fingerprint_v5", "fingerprint_v4", "fingerprint_v3", "fingerprint_v2", "fingerprint"]) {
    assert.ok(await matchesStoredFingerprint(pro, meta[key] as string), key);
  }
});

// ---------- SnapshotMergeTest ----------

const bench = ex(1, "Développé couché", "Pectoraux");
const legs = ex(2, "Squat", "Jambes");
const set = (id: number, exercise: number, weight: number, date = id * 1000) => rec(id, exercise, date, weight, 5);
const base = snap({ exercises: [bench, legs], records: [set(1, 1, 80), set(2, 2, 100)] });
function merged(l: Snapshot, r: Snapshot, from = base) {
  const result = mergeSnapshots(from, l, r);
  if (result.kind !== "merged") throw new Error(`Conflit inattendu : ${result.reason}`);
  return result;
}

test("merge: sets added offline on both devices are all kept, this device's are renumbered", () => {
  const result = merged({ ...base, records: [...base.records, set(3, 1, 85, 50_000)] }, { ...base, records: [...base.records, set(3, 2, 110, 60_000)] });
  assert.deepEqual(result.snapshot.records.map(r => r.weight), [80, 100, 110, 85]);
  assert.equal(result.snapshot.records.find(r => r.id === 3)!.weight, 110);
  assert.deepEqual([...result.renumberedRecords], [[3, 4]]);
});

test("merge: one-sided changes and deletions are kept, an edit is never lost to a deletion", () => {
  assert.deepEqual(merged({ ...base, records: [set(1, 1, 82.5), set(2, 2, 100)] }, { ...base, records: [...base.records, set(3, 2, 105)] })
    .snapshot.records.map(r => r.weight), [82.5, 100, 105]);
  const deletedHere = { ...base, records: [set(2, 2, 100)] };
  assert.deepEqual(merged(deletedHere, base).snapshot.records.map(r => r.id), [2]);
  assert.deepEqual(merged(deletedHere, { ...base, records: [set(1, 1, 90), set(2, 2, 100)] }).snapshot.records.map(r => r.weight), [90, 100]);
});

test("merge: the same set edited differently on both sides is a conflict", () => {
  const result = mergeSnapshots(base, { ...base, records: [set(1, 1, 81), set(2, 2, 100)] }, { ...base, records: [set(1, 1, 79), set(2, 2, 100)] });
  assert.equal(result.kind, "conflict");
});

test("merge: the same exercise created on both devices is kept once with all its sets", () => {
  const l = { ...base, exercises: [...base.exercises, ex(3, "Soulevé de terre", "Dos")], records: [...base.records, set(5, 3, 140)] };
  const r = { ...base, exercises: [...base.exercises, ex(4, "soulevé de terre ", "Dos")], records: [...base.records, set(6, 4, 150)] };
  const result = merged(l, r).snapshot;
  assert.deepEqual(result.exercises.map(e => e.id), [1, 2, 4]);
  assert.deepEqual(result.records.filter(x => x.weight >= 140).map(x => x.exerciseId), [4, 4]);
});

test("merge: different exercises created with the same id are both kept", () => {
  const l = { ...base, exercises: [...base.exercises, ex(3, "Tractions", "Dos")], records: [...base.records, set(3, 3, 0)] };
  const r = { ...base, exercises: [...base.exercises, ex(3, "Curl", "Bras")] };
  const result = merged(l, r).snapshot;
  const pullUps = result.exercises.find(e => e.name === "Tractions")!;
  assert.deepEqual(result.exercises.find(e => e.id === 3), ex(3, "Curl", "Bras"));
  assert.equal(result.records.find(x => x.weight === 0)!.exerciseId, pullUps.id);
});

test("merge: an exercise deleted elsewhere comes back if this device added a set to it", () => {
  const result = merged({ ...base, records: [...base.records, set(3, 2, 120)] }, { ...base, exercises: [bench], records: [set(1, 1, 80)] }).snapshot;
  assert.ok(result.exercises.some(e => e.id === 2));
  assert.deepEqual(result.records.map(r => r.id), [1, 3]);
});

test("merge: goals, profile and favorites are merged the same way", () => {
  const g = goal("g1", "100 kg", 100, { linkedExerciseId: 1 });
  const from = { ...base, goals: [g], currentBodyweightKg: 80, favoriteRecordIds: [1] };
  const l = { ...from, goals: [{ ...g, isCompleted: true }], records: [...from.records, set(3, 1, 85)], favoriteRecordIds: [1, 3] };
  const r = { ...from, currentBodyweightKg: 79, records: [...from.records, set(3, 2, 101)], favoriteRecordIds: [] };
  const result = merged(l, r, from).snapshot;
  assert.ok(result.goals[0].isCompleted);
  assert.equal(result.currentBodyweightKg, 79);
  assert.deepEqual(result.favoriteRecordIds, [4]);
  const weights = { ...base, currentBodyweightKg: 80 };
  assert.equal(mergeSnapshots(weights, { ...weights, currentBodyweightKg: 81 }, { ...weights, currentBodyweightKg: 79 }).kind, "conflict");
  assert.equal(merged(base, { ...base, records: [...base.records, set(3, 1, 1)] }).snapshot.favoriteRecordIds, null);
});

// ---------- FavoritesSyncTest / SyncSupportTest ----------

test("favorites follow their set only when it is still the same set", () => {
  const before = [rec(1, 1, 1000, 50, 5), rec(2, 1, 2000, 50, 5)];
  const after = [rec(1, 1, 1000, 55, 5), rec(2, 2, 2000, 50, 5)];
  assert.deepEqual(preservedFavoriteIds(before, after, [1, 2, 3]), new Set([1]));
  const cloud = snap({ records: after, favoriteRecordIds: [2] });
  assert.deepEqual(restoredFavoriteIds(before, cloud, [1], "v4:x"), new Set([2]));
  assert.deepEqual(restoredFavoriteIds(before, cloud, [1], "v2:x"), new Set([2, 1]));
  assert.deepEqual(restoredFavoriteIds(before, { ...cloud, favoriteRecordIds: null }, [1], "v4:x"), new Set([1]));
  const mine = snap({ records: before, favoriteRecordIds: [] });
  assert.deepEqual(cloudFavoritesToAdopt(mine, snap({ records: before, favoriteRecordIds: [1] }), "v3:x"), new Set([1]));
  assert.deepEqual(cloudFavoritesToAdopt(mine, snap({ records: before, favoriteRecordIds: [1] }), "v4:x"), new Set());
  // v5 (RIR / RPE) covers the favorites too: a removed favorite does not come back.
  assert.deepEqual(cloudFavoritesToAdopt(mine, snap({ records: before, favoriteRecordIds: [1] }), "v5:x"), new Set());
  assert.deepEqual(restoredFavoriteIds(before, { ...cloud, favoriteRecordIds: [] }, [1], "v5:x"), new Set());
});

// ---------- AbandonedPreparationTest / CloudPreparationIdTest ----------

test("preparations: dated ids, abandoned after an hour, undated ids never touched, only retired backups reclaimed", () => {
  const id = newPreparationId(1_700_000_000_000);
  assert.ok(id.length < 64);
  assert.equal(preparationStartedAt(id), 1_700_000_000_000);
  assert.equal(preparationStartedAt("8f14e45f-ceea-467f-a8b4-6c1e3e5b8a1d"), null);
  const now = 1_700_000_000_000 + ABANDONED_PREPARATION_MS + 1;
  assert.deepEqual(abandonedPreparations([id, "8f14e45f-ceea", newPreparationId(now), 3], null, now), [id]);
  assert.deepEqual(abandonedPreparations([id], id, now), []);
  assert.ok(canReclaimBackup("old", "active", ["old"]));
  assert.ok(!canReclaimBackup("active", "active", ["active"]));
  assert.ok(!canReclaimBackup("old", "active", []));
  assert.ok(!canReclaimBackup(" ", "active", [" "]));
});
