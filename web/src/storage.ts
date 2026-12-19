// Browser storage. The whole snapshot is one IndexedDB value, written in one transaction: no partial write, and
// room for years of sets (localStorage stops at about 5 MB). Small device preferences stay in localStorage.
import { isEmptySnapshot, type Snapshot } from "./domain/model.ts";

const DB = "track";
const STORE = "kv";
const SNAPSHOT = "snapshot";
/** Copies kept before an import replaces the data, as on the phone (KEPT_RESTORE_BACKUPS). */
export const KEPT_RESTORE_BACKUPS = 3;

function open(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB, 1);
    request.onupgradeneeded = () => request.result.createObjectStore(STORE);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

let db: Promise<IDBDatabase> | undefined;
function run<T>(mode: IDBTransactionMode, work: (store: IDBObjectStore) => IDBRequest<T> | void): Promise<T | undefined> {
  db ??= open();
  return db.then(d => new Promise((resolve, reject) => {
    const tx = d.transaction(STORE, mode);
    const request = work(tx.objectStore(STORE));
    tx.oncomplete = () => resolve(request ? request.result : undefined);
    tx.onerror = tx.onabort = () => reject(tx.error ?? new Error("Écriture impossible dans le navigateur."));
  }));
}

export const readSnapshot = () => run<Snapshot>("readonly", s => s.get(SNAPSHOT));
/** Other values kept in the same store (sync base and cloud cache of an account). */
export const readValue = <T>(key: string) => run<T>("readonly", s => s.get(key));
export const writeValue = (key: string, value: unknown) => run("readwrite", s => { if (value === undefined) s.delete(key); else s.put(value, key); });
export const writeSnapshot = (snapshot: Snapshot) => run("readwrite", s => { s.put(snapshot, SNAPSHOT); });

export interface RestoreCopy { key: string; at: number; source: string; snapshot: Snapshot }

/** Replaces the data and keeps the previous version among the last copies, in the same transaction (an empty one
 * has nothing to restore and is not kept). */
export function replaceSnapshot(next: Snapshot, previous: Snapshot, source: string): Promise<unknown> {
  return run("readwrite", s => {
    const at = Date.now();
    if (!isEmptySnapshot(previous)) s.put({ key: `before_restore:${at}`, at, source, snapshot: previous } satisfies RestoreCopy, `before_restore:${at}`);
    s.put(next, SNAPSHOT);
    const keys = s.getAllKeys(IDBKeyRange.bound("before_restore:", "before_restore:\uffff"));
    keys.onsuccess = () => {
      const old = (keys.result as string[]).sort().slice(0, -KEPT_RESTORE_BACKUPS);
      for (const key of old) s.delete(key);
    };
  });
}

export const restoreCopies = () => run<RestoreCopy[]>("readonly", s => s.getAll(IDBKeyRange.bound("before_restore:", "before_restore:\uffff")))
  .then(list => (list ?? []).sort((a, b) => b.at - a.at));

/** Erases everything this site keeps in the browser (data, copies, preferences). */
export async function eraseAll() {
  await run("readwrite", s => { s.clear(); });
  for (const key of Object.keys(localStorage)) if (key.startsWith("track.")) localStorage.removeItem(key);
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
