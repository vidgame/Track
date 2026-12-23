// Versions of the terms of use and privacy policy, and what the user accepted (LegalTerms.kt, issue #40).
// The site track-44dc4.web.app publishes legal-version.json; the accepted versions are kept in the cloud, in
// users/{uid}.legal_acceptance (the Firestore rules check its fields and impose a server timestamp).

/** Versions accepted when the published file cannot be read (they follow track-site's legal-version.json). */
export const BUNDLED_TERMS_VERSION = "2.3";
export const BUNDLED_PRIVACY_VERSION = "2.2";
export const LEGAL_ACCEPTANCE_FIELD = "legal_acceptance";
/** Public site: presentation, terms, privacy policy, account deletion. */
export const SITE_URL = "https://track-44dc4.web.app/";
export const TERMS_URL = `${SITE_URL}terms.html`;
export const PRIVACY_URL = `${SITE_URL}privacy.html`;
export const LEGAL_VERSION_URL = `${SITE_URL}legal-version.json`;

const VERSION = /^[0-9]{1,4}([.][0-9]{1,4}){0,2}$/;
const MAX_SUMMARY_ITEMS = 12, MAX_SUMMARY_LENGTH = 400;

export interface PublishedLegalVersion {
  terms: string;
  privacy: string;
  requiredTerms: string | null;
  requiredPrivacy: string | null;
  major: boolean;
  /** "YYYY-MM-DD" */
  updatedAt: string | null;
  effectiveAt: string | null;
  summary: string[];
}

/** What the user accepted; acceptedAtMillis is the device time of the click (the server time once in the cloud). */
export interface LegalAcceptance { terms: string; privacy: string; acceptedAtMillis: number; appVersion: string }

export type LegalStatus =
  | { kind: "upToDate" }
  /** Banner: inForce when the date has passed but the site could not be read just now (never blocks offline). */
  | { kind: "notice"; published: PublishedLegalVersion; inForce: boolean }
  /** New agreement required. */
  | { kind: "required"; published: PublishedLegalVersion };

export const isValidLegalVersion = (raw: unknown): raw is string => typeof raw === "string" && VERSION.test(raw);

/** Compares "2", "2.0", "2.1.3" numerically (2 == 2.0, 2.10 > 2.9). */
export function compareLegalVersions(left: string, right: string): number {
  const a = left.trim().split(".").map(n => parseInt(n, 10) || 0), b = right.trim().split(".").map(n => parseInt(n, 10) || 0);
  for (let i = 0; i < Math.max(a.length, b.length); i++) {
    const diff = (a[i] ?? 0) - (b[i] ?? 0);
    if (diff !== 0) return Math.sign(diff);
  }
  return 0;
}

const isDate = (raw: string) => /^\d{4}-\d{2}-\d{2}$/.test(raw) && !Number.isNaN(Date.parse(`${raw}T00:00:00Z`));

/** Reads legal-version.json; an unreadable or inconsistent file gives null (nothing ever blocks on it). */
export function parsePublishedLegalVersion(raw: string): PublishedLegalVersion | null {
  let json: Record<string, unknown>;
  try { json = JSON.parse(raw); } catch { return null; }
  if (!json || typeof json !== "object" || Array.isArray(json)) return null;
  if ((json.schema ?? 1) !== 1) return null;
  const terms = String(json.terms ?? "").trim(), privacy = String(json.privacy ?? "").trim();
  if (!isValidLegalVersion(terms) || !isValidLegalVersion(privacy)) return null;
  const optVersion = (key: string): string | null | undefined => {
    if (json[key] == null) return null;
    const value = String(json[key]).trim();
    return isValidLegalVersion(value) ? value : undefined;
  };
  const requiredTerms = optVersion("requiredTerms"), requiredPrivacy = optVersion("requiredPrivacy");
  if (requiredTerms === undefined || requiredPrivacy === undefined) return null;
  // A required version cannot be newer than the published one.
  if (requiredTerms != null && compareLegalVersions(requiredTerms, terms) > 0) return null;
  if (requiredPrivacy != null && compareLegalVersions(requiredPrivacy, privacy) > 0) return null;
  const effectiveRaw = typeof json.effectiveAt === "string" ? json.effectiveAt.trim() : "";
  // A date present but unreadable: we do not know when to block, the file is ignored.
  if (effectiveRaw && !isDate(effectiveRaw)) return null;
  const updatedRaw = typeof json.termsUpdatedAt === "string" ? json.termsUpdatedAt.trim() : "";
  const summary = Array.isArray(json.summary) ? json.summary : [];
  return {
    terms, privacy, requiredTerms, requiredPrivacy,
    major: json.major === true,
    updatedAt: updatedRaw && isDate(updatedRaw) ? updatedRaw : null,
    effectiveAt: effectiveRaw || null,
    summary: summary.map(s => typeof s === "string" ? s.trim().slice(0, MAX_SUMMARY_LENGTH) : "").filter(Boolean).slice(0, MAX_SUMMARY_ITEMS),
  };
}

/** Versions to have accepted, or null when the publication requires nothing. */
export function requiredVersions(p: PublishedLegalVersion): [string, string] | null {
  if (p.requiredTerms != null || p.requiredPrivacy != null) return [p.requiredTerms ?? "0", p.requiredPrivacy ?? "0"];
  return p.major ? [p.terms, p.privacy] : null;
}

export function covers(accepted: LegalAcceptance | null, published: PublishedLegalVersion): boolean {
  const required = requiredVersions(published);
  if (!required) return true;
  if (!accepted) return false;
  return compareLegalVersions(accepted.terms, required[0]) >= 0 && compareLegalVersions(accepted.privacy, required[1]) >= 0;
}

/** What to show. Without a successful read of the site just now (confirmedOnline), never block. `today` is "YYYY-MM-DD". */
export function legalStatus(published: PublishedLegalVersion | null, accepted: LegalAcceptance | null, today: string, confirmedOnline: boolean): LegalStatus {
  if (!published || covers(accepted, published)) return { kind: "upToDate" };
  const inForce = published.effectiveAt == null || today >= published.effectiveAt;
  return inForce && confirmedOnline ? { kind: "required", published } : { kind: "notice", published, inForce };
}

/** The newest of two acceptances (versions first, then date). */
export function newestLegalAcceptance(first: LegalAcceptance | null, second: LegalAcceptance | null): LegalAcceptance | null {
  if (!first) return second;
  if (!second) return first;
  const byTerms = compareLegalVersions(first.terms, second.terms);
  if (byTerms !== 0) return byTerms > 0 ? first : second;
  const byPrivacy = compareLegalVersions(first.privacy, second.privacy);
  if (byPrivacy !== 0) return byPrivacy > 0 ? first : second;
  return first.acceptedAtMillis >= second.acceptedAtMillis ? first : second;
}

/** True when candidate brings newer versions than reference (so it must be sent to the cloud). */
export function isNewerLegalAcceptance(candidate: LegalAcceptance | null, reference: LegalAcceptance | null): boolean {
  if (!candidate) return false;
  if (!reference) return true;
  const byTerms = compareLegalVersions(candidate.terms, reference.terms);
  return byTerms > 0 || (byTerms === 0 && compareLegalVersions(candidate.privacy, reference.privacy) > 0);
}

/** The published versions, or the bundled ones when the site could not be read (legalVersionsToAccept). */
export const legalVersionsToAccept = (published: PublishedLegalVersion | null): [string, string] =>
  published ? [published.terms, published.privacy] : [BUNDLED_TERMS_VERSION, BUNDLED_PRIVACY_VERSION];

/** Fields sent to the cloud, without accepted_at (server timestamp added by the caller, imposed by the rules). */
export const cloudLegalFields = (a: LegalAcceptance) => ({
  terms_version: a.terms,
  privacy_version: a.privacy,
  app_version: a.appVersion.slice(0, 32),
  client_accepted_at: a.acceptedAtMillis,
});

/** Reads legal_acceptance from users/{uid}; acceptedAtMillis = the server timestamp when known. */
export function parseCloudLegalAcceptance(value: unknown, serverAcceptedAtMillis: number | null): LegalAcceptance | null {
  if (!value || typeof value !== "object") return null;
  const map = value as Record<string, unknown>;
  if (!isValidLegalVersion(map.terms_version) || !isValidLegalVersion(map.privacy_version)) return null;
  const clientAt = typeof map.client_accepted_at === "number" ? map.client_accepted_at : null;
  return { terms: map.terms_version, privacy: map.privacy_version, acceptedAtMillis: serverAcceptedAtMillis ?? clientAt ?? 0,
    appVersion: typeof map.app_version === "string" ? map.app_version : "" };
}
