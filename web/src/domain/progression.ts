// Progression score and estimated 1RM (ProgressionScore.kt, docs/estimation-1rm.md).
import { groupBy, repsInReserve, type Exercise, type WorkoutRecord } from "./model.ts";
import { dayKey } from "./history.ts";

export interface ProgressionLevel { title: string; minimumPoints: number }
export const PROGRESSION_LEVELS: ProgressionLevel[] = [
  { title: "Débutant", minimumPoints: 0 },
  { title: "Régulier", minimumPoints: 75 },
  { title: "Confirmé", minimumPoints: 200 },
  { title: "Avancé", minimumPoints: 500 },
  { title: "Athlète", minimumPoints: 1000 },
];

/** Reps (done + in reserve) counted at most by the estimated 1RM. */
export const MAX_ESTIMATED_REPS = 12;
/** Reps in reserve counted at most (RIR 4, RPE 6). */
export const MAX_COUNTED_RESERVE = 4;

/** Estimated 1RM shared by Android and the PC: Epley on 1 to 12 reps; null when the set allows no estimate. */
export function estimatedOneRepMax(exercise: Exercise, record: WorkoutRecord): number | null {
  if (!Number.isInteger(record.reps) || record.reps < 1 || record.reps > MAX_ESTIMATED_REPS || !Number.isFinite(record.weight)) return null;
  let load: number;
  if (exercise.isBodyweight) {
    if (!Number.isFinite(record.bodyweightKg) || record.bodyweightKg <= 0) return null;
    // Kotlin adds a Double and a Float: the same binary32 values here.
    load = Math.max(0, Math.fround(record.bodyweightKg) + Math.fround(record.weight));
  } else load = Math.fround(record.weight);
  const reserveRaw = repsInReserve(record);
  const reserve = Math.min(reserveRaw != null && Number.isFinite(reserveRaw) && reserveRaw > 0 ? reserveRaw : 0, MAX_COUNTED_RESERVE);
  const reps = Math.min(record.reps + reserve, MAX_ESTIMATED_REPS);
  return reps === 1 ? load : load * (1 + reps / 30);
}

export interface ExerciseProgression { exercise: Exercise; points: number }
export interface ProgressionScore {
  points: number;
  exercises: ExerciseProgression[];
  level: ProgressionLevel;
  nextLevel: ProgressionLevel | null;
  /** 0 to 1 between the current level and the next. */
  progress: number;
}

/** Each exercise gives its improvement from its first day's best estimated 1RM, capped at 100 points. */
export function calculateProgressionScore(exercises: Exercise[], records: WorkoutRecord[], timeZone?: string): ProgressionScore {
  const byExercise = groupBy(records, r => r.exerciseId);
  const list: ExerciseProgression[] = [];
  for (const exercise of exercises) {
    const dailyBests = new Map<string, number>();
    for (const record of byExercise.get(exercise.id) ?? []) {
      if (record.date <= 0) continue;
      const value = estimatedOneRepMax(exercise, record);
      if (value == null || !Number.isFinite(value) || value <= 0) continue;
      const day = dayKey(record.date, timeZone);
      dailyBests.set(day, Math.max(dailyBests.get(day) ?? 0, value));
    }
    if (dailyBests.size < 2) continue;
    const firstDay = [...dailyBests.keys()].sort()[0];
    const baseline = dailyBests.get(firstDay)!;
    const best = Math.max(...dailyBests.values());
    list.push({ exercise, points: Math.min(100, Math.max(0, (best / baseline - 1) * 100)) });
  }
  list.sort((a, b) => b.points - a.points || (a.exercise.name < b.exercise.name ? -1 : a.exercise.name > b.exercise.name ? 1 : 0));
  const points = Math.floor(list.reduce((sum, p) => sum + p.points, 0) + 0.00001);
  const levelIndex = PROGRESSION_LEVELS.findLastIndex(l => points >= l.minimumPoints);
  const level = PROGRESSION_LEVELS[levelIndex];
  const nextLevel = PROGRESSION_LEVELS[levelIndex + 1] ?? null;
  const progress = nextLevel
    ? Math.min(1, Math.max(0, (points - level.minimumPoints) / (nextLevel.minimumPoints - level.minimumPoints))) : 1;
  return { points, exercises: list, level, nextLevel, progress };
}

/** "Débutant · 0 pts → Régulier · 50 pts" (ProgressionScore.progressScale). */
export const progressScale = (s: ProgressionScore) => s.nextLevel
  ? `${s.level.title} · ${s.level.minimumPoints} pts → ${s.nextLevel.title} · ${s.nextLevel.minimumPoints} pts`
  : `${s.level.title} · ${s.level.minimumPoints} pts`;

/** "Palier Débutant → Régulier : 12 / 50 pts · 24,0 %" (ProgressionScore.progressLabel). */
export const progressLabel = (s: ProgressionScore) => s.nextLevel
  ? `Palier ${s.level.title} → ${s.nextLevel.title} : ${s.points - s.level.minimumPoints} / ${s.nextLevel.minimumPoints - s.level.minimumPoints} pts · ${(s.progress * 100).toLocaleString("fr-FR", { minimumFractionDigits: 1, maximumFractionDigits: 1 })} %`
  : "Tous les niveaux atteints";
