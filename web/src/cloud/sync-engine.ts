// Synchronization of the browser's data with the cloud backup: the orchestration of GymViewModel.kt (triggerSync,
// mergeWithCloud, restoreFromCloud, rememberCloudSync), with the same decisions and the same safety rules:
//  - nothing is ever overwritten silently: different data on both sides is merged row by row, or the user chooses;
//  - the local data is replaced only after a copy is kept (before_restore), and only if it did not change meanwhile;
//  - the cloud is replaced at the user's request only after a copy of it is kept in this browser;
//  - a publication is refused if anyone published since the read (revision check in a transaction).
// Firestore, IndexedDB and the screen are injected, so the whole flow runs in the unit tests with fakes.
import type { Snapshot } from "../domain/model.ts";
import { isEmptySnapshot } from "../domain/model.ts";
import { fingerprint, validate } from "../domain/snapshot.ts";
import { cloudFavoritesToAdopt, decideSync, restoredFavoriteIds, withFavorites, AppUpdateRequiredError, type CloudBackup } from "../domain/sync.ts";
import { mergeSnapshots } from "../domain/merge.ts";
import { dataSummary, SYNC_SOURCES, type DataSummary } from "../domain/copies.ts";
import { CloudChangedError, type CloudRootRevision, type CloudStore } from "./types.ts";

/** Sync status (SyncStatus in AppState.kt). Labels come from syncLabel, never stored as state. */
export type SyncStatus =
  | { kind: "notChecked" } | { kind: "disabled" } | { kind: "signingIn" } | { kind: "syncing" } | { kind: "restoring" }
  | { kind: "upToDate" } | { kind: "slowConnection" } | { kind: "cloudEmpty" } | { kind: "merged" } | { kind: "mergePending" }
  | { kind: "offline" } | { kind: "updateRequired" }
  | { kind: "choiceRequired"; legacyBackup: boolean }
  | { kind: "error"; step: "signIn" | "signOut" | "sync" | "restore"; detail: string };

const STEP_LABELS = { signIn: "Erreur de connexion", signOut: "Erreur à la déconnexion", sync: "Erreur de synchronisation", restore: "Erreur de récupération" };

export function syncLabel(s: SyncStatus): string {
  switch (s.kind) {
    case "notChecked": return "Non vérifiée";
    case "disabled": return "Désactivée";
    case "signingIn": return "Identification…";
    case "syncing": return "Synchronisation…";
    case "restoring": return "Récupération…";
    case "upToDate": return "À jour";
    case "slowConnection": return "Connexion lente : données locales conservées";
    case "cloudEmpty": return "Cloud vide : données locales conservées";
    case "merged": return "Modifications des deux appareils fusionnées";
    case "mergePending": return "Fusion en attente : le cloud a encore changé";
    case "offline": return "Hors ligne : synchronisation au retour du réseau";
    case "updateRequired": return "Compte utilisé avec une version plus récente de Track";
    case "choiceRequired": return s.legacyBackup ? "Ancienne sauvegarde différente : choix requis" : "Données différentes : choix requis";
    case "error": return s.detail ? `${STEP_LABELS[s.step]}. ${s.detail}` : STEP_LABELS[s.step];
  }
}
export const isUpToDate = (s: SyncStatus) => s.kind === "upToDate" || s.kind === "merged";

/** What the sync needs from the rest of the site. */
export interface LocalData {
  /** Current data of the browser. */
  current(): Snapshot;
  /**
   * Runs `work` with no other change to the data in between (dataMutex on the phone). `work` returns the snapshot
   * that replaces the data (a copy of the previous one is kept, labelled `source`), or null to leave it as it is.
   * `requested`: the replacement is the user's choice, not a sync's.
   */
  exclusive(work: (current: Snapshot) => Promise<{ next: Snapshot; source: string; requested?: boolean } | null>): Promise<boolean>;
}

/** Small per-account values (SharedPreferences on the phone) and the last synchronized snapshot (sync base). */
export interface SyncMemory {
  get(uid: string): { baseline: string | null; fingerprint: string | null; lastBackup: number | null };
  set(uid: string, values: { baseline: string; fingerprint: string; lastBackup: number }): void;
  readBase(uid: string): Promise<Snapshot | null>;
  writeBase(uid: string, base: Snapshot): Promise<void>;
  /** Keeps a copy of the cloud backup the user chose to replace; rejects when it cannot be kept. */
  keepReplacedCloud(uid: string, cloud: Snapshot, fingerprint: string): Promise<void>;
  readCache(uid: string): Promise<{ root: CloudRootRevision; backup: CloudBackup; fingerprint: string } | null>;
  writeCache(uid: string, value: { root: CloudRootRevision; backup: CloudBackup; fingerprint: string } | null): Promise<void>;
}

/** `cloud`: what the cloud contains, to compare both versions before choosing. */
export interface SyncConflict { revision: string; message: string | null; cloud: DataSummary }

export class TimeoutError extends Error { constructor() { super("Connexion trop lente."); } }
const withTimeout = <T>(work: Promise<T>, ms: number) => {
  let timer: ReturnType<typeof setTimeout>;
  return Promise.race([work, new Promise<never>((_, reject) => { timer = setTimeout(() => reject(new TimeoutError()), ms); })])
    .finally(() => clearTimeout(timer));
};

const DEFAULT_MESSAGE = "Ce navigateur et le cloud contiennent des données différentes. Choisis la version à conserver.";

export class SyncEngine {
  status: SyncStatus = { kind: "notChecked" };
  conflict: SyncConflict | null = null;
  private listeners = new Set<() => void>();
  private queue: Promise<unknown> = Promise.resolve();
  private autoTimer: ReturnType<typeof setTimeout> | undefined;
  private disposed = false;

  readonly uid: string;
  private readonly store: CloudStore;
  private readonly local: LocalData;
  private readonly memory: SyncMemory;
  private readonly options: { autoDelayMs?: number; online?: () => boolean; reclaim?: boolean };

  constructor(uid: string, store: CloudStore, local: LocalData, memory: SyncMemory,
    options: { autoDelayMs?: number; online?: () => boolean; reclaim?: boolean } = {}) {
    this.uid = uid; this.store = store; this.local = local; this.memory = memory; this.options = options;
  }

  onChange(listener: () => void) { this.listeners.add(listener); return () => { this.listeners.delete(listener); }; }
  private emit() { this.listeners.forEach(l => l()); }
  private setStatus(status: SyncStatus) { this.status = status; this.emit(); }

  lastBackup() { return this.memory.get(this.uid).lastBackup; }

  /** Stops every pending and future sync (sign-out, account change). */
  dispose() { this.disposed = true; clearTimeout(this.autoTimer); this.listeners.clear(); }

  /** A sync shortly after a change (maybeAutoSync): several quick changes make one publication. */
  scheduleAutoSync() {
    if (this.disposed) return;
    clearTimeout(this.autoTimer);
    this.autoTimer = setTimeout(() => { void this.triggerSync(); }, this.options.autoDelayMs ?? 3000);
  }

  dismissConflict() { this.conflict = null; this.emit(); }

  /**
   * Syncs are serialized (syncMutex): a second request waits for the first. Across the tabs of this browser too (the
   * installed app next to a tab): two tabs publishing at once would make one of them start over for nothing.
   */
  private serialize<T>(work: () => Promise<T>): Promise<T> {
    const locks = typeof navigator === "undefined" ? undefined : (navigator as Navigator & { locks?: LockManager }).locks;
    const run = this.queue.then(() => locks ? locks.request(`track-sync-${this.uid}`, work) as Promise<T> : work());
    this.queue = run.catch(() => {});
    return run;
  }

  private fail(step: "sync" | "restore", error: unknown) {
    if (this.disposed) return;
    if (error instanceof TimeoutError) return this.setStatus({ kind: "slowConnection" });
    if (error instanceof AppUpdateRequiredError) return this.setStatus({ kind: "updateRequired" });
    if (this.options.online && !this.options.online()) return this.setStatus({ kind: "offline" });
    const detail = error instanceof Error ? error.message : String(error);
    const denied = /permission/i.test(detail) ? "Accès refusé : reconnecte-toi avec le compte Google de l'app." : detail;
    this.setStatus({ kind: "error", step, detail: denied });
  }

  /** Reads the cloud; if the root did not move since the last sync, the cached copy avoids rereading every row. */
  private async readCloud(): Promise<CloudBackup> {
    const cached = await this.memory.readCache(this.uid).catch(() => null);
    if (cached) {
      const root = await this.store.readRoot(this.uid);
      if (root.activeBackupId === cached.root.activeBackupId && root.lastSync === cached.root.lastSync
        && await fingerprint(cached.backup.snapshot).catch(() => null) === cached.fingerprint) return cached.backup;
    }
    const { root, backup } = await this.store.readWithRoot(this.uid);
    await this.memory.writeCache(this.uid, { root, backup, fingerprint: await fingerprint(backup.snapshot) }).catch(() => {});
    return backup;
  }

  /** [synced] is the state common to this browser and the cloud: the base of the next merge. */
  private async rememberCloudSync(revision: string, synced: Snapshot) {
    const fp = await fingerprint(synced);
    try { await this.memory.writeBase(this.uid, synced); } catch { /* without a base: no merge, a choice is asked */ }
    this.memory.set(this.uid, { baseline: revision, fingerprint: fp, lastBackup: Date.now() });
    this.conflict = null;
    this.setStatus({ kind: "upToDate" });
  }

  /** Publishes, sends the result to the cache, then cleans old backups in the background. */
  private async publish(data: Snapshot, remote: CloudBackup) {
    let published;
    try {
      published = await withTimeout(this.store.publish(this.uid, data, remote), 60_000);
    } catch (error) {
      await this.memory.writeCache(this.uid, null).catch(() => {});
      throw error;
    }
    await this.memory.writeCache(this.uid, {
      root: published.root,
      backup: { ...remote, snapshot: data, revision: published.revision, requiresLegacyReview: false, activeBackupId: published.root.activeBackupId },
      fingerprint: await fingerprint(data),
    }).catch(() => {});
    // Reclamation must never turn a confirmed upload into a failure.
    if (this.options.reclaim !== false) void withTimeout(this.store.reclaimRetiredBackups(this.uid), 15_000).catch(() => {});
    return published;
  }

  /** One synchronization (triggerSync). overwriteRevision: the user chose this browser's data for that revision. */
  triggerSync(overwriteRevision: string | null = null): Promise<void> {
    // Said at once, not when the turn comes (a sync of another tab may hold the lock): "Synchroniser maintenant"
    // showed "À jour" for a moment after the tap, as if nothing had happened.
    if (!this.disposed) this.setStatus({ kind: "syncing" });
    return this.serialize(async () => {
      if (this.disposed) return;
      this.setStatus({ kind: "syncing" });
      // Another device (or tab) publishing between the read and the upload: read again and decide again, which merges
      // both sides' changes. A few times at most; past that the user is asked to retry.
      for (let attempt = 1; ; attempt++) {
        try {
          return await this.syncOnce(overwriteRevision);
        } catch (error) {
          if (error instanceof CloudChangedError && attempt < 3 && !this.disposed) continue;
          this.fail("sync", error);
          return;
        }
      }
    });
  }

  /** One read of the cloud and the decision that follows; a CloudChangedError means "start again". */
  private async syncOnce(overwriteRevision: string | null) {
    const remote = await withTimeout(this.readCloud(), 15_000);
    const { baseline, fingerprint: previousFingerprint } = this.memory.get(this.uid);
    // Favorites set on another device while this browser never synced its own: taken before deciding.
    const adopted = cloudFavoritesToAdopt(this.local.current(), remote.snapshot, previousFingerprint);
    if (adopted.size) {
      await this.local.exclusive(async current => ({ next: withFavorites(current, [...current.favoriteRecordIds ?? [], ...adopted]), source: SYNC_SOURCES.favorites }));
    }
    const local = this.local.current();
    switch (await decideSync(local, remote, baseline, previousFingerprint, overwriteRevision)) {
      case "UP_TO_DATE": return await this.rememberCloudSync(remote.revision, local);
      case "DOWNLOAD": return await this.download(remote, await fingerprint(local));
      case "UPLOAD": {
        // The user's choice: the cloud backup is first copied in this browser. Without the copy, nothing is sent.
        if (overwriteRevision != null && !isEmptySnapshot(remote.snapshot)) {
          await this.memory.keepReplacedCloud(this.uid, remote.snapshot, await fingerprint(remote.snapshot));
        }
        const published = await this.publish(local, remote);
        if (!this.disposed) await this.rememberCloudSync(published.revision, local);
        return;
      }
      case "CONFLICT": {
        // Changes on both sides: row by row merge when possible (#15).
        let message: string | null = null;
        if (!remote.requiresLegacyReview && overwriteRevision == null) {
          const outcome = await this.mergeWithCloud(local, remote, previousFingerprint);
          if (outcome === true) return;
          message = outcome;
        }
        if (remote.requiresLegacyReview) {
          const s = remote.snapshot;
          message = `Les sauvegardes de l'ancienne et de la nouvelle version sont différentes. L'ancienne sauvegarde contient ${s.exercises.length} exercices, ${s.records.length} séries et ${s.goals.length} objectifs. Choisis la version à conserver et utilise la version récente sur tes appareils. Les données remplacées restent sauvegardées.`;
        } else if (remote.snapshot.currentBodyweightKg != null && remote.snapshot.currentBodyweightKg !== local.currentBodyweightKg) {
          message = `Poids du corps différents : navigateur ${local.currentBodyweightKg ?? 0} kg, cloud ${remote.snapshot.currentBodyweightKg} kg. Choisis la version à conserver pour tes données et ton profil.`;
        }
        this.conflict = { revision: remote.revision, message: message ?? DEFAULT_MESSAGE, cloud: dataSummary(remote.snapshot) };
        this.setStatus({ kind: "choiceRequired", legacyBackup: remote.requiresLegacyReview });
      }
    }
  }

  /**
   * Merges both sides' changes since the last sync. Returns true when done (or retried), or the reason the merge is
   * impossible (no reliable base, same row changed on both sides): the user then chooses.
   */
  private async mergeWithCloud(local: Snapshot, remote: CloudBackup, previousFingerprint: string | null): Promise<true | string | null> {
    if (previousFingerprint == null) return null;
    const base = await this.memory.readBase(this.uid).catch(() => null);
    if (!base || await fingerprint(base) !== previousFingerprint) return null;
    const result = mergeSnapshots(base, local, remote.snapshot);
    if (result.kind === "conflict") return `${result.reason} Choisis la version à conserver : l'autre reste sauvegardée.`;
    const localFingerprint = await fingerprint(local);
    const applied = await this.local.exclusive(async current =>
      // A set saved during the merge: start again rather than overwrite it.
      await fingerprint(current) !== localFingerprint ? null : { next: result.snapshot, source: SYNC_SOURCES.merge });
    if (!applied) { this.scheduleAutoSync(); return true; }
    const merged = this.local.current();
    let published;
    try {
      published = await this.publish(merged, remote);
    } catch (error) {
      if (!(error instanceof CloudChangedError)) throw error;
      // Another device published meanwhile: the next sync merges again.
      this.scheduleAutoSync();
      this.setStatus({ kind: "mergePending" });
      return true;
    }
    if (this.disposed) return true;
    await this.rememberCloudSync(published.revision, merged);
    this.setStatus({ kind: "merged" });
    return true;
  }

  /** "Replace this browser with the cloud" (restoreFromCloud). */
  restoreFromCloud(): Promise<void> {
    return this.serialize(async () => {
      if (this.disposed) return;
      this.setStatus({ kind: "restoring" });
      try {
        const localFingerprint = await fingerprint(this.local.current());
        await this.download(await withTimeout(this.readCloud(), 15_000), localFingerprint, true);
      } catch (error) {
        this.fail("restore", error);
      }
    });
  }

  /** "Replace the cloud with this browser": the user's choice, bound to the revision they saw. */
  keepLocal(revision: string) { this.dismissConflict(); return this.triggerSync(revision); }

  private async download(remote: CloudBackup, expectedFingerprint: string, requested = false) {
    validate(remote.snapshot);
    const { fingerprint: previousFingerprint } = this.memory.get(this.uid);
    let retry = false, empty = false;
    await this.local.exclusive(async current => {
      // A set saved during the download: decide again rather than overwrite it.
      if (await fingerprint(current) !== expectedFingerprint) { retry = true; return null; }
      // A missing legacy backup is not evidence of an intentional deletion.
      if (isEmptySnapshot(remote.snapshot) && remote.revision.startsWith("legacy:") && !isEmptySnapshot(current)) { empty = true; return null; }
      // Favorites reference set ids: only those whose set is still the same are kept.
      const favorites = restoredFavoriteIds(current.records, remote.snapshot, current.favoriteRecordIds ?? [], previousFingerprint);
      return { next: { ...withFavorites(remote.snapshot, favorites), currentBodyweightKg: remote.snapshot.currentBodyweightKg ?? current.currentBodyweightKg }, source: SYNC_SOURCES.cloud, requested };
    });
    if (retry) { this.scheduleAutoSync(); return; }
    if (empty) { this.setStatus({ kind: "cloudEmpty" }); return; }
    if (!this.disposed) await this.rememberCloudSync(remote.revision, this.local.current());
  }
}
