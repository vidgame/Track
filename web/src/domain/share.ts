// Public share card data (LiftShareData.kt): deliberately excludes body mass, estimated 1RM and private notes.
import type { Exercise, WorkoutRecord } from "./model.ts";

export interface LiftShareData {
  exerciseName: string;
  category: string;
  /** "100 kg", or for a bodyweight exercise only the added or assisted load: "PDC + 10 kg", "PDC − 5 kg", "PDC". */
  load: string;
  repetitions: string;
  date: number;
  isPersonalRecord: boolean;
}

const number = new Intl.NumberFormat("fr-FR", { maximumFractionDigits: 2 });

export function liftShareData(exercise: Exercise, record: WorkoutRecord, isPersonalRecord: boolean): LiftShareData {
  const weight = number.format(exercise.isBodyweight ? Math.abs(record.weight) : record.weight);
  const load = !exercise.isBodyweight ? `${weight} kg`
    : record.weight > 0 ? `PDC + ${weight} kg`
    : record.weight < 0 ? `PDC − ${weight} kg`
    : "PDC";
  return {
    exerciseName: exercise.name,
    category: exercise.category,
    load,
    repetitions: `${record.reps} ${record.reps > 1 ? "répétitions" : "répétition"}`,
    date: record.date,
    isPersonalRecord,
  };
}

/** File name offered when saving the card, as on Android. */
export const liftShareFileName = (data: LiftShareData) => `Track-lift-${data.date}.jpg`;
