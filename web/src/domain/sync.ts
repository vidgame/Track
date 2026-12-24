// Synchronization rules of the phone, without any Firestore code, so that they can be tested on their own:
//   - CloudCompatibility.kt: CloudBackup, cloudRevision, selectCloudBackup;
//   - SyncDecision.kt: decideSync;
//   - CloudBackupDelta.kt: cloudFields, cloudRowChanges, canUpdateBackupInPlace;
//   - CloudProfileBackup.kt: profileBackupFields, minimum app version;
//   - SyncSupport.kt: favorites kept, restored or adopted around a sync;
//   - CloudBackupStore.kt: preparation identifiers, abandoned preparations, reclaimable backups.
// Same names as in Kotlin: when a rule changes in the app, the matching function here is easy to find.
import type { Exercise, Goal, Snapshot, WorkoutRecord } from "./model.ts";
import { isEmptySnapshot } from "./model.ts";
import { existingFavorites, fingerprint, hasEffort, legacyFingerprint, matchesStoredFingerprint, withoutEffort, withoutFavorites, withoutProfile } from "./snapshot.ts";

// ---------- app version (CloudProfileBackup.kt) ----------

/** Field of the root document: minimum versionCode of the app able to sync the account. */
export const MIN_APP_VERSION_FIELD = "min_app_version";
/** Field of the backup metadata: versionCode of the app that wrote it (compared by the rules). */
export const APP_VERSION_FIELD = "app_version";
/** First version that keeps the RIR / RPE of the pro mode (1.3: 1 × 10000 + 3 × 100). */
export const PRO_MODE_MIN_APP_VERSION = 10_300;
/**
 * Data format this site reads and writes, as an Android versionCode: the 1.3 format (RIR / RPE, favorites, profile).
 * Raise it only after porting what a newer app version added to the backup; never above what the site understands.
 */
export const WEB_DATA_VERSION = 10_300;

export const requiredAppVersion = (s: Snapshot): number => hasEffort(s) ? PRO_MODE_MIN_APP_VERSION : 0;

/** Field to merge into the root document to raise the minimum version. Never lowered, never needlessly raised. */
export function minAppVersionUpdate(s: Snapshot, stored: number | null | undefined): Record<string, number> {
  const required = requiredAppVersion(s);
  return required > (stored ?? 0) ? { [MIN_APP_VERSION_FIELD]: required } : {};
}

export class AppUpdateRequiredError extends Error {
  constructor() {
    super("Ce compte utilise des fonctions d'une version plus récente de Track. Le site ne peut pas encore les synchroniser : utilise l'app à jour en attendant.");
  }
}

export function checkAppVersion(required: number | null | undefined, current = WEB_DATA_VERSION) {
  if ((required ?? 0) > current) throw new AppUpdateRequiredError();
}

// ---------- backup and revision (CloudCompatibility.kt) ----------

export interface CloudBackup {
  snapshot: Snapshot;
  revision: string;
  legacyFingerprint: string;
  /** The historical collections changed after the versioned backup: the user must choose. */
  requiresLegacyReview: boolean;
  legacyFingerprintV2: string;
  activeBackupId: string | null;
}

export const cloudBackup = (snapshot: Snapshot, revision: string, over: Partial<CloudBackup> = {}): CloudBackup =>
  ({ snapshot, revision, legacyFingerprint: "", requiresLegacyReview: false, legacyFingerprintV2: "", activeBackupId: null, ...over });

export const cloudRevision = (active: string | null, lastSync: number | null, legacyFingerprint: string) =>
  `${active == null ? "legacy" : `snapshot:${active}`}:${lastSync ?? 0}:${legacyFingerprint}`;

export async function selectCloudBackup(
  versioned: Snapshot | null, legacy: Snapshot, active: string | null, lastSync: number | null, savedLegacyFingerprint: string | null,
): Promise<CloudBackup> {
  const legacyV2 = await fingerprint(legacy);
  const legacyV1 = await legacyFingerprint(legacy);
  const legacyChanged = versioned != null && (savedLegacyFingerprint != null
    ? !await matchesStoredFingerprint(legacy, savedLegacyFingerprint)
    // Backups made before this marker existed cannot prove the legacy data is unchanged: ask when the copies differ.
    : await fingerprint(withoutFavorites(versioned)) !== legacyV2);
  return {
    snapshot: legacyChanged || versioned == null ? legacy : versioned,
    // Historical revision format, kept stable for already installed clients.
    revision: cloudRevision(active, lastSync, legacyV1),
    legacyFingerprint: legacyV1,
    requiresLegacyReview: legacyChanged,
    legacyFingerprintV2: legacyV2,
    activeBackupId: active,
  };
}

// ---------- decision (SyncDecision.kt) ----------

export type SyncDecision = "UP_TO_DATE" | "UPLOAD" | "DOWNLOAD" | "CONFLICT";

export async function decideSync(
  local: Snapshot, remote: CloudBackup, baseline: string | null, previousFingerprint: string | null, overwriteRevision: string | null = null,
): Promise<SyncDecision> {
  const fp = await fingerprint(local);
  const remoteFp = await fingerprint(remote.snapshot);
  if (remote.requiresLegacyReview && baseline !== remote.revision && overwriteRevision !== remote.revision) return "CONFLICT";
  if (fp === remoteFp) return "UP_TO_DATE";
  // Upgrade an old backup without losing a locally entered profile weight.
  if (remote.snapshot.currentBodyweightKg == null && local.currentBodyweightKg != null && await fingerprint(withoutProfile(local)) === remoteFp) return "UPLOAD";
  // Upgrade an old backup (no favorites field) without losing local favorites.
  if (remote.snapshot.favoriteRecordIds == null && (local.favoriteRecordIds?.length ?? 0) > 0) {
    const bare = remote.snapshot.currentBodyweightKg == null ? withoutProfile(withoutFavorites(local)) : withoutFavorites(local);
    if (await fingerprint(bare) === remoteFp) return "UPLOAD";
  }
  if (isEmptySnapshot(local) && baseline == null) return "DOWNLOAD";
  if (overwriteRevision === remote.revision) return "UPLOAD";
  if (isEmptySnapshot(remote.snapshot) && baseline == null) return "UPLOAD";
  if (baseline === remote.revision) return "UPLOAD";
  if (previousFingerprint === fp) return "DOWNLOAD";
  // Before profile backups existed, the baseline covered only workouts: such a download keeps the local profile.
  if (remote.snapshot.currentBodyweightKg == null && previousFingerprint === await fingerprint(withoutProfile(local))) return "DOWNLOAD";
  // A baseline made before favorites were synchronized only covered the workouts: the download merges them.
  if (previousFingerprint != null && !favoritesWereSynced(previousFingerprint)) {
    if (previousFingerprint === await fingerprint(withoutFavorites(local))) return "DOWNLOAD";
    if (remote.snapshot.currentBodyweightKg == null && previousFingerprint === await fingerprint(withoutProfile(withoutFavorites(local)))) return "DOWNLOAD";
  }
  return "CONFLICT";
}

// ---------- rows written to Firestore (WorkoutSnapshot.kt cloudFields, CloudBackupDelta.kt) ----------

export type CloudFields = Record<string, string | number | boolean | null>;

/**
 * Weights are binary32 on the phone (Kotlin Float), written to Firestore as the matching double. The same value is
 * written here, so a row published by the site is byte for byte the row the phone would publish.
 */
const f32 = Math.fround;

export const exerciseCloudFields = (e: Exercise): CloudFields =>
  ({ id: e.id, name: e.name, category: e.category, isBodyweight: e.isBodyweight, bodyweightKg: f32(e.bodyweightKg) });
export const recordCloudFields = (r: WorkoutRecord): CloudFields => ({
  id: r.id, exerciseId: r.exerciseId, date: r.date, weight: f32(r.weight), reps: r.reps, bodyweightKg: f32(r.bodyweightKg),
  note: r.note, rir: r.rir, rpe: r.rpe == null ? null : f32(r.rpe),
});
export const goalCloudFields = (g: Goal): CloudFields => ({
  id: g.id, name: g.name, targetWeight: f32(g.targetWeight), targetReps: g.targetReps, isCompleted: g.isCompleted,
  linkedExerciseId: g.linkedExerciseId, autoValidate: g.autoValidate, exactMatch: g.exactMatch,
});

export const CLOUD_COLLECTIONS = ["exercises", "records", "goals"] as const;
export type CloudCollection = typeof CLOUD_COLLECTIONS[number];

/** Every row of a snapshot, by collection, with its document id. */
export function cloudRows(s: Snapshot): Record<CloudCollection, Map<string, CloudFields>> {
  return {
    exercises: new Map(s.exercises.map(e => [String(e.id), exerciseCloudFields(e)])),
    records: new Map(s.records.map(r => [String(r.id), recordCloudFields(r)])),
    goals: new Map(s.goals.map(g => [g.id, goalCloudFields(g)])),
  };
}

/** A null payload deletes a row. */
export interface CloudRowChange { collection: CloudCollection; id: string; fields: CloudFields | null }

const sameFields = (a: CloudFields, b: CloudFields) => {
  const keys = Object.keys(a);
  return keys.length === Object.keys(b).length && keys.every(k => Object.is(a[k], b[k]) || a[k] === b[k]);
};

export function cloudRowChanges(before: Snapshot, after: Snapshot): CloudRowChange[] {
  const out: CloudRowChange[] = [];
  const old = cloudRows(before), next = cloudRows(after);
  for (const collection of CLOUD_COLLECTIONS) {
    for (const [id, fields] of next[collection]) {
      const previous = old[collection].get(id);
      if (!previous || !sameFields(previous, fields)) out.push({ collection, id, fields });
    }
    for (const id of old[collection].keys()) if (!next[collection].has(id)) out.push({ collection, id, fields: null });
  }
  return out;
}

const utf8Length = (text: string) => new TextEncoder().encode(text).length;

/** Leaves room for the root and metadata writes and for Firestore's request and index overhead. */
export function canUpdateBackupInPlace(remote: CloudBackup, changes: CloudRowChange[]): boolean {
  if (remote.activeBackupId == null || remote.requiresLegacyReview || changes.length > 400) return false;
  let size = 0;
  for (const change of changes) {
    size += 256 + utf8Length(change.id);
    for (const [key, value] of Object.entries(change.fields ?? {})) {
      size += utf8Length(key) + (value == null ? 1 : utf8Length(String(value)));
    }
  }
  return size <= 4 * 1024 * 1024;
}

// ---------- profile next to the backup (CloudProfileBackup.kt) ----------

export const FAVORITES_FIELD = "favorite_record_ids";

/** Optional metadata. Absence means an older backup, never a request to clear the profile. */
export async function profileBackupFields(s: Snapshot): Promise<Record<string, unknown>> {
  const out: Record<string, unknown> = {};
  if (s.currentBodyweightKg != null) {
    out.currentBodyweightKg = f32(s.currentBodyweightKg);
    out.fingerprint_v3 = await fingerprint(withoutFavorites(withoutEffort(s)));
  }
  // Always published (even empty) so that removing the last favorite is synchronized too.
  const favorites = [...(s.favoriteRecordIds ?? [])].sort((a, b) => a - b);
  out[FAVORITES_FIELD] = favorites;
  if (favorites.length) out.fingerprint_v4 = await fingerprint(withoutEffort(s));
  // RIR / RPE: a separate fingerprint, older versions check the previous ones without knowing it.
  if (hasEffort(s)) out.fingerprint_v5 = await fingerprint(s);
  return out;
}

/** Metadata of a published backup (CloudBackupStore.metadata). */
export async function backupMetadata(s: Snapshot, expected: CloudBackup, updatedAt: number): Promise<Record<string, unknown>> {
  return {
    fingerprint: await legacyFingerprint(s),
    fingerprint_v2: await fingerprint(withoutProfile(withoutFavorites(withoutEffort(s)))),
    created_at: updatedAt,
    legacy_fingerprint: expected.legacyFingerprint,
    legacy_fingerprint_v2: expected.legacyFingerprintV2,
    [APP_VERSION_FIELD]: WEB_DATA_VERSION,
    ...await profileBackupFields(s),
  };
}

// ---------- favorites around a sync (SyncSupport.kt) ----------

/** Favorites whose set still exists with the same id, exercise and date: never moved to an unrelated set. */
export function preservedFavoriteIds(localRecords: WorkoutRecord[], remoteRecords: WorkoutRecord[], favorites: Iterable<number>): Set<number> {
  const local = new Map(localRecords.map(r => [r.id, r]));
  const remote = new Map(remoteRecords.map(r => [r.id, r]));
  const out = new Set<number>();
  for (const id of favorites) {
    const before = local.get(id), after = remote.get(id);
    if (before && after && before.exerciseId === after.exerciseId && before.date === after.date) out.add(id);
  }
  return out;
}

/**
 * True when the last sync already covered the favorites. v5 (RIR / RPE) came after v4 and covers them too: without it,
 * a removed favorite came back as soon as one set had a RIR or a RPE.
 */
export const favoritesWereSynced = (previousFingerprint: string | null) => /^v[45]:/.test(previousFingerprint ?? "");

/** Favorites after a download: the cloud wins once this device has synchronized its own favorites. */
export function restoredFavoriteIds(localRecords: WorkoutRecord[], remote: Snapshot, localFavorites: Iterable<number>, previousFingerprint: string | null): Set<number> {
  const preserved = preservedFavoriteIds(localRecords, remote.records, localFavorites);
  if (remote.favoriteRecordIds == null) return preserved;
  const cloud = new Set(remote.favoriteRecordIds);
  if (favoritesWereSynced(previousFingerprint)) return cloud;
  return new Set([...cloud, ...preserved]);
}

/** Cloud favorites to take before a sync, while this device never synchronized its favorites. */
export function cloudFavoritesToAdopt(local: Snapshot, remote: Snapshot, previousFingerprint: string | null): Set<number> {
  if (favoritesWereSynced(previousFingerprint)) return new Set();
  const mine = new Set(local.favoriteRecordIds ?? []);
  return new Set([...preservedFavoriteIds(local.records, remote.records, remote.favoriteRecordIds ?? [])].filter(id => !mine.has(id)));
}

export const withFavorites = (s: Snapshot, ids: Iterable<number>): Snapshot => ({ ...s, favoriteRecordIds: existingFavorites(s, ids) });

// ---------- preparations and old backups (CloudBackupStore.kt) ----------

/** The creation time as a prefix tells, without another read, that a preparation was abandoned. Under 64 characters. */
export const newPreparationId = (now = Date.now()) => `${now}-${crypto.randomUUID()}`;

/** Creation time of a preparation, or null for an id of an older version (bare UUID). */
export function preparationStartedAt(id: string): number | null {
  const dash = id.indexOf("-");
  const prefix = dash < 0 ? "" : id.slice(0, dash);
  return prefix.length === 13 && /^\d+$/.test(prefix) ? Number(prefix) : null;
}

/** A publication lasts at most a minute: after an hour, the preparation is abandoned. */
export const ABANDONED_PREPARATION_MS = 60 * 60 * 1000;

/** Abandoned for more than an hour and never activated. Ids without a date are never touched. */
export function abandonedPreparations(pending: unknown, activeBackup: string | null, now: number): string[] {
  return (Array.isArray(pending) ? pending : []).filter((id): id is string => typeof id === "string").filter(id => {
    const started = preparationStartedAt(id);
    return id !== activeBackup && started != null && now - started > ABANDONED_PREPARATION_MS;
  });
}

/** An old backup is erased only when it is retired and not the active one. */
export const canReclaimBackup = (id: string, activeBackup: string | null, retired: unknown) =>
  id.trim() !== "" && id !== activeBackup && Array.isArray(retired) && retired.includes(id);
