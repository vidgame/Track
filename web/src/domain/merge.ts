// Row by row merge of two devices from their last synchronized state (SnapshotMerge.kt, #15). For each exercise, set
// and goal:
//  - changed on one side only → the change is kept (a deletion too);
//  - deleted on one side and changed on the other → the changed version is kept (nothing is lost);
//  - added on both sides with the same local id → both are kept: the row of this device gets a new id (cloud ids never
//    move, so the other devices are not broken);
//  - same exercise created on both sides (same name, category and type) → one exercise;
//  - same row changed differently on both sides → a real conflict: the user chooses.
// The cloud format and the fingerprints do not change: the PC and older versions read the result like any backup.
import type { Exercise, Goal, Snapshot, WorkoutRecord } from "./model.ts";
import { validate } from "./snapshot.ts";
import { exerciseCloudFields, goalCloudFields, recordCloudFields, type CloudFields } from "./sync.ts";

export type SnapshotMergeResult =
  /** renumberedRecords: old → new id of this device's sets that were renumbered. */
  | { kind: "merged"; snapshot: Snapshot; renumberedRecords: Map<number, number> }
  | { kind: "conflict"; reason: string };

class MergeConflict extends Error {}

/** Data class equality of the Kotlin entities (binary32 weights). */
const equalBy = <T>(fields: (x: T) => CloudFields) => (a: T | undefined, b: T | undefined) => {
  if (a === undefined || b === undefined) return a === b;
  const x = fields(a), y = fields(b);
  return Object.keys(x).every(k => x[k] === y[k]);
};
const sameExercise = equalBy<Exercise>(exerciseCloudFields);
const sameRecord = equalBy<WorkoutRecord>(recordCloudFields);
const sameGoal = equalBy<Goal>(goalCloudFields);

/** Three-way choice for one row: undefined means absent (never created or deleted). */
function threeWay<T>(base: T | undefined, local: T | undefined, remote: T | undefined, same: (a?: T, b?: T) => boolean, describe: () => string): T | undefined {
  if (same(local, remote)) return local;
  if (same(local, base)) return remote;
  if (same(remote, base)) return local;
  if (local === undefined) return remote; // deleted here, changed elsewhere: keep the change
  if (remote === undefined) return local;
  throw new MergeConflict(describe());
}

const sameExerciseAs = (a: Exercise, b: Exercise) =>
  a.name.trim().toLowerCase() === b.name.trim().toLowerCase() && a.category === b.category && a.isBodyweight === b.isBodyweight;

const sortedKeys = (...maps: Map<number, unknown>[]) => [...new Set(maps.flatMap(m => [...m.keys()]))].sort((a, b) => a - b);
const byId = <T extends { id: number }>(list: T[]) => new Map(list.map(x => [x.id, x]));
const mediumDate = (ms: number) => new Intl.DateTimeFormat("fr-FR", { dateStyle: "medium" }).format(new Date(ms));

export function mergeSnapshots(base: Snapshot, local: Snapshot, remote: Snapshot): SnapshotMergeResult {
  try {
    let nextId = Math.max(0, ...[base, local, remote].flatMap(s => [...s.exercises.map(e => e.id), ...s.records.map(r => r.id)]));
    const freshId = () => ++nextId;

    // --- Exercises ---
    const baseExercises = byId(base.exercises), localExercises = byId(local.exercises), remoteExercises = byId(remote.exercises);
    const remoteNewExercises = remote.exercises.filter(e => !baseExercises.has(e.id));
    const exerciseIds = new Map<number, number>(); // this device's id → merged id
    const mergedExercises = new Map<number, Exercise>();
    const renumberedExercises: Exercise[] = [];
    for (const id of sortedKeys(baseExercises, localExercises, remoteExercises)) {
      const b = baseExercises.get(id), l = localExercises.get(id), r = remoteExercises.get(id);
      if (b === undefined && l !== undefined) {
        // Created on this device: the same exercise created on the other device → only one.
        const twin = remoteNewExercises.find(e => sameExerciseAs(e, l));
        if (twin) {
          exerciseIds.set(id, twin.id);
          mergedExercises.set(twin.id, twin);
          // Another exercise created elsewhere with the same id stays too.
          if (r !== undefined) mergedExercises.set(id, r);
          continue;
        }
        if (r !== undefined && !sameExercise(r, l)) { renumberedExercises.push(l); mergedExercises.set(id, r); continue; }
      }
      const kept = threeWay(b, l, r, sameExercise, () => `L'exercice « ${(l ?? r ?? b)!.name} » a été modifié sur les deux appareils.`);
      if (kept !== undefined) mergedExercises.set(id, kept);
      if (l !== undefined && !exerciseIds.has(id)) exerciseIds.set(id, id);
    }
    for (const exercise of renumberedExercises) {
      const newId = freshId();
      exerciseIds.set(exercise.id, newId);
      mergedExercises.set(newId, { ...exercise, id: newId });
    }
    const recordToMerged = (r: WorkoutRecord): WorkoutRecord => ({ ...r, exerciseId: exerciseIds.get(r.exerciseId) ?? r.exerciseId });

    // --- Sets ---
    const baseRecords = byId(base.records);
    const localRecords = new Map(local.records.map(r => [r.id, recordToMerged(r)]));
    const remoteRecords = byId(remote.records);
    const mergedRecords = new Map<number, WorkoutRecord>();
    const renumberedRecords = new Map<number, number>();
    const recordsToRenumber: WorkoutRecord[] = [];
    for (const id of sortedKeys(baseRecords, localRecords, remoteRecords)) {
      const b = baseRecords.get(id), l = localRecords.get(id), r = remoteRecords.get(id);
      if (b === undefined && l !== undefined && r !== undefined && !sameRecord(l, r)) {
        // Two different sets created offline with the same id.
        recordsToRenumber.push(l);
        mergedRecords.set(id, r);
        continue;
      }
      const kept = threeWay(b, l, r, sameRecord, () => `Une série du ${mediumDate((l ?? r ?? b)!.date)} a été modifiée sur les deux appareils.`);
      if (kept !== undefined) mergedRecords.set(id, kept);
    }
    for (const record of recordsToRenumber) {
      const newId = freshId();
      renumberedRecords.set(record.id, newId);
      mergedRecords.set(newId, { ...record, id: newId });
    }
    const localRecordIds = new Map(local.records.map(r => [r.id, renumberedRecords.get(r.id) ?? r.id]));

    // A kept set whose exercise was deleted on the other side: the exercise is kept.
    for (const exerciseId of new Set([...mergedRecords.values()].map(r => r.exerciseId))) {
      if (mergedExercises.has(exerciseId)) continue;
      const localOwn = exerciseIds.get(exerciseId) === exerciseId ? localExercises.get(exerciseId) : undefined;
      const revived = localOwn ?? remoteExercises.get(exerciseId) ?? baseExercises.get(exerciseId);
      if (!revived) throw new MergeConflict("Des séries font référence à un exercice introuvable.");
      mergedExercises.set(exerciseId, revived);
    }

    // --- Goals ---
    const goalToMerged = (g: Goal): Goal => ({ ...g, linkedExerciseId: g.linkedExerciseId == null ? null : exerciseIds.get(g.linkedExerciseId) ?? g.linkedExerciseId });
    const baseGoals = new Map(base.goals.map(g => [g.id, g]));
    const localGoals = new Map(local.goals.map(g => [g.id, goalToMerged(g)]));
    const remoteGoals = new Map(remote.goals.map(g => [g.id, g]));
    const goalIds = [...new Set([...baseGoals.keys(), ...localGoals.keys(), ...remoteGoals.keys()])].sort((a, b) => (a < b ? -1 : a > b ? 1 : 0));
    const mergedGoals = goalIds.flatMap(id => {
      const kept = threeWay(baseGoals.get(id), localGoals.get(id), remoteGoals.get(id), sameGoal,
        () => `L'objectif « ${(localGoals.get(id) ?? remoteGoals.get(id) ?? baseGoals.get(id))!.name} » a été modifié sur les deux appareils.`);
      return kept === undefined ? [] : [kept];
    }).map(goal =>
      // A goal linked to a deleted exercise stays, unlinked.
      goal.linkedExerciseId != null && !mergedExercises.has(goal.linkedExerciseId) ? { ...goal, linkedExerciseId: null } : goal);

    // --- Profile and favorites ---
    const sameWeight = (a?: number | null, b?: number | null) => (a == null || b == null) ? a == b : Math.fround(a) === Math.fround(b);
    const bodyweight = threeWay<number | null>(base.currentBodyweightKg, local.currentBodyweightKg, remote.currentBodyweightKg, sameWeight,
      () => `Le poids du corps a été modifié sur les deux appareils (${local.currentBodyweightKg} kg et ${remote.currentBodyweightKg} kg).`);
    let favorites: number[] | null = null;
    if (local.favoriteRecordIds != null || remote.favoriteRecordIds != null) {
      const b = new Set(base.favoriteRecordIds ?? []);
      const l = new Set((local.favoriteRecordIds ?? []).flatMap(id => localRecordIds.has(id) ? [localRecordIds.get(id)!] : []));
      const r = new Set(remote.favoriteRecordIds ?? []);
      favorites = [...new Set([...b, ...l, ...r])].filter(id => {
        const inL = l.has(id), inR = r.has(id);
        return inL === inR ? inL : inL === b.has(id) ? inR : inL;
      }).filter(id => mergedRecords.has(id)).sort((x, y) => x - y);
    }

    const merged: Snapshot = {
      exercises: [...mergedExercises.values()].sort((a, b) => a.id - b.id),
      records: [...mergedRecords.values()].sort((a, b) => a.id - b.id),
      goals: mergedGoals,
      currentBodyweightKg: bodyweight ?? null,
      favoriteRecordIds: favorites,
    };
    validate(merged);
    return { kind: "merged", snapshot: merged, renumberedRecords };
  } catch (error) {
    if (error instanceof MergeConflict) return { kind: "conflict", reason: error.message };
    throw error;
  }
}
