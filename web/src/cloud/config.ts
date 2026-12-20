// Firebase configuration of the site: the public web client values of the project, built in at compile time.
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

/**
 * Public web client values of Track's Firebase project (the same as the site's account deletion page and
 * `https://track-44dc4.web.app/__/firebase/init.json`): not a secret, access is guarded by the Firestore rules.
 */
export const TRACK_FIREBASE_WEB_CONFIG: Readonly<CloudConfig> = {
  apiKey: "AIzaSyAD6VGBJAVSnu6c0_UwxfwDF5RV9cmfbWo",
  projectId: "track-44dc4",
  authDomain: "track-44dc4.firebaseapp.com",
  appId: "1:160673095173:web:fb1ac4e55c84f13e10066c",
};

/** Address of the web app on Firebase Hosting, where Google sign-in works on every browser (see authDomainFor). */
export const HOSTED_APP_URL = "https://track-44dc4.web.app/app/";

/**
 * `VITE_TRACK_FIREBASE_CONFIG`: empty or absent, Track's own project; "off", no cloud features (tests); otherwise
 * another project's configuration (parseCloudConfig).
 */
export function resolveCloudConfig(text: string | undefined): CloudConfig | null {
  const value = text?.trim() ?? "";
  if (value.toLowerCase() === "off") return null;
  return value ? parseCloudConfig(value) : { ...TRACK_FIREBASE_WEB_CONFIG };
}

/**
 * The sign-in helper pages (`/__/auth/…`) are served by every Firebase Hosting domain of the project. When the site
 * itself is on one of them, its own domain is used: the sign-in stays on the same site, so redirect sign-in works
 * even where third-party storage is blocked (Safari, iPhone, installed app, Chrome without third-party cookies).
 */
export function authDomainFor(config: CloudConfig, hostname: string): string {
  return hostname === `${config.projectId}.web.app` || hostname === `${config.projectId}.firebaseapp.com` ? hostname : config.authDomain;
}

/** Built in at compile time (`VITE_TRACK_FIREBASE_CONFIG`, see resolveCloudConfig). */
export const cloudConfig = resolveCloudConfig(import.meta.env?.VITE_TRACK_FIREBASE_CONFIG);

/**
 * Local Firebase emulators (`VITE_TRACK_FIREBASE_EMULATOR=127.0.0.1`): development and end-to-end tests only.
 * Firestore on port 8088 and Authentication on 9098, as in ../firebase.json.
 */
export const emulatorHost: string | null = import.meta.env?.VITE_TRACK_FIREBASE_EMULATOR || null;
