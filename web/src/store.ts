// The account's data in memory, and every change to it: the operations of GymViewModel.kt, with the same checks.
// Each change writes the new snapshot to IndexedDB before it is shown, then tells the screens to redraw.
import { emptySnapshot, type Exercise, type Goal, type Snapshot, type WorkoutRecord } from "./domain/model.ts";
import { recordMatchesGoal, validNewRecord } from "./domain/workout.ts";
import { existingFavorites, validate } from "./domain/snapshot.ts";
import { eraseAll as eraseStorage, readRevision, readSnapshotAndRevision, replaceSnapshot, writeSnapshot } from "./storage.ts";

let state: Snapshot = emptySnapshot();
const listeners = new Set<() => void>();

export const data = () => state;
export const onChange = (listener: () => void) => { listeners.add(listener); return () => listeners.delete(listener); };

/** Changes made by the user (not by the cloud sync itself): each one schedules a sync, as maybeAutoSync on the phone. */
const editListeners = new Set<() => void>();
export const onEdit = (listener: () => void) => { editListeners.add(listener); return () => editListeners.delete(listener); };

export async function load() {
  const saved = await readSnapshotAndRevision();
  state = saved.snapshot ?? emptySnapshot();
  revision = saved.rev;
}

// ---------- several tabs (or the installed app next to a browser tab) on the same data ----------
// Each tab keeps the data in memory and writes it whole. Without care, a set logged in one tab would be erased by the
// next change made in another. So every change runs under a lock shared by all the tabs of this site (Web Locks),
// reads the data again first when another tab changed it (revision), and tells the other tabs to redraw.

/** Revision of the data this tab holds (storage.ts). */
let revision = 0;
const channel = typeof BroadcastChannel === "function" ? new BroadcastChannel("track-data") : undefined;

/** Runs `work` with no other tab changing the data meanwhile. Browsers without Web Locks run it at once. */
function shared<T>(work: () => Promise<T>): Promise<T> {
  const locks = (navigator as Navigator & { locks?: LockManager }).locks;
  return locks ? locks.request("track-data", work) as Promise<T> : work();
}

/** Takes the data written by another tab, if any. Returns true when it changed. */
async function refresh(): Promise<boolean> {
  if (await readRevision() === revision) return false;
  const saved = await readSnapshotAndRevision();
  state = saved.snapshot ?? emptySnapshot();
  revision = saved.rev;
  listeners.forEach(l => l());
  return true;
}

/** After a write: this tab's revision, and a word to the other tabs. */
function written(next: Snapshot, rev: number) {
  state = next;
  revision = rev;
  channel?.postMessage(rev);
}

// Another tab wrote: redraw with its data (in turn with this tab's own writes).
channel?.addEventListener("message", () => { serial(() => shared(refresh)).catch(() => {}); });
// A tab put in the background may have missed messages (or the browser has no BroadcastChannel).
if (typeof document !== "undefined") document.addEventListener("visibilitychange", () => { if (!document.hidden) serial(() => shared(refresh)).catch(() => {}); });

/** Writes first: the screen never shows a change that the browser did not keep. */
async function commit(next: Snapshot) {
  written(next, await writeSnapshot(next));
  listeners.forEach(l => l());
  editListeners.forEach(l => l());
}

// Writes run one after the other, each on the result of the previous one (dataMutex on the phone).
let queue: Promise<unknown> = Promise.resolve();
function serial<T>(work: () => Promise<T>): Promise<T> {
  const run = queue.then(work);
  queue = run.catch(() => {});
  return run;
}

function write<T>(change: (s: Snapshot) => { next: Snapshot; result: T } | null): Promise<T | null> {
  return serial(() => shared(async () => {
    await refresh();
    const out = change(state);
    if (!out) return null;
    await commit(out.next);
    return out.result;
  }));
}

const nextId = (list: { id: number }[]) => list.reduce((max, x) => Math.max(max, x.id), 0) + 1;
const exerciseById = (s: Snapshot, id: number | null) => s.exercises.find(e => e.id === id);

// ---------- exercises ----------

export function addExercise(name: string, category: string, isBodyweight: boolean, bodyweightKg = 0) {
  return write(s => {
    if (!name.trim() || !Number.isFinite(bodyweightKg) || bodyweightKg < 0) throw new Error("Les informations de l'exercice sont invalides.");
    const exercise: Exercise = { id: nextId(s.exercises), name: name.trim(), category, isBodyweight, bodyweightKg };
    return { next: { ...s, exercises: [...s.exercises, exercise] }, result: exercise };
  });
}

export function editExercise(id: number, name: string, category: string, isBodyweight: boolean) {
  return write(s => {
    if (!name.trim()) return null;
    return { next: { ...s, exercises: s.exercises.map(e => e.id === id ? { ...e, name: name.trim(), category, isBodyweight } : e) }, result: true };
  });
}

/** Deletes the exercise, its sets and their favorites; goals linked to it are kept, unlinked. */
export function deleteExercise(id: number) {
  return write(s => {
    const removed = new Set(s.records.filter(r => r.exerciseId === id).map(r => r.id));
    return {
      next: {
        ...s,
        exercises: s.exercises.filter(e => e.id !== id),
        records: s.records.filter(r => r.exerciseId !== id),
        favoriteRecordIds: s.favoriteRecordIds?.filter(f => !removed.has(f)) ?? null,
        goals: s.goals.map(g => g.linkedExerciseId === id ? { ...g, linkedExerciseId: null, autoValidate: false } : g),
      },
      result: true,
    };
  });
}

// ---------- sets ----------

/** Goals completed by this set (checkGoalsForAutoValidation). */
function validateGoals(goals: Goal[], exercise: Exercise, record: WorkoutRecord): Goal[] {
  return goals.map(g => !g.isCompleted && g.autoValidate && g.linkedExerciseId === record.exerciseId && recordMatchesGoal(g, exercise, record)
    ? { ...g, isCompleted: true } : g);
}

export function addRecord(record: Omit<WorkoutRecord, "id">) {
  return write(s => {
    const exercise = exerciseById(s, record.exerciseId);
    const saved = { ...record, id: nextId(s.records) };
    if (!exercise || !validNewRecord(saved, exercise)) return null;
    return { next: { ...s, records: [...s.records, saved], goals: validateGoals(s.goals, exercise, saved) }, result: saved };
  });
}

export function updateRecord(record: WorkoutRecord) {
  return write(s => {
    const exercise = exerciseById(s, record.exerciseId);
    if (!exercise || !validNewRecord(record, exercise) || !s.records.some(r => r.id === record.id)) return null;
    return { next: { ...s, records: s.records.map(r => r.id === record.id ? record : r), goals: validateGoals(s.goals, exercise, record) }, result: record };
  });
}

export function deleteRecord(id: number) {
  return write(s => ({
    next: { ...s, records: s.records.filter(r => r.id !== id), favoriteRecordIds: s.favoriteRecordIds?.filter(f => f !== id) ?? null },
    result: true,
  }));
}

export const isFavorite = (id: number) => state.favoriteRecordIds?.includes(id) ?? false;
export function toggleFavorite(id: number) {
  return write(s => {
    const list = s.favoriteRecordIds ?? [];
    const on = list.includes(id);
    return { next: { ...s, favoriteRecordIds: existingFavorites(s, on ? list.filter(f => f !== id) : [...list, id]) }, result: !on };
  });
}

// ---------- goals ----------

export interface GoalInput { name: string; targetWeight: number; targetReps: number; linkedExerciseId: number | null; autoValidate: boolean; exactMatch: boolean }

const validGoalInput = (g: GoalInput) => g.name.trim() !== "" && Number.isFinite(g.targetWeight) && g.targetWeight >= 0 && g.targetReps > 0;

/** Completed straight away when an existing set already reaches it (addGoalLocked / updateGoalLocked). */
function withCompletion(s: Snapshot, goal: Goal): Goal {
  if (!goal.autoValidate || goal.linkedExerciseId == null) return goal;
  const exercise = exerciseById(s, goal.linkedExerciseId);
  if (!exercise) return goal;
  return { ...goal, isCompleted: s.records.some(r => r.exerciseId === exercise.id && recordMatchesGoal(goal, exercise, r)) };
}

export function addGoal(input: GoalInput) {
  return write(s => {
    if (!validGoalInput(input)) return null;
    const goal = withCompletion(s, { id: crypto.randomUUID(), isCompleted: false, ...input, targetReps: Math.max(1, input.targetReps) });
    return { next: { ...s, goals: [...s.goals, goal] }, result: goal };
  });
}

export function updateGoal(id: string, input: GoalInput) {
  return write(s => {
    const existing = s.goals.find(g => g.id === id);
    if (!existing || !validGoalInput(input)) return null;
    const goal = withCompletion(s, { ...existing, ...input, targetReps: Math.max(1, input.targetReps) });
    return { next: { ...s, goals: s.goals.map(g => g.id === id ? goal : g) }, result: goal };
  });
}

export const deleteGoal = (id: string) => write(s => ({ next: { ...s, goals: s.goals.filter(g => g.id !== id) }, result: true }));
export const toggleGoal = (id: string) =>
  write(s => ({ next: { ...s, goals: s.goals.map(g => g.id === id ? { ...g, isCompleted: !g.isCompleted } : g) }, result: true }));

// ---------- profile and whole data ----------

export function setBodyweight(kg: number | null) {
  return write(s => kg != null && (!Number.isFinite(kg) || kg < 0) ? null : { next: { ...s, currentBodyweightKg: kg }, result: true });
}

/**
 * Runs `work` with no other change in between (dataMutex on the phone): the cloud sync reads, decides and replaces
 * the data in one step. A returned snapshot replaces the data, keeping a copy of the previous one.
 */
export function exclusive(work: (current: Snapshot) => Promise<{ next: Snapshot; source: string; requested?: boolean } | null>): Promise<boolean> {
  return serial(() => shared(async () => {
    await refresh();
    const out = await work(state);
    if (!out) return false;
    validate(out.next);
    written(out.next, await replaceSnapshot(out.next, state, out.source, out.requested ?? false));
    listeners.forEach(l => l());
    return true;
  }));
}

/** Replaces all the data (import of a file or of the cloud backup), keeping a copy of what was there. */
export function replaceAll(next: Snapshot, source: string) {
  validate(next);
  return serial(() => shared(async () => {
    await refresh();
    written(next, await replaceSnapshot(next, state, source, true));
    listeners.forEach(l => l());
    editListeners.forEach(l => l());
  }));
}

/**
 * Erases everything kept in this browser, under the lock shared by the tabs, and tells the other tabs: they show the
 * empty data at once instead of keeping the old one in memory.
 */
export function eraseAll() {
  return serial(() => shared(async () => {
    written(emptySnapshot(), await eraseStorage());
    listeners.forEach(l => l());
  }));
}
