// Copies kept before a replacement (RestoreCopiesTest on Android).
import assert from "node:assert/strict";
import { test } from "node:test";
import { addedCopy, copiesFor, dataSummary, staleCopies, summaryLabel, SYNC_SOURCES, type RestoreCopy } from "./copies.ts";
import { emptySnapshot, type Snapshot } from "./model.ts";

const copy = (at: number, over: Partial<RestoreCopy> = {}): RestoreCopy =>
  ({ key: `before_restore:${at}`, at, source: SYNC_SOURCES.cloud, snapshot: emptySnapshot(), requested: false, ...over });

test("automatic copies never push out the ones the user asked for", () => {
  const cloud = copy(1, { requested: true, owner: "a" }), chosen = copy(2, { requested: true });
  const automatic = [3, 4, 5, 6, 7].map(at => copy(at));
  assert.deepEqual(staleCopies([...automatic, cloud, chosen]).sort(), ["before_restore:3", "before_restore:4"]);
});

test("copies of older versions are sorted by their label", () => {
  const old = (at: number, source: string) => { const c = copy(at, { source }); delete c.requested; return c; };
  const list = [old(1, "import d’un fichier"), ...[2, 3, 4, 5].map(at => old(at, SYNC_SOURCES.merge))];
  assert.deepEqual(staleCopies(list), ["before_restore:2"]);
});

test("a cloud replaced again renews its copy, which the next replacement does not delete", () => {
  const cloud = (fingerprint: string) => ({ source: "x", snapshot: emptySnapshot(), requested: true, owner: "a", fingerprint });
  let kept: RestoreCopy[] = [];
  const replace = (fingerprint: string, now: number) => {
    const { added, removed } = addedCopy(kept, cloud(fingerprint), now);
    kept = [...kept, added].filter(c => !removed.includes(c.key));
  };
  ["X", "Y", "Z", "X"].forEach((fingerprint, i) => replace(fingerprint, i + 1));
  assert.deepEqual(kept.map(c => [c.fingerprint, c.at]), [["Y", 2], ["Z", 3], ["X", 4]]);
  replace("W", 5);
  assert.deepEqual(kept.map(c => c.fingerprint), ["Z", "X", "W"]);
});

test("a cloud copy is only offered to its own account, never to a guest", () => {
  const list = [copy(1), copy(2, { owner: "a" })];
  assert.deepEqual(copiesFor(list, "a").map(c => c.at), [2, 1]);
  assert.deepEqual(copiesFor(list, "b").map(c => c.at), [1]);
  assert.deepEqual(copiesFor(list, null).map(c => c.at), [1]);
});

test("summary of a version of the data", () => {
  const set = (id: number, date: number) => ({ id, exerciseId: 1, date, weight: 50, reps: 5, bodyweightKg: 0, note: null, rir: null, rpe: null });
  const data: Snapshot = { ...emptySnapshot(), exercises: [{ id: 1, name: "Squat", category: "Jambes", isBodyweight: false, bodyweightKg: 0 }], records: [set(1, 9000), set(2, 3000)] };
  assert.deepEqual(dataSummary(data), { exercises: 1, records: 2, goals: 0, lastRecordAt: 9000 });
  assert.equal(summaryLabel(dataSummary(data)), "1\u00A0exercice · 2\u00A0séries");
  assert.equal(dataSummary(emptySnapshot()).lastRecordAt, null);
});
