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

/** Built in by `VITE_TRACK_FIREBASE_CONFIG` (no deployment data in the repository). Without it, no cloud features. */
export const cloudConfig = parseCloudConfig(import.meta.env?.VITE_TRACK_FIREBASE_CONFIG);

/**
 * Local Firebase emulators (`VITE_TRACK_FIREBASE_EMULATOR=127.0.0.1`): development and end-to-end tests only.
 * Firestore on port 8088 and Authentication on 9098, as in ../firebase.json.
 */
export const emulatorHost: string | null = import.meta.env?.VITE_TRACK_FIREBASE_EMULATOR || null;
