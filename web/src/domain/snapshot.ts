// Reading, checking and writing a snapshot (WorkoutSnapshot.kt, CloudProfileBackup.kt):
//  - fromFields / fromExportJson: rows of the cloud backup or of the app's JSON export;
//  - validate: storage integrity, as on the phone (historical oddities are kept, not refused);
//  - fingerprint: the typed SHA-256 (v2 to v5) the phone writes next to each cloud backup, and legacyFingerprint, the
//    untyped v1 of the very first versions (Java Float.toString), still written in every backup and in the revision.
import { MAX_RIR, type Exercise, type Goal, type Snapshot, type WorkoutRecord } from "./model.ts";
import { isValidRpe } from "./effort.ts";

export const MAX_CLOUD_FAVORITES = 20_000;
type Row = Record<string, unknown>;

class SnapshotError extends Error {}
const fail = (message: string): never => { throw new SnapshotError(message); };
function require(condition: unknown, message: string): asserts condition { if (!condition) fail(message); }

/** Integer field, never truncated (Kotlin: BigDecimal.intValueExact). */
function integer(row: Row, key: string, max = 2 ** 31 - 1): number {
  const value = row[key];
  require(typeof value === "number" && Number.isFinite(value), `Sauvegarde : entier manquant ou invalide pour « ${key} ».`);
  require(Number.isInteger(value) && Math.abs(value) <= max, `Sauvegarde : entier hors limites ou fractionnaire pour « ${key} ».`);
  return value;
}
function float(row: Row, key: string, fallback?: number): number {
  const value = row[key];
  if (typeof value === "number") return value;
  if (fallback !== undefined) return fallback;
  return fail(`Champ absent : ${key}`);
}
const string = (row: Row, key: string) => typeof row[key] === "string" ? row[key] as string : fail(`Sauvegarde : texte manquant pour « ${key} ».`);
const bool = (row: Row, key: string, fallback: boolean) => typeof row[key] === "boolean" ? row[key] as boolean : fallback;
const present = (row: Row, key: string) => row[key] !== undefined && row[key] !== null;

export function fromFields(exercises: Row[], records: Row[], goals: Row[]): Snapshot {
  return {
    exercises: exercises.map((e): Exercise => ({
      id: integer(e, "id"), name: string(e, "name"), category: string(e, "category"),
      isBodyweight: bool(e, "isBodyweight", false), bodyweightKg: float(e, "bodyweightKg", 0),
    })),
    records: records.map((r): WorkoutRecord => ({
      id: integer(r, "id"), exerciseId: integer(r, "exerciseId"), date: integer(r, "date", Number.MAX_SAFE_INTEGER),
      weight: float(r, "weight"), reps: integer(r, "reps"), bodyweightKg: float(r, "bodyweightKg", 0),
      note: typeof r.note === "string" ? r.note : null,
      rir: present(r, "rir") ? integer(r, "rir") : null,
      rpe: present(r, "rpe") ? float(r, "rpe") : null,
    })),
    goals: goals.map((g): Goal => ({
      id: string(g, "id"), name: string(g, "name"),
      targetWeight: typeof g.targetWeight === "number" ? g.targetWeight : float(g, "target"),
      targetReps: present(g, "targetReps") ? integer(g, "targetReps") : 1,
      isCompleted: bool(g, "isCompleted", false),
      linkedExerciseId: present(g, "linkedExerciseId") ? integer(g, "linkedExerciseId") : null,
      autoValidate: bool(g, "autoValidate", true), exactMatch: bool(g, "exactMatch", false),
    })),
    currentBodyweightKg: null,
    favoriteRecordIds: null,
  };
}

/** Profile fields kept next to the backup (withCloudProfile): bodyweight and favorites limited to existing sets. */
export function withCloudProfile(s: Snapshot, fields: Row, favoritesKey = "favorite_record_ids"): Snapshot {
  const weight = fields.currentBodyweightKg;
  require(weight == null || (typeof weight === "number" && Number.isFinite(weight) && weight >= 0), "Sauvegarde : poids du profil invalide.");
  const raw = fields[favoritesKey];
  require(raw == null || Array.isArray(raw), "Sauvegarde : favoris invalides.");
  const favorites = raw == null ? null : (raw as unknown[]).map(id => {
    require(typeof id === "number" && Number.isInteger(id), "Sauvegarde : favori invalide.");
    return id as number;
  });
  return { ...s, currentBodyweightKg: weight == null ? null : weight as number, favoriteRecordIds: favorites && existingFavorites(s, favorites) };
}

/** Favorites limited to existing sets, sorted (existingFavorites). */
export function existingFavorites(s: Snapshot, ids: Iterable<number>): number[] {
  const known = new Set(s.records.map(r => r.id));
  return [...new Set([...ids].filter(id => known.has(id)))].sort((a, b) => a - b);
}

export function validate(s: Snapshot): void {
  require(s.currentBodyweightKg == null || (Number.isFinite(s.currentBodyweightKg) && s.currentBodyweightKg >= 0), "Sauvegarde : poids du profil invalide.");
  const unique = <T>(list: T[]) => new Set(list).size === list.length;
  require(unique(s.exercises.map(e => e.id)), "Sauvegarde : identifiants d'exercices en double.");
  require(unique(s.records.map(r => r.id)), "Sauvegarde : identifiants de séries en double.");
  require(unique(s.goals.map(g => g.id)), "Sauvegarde : identifiants d'objectifs en double.");
  for (const e of s.exercises) {
    require(e.id > 0, `Sauvegarde : identifiant invalide pour l'exercice « ${e.name} ».`);
    require(Number.isFinite(e.bodyweightKg), `Sauvegarde : poids du corps invalide pour l'exercice « ${e.name} ».`);
  }
  for (const r of s.records) {
    require(r.id > 0, `Sauvegarde : identifiant invalide pour une série de l'exercice ${r.exerciseId}.`);
    require(Number.isFinite(r.weight) && Number.isFinite(r.bodyweightKg), `Sauvegarde : poids invalide dans la série ${r.id} (exercice ${r.exerciseId}).`);
    require(r.rir == null || (r.rir >= 0 && r.rir <= MAX_RIR), `Sauvegarde : RIR invalide dans la série ${r.id} (exercice ${r.exerciseId}).`);
    require(r.rpe == null || isValidRpe(r.rpe), `Sauvegarde : RPE invalide dans la série ${r.id} (exercice ${r.exerciseId}).`);
    require(r.rir == null || r.rpe == null, `Sauvegarde : RIR et RPE à la fois dans la série ${r.id} (exercice ${r.exerciseId}).`);
  }
  if (s.favoriteRecordIds) {
    require(s.favoriteRecordIds.length <= MAX_CLOUD_FAVORITES, "Sauvegarde : trop de favoris.");
    const ids = new Set(s.records.map(r => r.id));
    require(s.favoriteRecordIds.every(id => ids.has(id)), "Sauvegarde : favori sans série correspondante.");
  }
  for (const g of s.goals) {
    require(g.id.trim() !== "", `Sauvegarde : identifiant manquant pour l'objectif « ${g.name} ».`);
    require(Number.isFinite(g.targetWeight), `Sauvegarde : poids invalide pour l'objectif « ${g.name} ».`);
  }
}

// ---------- JSON export (Profile → Export data on the phone; read by the PC app) ----------

const byId = <T extends { id: number }>(list: T[]) => list.toSorted((a, b) => a.id - b.id);

/** Same document as GymViewModel.dataExport(): track-desktop imports it, the PWA reads it back. */
export function toExportJson(s: Snapshot, now = new Date()): string {
  return JSON.stringify({
    exercises: byId(s.exercises).map(e => ({ id: e.id, name: e.name, category: e.category, isBodyweight: e.isBodyweight, bodyweightKg: e.bodyweightKg })),
    records: byId(s.records).map(r => ({ id: r.id, exerciseId: r.exerciseId, date: r.date, weight: r.weight, reps: r.reps,
      bodyweightKg: r.bodyweightKg, note: r.note, rir: r.rir, rpe: r.rpe })),
    goals: s.goals.toSorted((a, b) => (a.id < b.id ? -1 : 1)).map(g => ({ id: g.id, name: g.name, targetWeight: g.targetWeight,
      targetReps: g.targetReps, isCompleted: g.isCompleted, linkedExerciseId: g.linkedExerciseId, autoValidate: g.autoValidate, exactMatch: g.exactMatch })),
    exportedAt: now.toISOString(),
    timezone: Intl.DateTimeFormat().resolvedOptions().timeZone,
    activityScope: "device",
    weightUnit: "kg",
    recordDateUnit: "Unix milliseconds",
    currentBodyweightKg: s.currentBodyweightKg ?? 0,
    favoriteRecordIds: s.favoriteRecordIds ?? [],
    dailyActivity: [],
    schemaVersion: 1,
  }, null, 2);
}

/** Reads a JSON export of the phone (or of this site), checked like a backup. */
export function fromExportJson(text: string): Snapshot {
  let json: Row;
  try { json = JSON.parse(text); } catch { return fail("Ce fichier n’est pas un export JSON de Track."); }
  require(json && typeof json === "object" && Array.isArray(json.exercises) && Array.isArray(json.records),
    "Ce fichier n’est pas un export JSON de Track.");
  require(json.schemaVersion == null || json.schemaVersion === 1, "Export d’une version de Track plus récente : mets le site à jour.");
  const rows = (value: unknown) => (Array.isArray(value) ? value : []).filter(v => v && typeof v === "object") as Row[];
  // The phone exports a weight of 0 when none is set: no profile weight then, as in the app.
  const weight = typeof json.currentBodyweightKg === "number" && json.currentBodyweightKg > 0 ? json.currentBodyweightKg : null;
  const snapshot = withCloudProfile(fromFields(rows(json.exercises), rows(json.records), rows(json.goals)),
    { currentBodyweightKg: weight, favoriteRecordIds: json.favoriteRecordIds ?? null }, "favoriteRecordIds");
  validate(snapshot);
  return snapshot;
}

// ---------- typed fingerprint (v2 to v5) ----------

type Field = { kind: "n" } | { kind: "s"; value: string } | { kind: "f"; value: number } | { kind: "b"; value: boolean } | { kind: "i"; value: number };
const S = (value: string): Field => ({ kind: "s", value });
const F = (value: number): Field => ({ kind: "f", value });
const B = (value: boolean): Field => ({ kind: "b", value });
const I = (value: number | null): Field => value == null ? { kind: "n" } : { kind: "i", value };
const N = (value: string | null): Field => value == null ? { kind: "n" } : S(value);
const Fn = (value: number | null): Field => value == null ? { kind: "n" } : F(value);

/** Java's Float.floatToIntBits, as 8 hexadecimal digits. */
function floatBits(value: number): string {
  const view = new DataView(new ArrayBuffer(4));
  view.setFloat32(0, value);
  return view.getUint32(0).toString(16).padStart(8, "0");
}

function encodeFields(fields: Field[]): Uint8Array {
  const encoder = new TextEncoder();
  const parts: Uint8Array[] = [];
  for (const f of fields) {
    const text = f.kind === "n" ? "" : f.kind === "f" ? floatBits(f.value) : String(f.value);
    const bytes = encoder.encode(text);
    parts.push(encoder.encode(`${f.kind}${bytes.length}:`), bytes);
  }
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let offset = 0;
  for (const p of parts) { out.set(p, offset); offset += p.length; }
  return out;
}

/** Fields hashed by WorkoutSnapshot.fingerprint(version = 2), in the same order, and the version prefix. */
export function fingerprintFields(s: Snapshot): { fields: Field[]; prefix: string } {
  const fields: Field[] = [S("exercises")];
  for (const e of byId(s.exercises)) fields.push(I(e.id), S(e.name), S(e.category), B(e.isBodyweight), F(e.bodyweightKg));
  fields.push(S("records"));
  const records = byId(s.records);
  for (const r of records) fields.push(I(r.id), I(r.exerciseId), I(r.date), F(r.weight), I(r.reps), F(r.bodyweightKg), N(r.note));
  fields.push(S("goals"));
  // Kotlin sorts goal ids with String.compareTo (UTF-16 code units), like JavaScript's default comparison.
  for (const g of s.goals.toSorted((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))) {
    fields.push(S(g.id), S(g.name), F(g.targetWeight), I(g.targetReps), B(g.isCompleted), I(g.linkedExerciseId), B(g.autoValidate), B(g.exactMatch));
  }
  if (s.currentBodyweightKg != null) fields.push(S("currentBodyweightKg"), F(s.currentBodyweightKg));
  const favorites = [...(s.favoriteRecordIds ?? [])].sort((a, b) => a - b);
  if (favorites.length) fields.push(S("favoriteRecordIds"), ...favorites.map(I));
  const rir = records.filter(r => r.rir != null), rpe = records.filter(r => r.rpe != null);
  if (rir.length) { fields.push(S("rir")); for (const r of rir) fields.push(I(r.id), I(r.rir)); }
  if (rpe.length) { fields.push(S("rpe")); for (const r of rpe) fields.push(I(r.id), Fn(r.rpe)); }
  const prefix = rir.length || rpe.length ? "v5:" : favorites.length ? "v4:" : s.currentBodyweightKg == null ? "v2:" : "v3:";
  return { fields, prefix };
}

const hex = (bytes: ArrayBuffer) => [...new Uint8Array(bytes)].map(b => b.toString(16).padStart(2, "0")).join("");

export async function fingerprint(s: Snapshot): Promise<string> {
  const { fields, prefix } = fingerprintFields(s);
  return prefix + hex(await crypto.subtle.digest("SHA-256", encodeFields(fields) as BufferSource));
}

/**
 * Java's Float.toString of the binary32 value (track-desktop/src/integrity.rs, java_float): the fewest significant
 * digits (at least two outside [10^-3, 10^7)) that round back to the same float, ties to even.
 */
export function javaFloat(value: number): string {
  const f = Math.fround(value);
  if (!Number.isFinite(f)) throw new SnapshotError("Poids non fini dans la sauvegarde.");
  if (f === 0) return Object.is(f, -0) ? "-0.0" : "0.0";
  const view = new DataView(new ArrayBuffer(4));
  view.setFloat32(0, Math.abs(f));
  const bits = view.getUint32(0);
  const exp = (bits >>> 23) & 255;
  const mantissa = BigInt((bits & 0x7f_ffff) + (exp !== 0 ? 0x80_0000 : 0));
  const power = exp !== 0 ? exp - 150 : -149;
  const numerator = power >= 0 ? mantissa << BigInt(power) : mantissa;
  const denominator = power < 0 ? 1n << BigInt(-power) : 1n;
  const abs = Math.abs(f);
  const decimalExponent = Math.floor(Math.log10(abs));
  const inFixedRange = abs >= 1e-3 && abs < 1e7;
  let shortest = f;
  for (let p = inFixedRange ? 1 : 2; p <= 9; p++) {
    const scale = p - 1 - decimalExponent;
    const n = scale >= 0 ? numerator * 10n ** BigInt(scale) : numerator;
    const d = scale < 0 ? denominator * 10n ** BigInt(-scale) : denominator;
    let rounded = n / d;
    const twice = (n % d) * 2n;
    if (twice > d || (twice === d && rounded % 2n !== 0n)) rounded += 1n;
    const candidate = Number(`${f < 0 ? "-" : ""}${rounded}e${-scale}`);
    if (Math.fround(candidate) === f) { shortest = candidate; break; }
  }
  if (Math.abs(shortest) >= 1e-3 && Math.abs(shortest) < 1e7) {
    const fixed = String(shortest);
    return fixed.includes(".") ? fixed : `${fixed}.0`;
  }
  const [m, e] = shortest.toExponential().split("e");
  return `${m}${m.includes(".") ? "" : ".0"}E${Number(e)}`;
}

/** The untyped v1 fingerprint (WorkoutSnapshot.fingerprint(version = 1)): workouts only, Java strings, "<null>". */
export async function legacyFingerprint(s: Snapshot): Promise<string> {
  const encoder = new TextEncoder();
  const parts: Uint8Array[] = [];
  const field = (value: string | number | boolean | null, isFloat = false) => {
    const text = value == null ? "<null>" : isFloat ? javaFloat(value as number) : String(value);
    const bytes = encoder.encode(text);
    parts.push(encoder.encode(`${bytes.length}:`), bytes);
  };
  field("exercises");
  for (const e of byId(s.exercises)) { field(e.id); field(e.name); field(e.category); field(e.isBodyweight); field(e.bodyweightKg, true); }
  field("records");
  for (const r of byId(s.records)) {
    field(r.id); field(r.exerciseId); field(r.date); field(r.weight, true); field(r.reps); field(r.bodyweightKg, true); field(r.note);
  }
  field("goals");
  for (const g of s.goals.toSorted((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))) {
    field(g.id); field(g.name); field(g.targetWeight, true); field(g.targetReps); field(g.isCompleted);
    field(g.linkedExerciseId); field(g.autoValidate); field(g.exactMatch);
  }
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let offset = 0;
  for (const p of parts) { out.set(p, offset); offset += p.length; }
  return hex(await crypto.subtle.digest("SHA-256", out as BufferSource));
}

export const withoutFavorites = (s: Snapshot): Snapshot => ({ ...s, favoriteRecordIds: null });
export const withoutEffort = (s: Snapshot): Snapshot =>
  ({ ...s, records: s.records.map(r => (r.rir == null && r.rpe == null ? r : { ...r, rir: null, rpe: null })) });
export const withoutProfile = (s: Snapshot): Snapshot => ({ ...s, currentBodyweightKg: null });

export const hasEffort = (s: Snapshot) => s.records.some(r => r.rir != null || r.rpe != null);

/** matchesStoredFingerprint: v5 to v2, else the untyped v1. */
export async function matchesStoredFingerprint(s: Snapshot, stored: string | null | undefined): Promise<boolean> {
  if (!stored) return false;
  if (stored.startsWith("v5:")) return stored === await fingerprint(s);
  if (stored.startsWith("v4:")) return stored === await fingerprint(withoutEffort(s));
  if (stored.startsWith("v3:")) return stored === await fingerprint(withoutFavorites(withoutEffort(s)));
  if (stored.startsWith("v2:")) return stored === await fingerprint(withoutProfile(withoutFavorites(withoutEffort(s))));
  return stored === await legacyFingerprint(s);
}

export { SnapshotError };
