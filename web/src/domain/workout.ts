// Calculations of WorkoutData.kt and WorkoutLogic.kt (same names, same rules).
import { MAX_RIR, repsInReserve, type Exercise, type Goal, type WorkoutRecord } from "./model.ts";
import { isValidRpe } from "./effort.ts";

/** Epley. A single rep is worth its load (calculate1RM). */
export function calculate1RM(weight: number, reps: number): number {
  if (reps <= 0 || !Number.isFinite(weight) || weight < 0) return 0;
  if (reps === 1) return weight;
  return weight * (1 + reps / 30);
}

export function calculateBodyweight1RM(bodyweightKg: number, addedWeightKg: number, reps: number): number {
  return calculate1RM(Math.max(0, bodyweightKg + addedWeightKg), reps);
}

/** Reps of the estimated 1RM at most; the reserve never takes the total beyond. */
export const MAX_ESTIMATED_REPS = 12;
/** Reps in reserve counted at most (RIR 4, RPE 6). */
export const MAX_COUNTED_RESERVE = 4;

/** Reps of a set taken to failure (Record.countedReps): done + in reserve, 4 at most and never beyond 12 in total.
 * A set of more than 12 reps, or without RIR or RPE, keeps its reps. */
export function countedReps(record: WorkoutRecord): number {
  const raw = repsInReserve(record);
  const reserve = Math.min(raw != null && Number.isFinite(raw) && raw > 0 ? raw : 0, MAX_COUNTED_RESERVE);
  return Math.max(record.reps, Math.min(record.reps + reserve, MAX_ESTIMATED_REPS));
}

/** "Performance" of a set (records, medals, goals): Epley with no rep limit. The reserve of the pro mode counts as in
 * the estimated 1RM: 70 kg × 6 at RPE 8 is worth 70 kg × 8 at RPE 10, so a set shows the same figure everywhere. */
export function calculatePerformance(exercise: Exercise, record: WorkoutRecord): number {
  if (!exercise.isBodyweight) return calculate1RM(record.weight, countedReps(record));
  return calculateBodyweight1RM(record.bodyweightKg > 0 ? record.bodyweightKg : 0, record.weight, countedReps(record));
}

/** Kotlin's Float.toString for the usual weights: always a decimal point ("80.0", "72.5"). */
export const kg = (value: number) => {
  const n = +Math.fround(value).toPrecision(7);
  return Number.isInteger(n) ? `${n}.0` : String(n);
};

export function formatWeightDisplay(exercise: Exercise, record: WorkoutRecord): string {
  if (!exercise.isBodyweight) return `${kg(record.weight)}kg`;
  const bw = record.bodyweightKg > 0 ? record.bodyweightKg : 0;
  const added = record.weight;
  if (bw > 0 && added > 0) return `PDC ${kg(bw)}kg + ${kg(added)}kg`;
  if (bw > 0 && added < 0) return `PDC ${kg(bw)}kg − ${kg(-added)}kg`;
  if (bw > 0) return `PDC ${kg(bw)}kg`;
  if (added > 0) return `PDC + ${kg(added)}kg`;
  if (added < 0) return `PDC − ${kg(-added)}kg`;
  return "PDC";
}

/** Repetitions of a set at most (MAX_REPS): beyond, the PC companion refuses the set on import. */
export const MAX_REPS = 1000;
/** Load entered at most (MAX_WEIGHT_KG: set, goal, bodyweight). Beyond, it is a typing mistake, and a huge value
 * ("1e38") would make the performance infinite and the charts wrong. */
export const MAX_WEIGHT_KG = 9999;

/** Decimal comma or point, from 0 to MAX_WEIGHT_KG (parseWeight). */
export function parseWeight(input: string): number | null {
  const text = input.trim().replace(",", ".");
  if (!/^[+]?(\d+\.?\d*|\.\d+)$/.test(text)) return null;
  const value = Number(text);
  return Number.isFinite(value) && value >= 0 && value <= MAX_WEIGHT_KG ? value : null;
}

/** Load of a bodyweight set (parseBodyweightLoad): negative for an assistance (band, machine), shown as
 * "PDC − 15 kg". Accepts "-15" and "−15". */
export function parseBodyweightLoad(input: string): number | null {
  const text = input.trim().replace(",", ".").replace("\u2212", "-");
  if (!/^[+-]?(\d+\.?\d*|\.\d+)$/.test(text)) return null;
  const value = Number(text);
  return Number.isFinite(value) && Math.abs(value) <= MAX_WEIGHT_KG ? value : null;
}

export function parseTimerDuration(minutes: string, seconds: string): number | null {
  const component = (value: string) => value.trim() === "" ? 0 : /^\d+$/.test(value.trim()) ? Number(value.trim()) : null;
  const min = component(minutes), sec = component(seconds);
  if (min == null || sec == null) return null;
  const total = min * 60 + sec;
  return total >= 1 && total <= 2 ** 31 - 1 ? total : null;
}

export function estimatedWeightForReps(oneRm: number, reps: number): number {
  if (!Number.isFinite(oneRm) || oneRm < 0 || reps <= 0) return 0;
  return reps === 1 ? oneRm : oneRm / (1 + reps / 30);
}

/** Kotlin compares Floats: the same comparison on binary32 values. */
const f32 = Math.fround;

export function recordMatchesGoal(goal: Goal, exercise: Exercise, record: WorkoutRecord): boolean {
  if (record.reps <= 0 || !Number.isFinite(record.weight) || record.weight < 0 ||
    goal.targetReps <= 0 || !Number.isFinite(goal.targetWeight) || goal.targetWeight < 0) return false;
  if (goal.exactMatch) return Math.abs(record.weight - goal.targetWeight) < 0.01 && record.reps === goal.targetReps;
  if (exercise.isBodyweight) {
    // Both efforts compared with the bodyweight of this particular set.
    const bodyweight = Number.isFinite(record.bodyweightKg) && record.bodyweightKg > 0 ? record.bodyweightKg
      : Number.isFinite(exercise.bodyweightKg) && exercise.bodyweightKg > 0 ? exercise.bodyweightKg : null;
    if (bodyweight == null) return record.weight >= goal.targetWeight && record.reps >= goal.targetReps;
    return f32(calculateBodyweight1RM(bodyweight, record.weight, countedReps(record))) >=
      f32(calculateBodyweight1RM(bodyweight, goal.targetWeight, goal.targetReps));
  }
  return f32(calculatePerformance(exercise, record)) >= f32(calculate1RM(goal.targetWeight, goal.targetReps));
}

/** A set as the Android app accepts it from the user (GymViewModel.validRecord). */
/** A set that can be saved (validRecord): a negative load (assistance) only for a bodyweight exercise, as in the
 * history and the cloud format, so an assisted set made on the phone can still be edited here. */
export function validNewRecord(record: WorkoutRecord, exercise: Exercise): boolean {
  return Number.isFinite(record.weight) && (record.weight >= 0 || exercise.isBodyweight) && Number.isFinite(record.bodyweightKg) &&
    record.bodyweightKg >= 0 && Number.isInteger(record.reps) && record.reps > 0 && record.reps <= MAX_REPS &&
    (record.rir == null || (Number.isInteger(record.rir) && record.rir >= 0 && record.rir <= MAX_RIR)) &&
    (record.rpe == null || isValidRpe(record.rpe)) && (record.rir == null || record.rpe == null);
}

export function remainingTimerSeconds(endTimeMs: number, nowMs: number): number {
  const left = Math.max(0, endTimeMs - nowMs);
  return Math.floor(left / 1000) + (left % 1000 > 0 ? 1 : 0);
}
