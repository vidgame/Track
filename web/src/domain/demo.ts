// Deterministic demo data (port of track-desktop demo.rs, with the app's muscle groups): 24 weeks of training on
// 8 exercises, for screenshots and end-to-end tests. Never offered in the app: it would mix with real data.
import type { Exercise, Goal, Snapshot, WorkoutRecord } from "./model.ts";

const DAY = 86_400_000;

export function demoSnapshot(now = Date.now()): Snapshot {
  let seed = 42;
  const random = () => { seed = Number((BigInt(seed) * 1_664_525n + 1_013_904_223n) & 0xffff_ffffn); return seed / 4_294_967_296; };
  const exercise = (id: number, name: string, category: string, isBodyweight = false): Exercise =>
    ({ id, name, category, isBodyweight, bodyweightKg: 0 });
  const exercises = [
    exercise(1, "Développé couché", "Pecs"), exercise(2, "Squat", "Jambes"), exercise(3, "Tractions lestées", "Dos", true),
    exercise(4, "Développé militaire", "Épaules"), exercise(5, "Rowing barre", "Dos"), exercise(6, "Curl incliné", "Bras"),
    exercise(7, "Extension triceps", "Bras"), exercise(8, "Soulevé de terre", "Jambes"),
  ];
  const START = [0, 55, 75, 5, 30, 40, 12, 22, 90], SLOPE = [0, 0.75, 1, 0.4, 0.35, 0.55, 0.15, 0.2, 1.1];
  const noon = new Date(now); noon.setHours(12, 0, 0, 0);
  const records: WorkoutRecord[] = [];
  let id = 1, bodyweight = 77;
  for (let i = 167; i >= 0; i--) {
    const day = new Date(noon.getTime() - i * DAY); day.setHours(12, 0, 0, 0);
    const week = (167 - i) / 7;
    bodyweight = Math.round((77 + week * 0.04 + random() * 0.5) * 10) / 10;
    const weekday = day.getDay();
    if (![1, 3, 5, 6].includes(weekday)) continue;
    const plan = weekday % 2 === 1 ? [1, 3, 4, 6, 7] : [2, 5, 8];
    plan.forEach((ex, position) => {
      for (let s = 0; s < 3; s++) {
        const weight = Math.round((START[ex] + week * SLOPE[ex] + random() * 2) / 2.5) * 2.5;
        const reps = 6 + Math.floor(random() * 5);
        const note = s === 2 && random() > 0.7 ? "Dernière série difficile, technique propre." : null;
        const date = day.getTime() - 6 * 3_600_000 + position * 15 * 60_000 + s * 3 * 60_000;
        // A few recent sets carry an effort rating, as in pro mode.
        const rir = i < 21 && ex === 1 ? Math.max(0, 3 - s) : null;
        records.push({ id: id++, exerciseId: ex, date, weight: Math.fround(weight), reps,
          bodyweightKg: exercises[ex - 1].isBodyweight ? Math.fround(bodyweight) : 0, note, rir, rpe: null });
      }
    });
  }
  const goals: Goal[] = [
    { id: "demo-bench-100", name: "Développé couché 100 kg", targetWeight: 100, targetReps: 1, isCompleted: false, linkedExerciseId: 1, autoValidate: true, exactMatch: false },
    { id: "demo-squat-120", name: "Squat 120 kg × 5", targetWeight: 120, targetReps: 5, isCompleted: false, linkedExerciseId: 2, autoValidate: true, exactMatch: true },
    { id: "demo-pullups", name: "10 tractions strictes", targetWeight: 0, targetReps: 10, isCompleted: true, linkedExerciseId: 3, autoValidate: false, exactMatch: false },
  ];
  const favorites = records.filter(r => r.note).slice(-2).map(r => r.id);
  return { exercises, records, goals, currentBodyweightKg: Math.fround(bodyweight), favoriteRecordIds: favorites };
}
