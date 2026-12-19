// The Google account of the site and its cloud synchronization. Firebase (Authentication and Firestore lite) is only
// downloaded once the user has used the cloud on this device: local use loads none of it.
//
// One account at a time. The browser's data is synchronized with the account signed in; signing out stops the
// synchronization and keeps the data in the browser (as the phone keeps a guest's data).
import * as store from "../store.ts";
import { pref, readValue, setPref, writeValue } from "../storage.ts";
import { cloudConfig, emulatorHost } from "./config.ts";
import { SyncEngine, type SyncMemory, type SyncStatus } from "./sync-engine.ts";
import { WEB_DATA_VERSION } from "../domain/sync.ts";
import {
  cloudLegalFields, isNewerLegalAcceptance, LEGAL_ACCEPTANCE_FIELD, LEGAL_VERSION_URL, legalStatus, legalVersionsToAccept,
  parseCloudLegalAcceptance, parsePublishedLegalVersion, type LegalAcceptance, type LegalStatus, type PublishedLegalVersion,
} from "../domain/legal.ts";

export interface CloudAccount { uid: string; email: string | null; name: string | null; photo: string | null }

type Firebase = {
  auth: import("firebase/auth").Auth;
  authModule: typeof import("firebase/auth");
  createStore: () => import("./firestore-store.ts").CloudStore;
  db: import("firebase/firestore/lite").Firestore;
  firestore: typeof import("firebase/firestore/lite");
};

let firebase: Promise<Firebase> | undefined;
let account: CloudAccount | null = null;
let engine: SyncEngine | null = null;
let signingIn = false;
const listeners = new Set<() => void>();

export const available = () => cloudConfig != null;
export const currentAccount = () => account;
export const sync = () => engine;
export const isSigningIn = () => signingIn;
export const onChange = (listener: () => void) => { listeners.add(listener); return () => { listeners.delete(listener); }; };
const emit = () => listeners.forEach(l => l());

/** Automatic sync after each change and when the site comes back (on by default, as on the phone). */
export const autoSync = () => pref("autoSync", true);
export function setAutoSync(on: boolean) {
  setPref("autoSync", on);
  if (on) void engine?.triggerSync();
  emit();
}

export function status(): SyncStatus {
  if (signingIn) return { kind: "signingIn" };
  if (!account) return { kind: "disabled" };
  if (!autoSync() && engine?.status.kind === "notChecked") return { kind: "disabled" };
  return engine?.status ?? { kind: "notChecked" };
}

function load(): Promise<Firebase> {
  if (!cloudConfig) return Promise.reject(new Error("Sauvegarde cloud non configurée sur ce site."));
  firebase ??= Promise.all([import("firebase/app"), import("firebase/auth"), import("firebase/firestore/lite"), import("./firestore-store.ts")])
    .then(async ([app, authModule, firestore, storeModule]) => {
      const instance = app.initializeApp(cloudConfig!);
      const auth = authModule.getAuth(instance);
      const db = firestore.getFirestore(instance);
      if (emulatorHost) {
        authModule.connectAuthEmulator(auth, `http://${emulatorHost}:9098`, { disableWarnings: true });
        firestore.connectFirestoreEmulator(db, emulatorHost, 8088);
      }
      await auth.authStateReady();
      return { auth, authModule, createStore: () => storeModule.createFirestoreStore(db), db, firestore };
    });
  firebase.catch(() => { firebase = undefined; });
  return firebase;
}

// ---------- memory of the sync, per account ----------

const memory: SyncMemory = {
  get: uid => pref(`sync.${uid}`, { baseline: null, fingerprint: null, lastBackup: null }),
  set: (uid, values) => setPref(`sync.${uid}`, values),
  readBase: async uid => (await readValue(`sync_base:${uid}`)) ?? null,
  writeBase: (uid, base) => writeValue(`sync_base:${uid}`, base).then(() => {}),
  readCache: async uid => (await readValue(`cloud_cache:${uid}`)) ?? null,
  writeCache: (uid, value) => writeValue(`cloud_cache:${uid}`, value ?? undefined).then(() => {}),
};

function start(user: import("firebase/auth").User, fb: Firebase) {
  engine?.dispose();
  account = { uid: user.uid, email: user.email, name: user.displayName, photo: user.photoURL };
  engine = new SyncEngine(user.uid, fb.createStore(), { current: store.data, exclusive: store.exclusive }, memory,
    { online: () => navigator.onLine });
  engine.onChange(emit);
  emit();
  if (autoSync()) void engine.triggerSync();
  void refreshLegal(user.uid, fb);
}

// ---------- terms of use and privacy policy (LegalAcceptanceController.kt) ----------

/** Version label written with the acceptance (app_version, at most 32 characters). */
const WEB_APP_VERSION = `web ${Math.floor(WEB_DATA_VERSION / 10000)}.${Math.floor(WEB_DATA_VERSION / 100) % 100}`;
let legal: LegalStatus = { kind: "upToDate" };
/** What the account must accept now (a new major version in force), or a banner; "upToDate" otherwise. */
export const legalState = () => legal;

/** Last published versions read from the site (localStorage), so the sign-in checkbox names them even offline. */
const cachedPublished = () => { const raw = pref<string | null>("legalPublished", null); return raw ? parsePublishedLegalVersion(raw) : null; };

/** Reads legal-version.json at most once a day; null when the site cannot be read (nothing blocks then). */
export async function fetchPublishedLegal(force = false): Promise<PublishedLegalVersion | null> {
  const last = pref("legalRefreshedAt", 0);
  if (!force && last > 0 && Date.now() >= last && Date.now() - last < 86_400_000) return null;
  try {
    const response = await fetch(LEGAL_VERSION_URL, { cache: "no-store", signal: AbortSignal.timeout(10_000) });
    if (!response.ok) return null;
    const raw = await response.text();
    if (raw.length > 64 * 1024 || !parsePublishedLegalVersion(raw)) return null;
    setPref("legalPublished", raw);
    setPref("legalRefreshedAt", Date.now());
    return parsePublishedLegalVersion(raw);
  } catch { return null; }
}

/** Versions named by the sign-in checkbox: the site's when known, else the bundled ones. */
export const legalVersionsForSignIn = () => legalVersionsToAccept(cachedPublished());

const newAcceptance = (versions: [string, string]): LegalAcceptance =>
  ({ terms: versions[0], privacy: versions[1], acceptedAtMillis: Date.now(), appVersion: WEB_APP_VERSION });

async function uploadAcceptance(uid: string, fb: Firebase, acceptance: LegalAcceptance) {
  const { doc, setDoc, serverTimestamp } = fb.firestore;
  await setDoc(doc(fb.db, "users", uid), { [LEGAL_ACCEPTANCE_FIELD]: { ...cloudLegalFields(acceptance), accepted_at: serverTimestamp() } }, { merge: true });
}

/** The cloud value is authoritative; an acceptance given at sign-in and not sent yet is published first. */
async function refreshLegal(uid: string, fb: Firebase) {
  try {
    const { doc, getDoc } = fb.firestore;
    const snapshot = await getDoc(doc(fb.db, "users", uid));
    const raw = snapshot.get(LEGAL_ACCEPTANCE_FIELD);
    let cloud = parseCloudLegalAcceptance(raw, raw?.accepted_at?.toMillis?.() ?? null);
    const pending = pref<LegalAcceptance | null>(`legalPending.${uid}`, null);
    if (pending && isNewerLegalAcceptance(pending, cloud)) {
      await uploadAcceptance(uid, fb, pending);
      cloud = pending;
    }
    setPref(`legalPending.${uid}`, null);
    const published = await fetchPublishedLegal(true);
    if (account?.uid !== uid) return;
    legal = legalStatus(published ?? cachedPublished(), cloud, new Date().toISOString().slice(0, 10), published != null);
    emit();
  } catch {
    // Offline or refused: the acceptance stays pending and is sent at the next start (it never blocks offline).
  }
}

/** "J’accepte" on the new-terms screen: the published versions, sent to the account. */
export async function acceptLegal() {
  const fb = await load();
  if (!account || legal.kind === "upToDate") return;
  const acceptance = newAcceptance([legal.published.terms, legal.published.privacy]);
  await uploadAcceptance(account.uid, fb, acceptance);
  legal = { kind: "upToDate" };
  emit();
}

/** Resumes the session of a previous visit (only if the cloud was used here: otherwise nothing is downloaded). */
export async function resume() {
  if (!cloudConfig || !pref("cloudUsed", false)) return;
  try {
    const fb = await load();
    if (fb.auth.currentUser) start(fb.auth.currentUser, fb);
  } catch {
    // Offline at start-up: the data stays local, the next visit tries again.
  }
}

/** Signs in with Google; the terms accepted on the sign-in card are recorded for the account. */
export async function signIn() {
  const accepted = newAcceptance(legalVersionsForSignIn());
  signingIn = true;
  emit();
  try {
    const fb = await load();
    const { user } = emulatorHost
      // Emulator builds (tests only): a Google account simulated by the Authentication emulator, without the Google
      // window (which needs apis.google.com). The account is chosen with localStorage "track.e2eUser".
      ? await fb.authModule.signInWithCredential(fb.auth, fb.authModule.GoogleAuthProvider.credential(JSON.stringify({
        sub: pref("e2eUser", "e2e-user"), email: `${pref("e2eUser", "e2e-user")}@example.com`, email_verified: true, name: "Test E2E",
      })))
      : await fb.authModule.signInWithPopup(fb.auth, (() => {
        const provider = new fb.authModule.GoogleAuthProvider();
        provider.setCustomParameters({ prompt: "select_account" });
        return provider;
      })());
    setPref("cloudUsed", true);
    setPref(`legalPending.${user.uid}`, accepted);
    signingIn = false;
    start(user, fb);
  } catch (error: any) {
    signingIn = false;
    emit();
    if (error?.code === "auth/unauthorized-domain") throw new Error(`Ce site (${location.hostname}) n’est pas encore autorisé dans Firebase Authentication (domaines autorisés).`);
    if (error?.code === "auth/popup-closed-by-user" || error?.code === "auth/cancelled-popup-request") throw new Error("Connexion annulée.");
    if (error?.code === "auth/popup-blocked") throw new Error("Le navigateur a bloqué la fenêtre de connexion : autorise les fenêtres pour ce site.");
    if (error?.code === "auth/network-request-failed") throw new Error("Pas de connexion internet.");
    throw new Error(`Connexion impossible : ${error?.message ?? error}`);
  }
}

/** Stops the synchronization; the data stays in this browser. */
export async function signOut() {
  const fb = await load();
  engine?.dispose();
  engine = null;
  account = null;
  legal = { kind: "upToDate" };
  await fb.authModule.signOut(fb.auth);
  emit();
}

// A change made by the user is published a few seconds later; coming back to the site fetches the other devices'.
store.onEdit(() => { if (autoSync()) engine?.scheduleAutoSync(); });
let lastFocusSync = 0;
function syncOnReturn() {
  if (!engine || !autoSync() || document.visibilityState !== "visible" || Date.now() - lastFocusSync < 30_000) return;
  lastFocusSync = Date.now();
  void engine.triggerSync();
}
document.addEventListener("visibilitychange", syncOnReturn);
addEventListener("online", syncOnReturn);
