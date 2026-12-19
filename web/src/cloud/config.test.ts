import assert from "node:assert/strict";
import { test } from "node:test";
import { parseCloudConfig } from "./config.ts";

test("configuration: web config or the Android google-services.json", () => {
  const config = parseCloudConfig(JSON.stringify({ apiKey: "key-1", projectId: "demo-track" }))!;
  assert.equal(config.authDomain, "demo-track.firebaseapp.com");
  const android = parseCloudConfig(JSON.stringify({ project_info: { project_id: "p-1" }, client: [{ api_key: [{ current_key: "AIza_x" }] }] }));
  assert.deepEqual(android, { projectId: "p-1", apiKey: "AIza_x", authDomain: "p-1.firebaseapp.com" });
  assert.equal(parseCloudConfig(JSON.stringify({ apiKey: "a/b", projectId: "p" })), null);
  assert.equal(parseCloudConfig("not json"), null);
  assert.equal(parseCloudConfig(undefined), null);
});
