// End-to-end tests (npm run test:e2e): the production build, served by `vite preview`, driven in Chromium on a
// phone-sized screen. With TRACK_E2E_CLOUD=1 (npm run test:e2e:cloud, inside the Firebase emulators) the build
// talks to the Firestore and Auth emulators and only the cloud specs run.
import { defineConfig, devices } from "@playwright/test";

const cloud = process.env.TRACK_E2E_CLOUD === "1";
const port = cloud ? 4181 : 4180;
const env = cloud
  ? { VITE_TRACK_FIREBASE_CONFIG: '{"apiKey":"demo-key","projectId":"demo-track-web"}', VITE_TRACK_FIREBASE_EMULATOR: "127.0.0.1" }
  : { VITE_TRACK_FIREBASE_CONFIG: "off" };

export default defineConfig({
  testDir: "e2e",
  testMatch: cloud ? "**/*.cloud.ts" : "**/*.spec.ts",
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [["github"], ["list"]] : "list",
  use: {
    baseURL: `http://localhost:${port}/`,
    ...devices["Pixel 7"],
    locale: "fr-FR",
    timezoneId: "Europe/Paris",
    trace: "off",
    // The tests start with the terms accepted in this browser; e2e/terms.spec.ts starts without.
    storageState: { cookies: [], origins: [{ origin: `http://localhost:${port}`, localStorage: [
      { name: "track.legalGuest", value: JSON.stringify({ terms: "2.3", privacy: "2.2", acceptedAtMillis: 1_766_000_000_000, appVersion: "e2e" }) },
    ] }] },
  },
  projects: [{ name: "chromium", use: { browserName: "chromium" } }],
  webServer: {
    command: `npx vite build --outDir dist-e2e${cloud ? "-cloud" : ""} && npx vite preview --outDir dist-e2e${cloud ? "-cloud" : ""} --port ${port} --strictPort --bypass-lock`,
    port,
    env,
    reuseExistingServer: false,
    timeout: 120_000,
  },
});
