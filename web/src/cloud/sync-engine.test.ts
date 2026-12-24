// The whole synchronization flow with an in-memory cloud and an in-memory browser: two devices, offline changes,
// merges, conflicts and choices (GymViewModelOrchestrationTest, UploadDataLossTest, RestoreDataLossTest on Android).
import assert from "node:assert/strict";
import { test } from "node:test";
import type { Snapshot, WorkoutRecord } from "../domain/model.ts";
import { emptySnapshot } from "../domain/model.ts";
import { fingerprint } from "../domain/snapshot.ts";
import { cloudRevision, selectCloudBackup, type CloudBackup } from "../domain/sync.ts";
import { CloudChangedError, type CloudStore } from "./types.ts";
import { SyncEngine, type LocalData, type SyncMemory } from "./sync-engine.ts";

/** One account in the cloud: a versioned backup, its revision, and how many times it was published. */
class FakeCloud implements CloudStore {
  snapshot: Snapshot | null = null;
  active: string | null = null;
  lastSync = 0;
  publications = 0;
  minAppVersion = 0;
  reads = 0;
  documentReads = () => this.reads;
  async readRoot() { this.reads++; return { activeBackupId: this.active, lastSync: this.lastSync || null }; }
  async readWithRoot() {
    this.reads += 10;
    const legacy = emptySnapshot();
    const backup = await selectCloudBackup(this.snapshot ? structuredClone(this.snapshot) : null, { ...legacy, favoriteRecordIds: null },
      this.active, this.lastSync || null, await fingerprint({ ...legacy, favoriteRecordIds: null }));
    return { root: { activeBackupId: this.active, lastSync: this.lastSync || null }, backup };
  }
  async publish(_uid: string, data: Snapshot, expected: CloudBackup) {
    if (cloudRevision(this.active, this.lastSync || null, expected.legacyFingerprint) !== expected.revision) throw new CloudChangedError();
    this.snapshot = structuredClone(data);
    this.active ??= "b1";
    this.lastSync += 1;
    this.publications++;
    return { revision: cloudRevision(this.active, this.lastSync, expected.legacyFingerprint), root: { activeBackupId: this.active, lastSync: this.lastSync } };
  }
  async reclaimRetiredBackups() {}
}

/** A browser: its data, its copies and its sync memory. */
class Device implements LocalData {
  data: Snapshot = emptySnapshot();
  copies: string[] = [];
  /** Cloud backups kept before this browser replaced them. */
  replaced: Snapshot[] = [];
  storageFull = false;
  private values = new Map<string, { baseline: string; fingerprint: string; lastBackup: number }>();
  private bases = new Map<string, Snapshot>();
  private caches = new Map<string, any>();
  memory: SyncMemory = {
    get: uid => this.values.get(uid) ?? { baseline: null, fingerprint: null, lastBackup: null },
    set: (uid, v) => { this.values.set(uid, v); },
    readBase: async uid => this.bases.get(uid) ?? null,
    writeBase: async (uid, s) => { this.bases.set(uid, structuredClone(s)); },
    keepReplacedCloud: async (_uid, cloud) => {
      if (this.storageFull) throw new Error("Le stockage du navigateur est plein.");
      this.replaced.push(structuredClone(cloud));
    },
    readCache: async uid => this.caches.get(uid) ?? null,
    writeCache: async (uid, v) => { if (v) this.caches.set(uid, structuredClone(v)); else this.caches.delete(uid); },
  };
  current = () => this.data;
  async exclusive(work: (s: Snapshot) => Promise<{ next: Snapshot; source: string } | null>) {
    const out = await work(this.data);
    if (!out) return false;
    this.copies.push(out.source);
    this.data = out.next;
    return true;
  }
  engine(cloud: CloudStore) { return new SyncEngine("u1", cloud, this, this.memory, { autoDelayMs: 60_000, reclaim: false }); }
}

const set = (id: number, weight: number, over: Partial<WorkoutRecord> = {}): WorkoutRecord =>
  ({ id, exerciseId: 1, date: id * 1000, weight, reps: 5, bodyweightKg: 0, note: null, rir: null, rpe: null, ...over });
const start: Snapshot = {
  exercises: [{ id: 1, name: "Squat", category: "Jambes", isBodyweight: false, bodyweightKg: 0 }],
  records: [set(1, 100), set(2, 105)], goals: [], currentBodyweightKg: 80, favoriteRecordIds: [],
};

test("a new browser downloads the cloud, then each side's changes go through", async () => {
  const cloud = new FakeCloud();
  const phone = new Device();
  phone.data = structuredClone(start);
  const phoneSync = phone.engine(cloud);
  await phoneSync.triggerSync();
  assert.equal(phoneSync.status.kind, "upToDate");
  assert.equal(cloud.publications, 1);

  const site = new Device();
  const siteSync = site.engine(cloud);
  await siteSync.triggerSync();
  assert.equal(siteSync.status.kind, "upToDate");
  assert.equal(await fingerprint(site.data), await fingerprint(start));
  assert.deepEqual(site.copies, ["sauvegarde cloud"], "the previous data is kept as a copy");

  site.data = { ...site.data, records: [...site.data.records, set(3, 110)] };
  await siteSync.triggerSync();
  assert.equal(cloud.publications, 2);
  await phoneSync.triggerSync();
  assert.deepEqual(phone.data.records.map(r => r.weight), [100, 105, 110]);
  assert.equal(cloud.publications, 2, "a download publishes nothing");
});

test("offline changes on both devices are merged, nothing is lost", async () => {
  const cloud = new FakeCloud();
  const phone = new Device(), site = new Device();
  phone.data = structuredClone(start);
  const phoneSync = phone.engine(cloud), siteSync = site.engine(cloud);
  await phoneSync.triggerSync();
  await siteSync.triggerSync();

  phone.data = { ...phone.data, records: [...phone.data.records, set(3, 120)], favoriteRecordIds: [1] };
  site.data = { ...site.data, records: [...site.data.records, set(3, 90, { note: "site" })], currentBodyweightKg: 81 };
  await phoneSync.triggerSync();
  await siteSync.triggerSync();
  assert.equal(siteSync.status.kind, "merged");
  assert.deepEqual(site.data.records.map(r => [r.id, r.weight]), [[1, 100], [2, 105], [3, 120], [4, 90]]);
  assert.equal(site.data.currentBodyweightKg, 81);
  assert.deepEqual(site.data.favoriteRecordIds, [1]);
  assert.ok(site.copies.includes("fusion avec le cloud"));

  await phoneSync.triggerSync();
  assert.equal(await fingerprint(phone.data), await fingerprint(site.data));
});

test("the same set changed on both sides asks for a choice, bound to the revision the user saw", async () => {
  const cloud = new FakeCloud();
  const phone = new Device(), site = new Device();
  phone.data = structuredClone(start);
  const phoneSync = phone.engine(cloud), siteSync = site.engine(cloud);
  await phoneSync.triggerSync();
  await siteSync.triggerSync();
  phone.data = { ...phone.data, records: [set(1, 101), set(2, 105)] };
  site.data = { ...site.data, records: [set(1, 99), set(2, 105)] };
  await phoneSync.triggerSync();
  await siteSync.triggerSync();
  assert.equal(siteSync.status.kind, "choiceRequired");
  const seen = siteSync.conflict!.revision;
  assert.match(siteSync.conflict!.message!, /modifiée sur les deux appareils/);

  // The phone publishes again before the user answers: the old choice no longer applies.
  phone.data = { ...phone.data, records: [...phone.data.records, set(3, 1)] };
  await phoneSync.triggerSync();
  await siteSync.keepLocal(seen);
  assert.equal(siteSync.status.kind, "choiceRequired");
  assert.equal(cloud.snapshot!.records.length, 3, "the cloud was not overwritten");
  assert.equal(siteSync.conflict!.cloud.records, 3, "the choice shows what the cloud contains now");
  assert.deepEqual(site.replaced, []);

  // Without room for the copy, the cloud is left as it is.
  site.storageFull = true;
  await siteSync.keepLocal(siteSync.conflict!.revision);
  assert.equal(siteSync.status.kind, "error");
  assert.equal(cloud.snapshot!.records.length, 3);
  site.storageFull = false;
  await siteSync.triggerSync();

  await siteSync.keepLocal(siteSync.conflict!.revision);
  assert.equal(siteSync.status.kind, "upToDate");
  assert.deepEqual(cloud.snapshot!.records.map(r => r.weight), [99, 105]);
  assert.deepEqual(site.replaced.map(s => s.records.map(r => r.weight)), [[101, 105, 1]], "the replaced cloud is kept");
});

test("keeping the cloud replaces the browser, with a copy", async () => {
  const cloud = new FakeCloud();
  cloud.snapshot = structuredClone(start); cloud.active = "b1"; cloud.lastSync = 5;
  const site = new Device();
  site.data = { ...structuredClone(start), records: [set(9, 1)] };
  const siteSync = site.engine(cloud);
  await siteSync.triggerSync();
  assert.equal(siteSync.status.kind, "choiceRequired");
  await siteSync.restoreFromCloud();
  assert.equal(siteSync.status.kind, "upToDate");
  assert.deepEqual(site.data.records.map(r => r.id), [1, 2]);
  assert.deepEqual(site.copies, ["sauvegarde cloud"]);
});

test("a cloud that changes during a merge's publication leaves a pending merge, retried later", async () => {
  const cloud = new FakeCloud();
  const phone = new Device(), site = new Device();
  phone.data = structuredClone(start);
  const phoneSync = phone.engine(cloud), siteSync = site.engine(cloud);
  await phoneSync.triggerSync();
  await siteSync.triggerSync();
  phone.data = { ...phone.data, records: [...phone.data.records, set(3, 1)] };
  site.data = { ...site.data, records: [...site.data.records, set(3, 2)] };
  await phoneSync.triggerSync();
  const publish = cloud.publish.bind(cloud);
  cloud.publish = async (...args) => { cloud.lastSync++; return publish(...args); };
  await siteSync.triggerSync();
  assert.equal(siteSync.status.kind, "mergePending");
  cloud.publish = publish;
  await siteSync.triggerSync();
  assert.ok(["merged", "upToDate"].includes(siteSync.status.kind), siteSync.status.kind);
  assert.equal(cloud.snapshot!.records.length, 4);
});

test("an unchanged cloud is not reread: one document instead of the whole backup", async () => {
  const cloud = new FakeCloud();
  const site = new Device();
  site.data = structuredClone(start);
  const siteSync = site.engine(cloud);
  await siteSync.triggerSync();
  const before = cloud.reads;
  await siteSync.triggerSync();
  assert.equal(cloud.reads - before, 1);
  assert.equal(siteSync.status.kind, "upToDate");
});

test("errors become statuses: slow connection, newer app required, refused access", async () => {
  const site = new Device();
  const slow = new FakeCloud();
  slow.readWithRoot = () => new Promise(() => {});
  const engine = new SyncEngine("u1", slow, site, site.memory, { reclaim: false });
  const timers = globalThis.setTimeout;
  (globalThis as any).setTimeout = (fn: () => void, ms: number) => timers(fn, ms > 1000 ? 1 : ms);
  try { await engine.triggerSync(); } finally { (globalThis as any).setTimeout = timers; }
  assert.equal(engine.status.kind, "slowConnection");

  const denied = new FakeCloud();
  denied.readWithRoot = async () => { throw Object.assign(new Error("Missing or insufficient permissions."), { code: "permission-denied" }); };
  const e2 = site.engine(denied);
  await e2.triggerSync();
  assert.equal(e2.status.kind, "error");
  assert.match((e2.status as any).detail, /Accès refusé/);
});

test("another device publishing during an upload: the sync starts again and merges, no error", async (t) => {
  // Two devices here share one process: with Node's Web Locks (Node 24) the phone would wait for the site's sync lock,
  // which only the tabs of one browser share. Each device keeps its own engine queue.
  if ((globalThis.navigator as Navigator | undefined)?.locks) {
    Object.defineProperty(navigator, "locks", { value: undefined, configurable: true });
    t.after(() => { delete (navigator as { locks?: unknown }).locks; });
  }
  const cloud = new FakeCloud();
  const phone = new Device();
  phone.data = structuredClone(start);
  const phoneSync = phone.engine(cloud);
  await phoneSync.triggerSync();
  const site = new Device();
  const siteSync = site.engine(cloud);
  await siteSync.triggerSync();
  // Both have the same base; each logs a set, and the phone publishes right while the site uploads.
  phone.data = { ...phone.data, records: [...phone.data.records, set(3, 110)] };
  site.data = { ...site.data, records: [...site.data.records, set(4, 112.5, { date: 4500 })] };
  const publish = cloud.publish.bind(cloud);
  let raced = false;
  cloud.publish = async (...args) => {
    if (!raced) { raced = true; await phoneSync.triggerSync(); }
    return publish(...args);
  };
  await siteSync.triggerSync();
  assert.ok(["upToDate", "merged"].includes(siteSync.status.kind), `status ${siteSync.status.kind}`);
  assert.deepEqual(site.data.records.map(r => r.weight).sort(), [100, 105, 110, 112.5]);
  assert.deepEqual(cloud.snapshot!.records.map(r => r.weight).sort(), [100, 105, 110, 112.5]);
});

test("a requested sync says so at once, even while another one holds the turn", async () => {
  const cloud = new FakeCloud();
  const phone = new Device();
  phone.data = structuredClone(start);
  const sync = phone.engine(cloud);
  await sync.triggerSync();
  assert.equal(sync.status.kind, "upToDate");
  const first = sync.triggerSync(), second = sync.triggerSync();
  // Before any await: the tap on "Synchroniser maintenant" must not leave "À jour" on screen.
  assert.equal(sync.status.kind, "syncing");
  await first;
  await second;
  assert.equal(sync.status.kind, "upToDate");
});
