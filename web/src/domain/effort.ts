// Pro mode: RIR (reps in reserve) or RPE (perceived effort), never both (SetEffort.kt).
import { MAX_RIR, MAX_RPE, MIN_RPE, type WorkoutRecord } from "./model.ts";

export type EffortScale = "RIR" | "RPE";

/** RPE from 1 to 10 by 0.5 (8; 8.5; 9…). */
export const isValidRpe = (value: number) =>
  Number.isFinite(value) && value >= MIN_RPE && value <= MAX_RPE && (value * 2) % 1 === 0;

export function parseRpe(input: string): number | null {
  const text = input.trim().replace(",", ".");
  if (!/^\d+(\.\d*)?$/.test(text)) return null;
  const value = Number(text);
  return isValidRpe(value) ? value : null;
}

/** "8", "8,5" (French decimal comma). */
export const formatRpe = (value: number) => value % 1 === 0 ? String(value) : value.toFixed(1).replace(".", ",");

/** "RIR 2", "RPE 8,5", or null when nothing was noted. */
export function effortLabel(r: WorkoutRecord): string | null {
  if (r.rir != null) return `RIR ${r.rir}`;
  if (r.rpe != null) return `RPE ${formatRpe(r.rpe)}`;
  return null;
}

export interface SetEffort { rir: number | null; rpe: number | null }

/** Empty input: nothing noted; null: invalid input (parseSetEffort). */
export function parseSetEffort(scale: EffortScale, input: string): SetEffort | null {
  const text = input.trim();
  if (!text) return { rir: null, rpe: null };
  if (scale === "RIR") {
    if (!/^\d+$/.test(text)) return null;
    const rir = Number(text);
    return rir <= MAX_RIR ? { rir, rpe: null } : null;
  }
  const rpe = parseRpe(text);
  return rpe == null ? null : { rir: null, rpe };
}
