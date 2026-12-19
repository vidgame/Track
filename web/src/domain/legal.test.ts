// Port of LegalTermsTest.kt.
import { test } from "node:test";
import assert from "node:assert/strict";
import { BUNDLED_PRIVACY_VERSION, BUNDLED_TERMS_VERSION, cloudLegalFields, compareLegalVersions, isNewerLegalAcceptance, isValidLegalVersion,
  legalStatus, legalVersionsToAccept, newestLegalAcceptance, parseCloudLegalAcceptance, parsePublishedLegalVersion, requiredVersions,
  type LegalAcceptance } from "./legal.ts";

const published20 = `{ "schema": 1, "terms": "2.0", "privacy": "2.0", "termsUpdatedAt": "2026-12-04",
  "effectiveAt": "2027-01-03", "major": true, "summary": ["Mentions légales complètes", "  ", "Préavis de 30 jours"] }`;
const published = (json: string) => parsePublishedLegalVersion(json)!;
const accepted = (terms: string, privacy = terms, at = 1): LegalAcceptance => ({ terms, privacy, acceptedAtMillis: at, appVersion: "1.2" });
const beforeEffective = "2026-12-20", effectiveDay = "2027-01-03";

test("versions compare numerically, strict format", () => {
  assert.equal(compareLegalVersions("2", "2.0"), 0);
  assert.equal(compareLegalVersions("2.0", "2.0.0"), 0);
  assert.ok(compareLegalVersions("2.10", "2.9") > 0);
  assert.ok(compareLegalVersions("2.0.1", "2.0") > 0);
  assert.ok(compareLegalVersions("1.9", "2.0") < 0);
  assert.ok(compareLegalVersions("10.0", "9.99") > 0);
  for (const ok of ["2.0", "3", "2.1.4"]) assert.ok(isValidLegalVersion(ok));
  for (const bad of ["2.0-beta", "v2.0", "", "1.2.3.4", null]) assert.ok(!isValidLegalVersion(bad));
});

test("parses the published file, ignores unreadable ones", () => {
  const parsed = published(published20);
  assert.equal(parsed.terms, "2.0");
  assert.equal(parsed.effectiveAt, "2027-01-03");
  assert.equal(parsed.updatedAt, "2026-12-04");
  assert.ok(parsed.major);
  assert.deepEqual(parsed.summary, ["Mentions légales complètes", "Préavis de 30 jours"]);
  assert.deepEqual(requiredVersions(parsed), ["2.0", "2.0"]);
  for (const bad of ["<html>404</html>", "{}", '{"terms":"2.0-beta","privacy":"2.0"}', '{"terms":"2.0","privacy":"2.0","effectiveAt":"03/01/2027"}',
    '{"terms":"2.0","privacy":"2.0","requiredTerms":"3.0"}', '{"schema":2,"terms":"2.0","privacy":"2.0"}']) assert.equal(parsePublishedLegalVersion(bad), null, bad);
  assert.deepEqual(legalStatus(null, null, effectiveDay, true), { kind: "upToDate" });
});

test("statuses: up to date, banner then blocking at the effective date, minor versions, offline", () => {
  assert.equal(legalStatus(published(published20), accepted("2.0"), effectiveDay, true).kind, "upToDate");
  assert.equal(legalStatus(published(published20), accepted("2.1"), effectiveDay, true).kind, "upToDate");
  const site = published(published20.replaceAll('"2.0"', '"2.1"'));
  const before = legalStatus(site, accepted("2.0"), beforeEffective, true);
  assert.deepEqual(before, { kind: "notice", published: site, inForce: false });
  assert.deepEqual(legalStatus(site, accepted("2.0"), effectiveDay, true), { kind: "required", published: site });
  assert.equal(legalStatus(site, accepted("2.1", "2.0"), effectiveDay, true).kind, "required");
  assert.equal(legalStatus(site, accepted("2.1"), effectiveDay, true).kind, "upToDate");
  assert.equal(legalStatus(published(published20), null, beforeEffective, true).kind, "notice");
  assert.equal(legalStatus(published(published20), null, effectiveDay, true).kind, "required");
  const minor = published('{"terms":"2.1","privacy":"2.0","major":false,"effectiveAt":"2027-02-01"}');
  assert.equal(requiredVersions(minor), null);
  assert.equal(legalStatus(minor, accepted("2.0"), "2027-03-01", true).kind, "upToDate");
  const minorAfterMajor = published('{"terms":"2.1","privacy":"2.0","requiredTerms":"2.0","requiredPrivacy":"2.0","major":false,"effectiveAt":"2027-01-03"}');
  assert.equal(legalStatus(minorAfterMajor, accepted("2.0"), "2027-03-01", true).kind, "upToDate");
  assert.equal(legalStatus(minorAfterMajor, accepted("1.0"), "2027-03-01", true).kind, "required");
  assert.deepEqual(legalStatus(published(published20), accepted("1.0"), effectiveDay, false), { kind: "notice", published: published(published20), inForce: true });
  assert.equal(legalStatus(published('{"terms":"3.0","privacy":"3.0","major":true}'), accepted("2.0"), beforeEffective, true).kind, "required");
});

test("newest acceptance wins across devices", () => {
  const phone = accepted("2.1", "2.1", 10), pc = accepted("2.0", "2.0", 20);
  assert.equal(newestLegalAcceptance(phone, pc), phone);
  assert.equal(newestLegalAcceptance(pc, phone), phone);
  assert.equal(newestLegalAcceptance(null, pc), pc);
  assert.deepEqual(newestLegalAcceptance(pc, accepted("2.0", "2.0", 30)), accepted("2.0", "2.0", 30));
  assert.ok(isNewerLegalAcceptance(phone, pc));
  assert.ok(!isNewerLegalAcceptance(pc, phone));
  assert.ok(!isNewerLegalAcceptance(accepted("2.0", "2.0", 99), pc));
  assert.ok(isNewerLegalAcceptance(accepted("2.0", "2.0.1"), pc));
  assert.ok(isNewerLegalAcceptance(pc, null));
  assert.ok(!isNewerLegalAcceptance(null, pc));
});

test("versions to accept, cloud fields", () => {
  assert.deepEqual(legalVersionsToAccept(null), [BUNDLED_TERMS_VERSION, BUNDLED_PRIVACY_VERSION]);
  assert.deepEqual(legalVersionsToAccept(published('{"terms":"2.1","privacy":"2.0.1"}')), ["2.1", "2.0.1"]);
  const acceptance: LegalAcceptance = { terms: "2.0", privacy: "2.0", acceptedAtMillis: 1234, appVersion: "1.2.3-" + "x".repeat(40) };
  const fields = cloudLegalFields(acceptance);
  assert.deepEqual(Object.keys(fields).sort(), ["app_version", "client_accepted_at", "privacy_version", "terms_version"]);
  assert.equal(fields.app_version.length, 32);
  assert.deepEqual(parseCloudLegalAcceptance({ ...fields, accepted_at: "serveur" }, 5678), { terms: "2.0", privacy: "2.0", acceptedAtMillis: 5678, appVersion: fields.app_version });
  assert.equal(parseCloudLegalAcceptance(fields, null)?.acceptedAtMillis, 1234);
  assert.equal(parseCloudLegalAcceptance(null, null), null);
  assert.equal(parseCloudLegalAcceptance({ terms_version: "2.0" }, null), null);
});
