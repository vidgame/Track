/// <reference types="vite/client" />
interface ImportMetaEnv {
  /** Firebase web configuration (JSON) or the Android google-services.json; empty: Track's project; "off": no cloud. */
  readonly VITE_TRACK_FIREBASE_CONFIG?: string;
  /** Host of the local Firebase emulators (development and tests only). */
  readonly VITE_TRACK_FIREBASE_EMULATOR?: string;
}
/** Version of web/package.json, set at build time. */
declare const __APP_VERSION__: string;
