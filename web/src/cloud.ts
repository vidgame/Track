// Reading the phone's cloud backup (Firestore REST, read only), as the PC app does (track-desktop/src/cloud.rs) and
// with the checks of CloudBackupStore.readWithRoot: the backup must match its fingerprint and its published counts,
// and the active pointer must not move during the read. This site never writes to the cloud: the phone stays the
// only writer, so a bug here can never damage a backup.
//
// Sign-in: Firebase Authentication (Google), loaded only when the user asks for it, so local use downloads none of it.
import { fromFields, matchesStoredFingerprint, validate, withCloudProfile } from "./domain/snapshot.ts";
import type { Snapshot } from "./domain/model.ts";

export interface CloudConfig { apiKey: string; projectId: string; authDomain: string; appId?: string }

/** Firebase web configuration ({apiKey, projectId, authDomain…}) or the Android google-services.json, as on the PC. */
export function parseCloudConfig(text: string | undefined): CloudConfig | null {
  if (!text?.trim()) return null;
  let json: any;
  try { json = JSON.parse(text); } catch { return null; }
  const config: CloudConfig = json?.project_info
    ? {
      projectId: String(json.project_info.project_id ?? ""),
      apiKey: String((json.client ?? []).flatMap((c: any) => c.api_key ?? []).map((k: any) => k.current_key).find(Boolean) ?? ""),
      authDomain: "",
    }
    : { apiKey: String(json?.apiKey ?? ""), projectId: String(json?.projectId ?? ""), authDomain: String(json?.authDomain ?? ""), appId: json?.appId };
  config.authDomain ||= config.projectId ? `${config.projectId}.firebaseapp.com` : "";
  const ok = (s: string, extra: string) => s.length > 0 && s.length <= 200 && new RegExp(`^[A-Za-z0-9${extra}]+$`).test(s);
  return ok(config.apiKey, "_-") && ok(config.projectId, "-") && ok(config.authDomain, ".-") ? config : null;
}

/** Built in by `VITE_TRACK_FIREBASE_CONFIG` (no deployment data in the repository). Without it, no cloud button. */
export const cloudConfig = parseCloudConfig(import.meta.env?.VITE_TRACK_FIREBASE_CONFIG);

// ---------- sign-in ----------

type AuthModule = typeof import("firebase/auth");
let session: Promise<{ auth: import("firebase/auth").Auth; module: AuthModule }> | undefined;

function authSession() {
  if (!cloudConfig) throw new Error("Sauvegarde cloud non configurée sur ce site.");
  session ??= Promise.all([import("firebase/app"), import("firebase/auth")]).then(([app, module]) => {
    const auth = module.getAuth(app.initializeApp(cloudConfig));
    return auth.authStateReady().then(() => ({ auth, module }));
  });
  return session;
}

export interface CloudUser { uid: string; email: string | null }

/** The signed-in Google account, if any (only checked once the user has used the cloud on this device). */
export async function currentUser(): Promise<CloudUser | null> {
  const { auth } = await authSession();
  const u = auth.currentUser;
  return u ? { uid: u.uid, email: u.email } : null;
}

export async function signIn(): Promise<CloudUser> {
  const { auth, module } = await authSession();
  const provider = new module.GoogleAuthProvider();
  provider.setCustomParameters({ prompt: "select_account" });
  try {
    const { user } = await module.signInWithPopup(auth, provider);
    return { uid: user.uid, email: user.email };
  } catch (error: any) {
    if (error?.code === "auth/unauthorized-domain") {
      throw new Error(`Ce site (${location.hostname}) n’est pas encore autorisé dans Firebase Authentication (Authorized domains).`);
    }
    if (error?.code === "auth/popup-closed-by-user" || error?.code === "auth/cancelled-popup-request") throw new Error("Connexion annulée.");
    if (error?.code === "auth/popup-blocked") throw new Error("Le navigateur a bloqué la fenêtre de connexion : autorise les fenêtres pour ce site.");
    throw new Error(`Connexion impossible : ${error?.message ?? error}`);
  }
}

export async function signOut() {
  const { auth, module } = await authSession();
  await module.signOut(auth);
}

// ---------- Firestore REST ----------

/** Firestore value → JSON value (decode in cloud.rs). */
export function decodeValue(v: any): unknown {
  if (!v || typeof v !== "object") return null;
  if ("nullValue" in v) return null;
  if ("stringValue" in v) return v.stringValue;
  if ("booleanValue" in v) return v.booleanValue;
  if ("integerValue" in v) return Number(v.integerValue);
  if ("doubleValue" in v) return Number(v.doubleValue);
  if ("timestampValue" in v) return v.timestampValue;
  if ("arrayValue" in v) return (v.arrayValue.values ?? []).map(decodeValue);
  if ("mapValue" in v) return decodeFields(v.mapValue);
  return null;
}
export const decodeFields = (doc: any): Record<string, unknown> =>
  Object.fromEntries(Object.entries(doc?.fields ?? {}).map(([k, v]) => [k, decodeValue(v)]));

const COLLECTIONS = ["exercises", "records", "goals"] as const;
const MAX_DOCUMENTS = 500_000;

export interface CloudRead { snapshot: Snapshot; lastSync: number | null; timezone: string | null }

/** Fetch, replaceable in tests. */
export type Get = (url: string) => Promise<{ status: number; json: () => Promise<any> }>;

export async function readCloud(config: CloudConfig, uid: string, get: Get): Promise<CloudRead> {
  const base = `https://firestore.googleapis.com/v1/projects/${config.projectId}/databases/(default)/documents/users/${encodeURIComponent(uid)}`;
  async function read(url: string, optional = false) {
    const r = await get(url);
    if (optional && r.status === 404) return {};
    if (r.status === 403) throw new Error("Accès refusé. Utilise le même compte Google que dans Track.");
    if (r.status < 200 || r.status >= 300) throw new Error(`Lecture cloud impossible (${r.status}).`);
    return r.json();
  }
  async function rows(parent: string, name: string) {
    const out: Record<string, unknown>[] = [];
    let token: string | undefined;
    do {
      const page = await read(`${parent}/${name}?pageSize=1000${token ? `&pageToken=${encodeURIComponent(token)}` : ""}`);
      for (const doc of page.documents ?? []) {
        const row = decodeFields(doc);
        if (row.id == null) {
          const id = String(doc.name).split("/").pop() ?? "";
          row.id = name === "goals" ? id : Number(id);
        }
        out.push(row);
      }
      token = page.nextPageToken;
      if (out.length > MAX_DOCUMENTS) throw new Error("Sauvegarde trop volumineuse.");
    } while (token);
    return out;
  }
  const snapshotAt = async (parent: string) => {
    const [e, r, g] = await Promise.all(COLLECTIONS.map(c => rows(parent, c)));
    return fromFields(e, r, g);
  };

  const root = decodeFields(await read(base, true));
  const active = typeof root.active_backup === "string" && root.active_backup ? root.active_backup : null;
  let snapshot: Snapshot;
  if (active) {
    const parent = `${base}/backups/${encodeURIComponent(active)}`;
    const metadata = decodeFields(await read(parent));
    snapshot = withCloudProfile(await snapshotAt(parent), metadata);
    const stored = [metadata.fingerprint_v5, metadata.fingerprint_v4, metadata.fingerprint_v3, metadata.fingerprint_v2]
      .find((f): f is string => typeof f === "string");
    if (!stored) throw new Error("Sauvegarde cloud d’une très ancienne version : synchronise d’abord sur le téléphone.");
    if (!await matchesStoredFingerprint(snapshot, stored)) throw new Error("Sauvegarde cloud incomplète. Synchronise à nouveau sur le téléphone.");
    const counts = root.counts as Record<string, unknown> | undefined;
    if (counts && (counts.exercises !== snapshot.exercises.length || counts.records !== snapshot.records.length || counts.goals !== snapshot.goals.length)) {
      throw new Error("La sauvegarde cloud est incomplète. Synchronise à nouveau sur le téléphone.");
    }
  } else {
    // Accounts last synced by a version older than versioned backups: the historical collections.
    snapshot = await snapshotAt(base);
  }
  validate(snapshot);
  const latest = decodeFields(await read(base, true));
  if (latest.active_backup !== root.active_backup || latest.last_sync !== root.last_sync) {
    throw new Error("La sauvegarde a changé pendant la lecture. Réessaie.");
  }
  return {
    snapshot,
    lastSync: typeof root.last_sync === "number" && root.last_sync > 0 ? root.last_sync : null,
    timezone: typeof root.timezone === "string" ? root.timezone : null,
  };
}

/** Reads the signed-in account's backup. */
export async function readMyBackup(): Promise<CloudRead> {
  const { auth } = await authSession();
  const user = auth.currentUser;
  if (!user || !cloudConfig) throw new Error("Connecte-toi d’abord avec ton compte Google.");
  const token = await user.getIdToken();
  return readCloud(cloudConfig, user.uid, url => fetch(url, { headers: { Authorization: `Bearer ${token}` }, cache: "no-store" }));
}
