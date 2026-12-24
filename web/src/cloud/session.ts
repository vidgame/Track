// The Google account of the site and its cloud synchronization. Firebase (Authentication and Firestore lite) is only
// downloaded once the user has used the cloud on this device: local use loads none of it.
//
// One account at a time. The browser's data is synchronized with the account signed in; signing out stops the
// synchronization and keeps the data in the browser (as the phone keeps a guest's data).
import * as store from "../store.ts";
import { keepReplacedCloud, pref, readValue, setPref, writeValue } from "../storage.ts";
import { authDomainFor, cloudConfig, emulatorHost, HOSTED_APP_URL } from "./config.ts";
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
/** Firebase once downloaded: the sign-in then opens Google's window without waiting (see signIn). */
let loaded: Firebase | null = null;
let account: CloudAccount | null = null;
let engine: SyncEngine | null = null;
let signingIn = false;
/** Why the last sign-in failed, shown under the button (with a link when another address works). */
export interface SignInProblem { message: string; url?: string }
let problem: SignInProblem | null = null;
export const signInProblem = () => problem;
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
      const instance = app.initializeApp({ ...cloudConfig!, authDomain: authDomainFor(cloudConfig!, location.hostname) });
      const auth = authModule.getAuth(instance);
      const db = firestore.getFirestore(instance);
      if (emulatorHost) {
        authModule.connectAuthEmulator(auth, `http://${emulatorHost}:9098`, { disableWarnings: true });
        firestore.connectFirestoreEmulator(db, emulatorHost, 8088);
      }
      await auth.authStateReady();
      loaded = { auth, authModule, createStore: () => storeModule.createFirestoreStore(db), db, firestore };
      return loaded;
    });
  firebase.catch(() => { firebase = undefined; });
  return firebase;
}

/** Downloads Firebase ahead of the sign-in button's tap (errors are left to the sign-in itself). */
export function preload() {
  if (cloudConfig && !loaded) load().catch(() => {});
}

// ---------- memory of the sync, per account ----------

const memory: SyncMemory = {
  get: uid => pref(`sync.${uid}`, { baseline: null, fingerprint: null, lastBackup: null }),
  set: (uid, values) => setPref(`sync.${uid}`, values),
  readBase: async uid => (await readValue(`sync_base:${uid}`)) ?? null,
  writeBase: (uid, base) => writeValue(`sync_base:${uid}`, base).then(() => {}),
  readCache: async uid => (await readValue(`cloud_cache:${uid}`)) ?? null,
  keepReplacedCloud,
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

// Without an account, the agreement stays in this browser (LegalAcceptanceController.kt, "accepted:guest").
const GUEST_ACCEPTANCE = "legalGuest";
/** Also kept in memory: a browser that refuses to store it asks once per visit, not at every screen. */
let guest: LegalAcceptance | null = null;
export const guestAcceptance = () => pref<LegalAcceptance | null>(GUEST_ACCEPTANCE, null) ?? guest;
export function acceptAsGuest() {
  guest = newAcceptance(legalVersionsForSignIn());
  setPref(GUEST_ACCEPTANCE, guest);
  legal = { kind: "upToDate" };
  emit();
}

/** True when a new major version is in force and was not accepted; before that date, the profile shows a banner. */
export async function guestMustAcceptAgain(): Promise<boolean> {
  if (!cloudConfig) return false;
  const check = async (force: boolean) => {
    const published = await fetchPublishedLegal(force);
    if (!account) legal = legalStatus(published ?? cachedPublished(), guestAcceptance(), new Date().toISOString().slice(0, 10), published != null);
  };
  await check(false);
  // Never block on an old reading: confirm with the site first.
  if (legal.kind === "notice" && legal.inForce) await check(true);
  emit();
  return !account && legal.kind === "required";
}

/** "J’accepte" on the new-terms screen: the published versions, sent to the account (or kept here for a guest). */
export async function acceptLegal() {
  if (!account) return acceptAsGuest();
  const fb = await load();
  if (!account || legal.kind === "upToDate") return;
  const acceptance = newAcceptance([legal.published.terms, legal.published.privacy]);
  await uploadAcceptance(account.uid, fb, acceptance);
  legal = { kind: "upToDate" };
  emit();
}

/** The cloud was used in this browser: a session may be resumed. */
export const usedHere = () => !!cloudConfig && pref("cloudUsed", false);
let resumeFailed = false;
/** The previous session could not be read (offline at start-up): whether someone is signed in is not known. */
export const sessionUnknown = () => resumeFailed && !account;

/** Resumes the session of a previous visit (only if the cloud was used here: otherwise nothing is downloaded). */
export async function resume() {
  if (!cloudConfig || !pref("cloudUsed", false)) return;
  const redirected = pref<LegalAcceptance | null>("signInRedirect", null);
  if (redirected) { signingIn = true; emit(); }
  try {
    const fb = await load();
    if (redirected) {
      // Back from the Google page (redirect sign-in): the result, or the reason it failed.
      setPref("signInRedirect", null);
      try {
        const result = await fb.authModule.getRedirectResult(fb.auth);
        if (result?.user) setPref(`legalPending.${result.user.uid}`, redirected);
      } catch (error) {
        problem = signInError(error);
      }
      signingIn = false;
    }
    if (fb.auth.currentUser) start(fb.auth.currentUser, fb);
    else emit();
  } catch {
    // Offline at start-up: the data stays local, the next visit tries again.
    resumeFailed = true;
    if (redirected) { signingIn = false; emit(); }
  }
}

/**
 * Google's page opened as a redirect rather than a window: phones and the installed app (where the window often
 * cannot report back), or when the browser blocked the window. Only possible when the sign-in helper is served by
 * this site (authDomainFor): elsewhere the browser's storage partitioning loses the result.
 */
const sameSiteHelper = () => !!cloudConfig && authDomainFor(cloudConfig, location.hostname) === location.hostname;
const preferRedirect = () => sameSiteHelper() && (matchMedia("(display-mode: standalone)").matches
  || (navigator as { standalone?: boolean }).standalone === true || matchMedia("(pointer: coarse)").matches);

function signInError(error: any): SignInProblem {
  const code: string = error?.code ?? "";
  if (code === "auth/unauthorized-domain" || code === "auth/operation-not-supported-in-this-environment") {
    return location.href.startsWith(HOSTED_APP_URL)
      ? { message: "La connexion Google n’est pas autorisée sur ce site (Firebase Authentication, domaines autorisés)." }
      : { message: `La connexion Google ne marche pas sur ${location.hostname}. Ouvre Track web à son adresse officielle (exporte d’abord tes données depuis les paramètres si tu en as ici) :`, url: HOSTED_APP_URL };
  }
  if (code === "auth/popup-closed-by-user" || code === "auth/cancelled-popup-request" || code === "auth/user-cancelled") return { message: "Connexion annulée." };
  if (code === "auth/popup-blocked") return { message: "Le navigateur a bloqué la fenêtre de connexion : autorise les fenêtres (pop-up) pour ce site, puis réessaie." };
  if (code === "auth/network-request-failed") return { message: "Pas de connexion internet (ou un bloqueur empêche l’accès à Google)." };
  if (code === "auth/web-storage-unsupported") return { message: "Ce navigateur bloque le stockage nécessaire à la connexion (navigation privée ?)." };
  if (code === "auth/internal-error" && /referer|referrer|API key|blocked/i.test(String(error?.message))) return { message: "La clé Firebase de ce site refuse ce domaine (restrictions de la clé API dans Google Cloud)." };
  return { message: `Connexion impossible : ${error?.message ?? error}` };
}

/**
 * Signs in with Google; the terms accepted on the sign-in card are recorded for the account. Google's window is opened
 * synchronously within the tap when Firebase is already downloaded (preload): browsers block a window opened later.
 */
export function signIn(): Promise<void> {
  const accepted = newAcceptance(legalVersionsForSignIn());
  signingIn = true;
  problem = null;
  const attempt = loaded ? authenticate(loaded, accepted) : load().then(fb => authenticate(fb, accepted));
  emit();
  return attempt.catch((error: any) => {
    setPref("signInRedirect", null);
    signingIn = false;
    problem = signInError(error);
    emit();
    throw new Error(problem.message);
  });
}

/** Runs synchronously up to the opening of Google's window or page. */
async function authenticate(fb: Firebase, accepted: LegalAcceptance) {
  const { authModule, auth } = fb;
  const provider = new authModule.GoogleAuthProvider();
  provider.setCustomParameters({ prompt: "select_account" });
  const redirect = async () => {
    // The page leaves for Google and comes back: resume() finishes the sign-in.
    setPref("cloudUsed", true);
    setPref("signInRedirect", accepted);
    await authModule.signInWithRedirect(auth, provider);
    return new Promise<never>(() => {});
  };
  let user: import("firebase/auth").User;
  if (emulatorHost) {
    // Emulator builds (tests only): a Google account simulated by the Authentication emulator, without the Google
    // window (which needs apis.google.com). The account is chosen with localStorage "track.e2eUser".
    ({ user } = await authModule.signInWithCredential(auth, authModule.GoogleAuthProvider.credential(JSON.stringify({
      sub: pref("e2eUser", "e2e-user"), email: `${pref("e2eUser", "e2e-user")}@example.com`, email_verified: true, name: "Test E2E",
    }))));
  } else if (preferRedirect()) {
    return redirect();
  } else {
    try {
      ({ user } = await authModule.signInWithPopup(auth, provider));
    } catch (error: any) {
      if (error?.code === "auth/popup-blocked" && sameSiteHelper()) return redirect();
      throw error;
    }
  }
  setPref("cloudUsed", true);
  setPref(`legalPending.${user.uid}`, accepted);
  signingIn = false;
  start(user, fb);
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
