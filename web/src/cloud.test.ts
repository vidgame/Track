import assert from "node:assert/strict";
import { test } from "node:test";
import { parseCloudConfig, readCloud, type Get } from "./cloud.ts";
import { fingerprint } from "./domain/snapshot.ts";
import type { Snapshot } from "./domain/model.ts";

const config = parseCloudConfig(JSON.stringify({ apiKey: "key-1", projectId: "demo-track" }))!;

test("configuration: web config or the Android google-services.json", () => {
  assert.equal(config.authDomain, "demo-track.firebaseapp.com");
  const android = parseCloudConfig(JSON.stringify({ project_info: { project_id: "p-1" }, client: [{ api_key: [{ current_key: "AIza_x" }] }] }));
  assert.deepEqual(android, { projectId: "p-1", apiKey: "AIza_x", authDomain: "p-1.firebaseapp.com" });
  assert.equal(parseCloudConfig(JSON.stringify({ apiKey: "a/b", projectId: "p" })), null);
  assert.equal(parseCloudConfig(undefined), null);
});

// A tiny Firestore: documents by path, in the REST encoding.
const encode = (v: unknown): unknown => v === null ? { nullValue: null } : typeof v === "string" ? { stringValue: v }
  : typeof v === "boolean" ? { booleanValue: v } : Number.isInteger(v) ? { integerValue: String(v) } : typeof v === "number" ? { doubleValue: v }
  : Array.isArray(v) ? { arrayValue: { values: v.map(encode) } } : { mapValue: { fields: Object.fromEntries(Object.entries(v as object).map(([k, x]) => [k, encode(x)])) } };
const doc = (name: string, fields: Record<string, unknown>) => ({ name, fields: Object.fromEntries(Object.entries(fields).map(([k, v]) => [k, encode(v)])) });

function firestore(docs: Record<string, Record<string, unknown>>, onRead?: (path: string) => void): Get {
  return async url => {
    const path = decodeURIComponent(new URL(url).pathname.split("/documents/")[1]);
    onRead?.(path);
    if (docs[path]) return { status: 200, json: async () => doc(path, docs[path]) };
    const children = Object.keys(docs).filter(k => k.startsWith(`${path}/`) && !k.slice(path.length + 1).includes("/"));
    if (children.length || /\/(exercises|records|goals)$/.test(path)) return { status: 200, json: async () => ({ documents: children.map(k => doc(k, docs[k])) }) };
    return { status: 404, json: async () => ({}) };
  };
}

const data: Snapshot = {
  exercises: [{ id: 1, name: "Squat", category: "Jambes", isBodyweight: false, bodyweightKg: 0 }],
  records: [{ id: 2, exerciseId: 1, date: 1_700_000_000_000, weight: 102.5, reps: 5, bodyweightKg: 0, note: null, rir: 1, rpe: null }],
  goals: [], currentBodyweightKg: 80, favoriteRecordIds: [2],
};

async function account(overrides: Record<string, unknown> = {}) {
  return {
    "users/u1": { active_backup: "b1", last_sync: 5, timezone: "Europe/Brussels", counts: { exercises: 1, records: 1, goals: 0 } },
    "users/u1/backups/b1": { fingerprint: "legacy", fingerprint_v5: await fingerprint(data), currentBodyweightKg: 80, favorite_record_ids: [2], ...overrides },
    "users/u1/backups/b1/exercises/1": { id: 1, name: "Squat", category: "Jambes", isBodyweight: false, bodyweightKg: 0 },
    // A row without "id" takes its document id, as on the phone.
    "users/u1/backups/b1/records/2": { exerciseId: 1, date: 1_700_000_000_000, weight: 102.5, reps: 5, bodyweightKg: 0, note: null, rir: 1, rpe: null },
  };
}

test("reads the active backup and checks it against its fingerprint", async () => {
  const read = await readCloud(config, "u1", firestore(await account()));
  assert.deepEqual(read.snapshot, data);
  assert.equal(read.timezone, "Europe/Brussels");
  assert.equal(read.lastSync, 5);
});

test("refuses a backup that does not match its fingerprint or its counts", async () => {
  const wrong = await account({ fingerprint_v5: await fingerprint({ ...data, currentBodyweightKg: 81 }) });
  await assert.rejects(readCloud(config, "u1", firestore(wrong)), /incomplète/);
  const counts = await account();
  (counts["users/u1"] as any).counts.records = 2;
  await assert.rejects(readCloud(config, "u1", firestore(counts)), /incomplète/);
});

test("refuses a read during which the phone published again", async () => {
  const docs = await account();
  let rootReads = 0;
  const get = firestore(docs, path => { if (path === "users/u1" && ++rootReads === 2) (docs["users/u1"] as any).last_sync = 6; });
  await assert.rejects(readCloud(config, "u1", get), /changé/);
});

test("an account without any backup reads as empty", async () => {
  const read = await readCloud(config, "nobody", firestore({}));
  assert.equal(read.snapshot.exercises.length, 0);
});
