import assert from "node:assert/strict";
import { test } from "node:test";
import { authDomainFor, parseCloudConfig, resolveCloudConfig, TRACK_FIREBASE_WEB_CONFIG } from "./config.ts";

test("configuration: web config or the Android google-services.json", () => {
  const config = parseCloudConfig(JSON.stringify({ apiKey: "key-1", projectId: "demo-track" }))!;
  assert.equal(config.authDomain, "demo-track.firebaseapp.com");
  const android = parseCloudConfig(JSON.stringify({ project_info: { project_id: "p-1" }, client: [{ api_key: [{ current_key: "AIza_x" }] }] }));
  assert.deepEqual(android, { projectId: "p-1", apiKey: "AIza_x", authDomain: "p-1.firebaseapp.com" });
  assert.equal(parseCloudConfig(JSON.stringify({ apiKey: "a/b", projectId: "p" })), null);
  assert.equal(parseCloudConfig("not json"), null);
  assert.equal(parseCloudConfig(undefined), null);
});

test("configuration: Track's project by default, none with \"off\"", () => {
  assert.deepEqual(resolveCloudConfig(undefined), TRACK_FIREBASE_WEB_CONFIG);
  assert.deepEqual(resolveCloudConfig("  "), TRACK_FIREBASE_WEB_CONFIG);
  assert.equal(resolveCloudConfig("off"), null);
  assert.equal(resolveCloudConfig(JSON.stringify({ apiKey: "key-1", projectId: "demo-track" }))?.projectId, "demo-track");
  assert.equal(resolveCloudConfig("not json"), null);
});

test("configuration: the page's own domain signs in when it is a Firebase Hosting domain of the project", () => {
  const config = resolveCloudConfig(undefined)!;
  assert.equal(authDomainFor(config, "track-44dc4.web.app"), "track-44dc4.web.app");
  assert.equal(authDomainFor(config, "track-44dc4.firebaseapp.com"), "track-44dc4.firebaseapp.com");
  assert.equal(authDomainFor(config, "vidgame.github.io"), "track-44dc4.firebaseapp.com");
  assert.equal(authDomainFor(config, "other.web.app"), "track-44dc4.firebaseapp.com");
});
