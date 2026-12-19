// Track's data model, as stored by the Android app (WorkoutData.kt, WorkoutLogic.kt, WorkoutSnapshot.kt).
// Field names are those of the cloud backup and of the JSON export: a snapshot read from either one is used as is.

/** An exercise (Room table "exercises"). */
export interface Exercise {
  id: number;
  name: string;
  /** Name of an entry of CATEGORIES ("Pecs", "Dos"…), stored in French. */
  category: string;
  isBodyweight: boolean;
  bodyweightKg: number;
}

/** A set ("Record" in Kotlin, renamed here: Record is a built-in TypeScript type). */
export interface WorkoutRecord {
  id: number;
  exerciseId: number;
  /** Unix milliseconds. */
  date: number;
  /** Load in kg; for a bodyweight exercise the added weight (negative: assistance). */
  weight: number;
  reps: number;
  /** Bodyweight recorded with the set (bodyweight exercises), 0 when unknown. */
  bodyweightKg: number;
  note: string | null;
  /** Reps in reserve (pro mode), 0 to 10. Never with rpe. */
  rir: number | null;
  /** Perceived effort (pro mode), 1 to 10 by 0.5. Never with rir. */
  rpe: number | null;
}

export interface Goal {
  id: string;
  name: string;
  targetWeight: number;
  targetReps: number;
  isCompleted: boolean;
  linkedExerciseId: number | null;
  autoValidate: boolean;
  exactMatch: boolean;
}

/** Everything the app keeps for one account (WorkoutSnapshot.kt). */
export interface Snapshot {
  exercises: Exercise[];
  records: WorkoutRecord[];
  goals: Goal[];
  currentBodyweightKg: number | null;
  /** null: unknown (backup from a version without favorites), not the same as an empty list. */
  favoriteRecordIds: number[] | null;
}

export const emptySnapshot = (): Snapshot =>
  ({ exercises: [], records: [], goals: [], currentBodyweightKg: null, favoriteRecordIds: [] });

export const isEmptySnapshot = (s: Snapshot) =>
  !s.exercises.length && !s.records.length && !s.goals.length && (s.currentBodyweightKg ?? 0) === 0;

export const MAX_RIR = 10;
export const MIN_RPE = 1;
export const MAX_RPE = 10;

/** Reps still possible according to the RIR or the RPE (10 − RPE); null without either (Record.repsInReserve). */
export const repsInReserve = (r: WorkoutRecord): number | null => r.rir ?? (r.rpe == null ? null : MAX_RPE - r.rpe);

/** Map.groupBy, which older phones (Safari before 17.4) lack. */
export function groupBy<T, K>(list: Iterable<T>, key: (item: T) => K): Map<K, T[]> {
  const out = new Map<K, T[]>();
  for (const item of list) {
    const k = key(item);
    const group = out.get(k);
    if (group) group.push(item); else out.set(k, [item]);
  }
  return out;
}
