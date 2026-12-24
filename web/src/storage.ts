// Browser storage. The whole snapshot is one IndexedDB value, written in one transaction: no partial write, and
// room for years of sets (localStorage stops at about 5 MB). Small device preferences stay in localStorage.
import { isEmptySnapshot, type Snapshot } from "./domain/model.ts";
import { copiesFor, staleCopies, type RestoreCopy } from "./domain/copies.ts";

const DB = "track";
const STORE = "kv";
const SNAPSHOT = "snapshot";

function open(): Promise<IDBDatabase> {
  const opening = new Promise<IDBDatabase>((resolve, reject) => {
    const request = indexedDB.open(DB, 1);
    request.onupgradeneeded = () => request.result.createObjectStore(STORE);
    request.onsuccess = () => {
      const d = request.result;
      // A connection closed by the browser (iOS when an installed app comes back from the background, storage cleared)
      // or asked to close by a newer version of the site in another tab: the next access opens a new one.
      d.onclose = () => forget(opening);
      d.onversionchange = () => { d.close(); forget(opening); };
      resolve(d);
    };
    request.onerror = () => reject(request.error);
  });
  return opening;
}

let db: Promise<IDBDatabase> | undefined;
const db0 = () => (db ??= open());
const forget = (connection: Promise<IDBDatabase>) => { if (db === connection) db = undefined; };

/** Errors of a connection that is no longer usable: worth one more try on a new connection. */
const lostConnection = (error: unknown) => error instanceof DOMException && ["InvalidStateError", "UnknownError"].includes(error.name);

/** Messages the user can act on, instead of the browser's own (in English, technical). */
function readable(error: unknown): unknown {
  if (error instanceof DOMException && error.name === "QuotaExceededError") {
    return new Error("Le stockage du navigateur est plein : libère de la place sur l’appareil, puis réessaie.");
  }
  return error ?? new Error("Écriture impossible dans le navigateur.");
}

/** Runs one transaction on the open connection, once more on a new one if the browser dropped it. */
async function transaction<T>(mode: IDBTransactionMode, body: (tx: IDBTransaction) => () => T): Promise<T> {
  for (let attempt = 1; ; attempt++) {
    const connection = db0();
    try {
      const d = await connection;
      return await new Promise<T>((resolve, reject) => {
        const tx = d.transaction(STORE, mode);
        const result = body(tx);
        tx.oncomplete = () => resolve(result());
        tx.onerror = tx.onabort = () => reject(tx.error);
      });
    } catch (error) {
      // The connection (or its opening) failed: the next access starts from a new one.
      forget(connection);
      if (attempt === 1 && lostConnection(error)) {
        void connection.then(d => d.close(), () => {});
        continue;
      }
      throw readable(error);
    }
  }
}

function run<T>(mode: IDBTransactionMode, work: (store: IDBObjectStore) => IDBRequest<T> | void): Promise<T | undefined> {
  return transaction(mode, tx => {
    const request = work(tx.objectStore(STORE));
    return () => (request ? request.result : undefined);
  });
}

export const readSnapshot = () => run<Snapshot>("readonly", s => s.get(SNAPSHOT));

/**
 * Revision of the snapshot: +1 at every write, in the same transaction. Another tab (or the installed app next to a
 * browser tab) that sees a revision other than its own knows the data changed under it and reads it again.
 */
const REV = "snapshot_rev";
export const readRevision = () => run<number>("readonly", s => s.get(REV)).then(r => r ?? 0);
export const readSnapshotAndRevision = () => transaction("readonly", tx => {
  const snapshot = tx.objectStore(STORE).get(SNAPSHOT) as IDBRequest<Snapshot | undefined>, rev = tx.objectStore(STORE).get(REV);
  return () => ({ snapshot: snapshot.result, rev: (rev.result as number | undefined) ?? 0 });
});
/** Puts the snapshot and the next revision in the store (inside a readwrite transaction); the request gives the old one. */
function putWithRevision(s: IDBObjectStore, snapshot: Snapshot) {
  s.put(snapshot, SNAPSHOT);
  const rev = s.get(REV);
  rev.onsuccess = () => s.put((rev.result ?? 0) + 1, REV);
  return rev;
}
/** Other values kept in the same store (sync base and cloud cache of an account). */
export const readValue = <T>(key: string) => run<T>("readonly", s => s.get(key));
export const writeValue = (key: string, value: unknown) => run("readwrite", s => { if (value === undefined) s.delete(key); else s.put(value, key); });
/** Writes the snapshot; resolves with its new revision. */
export const writeSnapshot = (snapshot: Snapshot) => run<number>("readwrite", s => putWithRevision(s, snapshot)).then(r => (r ?? 0) + 1);

const COPIES = () => IDBKeyRange.bound("before_restore:", "before_restore:\uffff");

/** Adds one copy and removes the oldest ones, inside a readwrite transaction. `skip` tells the copy is not needed. */
function addCopy(s: IDBObjectStore, copy: Omit<RestoreCopy, "key" | "at">, skip: (kept: RestoreCopy[]) => boolean = () => false) {
  const request = s.getAll(COPIES()) as IDBRequest<RestoreCopy[]>;
  request.onsuccess = () => {
    const kept = request.result;
    if (skip(kept)) return;
    let at = Date.now();
    while (kept.some(c => c.at === at)) at++;
    const added: RestoreCopy = { ...copy, key: `before_restore:${at}`, at };
    s.put(added, added.key);
    for (const key of staleCopies([...kept, added])) s.delete(key);
  };
}

/** Replaces the data and keeps the previous version among the last copies, in the same transaction (an empty one
 * has nothing to restore and is not kept). `requested`: by the user, not by a sync. */
export function replaceSnapshot(next: Snapshot, previous: Snapshot, source: string, requested: boolean): Promise<number> {
  let rev: IDBRequest<number> | undefined;
  return run("readwrite", s => {
    if (!isEmptySnapshot(previous)) addCopy(s, { source, snapshot: previous, requested });
    rev = putWithRevision(s, next);
  }).then(() => (rev?.result ?? 0) + 1);
}

/** Keeps the cloud backup the user chose to replace (keepReplacedCloud on the phone); not twice after a retry. */
export const keepReplacedCloud = (owner: string, snapshot: Snapshot, fingerprint: string) => run("readwrite", s =>
  addCopy(s, { source: "remplacement par ce navigateur", snapshot, requested: true, owner, fingerprint },
    kept => kept.some(c => c.owner === owner && c.fingerprint === fingerprint))).then(() => {});

export const restoreCopies = (account: string | null) => run<RestoreCopy[]>("readonly", s => s.getAll(COPIES()))
  .then(list => copiesFor(list ?? [], account));

/**
 * Erases everything this site keeps in the browser (data, copies, preferences); resolves with the new revision. The
 * revision is not erased but moved on, in the same transaction: started again from 0, it could come back to the
 * number another open tab holds, and that tab would then take its old data for the current one and write it back.
 */
export async function eraseAll(): Promise<number> {
  let rev: IDBRequest<number | undefined> | undefined;
  await run("readwrite", s => {
    rev = s.get(REV) as IDBRequest<number | undefined>;
    rev.onsuccess = () => { s.clear(); s.put((rev!.result ?? 0) + 1, REV); };
  });
  for (const key of Object.keys(localStorage)) if (key.startsWith("track.")) localStorage.removeItem(key);
  return (rev?.result ?? 0) + 1;
}

/** Asks the browser not to evict the data under storage pressure (granted silently to installed apps). */
export const persist = () => navigator.storage?.persist?.().catch(() => false);

// ---------- device preferences (never part of the data, as on the phone) ----------

export function pref<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(`track.${key}`);
    return raw == null ? fallback : JSON.parse(raw) as T;
  } catch { return fallback; }
}
export function setPref(key: string, value: unknown) {
  try { localStorage.setItem(`track.${key}`, JSON.stringify(value)); } catch { /* private browsing */ }
}
