// What the synchronization needs from the cloud, without any Firebase code: the site's main bundle imports this file,
// Firebase itself is only downloaded on demand (session.ts).
import type { Snapshot } from "../domain/model.ts";
import type { CloudBackup } from "../domain/sync.ts";

/** Revision of the root document users/{uid}, readable in one read. */
export interface CloudRootRevision { activeBackupId: string | null; lastSync: number | null }
export interface PublishedBackup { revision: string; root: CloudRootRevision }

/** The cloud backup as the sync sees it (CloudStore in SyncDependencies.kt); a fake implements it in the tests. */
export interface CloudStore {
  readRoot(uid: string): Promise<CloudRootRevision>;
  readWithRoot(uid: string): Promise<{ root: CloudRootRevision; backup: CloudBackup }>;
  publish(uid: string, data: Snapshot, expected: CloudBackup): Promise<PublishedBackup>;
  reclaimRetiredBackups(uid: string): Promise<void>;
  /** Documents read since the store was created (cost of a sync). */
  documentReads(): number;
}

export class CloudChangedError extends Error {
  constructor() { super("La sauvegarde cloud a changé. Relance la synchronisation."); }
}

