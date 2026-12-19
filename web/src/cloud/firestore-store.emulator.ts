// The Firestore store against the local emulator, with the project's real security rules (../firestore.rules).
// Run with: npm run test:emulator (starts the Firestore emulator, then this file). Never touches production.
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { initializeApp, deleteApp, type FirebaseApp } from "firebase/app";
import { connectFirestoreEmulator, doc, getDoc, getDocs, collection, setDoc, getFirestore, type Firestore } from "firebase/firestore/lite";
import { createFirestoreStore, CloudChangedError, type CloudStore } from "./firestore-store.ts";
import type { Snapshot, WorkoutRecord } from "../domain/model.ts";
import { fingerprint } from "../domain/snapshot.ts";
import { AppUpdateRequiredError, recordCloudFields } from "../domain/sync.ts";

const [host, port] = (process.env.FIRESTORE_EMULATOR_HOST ?? "127.0.0.1:8088").split(":");
const project = process.env.GCLOUD_PROJECT ?? "demo-track-web";
const apps: FirebaseApp[] = [];

/** A client signed in with Google as `uid` (the rules refuse anonymous accounts). */
function client(uid: string): { db: Firestore; store: CloudStore } {
  const app = initializeApp({ projectId: project, apiKey: "demo" }, `${uid}-${apps.length}`);
  apps.push(app);
  const db = getFirestore(app);
  connectFirestoreEmulator(db, host, Number(port), { mockUserToken: { sub: uid, user_id: uid, firebase: { sign_in_provider: "google.com", identities: {} } } as any });
  return { db, store: createFirestoreStore(db, () => "Europe/Brussels") };
}

const clear = () => fetch(`http://${host}:${port}/emulator/v1/projects/${project}/databases/(default)/documents`, { method: "DELETE" });
before(clear);
after(async () => { await Promise.all(apps.map(deleteApp)); });

const record = (id: number, over: Partial<WorkoutRecord> = {}): WorkoutRecord =>
  ({ id, exerciseId: 1, date: 1_700_000_000_000 + id, weight: 60 + (id % 7) * 2.5, reps: 5, bodyweightKg: 0, note: null, rir: null, rpe: null, ...over });
const data = (records: number, over: Partial<Snapshot> = {}): Snapshot => ({
  exercises: [{ id: 1, name: "Squat", category: "Jambes", isBodyweight: false, bodyweightKg: 0 }, { id: 2, name: "Tractions", category: "Dos", isBodyweight: true, bodyweightKg: 72.35 }],
  records: Array.from({ length: records }, (_, i) => record(i + 1)),
  goals: [{ id: "g-1", name: "Squat 100", targetWeight: 100, targetReps: 5, isCompleted: false, linkedExerciseId: 1, autoValidate: true, exactMatch: false }],
  currentBodyweightKg: 72.5,
  favoriteRecordIds: [1],
  ...over,
});

test("a first publication creates the versioned backup, readable exactly as written", async () => {
  const { db, store } = client("alice");
  const { backup: empty } = await store.readWithRoot("alice");
  assert.equal(empty.activeBackupId, null);
  assert.equal(empty.snapshot.exercises.length, 0);
  const mine = data(20);
  const published = await store.publish("alice", mine, empty);
  const root = (await getDoc(doc(db, "users", "alice"))).data()!;
  assert.equal(root.active_backup, published.root.activeBackupId);
  assert.deepEqual(root.counts, { exercises: 2, records: 20, goals: 1 });
  assert.equal(root.timezone, "Europe/Brussels");
  assert.equal(root.has_data, true);
  assert.deepEqual(root.pending_backups, []);
  assert.equal(root.min_app_version, undefined, "no RIR / RPE: older apps keep syncing");
  const { backup } = await store.readWithRoot("alice");
  assert.equal(backup.revision, published.revision);
  assert.equal(await fingerprint(backup.snapshot), await fingerprint(mine));
});

test("a small change is written in place, a large one in a new backup that retires the old one", async () => {
  const { db, store } = client("bob");
  await store.publish("bob", data(30), (await store.readWithRoot("bob")).backup);
  const first = (await store.readWithRoot("bob")).backup;

  const edited = { ...first.snapshot, records: first.snapshot.records.map(r => r.id === 3 ? { ...r, note: "Facile", rpe: 8.5 } : r) };
  const inPlace = await store.publish("bob", edited, first);
  assert.equal(inPlace.root.activeBackupId, first.activeBackupId);
  const root = (await getDoc(doc(db, "users", "bob"))).data()!;
  assert.equal(root.min_app_version, 10300, "RIR / RPE require the 1.3 format");
  const second = (await store.readWithRoot("bob")).backup;
  assert.equal(await fingerprint(second.snapshot), await fingerprint(edited));

  const many = { ...edited, records: [...edited.records, ...Array.from({ length: 450 }, (_, i) => record(100 + i))] };
  const staged = await store.publish("bob", many, second);
  assert.notEqual(staged.root.activeBackupId, first.activeBackupId);
  const afterStage = (await getDoc(doc(db, "users", "bob"))).data()!;
  assert.deepEqual(afterStage.retired_backups, [first.activeBackupId]);
  assert.equal((await store.readWithRoot("bob")).backup.snapshot.records.length, 480);

  await store.reclaimRetiredBackups("bob");
  const cleaned = (await getDoc(doc(db, "users", "bob"))).data()!;
  assert.deepEqual(cleaned.retired_backups, []);
  assert.equal((await getDoc(doc(db, "users", "bob", "backups", first.activeBackupId!))).exists(), false);
  assert.equal((await getDocs(collection(db, "users", "bob", "backups", first.activeBackupId!, "records"))).size, 0);
});

test("a publication based on an outdated revision is refused, in place and staged", async () => {
  const phone = client("carol"), site = client("carol");
  await phone.store.publish("carol", data(5), (await phone.store.readWithRoot("carol")).backup);
  const seenBySite = (await site.store.readWithRoot("carol")).backup;
  const seenByPhone = (await phone.store.readWithRoot("carol")).backup;
  await phone.store.publish("carol", { ...seenByPhone.snapshot, currentBodyweightKg: 73 }, seenByPhone);
  await assert.rejects(site.store.publish("carol", { ...seenBySite.snapshot, currentBodyweightKg: 74 }, seenBySite), CloudChangedError);
  const big = { ...seenBySite.snapshot, records: Array.from({ length: 500 }, (_, i) => record(i + 1)) };
  await assert.rejects(site.store.publish("carol", big, seenBySite), CloudChangedError);
  const root = (await getDoc(doc(site.db, "users", "carol"))).data()!;
  assert.deepEqual(root.pending_backups, [], "the refused preparation is retired at once");
  assert.equal(root.retired_backups.length, 1);
});

test("an account that requires a newer app is neither read nor written", async () => {
  const { db, store } = client("dave");
  await store.publish("dave", data(2), (await store.readWithRoot("dave")).backup);
  const backup = (await store.readWithRoot("dave")).backup;
  await setDoc(doc(db, "users", "dave"), { min_app_version: 10400 }, { merge: true });
  await assert.rejects(store.readWithRoot("dave"), AppUpdateRequiredError);
  await assert.rejects(store.readRoot("dave"), AppUpdateRequiredError);
  await assert.rejects(store.publish("dave", { ...backup.snapshot, currentBodyweightKg: 1 }, backup));
});

test("a backup written by the phone (Kotlin floats, rows without id) is read and verified", async () => {
  const { db, store } = client("erin");
  const snapshot = data(3, { currentBodyweightKg: null, favoriteRecordIds: [] });
  await setDoc(doc(db, "users", "erin"), { active_backup: "android", last_sync: 10 });
  const backup = doc(db, "users", "erin", "backups", "android");
  for (const e of snapshot.exercises) await setDoc(doc(backup, "exercises", String(e.id)), { ...e, bodyweightKg: Math.fround(e.bodyweightKg) });
  for (const r of snapshot.records) {
    const { id: _id, ...fields } = recordCloudFields(r);
    await setDoc(doc(backup, "records", String(r.id)), fields);
  }
  for (const g of snapshot.goals) await setDoc(doc(backup, "goals", g.id), g);
  // Without the marker of the (empty) historical collections, the copies differ: a choice is required, as on the phone.
  await setDoc(backup, { fingerprint_v2: await fingerprint(snapshot), app_version: 10300 });
  assert.equal((await store.readWithRoot("erin")).backup.requiresLegacyReview, true);

  const emptyLegacy = await fingerprint({ exercises: [], records: [], goals: [], currentBodyweightKg: null, favoriteRecordIds: null });
  await setDoc(backup, { fingerprint_v2: await fingerprint(snapshot), legacy_fingerprint_v2: emptyLegacy, app_version: 10300 });
  const read = (await store.readWithRoot("erin")).backup;
  assert.equal(read.requiresLegacyReview, false);
  // The phone's binary32 values come back as such (72.35f is 72.3499984741211): same fingerprint, same display.
  assert.deepEqual(read.snapshot, { ...snapshot, favoriteRecordIds: null, exercises: snapshot.exercises.map(e => ({ ...e, bodyweightKg: Math.fround(e.bodyweightKg) })) });
  assert.equal(await fingerprint(read.snapshot), await fingerprint(snapshot));

  await setDoc(backup, { fingerprint_v2: "v2:0000", legacy_fingerprint_v2: emptyLegacy });
  await assert.rejects(store.readWithRoot("erin"), /incomplète/);
});

test("nobody else can read or write the account", async () => {
  const { store } = client("frank");
  await store.publish("frank", data(1), (await store.readWithRoot("frank")).backup);
  const intruder = client("mallory");
  await assert.rejects(intruder.store.readWithRoot("frank"), /permission|PERMISSION/i);
  await assert.rejects(intruder.store.publish("frank", data(1), (await store.readWithRoot("frank")).backup), /permission|PERMISSION/i);
});
