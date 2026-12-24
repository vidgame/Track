// Copies kept before data is replaced, and what a version of the data contains (RestoreCopies.kt on the phone).
import type { Snapshot } from "./model.ts";

/** What a version of the data contains, to recognize it before choosing. */
export interface DataSummary { exercises: number; records: number; goals: number; lastRecordAt: number | null }

export const dataSummary = (s: Snapshot): DataSummary => ({
  exercises: s.exercises.length, records: s.records.length, goals: s.goals.length,
  lastRecordAt: s.records.reduce<number | null>((last, r) => last == null || r.date > last ? r.date : last, null),
});

// Non-breaking spaces: a number stays with its word.
const count = (n: number, name: string) => `${n.toLocaleString("fr-FR")}\u00A0${name}${n > 1 ? "s" : ""}`;
export const summaryLabel = (s: DataSummary) =>
  [count(s.exercises, "exercice"), count(s.records, "série"), ...s.goals ? [count(s.goals, "objectif")] : []].join(" · ");

export interface RestoreCopy {
  key: string; at: number; source: string; snapshot: Snapshot;
  /** Replaced at the user's request; false for a sync. Absent from the copies of older versions. */
  requested?: boolean;
  /** Only for a cloud backup replaced by this browser: its account, the only one it is offered to, and its fingerprint. */
  owner?: string; fingerprint?: string;
}

/** Copies kept per kind (KEPT_RESTORE_BACKUPS on the phone). */
export const KEPT_RESTORE_BACKUPS = 3;

/** Labels of the replacements made by the sync itself. */
export const SYNC_SOURCES = { cloud: "sauvegarde cloud", merge: "fusion avec le cloud", favorites: "favoris du cloud" } as const;
const isRequested = (c: RestoreCopy) => c.requested ?? !(Object.values(SYNC_SOURCES) as string[]).includes(c.source);

/** Keys to delete. Automatic copies are counted apart: a few syncs never push out the version the user just replaced. */
export function staleCopies(copies: RestoreCopy[]): string[] {
  const kept = new Map<string, number>();
  return [...copies].sort((a, b) => b.at - a.at).filter(c => {
    const kind = `${isRequested(c)}:${c.owner ?? ""}`, rank = kept.get(kind) ?? 0;
    kept.set(kind, rank + 1);
    return rank >= KEPT_RESTORE_BACKUPS;
  }).map(c => c.key);
}

/** Copies offered to `account` (null for a guest), the most recent first. */
export const copiesFor = (copies: RestoreCopy[], account: string | null) =>
  copies.filter(c => c.owner == null || c.owner === account).sort((a, b) => b.at - a.at);
