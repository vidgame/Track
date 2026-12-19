// The cloud backup in Firestore, read and written exactly like the phone (CloudBackupStore.kt), with the Firestore
// "lite" SDK (no cache, no listener: the site, like the phone, always reads from the server).
//
// Layout, shared with Android and the PC app:
//   users/{uid}                          root: active_backup, last_sync, counts, timezone, min_app_version…
//   users/{uid}/backups/{id}             metadata of a backup: fingerprints, profile, favorites, app_version
//   users/{uid}/backups/{id}/{exercises|records|goals}/{rowId}
//   users/{uid}/{exercises|records|goals}/{rowId}   historical collections of the oldest versions (read only)
//
// Publication: a small change is written in place in one transaction (rows, metadata and root become visible
// together); a large one is written to a new backup "in preparation", then activated in a transaction that checks
// that nobody published in between. This module is only loaded when the user uses the cloud.
import {
  arrayRemove, arrayUnion, collection, deleteField, doc, getDoc, getDocs, limit, query, runTransaction, setDoc, writeBatch,
  type DocumentReference, type DocumentSnapshot, type Firestore,
} from "firebase/firestore/lite";
import type { Snapshot } from "../domain/model.ts";
import { fromFields, matchesStoredFingerprint, validate, withCloudProfile } from "../domain/snapshot.ts";
import {
  abandonedPreparations, backupMetadata, canReclaimBackup, canUpdateBackupInPlace, checkAppVersion, cloudRevision, cloudRowChanges,
  cloudRows, minAppVersionUpdate, newPreparationId, selectCloudBackup, CLOUD_COLLECTIONS, MIN_APP_VERSION_FIELD, type CloudBackup,
} from "../domain/sync.ts";
import { CloudChangedError, type CloudStore } from "./types.ts";

export { CloudChangedError, type CloudStore, type CloudRootRevision, type PublishedBackup } from "./types.ts";

const str = (snap: DocumentSnapshot, key: string) => { const v = snap.get(key); return typeof v === "string" ? v : null; };
const num = (snap: DocumentSnapshot, key: string) => { const v = snap.get(key); return typeof v === "number" ? v : null; };

/** Rows published by the phone are Kotlin maps; a row without "id" takes its document id. */
function rowsOf(docs: { id: string; data(): Record<string, unknown> }[], name: string) {
  return docs.map(d => {
    const row = { ...d.data() };
    if (row.id === undefined) row.id = name === "goals" ? d.id : Number(d.id);
    return row;
  });
}

export function createFirestoreStore(db: Firestore, timezone = () => Intl.DateTimeFormat().resolvedOptions().timeZone): CloudStore {
  let reads = 0;
  const readDoc = async (ref: DocumentReference) => { const s = await getDoc(ref); reads++; return s; };
  // Firestore bills at least one read per query, even an empty one.
  const readRows = async (parent: DocumentReference, name: string) => {
    const s = await getDocs(collection(parent, name));
    reads += Math.max(1, s.size);
    return rowsOf(s.docs, name);
  };
  const user = (uid: string) => doc(db, "users", uid);

  async function readSnapshot(parent: DocumentReference): Promise<Snapshot> {
    const [e, r, g] = await Promise.all(CLOUD_COLLECTIONS.map(c => readRows(parent, c)));
    const snapshot = fromFields(e, r, g);
    validate(snapshot);
    return snapshot;
  }

  const checkRevision = (current: DocumentSnapshot, expected: CloudBackup) => {
    if (cloudRevision(str(current, "active_backup"), num(current, "last_sync"), expected.legacyFingerprint) !== expected.revision) throw new CloudChangedError();
  };

  // The e-mail is not needed in Firestore (it stays in Firebase Auth): old copies are removed.
  // The time zone lets the PC app assign sets to the right day.
  const rootFields = (data: Snapshot, backupId: string, publishedAt: number, current: DocumentSnapshot) => ({
    active_backup: backupId, email: deleteField(), timezone: timezone(), last_sync: publishedAt,
    has_data: !(data.exercises.length === 0 && data.records.length === 0 && data.goals.length === 0 && (data.currentBodyweightKg ?? 0) === 0),
    counts: { exercises: data.exercises.length, records: data.records.length, goals: data.goals.length },
    ...minAppVersionUpdate(data, num(current, MIN_APP_VERSION_FIELD)),
  });

  async function retirePreparation(userRef: DocumentReference, backupId: string) {
    try {
      await Promise.race([
        runTransaction(db, async tx => {
          const current = await tx.get(userRef);
          if (str(current, "active_backup") !== backupId) {
            tx.update(userRef, { pending_backups: arrayRemove(backupId), retired_backups: arrayUnion(backupId) });
          }
        }),
        new Promise(resolve => setTimeout(resolve, 10_000)),
      ]);
    } catch {
      // Still listed in pending_backups: it never becomes active, and is reclaimed after an hour.
    }
  }

  return {
    documentReads: () => reads,

    async readRoot(uid) {
      const root = await readDoc(user(uid));
      checkAppVersion(num(root, MIN_APP_VERSION_FIELD));
      return { activeBackupId: str(root, "active_backup"), lastSync: num(root, "last_sync") };
    },

    async readWithRoot(uid) {
      const userRef = user(uid);
      const root = await readDoc(userRef);
      checkAppVersion(num(root, MIN_APP_VERSION_FIELD));
      const active = str(root, "active_backup");
      const legacy = await readSnapshot(userRef);
      let versioned: Snapshot | null = null;
      let savedLegacyFingerprint: string | null = null;
      if (active != null) {
        const parent = doc(userRef, "backups", active);
        const workouts = await readSnapshot(parent);
        const metadata = await readDoc(parent);
        const fields = metadata.data() ?? {};
        const snapshot = withCloudProfile(workouts, fields);
        if (snapshot.currentBodyweightKg != null && str(metadata, "fingerprint_v3") == null) throw new Error("Sauvegarde cloud du profil incomplète.");
        if ((snapshot.favoriteRecordIds?.length ?? 0) > 0 && str(metadata, "fingerprint_v4") == null) throw new Error("Sauvegarde cloud des favoris incomplète.");
        // No "RIR / RPE without fingerprint_v5" check: an older version publishing in place keeps the sets it did not
        // change (with their RIR / RPE) but replaces the metadata without fingerprint_v5. v4/v3/v2 check the rest.
        const stored = str(metadata, "fingerprint_v5") ?? str(metadata, "fingerprint_v4") ?? str(metadata, "fingerprint_v3")
          ?? str(metadata, "fingerprint_v2") ?? str(metadata, "fingerprint");
        if (!await matchesStoredFingerprint(snapshot, stored)) throw new Error("Sauvegarde cloud incomplète.");
        savedLegacyFingerprint = str(metadata, "legacy_fingerprint_v2") ?? str(metadata, "legacy_fingerprint");
        versioned = snapshot;
      }
      // Stability is checked for versioned reads too: old clients still update last_sync when they write the
      // historical collections.
      const latest = await readDoc(userRef);
      if (str(latest, "active_backup") !== active || num(latest, "last_sync") !== num(root, "last_sync")) throw new CloudChangedError();
      const lastSync = num(root, "last_sync");
      return {
        root: { activeBackupId: active, lastSync },
        backup: await selectCloudBackup(versioned, legacy, active, lastSync, savedLegacyFingerprint),
      };
    },

    async publish(uid, data, expected) {
      validate(data);
      const userRef = user(uid);
      const changes = cloudRowChanges(expected.snapshot, data);
      if (canUpdateBackupInPlace(expected, changes)) {
        const backup = doc(userRef, "backups", expected.activeBackupId!);
        const metadataFor = (at: number) => backupMetadata(data, expected, at);
        // Fingerprints are computed outside the transaction (it may be retried): only created_at depends on its time.
        const metadata = await metadataFor(0);
        return runTransaction(db, async tx => {
          const current = await tx.get(userRef);
          checkRevision(current, expected);
          checkAppVersion(num(current, MIN_APP_VERSION_FIELD));
          const publishedAt = Math.max(Date.now(), (num(current, "last_sync") ?? 0) + 1);
          for (const change of changes) {
            const row = doc(backup, change.collection, change.id);
            if (change.fields == null) tx.delete(row); else tx.set(row, change.fields);
          }
          // Rows, deletions, profile, fingerprints and revision become visible together. The metadata is replaced,
          // so removing a profile also removes its old v3 fingerprint.
          tx.set(backup, { ...metadata, created_at: publishedAt });
          tx.set(userRef, rootFields(data, backup.id, publishedAt, current), { merge: true });
          return { revision: cloudRevision(backup.id, publishedAt, expected.legacyFingerprint), root: { activeBackupId: backup.id, lastSync: publishedAt } };
        });
      }

      const backupId = newPreparationId();
      const backup = doc(userRef, "backups", backupId);
      const rows = cloudRows(data);
      const writes = CLOUD_COLLECTIONS.flatMap(c => [...rows[c]].map(([id, fields]) => ({ ref: doc(backup, c, id), fields })));
      // The preparation is registered first: if it is abandoned, it can be reclaimed instead of staying orphaned.
      await setDoc(userRef, { pending_backups: arrayUnion(backupId) }, { merge: true });
      try {
        // The active pointer is only published after every chunk has succeeded.
        for (let i = 0; i < writes.length; i += 400) {
          const batch = writeBatch(db);
          for (const { ref, fields } of writes.slice(i, i + 400)) batch.set(ref, fields);
          await batch.commit();
        }
        await setDoc(backup, await backupMetadata(data, expected, Date.now()));
        return await runTransaction(db, async tx => {
          const current = await tx.get(userRef);
          checkRevision(current, expected);
          checkAppVersion(num(current, MIN_APP_VERSION_FIELD));
          const publishedAt = Math.max(Date.now(), (num(current, "last_sync") ?? 0) + 1);
          tx.set(userRef, rootFields(data, backupId, publishedAt, current), { merge: true });
          tx.update(userRef, { pending_backups: arrayRemove(backupId) });
          // Only the known superseded backup is retired. Historical archives and divergent legacy backups are kept.
          if (!expected.requiresLegacyReview && expected.activeBackupId != null) {
            tx.update(userRef, { retired_backups: arrayUnion(expected.activeBackupId) });
          }
          return { revision: cloudRevision(backupId, publishedAt, expected.legacyFingerprint), root: { activeBackupId: backupId, lastSync: publishedAt } };
        });
      } catch (error) {
        // This device created the preparation: nobody else can activate it.
        await retirePreparation(userRef, backupId);
        throw error;
      }
    },

    async reclaimRetiredBackups(uid) {
      const userRef = user(uid);
      try {
        let root = await readDoc(userRef);
        if (abandonedPreparations(root.get("pending_backups"), str(root, "active_backup"), Date.now()).length) {
          // An abandoned preparation is never referenced: it joins the retired backups, erased like the others.
          await runTransaction(db, async tx => {
            const current = await tx.get(userRef);
            const abandoned = abandonedPreparations(current.get("pending_backups"), str(current, "active_backup"), Date.now());
            if (abandoned.length) tx.update(userRef, { pending_backups: arrayRemove(...abandoned), retired_backups: arrayUnion(...abandoned) });
          });
          root = await readDoc(userRef);
        }
        const retired = (root.get("retired_backups") as unknown[] | undefined)?.filter((id): id is string => typeof id === "string") ?? [];
        // Bounded by the caller's delay; what remains waits for the next upload.
        for (const id of retired.slice(0, 10)) {
          if (!canReclaimBackup(id, str(root, "active_backup"), root.get("retired_backups"))) continue;
          const backup = doc(userRef, "backups", id);
          for (const name of CLOUD_COLLECTIONS) {
            for (;;) {
              const page = await getDocs(query(collection(backup, name), limit(400)));
              reads += Math.max(1, page.size);
              if (page.empty) break;
              await runTransaction(db, async tx => {
                const current = await tx.get(userRef);
                if (!canReclaimBackup(id, str(current, "active_backup"), current.get("retired_backups"))) throw new Error("Sauvegarde redevenue active.");
                page.docs.forEach(d => tx.delete(d.ref));
              });
            }
          }
          // Deleting a parent never deletes its subcollections in Firestore.
          await runTransaction(db, async tx => {
            const current = await tx.get(userRef);
            if (!canReclaimBackup(id, str(current, "active_backup"), current.get("retired_backups"))) throw new Error("Sauvegarde redevenue active.");
            tx.delete(backup);
            tx.update(userRef, { retired_backups: arrayRemove(id) });
          });
        }
      } catch {
        // A confirmed upload stays successful if this optional cleanup fails: it is retried on the next upload.
      }
    },
  };
}
