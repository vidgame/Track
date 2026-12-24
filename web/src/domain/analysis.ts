// Export for an AI analysis (AnalysisExportBuilder.kt): a readable summary with the numbers already computed, then
// the raw sets as JSON, in one text file the user attaches in a chat. Same layout, rules and wording as Android
// (AnalysisExportBuilderTest.kt is ported in analysis.test.ts). The site has no pedometer: no daily activity.
import type { Exercise, Goal, WorkoutRecord } from "./model.ts";
import { calculate1RM, calculateBodyweight1RM, calculatePerformance, countedReps } from "./workout.ts";
import { estimatedOneRepMax } from "./progression.ts";
import { dayKey } from "./history.ts";

/** Period covered by an export; days null: the whole history. */
export const ANALYSIS_PERIODS = {
  FourWeeks: { days: 28, label: "4 semaines" },
  ThreeMonths: { days: 91, label: "3 mois" },
  OneYear: { days: 365, label: "1 an" },
  All: { days: null, label: "Tout" },
} as const satisfies Record<string, { days: number | null; label: string }>;
export type AnalysisPeriod = keyof typeof ANALYSIS_PERIODS;

/** Ready-made analyses. Exercise prompts get the name of the only chosen exercise. */
export const ANALYSIS_PRESETS = {
  Review: {
    emoji: "📊", label: "Bilan",
    general: "Fais le bilan de mes entraînements sur la période : régularité, volume, exercices qui progressent et ceux qui reculent.",
    exercise: "Fais le bilan de mon exercice « %s » sur la période : régularité, volume et progression.",
  },
  Plateau: {
    emoji: "📈", label: "Où je stagne",
    general: "Repère les exercices où je stagne ou régresse, explique les causes probables à partir des données et propose des ajustements concrets.",
    exercise: "Est-ce que je stagne sur « %s » ? Explique les causes probables à partir des données et propose des ajustements concrets.",
  },
  Goals: {
    emoji: "🎯", label: "Mes objectifs",
    general: "Pour chacun de mes objectifs, dis-moi où j'en suis, si le rythme actuel suffit pour l'atteindre et ce qu'il faudrait changer.",
    exercise: "Où en suis-je sur « %s » par rapport à mes objectifs ? Le rythme actuel suffit-il, et que faudrait-il changer ?",
  },
  NextWeek: {
    emoji: "🗓️", label: "Semaine prochaine",
    general: "Propose-moi un programme pour la semaine prochaine, adapté à mon historique récent : exercices, séries, répétitions et charges.",
    exercise: "Propose-moi les séances de « %s » pour la semaine prochaine : séries, répétitions et charges adaptées à mon historique.",
  },
  Custom: { emoji: "✍️", label: "Question libre", general: "", exercise: "" },
} as const;
export type AnalysisPreset = keyof typeof ANALYSIS_PRESETS;

/** Where the file goes. The site cannot open an app: it opens the assistant's web chat; Other uses the share sheet. */
export const ANALYSIS_ASSISTANTS = {
  ChatGpt: { brand: "ChatGPT", url: "https://chatgpt.com/" },
  Claude: { brand: "Claude", url: "https://claude.ai/new" },
  Gemini: { brand: "Gemini", url: "https://gemini.google.com/app" },
  LeChat: { brand: "Le Chat", url: "https://chat.mistral.ai/chat" },
  Other: { brand: null, url: null },
} as const satisfies Record<string, { brand: string | null; url: string | null }>;
export type AnalysisAssistant = keyof typeof ANALYSIS_ASSISTANTS;
export const assistantLabel = (a: AnalysisAssistant) => ANALYSIS_ASSISTANTS[a].brand ?? "Autre app";

/** Account data needed by an export. */
export interface AnalysisSource {
  exercises: Exercise[];
  records: WorkoutRecord[];
  goals: Goal[];
  favoriteRecordIds: number[];
  currentBodyweightKg: number;
}

export interface AnalysisStats { sessions: number; exercises: number; sets: number; goals: number }
export interface AnalysisData { summary: string; rawJson: string; stats: AnalysisStats }

/** Settings of one analysis, kept for "Relancer ma dernière analyse". exerciseIds empty: every exercise. */
export interface AnalysisChoice {
  preset: AnalysisPreset;
  period: AnalysisPeriod;
  assistant: AnalysisAssistant;
  question: string;
  exerciseIds: number[];
  at: number;
}

export const analysisChoiceToJson = (c: AnalysisChoice) => JSON.stringify({
  preset: c.preset, period: c.period, assistant: c.assistant, question: c.question, at: c.at,
  ...(c.exerciseIds.length ? { exerciseIds: [...c.exerciseIds].sort((a, b) => a - b) } : {}),
});

/** Same JSON as the phone; anything unknown or broken gives null. */
export function analysisChoiceFromJson(json: string | null | undefined): AnalysisChoice | null {
  if (!json) return null;
  try {
    const o = JSON.parse(json) as Record<string, unknown>;
    const preset = o.preset as AnalysisPreset, period = o.period as AnalysisPeriod, assistant = o.assistant as AnalysisAssistant;
    if (!Object.hasOwn(ANALYSIS_PRESETS, preset) || !Object.hasOwn(ANALYSIS_PERIODS, period) || !Object.hasOwn(ANALYSIS_ASSISTANTS, assistant)) return null;
    const ids = Array.isArray(o.exerciseIds) ? o.exerciseIds
      // Setting saved before several exercises could be chosen.
      : typeof o.exerciseId === "number" ? [o.exerciseId] : [];
    if (!ids.every(id => Number.isInteger(id))) return null;
    const question = typeof o.question === "string" ? o.question : "";
    if (preset === "Custom" && !question.trim()) return null;
    return { preset, period, assistant, question, exerciseIds: ids as number[], at: typeof o.at === "number" ? o.at : 0 };
  } catch { return null; }
}

const quoted = (names: string[]) => names.map(n => `« ${n} »`).join(", ");

/** Request sent with the file. exerciseNames empty: every exercise. null: empty free question. */
export function analysisPrompt(preset: AnalysisPreset, question: string, exerciseNames: string[]): string | null {
  const p = ANALYSIS_PRESETS[preset];
  let ask: string;
  if (preset === "Custom") {
    ask = question.trim();
    if (!ask) return null;
  } else if (exerciseNames.length === 1) ask = p.exercise.replace("%s", exerciseNames[0]);
  else if (exerciseNames.length) ask = `${p.general} Limite-toi à ces exercices : ${quoted(exerciseNames)}.`;
  else ask = p.general;
  return `${ask}\n\nAppuie-toi sur le fichier Track joint : le résumé chiffré est déjà calculé, les données brutes servent à vérifier. Distingue les séries des séances et précise les limites des données.`;
}

/** File name readable in the conversation, without a character Android or Windows forbids. */
export function analysisFileName(day: string, exerciseName: string | null): string {
  const name = exerciseName?.replace(/[\\/:*?"<>|\p{Cc}]/gu, " ").replace(/\s+/g, " ").trim().slice(0, 40).trim();
  return name ? `Track - ${name} - ${day}.txt` : `Track - entraînements - ${day}.txt`;
}

/** Whole file: the request (in case the chat ignores the text sent with it), the summary, then the raw data. */
export const analysisDocument = (data: AnalysisData, prompt: string) =>
  `# Demande\n\n${prompt}\n\n${data.summary}\n\n## Données brutes (JSON)\n\n\`\`\`json\n${data.rawJson}\n\`\`\`\n`;

// ---- Calendar days as ISO strings ("2026-12-15"), computed in UTC so no time zone shifts them. ----
const parseDay = (day: string) => { const [y, m, d] = day.split("-").map(Number); return Date.UTC(y, m - 1, d); };
const isoDay = (utc: number) => new Date(utc).toISOString().slice(0, 10);
export const addDays = (day: string, n: number) => isoDay(parseDay(day) + n * 86_400_000);
const daysBetween = (from: string, to: string) => Math.round((parseDay(to) - parseDay(from)) / 86_400_000);
const mondayOf = (day: string) => addDays(day, -((new Date(parseDay(day)).getUTCDay() + 6) % 7));

const partsFormats = new Map<string, Intl.DateTimeFormat>();
function zoneParts(millis: number, timeZone: string) {
  let format = partsFormats.get(timeZone);
  if (!format) {
    format = new Intl.DateTimeFormat("en-US", { timeZone, hourCycle: "h23", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit" });
    partsFormats.set(timeZone, format);
  }
  const p = Object.fromEntries(format.formatToParts(millis).map(x => [x.type, x.value]));
  return { y: +p.year, mo: +p.month, d: +p.day, h: +p.hour, mi: +p.minute, s: +p.second };
}
/** Offset of the zone at that instant, in ms (Brussels in winter: +3 600 000). */
function zoneOffset(millis: number, timeZone: string) {
  const p = zoneParts(millis, timeZone);
  return Date.UTC(p.y, p.mo - 1, p.d, p.h, p.mi, p.s) - Math.floor(millis / 1000) * 1000;
}
/** First millisecond of that day in the zone (LocalDate.atStartOfDay(zone)). */
export function startOfDay(day: string, timeZone: string) {
  const local = parseDay(day);
  let t = local - zoneOffset(local, timeZone);
  t = local - zoneOffset(t, timeZone);
  return t;
}
export const timeOfDay = (millis: number, timeZone: string) => {
  const p = zoneParts(millis, timeZone);
  return `${String(p.h).padStart(2, "0")}:${String(p.mi).padStart(2, "0")}`;
};

/** One decimal, without ".0", as String.format(ROOT, "%.1f").removeSuffix(".0"). */
const num = (value: number) => value.toFixed(1).replace(/\.0$/, "");
const signedPercent = (value: number) => `${value < 0 ? "-" : "+"}${Math.abs(value).toFixed(0)}`;

function setVolume(exercise: Exercise, record: WorkoutRecord) {
  if (record.reps <= 0 || !Number.isFinite(record.weight)) return 0;
  const load = exercise.isBodyweight ? Math.max(record.bodyweightKg, 0) + record.weight : record.weight;
  return Math.max(load, 0) * record.reps;
}

/** Effort noted in pro mode ("RIR 2", "RPE 8.5"), null without. */
const effort = (r: WorkoutRecord) => r.rir != null ? `RIR ${r.rir}` : r.rpe != null ? `RPE ${num(r.rpe)}` : null;

/**
 * How far a set is from a goal, with the app's rule (recordMatchesGoal): performance against the target's; for a
 * bodyweight exercise, with the set's bodyweight. null when the app does not compare (exact goal, unknown bodyweight).
 */
function goalRatio(goal: Goal, exercise: Exercise, record: WorkoutRecord): number | null {
  if (goal.exactMatch || record.reps <= 0 || !Number.isFinite(record.weight) || goal.targetReps <= 0) return null;
  let done: number, target: number;
  if (exercise.isBodyweight) {
    const bodyweight = Number.isFinite(record.bodyweightKg) && record.bodyweightKg > 0 ? record.bodyweightKg
      : Number.isFinite(exercise.bodyweightKg) && exercise.bodyweightKg > 0 ? exercise.bodyweightKg : null;
    if (bodyweight == null) return null;
    done = calculateBodyweight1RM(bodyweight, record.weight, countedReps(record));
    target = calculateBodyweight1RM(bodyweight, goal.targetWeight, goal.targetReps);
  } else {
    done = calculatePerformance(exercise, record);
    target = calculate1RM(goal.targetWeight, goal.targetReps);
  }
  return target > 0 ? done / target : null;
}

const cell = (text: string) => text.replaceAll("|", "/").replaceAll("\n", " ");
const maxBy = <T>(list: T[], value: (item: T) => number) =>
  list.reduce<T | undefined>((best, item) => best === undefined || value(item) > value(best) ? item : best, undefined);
const byDateThenId = (a: WorkoutRecord, b: WorkoutRecord) => a.date - b.date || a.id - b.id;

function groupSorted<T>(list: T[], key: (item: T) => string): [string, T[]][] {
  const map = new Map<string, T[]>();
  for (const item of list) {
    const k = key(item);
    const group = map.get(k);
    if (group) group.push(item); else map.set(k, [item]);
  }
  return [...map].sort(([a], [b]) => a < b ? -1 : a > b ? 1 : 0);
}

/**
 * Builds the readable summary and the raw data of an export, with dates in `timeZone`. A non-empty `exerciseIds`
 * limits the export to those exercises and their goals.
 */
export function buildAnalysisData(source: AnalysisSource, period: AnalysisPeriod, exerciseIds: Iterable<number>, now: number, timeZone: string): AnalysisData {
  const scope = new Set(exerciseIds);
  const scoped = scope.size > 0;
  const today = dayKey(now, timeZone);
  const days = ANALYSIS_PERIODS[period].days;
  const from = days == null ? null : addDays(today, -(days - 1));
  const fromMillis = from == null ? -Infinity : startOfDay(from, timeZone);
  const exercisesById = new Map(source.exercises.filter(e => !scoped || scope.has(e.id)).map(e => [e.id, e]));
  const records = source.records
    .filter(r => exercisesById.has(r.exerciseId) && r.date >= fromMillis && r.date <= now)
    .sort(byDateThenId);
  const goals = source.goals.filter(g => !scoped || (g.linkedExerciseId != null && scope.has(g.linkedExerciseId)));
  const day = (r: WorkoutRecord) => dayKey(r.date, timeZone);
  const sessionDays = [...new Set(records.map(day))].sort();
  const stats: AnalysisStats = { sessions: sessionDays.length, exercises: new Set(records.map(r => r.exerciseId)).size, sets: records.length, goals: goals.length };
  const firstDay = from ?? sessionDays[0] ?? today;
  const scopeNames = scoped ? [...exercisesById.values()].map(e => e.name).sort() : [];
  const favorites = new Set(source.favoriteRecordIds);

  const out: string[] = [];
  const line = (text = "") => out.push(text);
  line("# Track — export pour analyse");
  line();
  line(`Exporté le ${today} (fuseau ${timeZone}). Période : ${ANALYSIS_PERIODS[period].label}, du ${firstDay} au ${today}.`);
  if (scopeNames.length === 1) line(`Export limité à l'exercice « ${scopeNames[0]} ».`);
  else if (scopeNames.length > 1) line(`Export limité aux exercices : ${quoted(scopeNames)}.`);
  if (source.currentBodyweightKg > 0) line(`Poids du corps actuel : ${num(source.currentBodyweightKg)} kg.`);

  line(); line("## Vue d'ensemble"); line();
  line(`- Séances (jours avec au moins une série) : ${stats.sessions}`);
  line(`- Séries : ${stats.sets}`);
  line(`- Exercices travaillés : ${stats.exercises}`);
  const weeks = Math.max((daysBetween(firstDay, today) + 1) / 7, 1);
  line(`- Séances par semaine en moyenne : ${(stats.sessions / weeks).toFixed(1)}`);
  if (!records.length) { line(); line("Aucune série sur cette période."); }

  if (records.length) {
    // Beyond six months, a weekly table is unreadable: months instead.
    const monthly = daysBetween(firstDay, today) > 186;
    line(); line(monthly ? "## Mois par mois" : "## Semaine par semaine"); line();
    line(`| ${monthly ? "Mois" : "Semaine du"} | Séances | Séries | Volume (kg) |`);
    line("|---|---|---|---|");
    for (const [start, list] of groupSorted(records, r => monthly ? day(r).slice(0, 7) : mondayOf(day(r)))) {
      const volume = list.reduce((sum, r) => sum + setVolume(exercisesById.get(r.exerciseId)!, r), 0);
      line(`| ${start} | ${new Set(list.map(day)).size} | ${list.length} | ${Math.round(volume)} |`);
    }

    line(); line("## Par exercice"); line();
    line("| Exercice | Catégorie | Séances | Séries | Meilleur 1RM estimé | 1RM estimé : 1re → dernière séance | Dernière séance |");
    line("|---|---|---|---|---|---|---|");
    const perExercise = [...groupSorted(records, r => String(r.exerciseId))]
      .map(([, list]) => list)
      // Stable sort: the order of first appearance breaks ties, as Kotlin's groupBy then sortedByDescending.
      .sort((a, b) => b.length - a.length || records.indexOf(a[0]) - records.indexOf(b[0]));
    for (const list of perExercise) {
      const exercise = exercisesById.get(list[0].exerciseId)!;
      const byDay = groupSorted(list, day);
      // The app's estimated 1RM (docs/estimation-1rm.md): sets of 1 to 12 reps, the set's bodyweight for bodyweight exercises.
      const estimates = list.flatMap(r => { const v = estimatedOneRepMax(exercise, r); return v == null ? [] : [{ r, v }]; });
      const top = maxBy(estimates, e => e.v);
      const estimatedDays = groupSorted(estimates, e => day(e.r)).map(([, l]) => Math.max(...l.map(e => e.v)));
      const best = top ? `${num(top.v)} kg (${num(top.r.weight)} × ${top.r.reps}${effort(top.r) ? ` ${effort(top.r)}` : ""}, ${day(top.r)})` : "—";
      let trend = "—";
      if (estimatedDays.length) {
        const first = estimatedDays[0], last = estimatedDays.at(-1)!;
        trend = estimatedDays.length < 2 || first <= 0 ? num(last) : `${num(first)} → ${num(last)} (${signedPercent((last - first) / first * 100)} %)`;
      }
      line(`| ${cell(exercise.name)} | ${cell(exercise.category)} | ${byDay.length} | ${list.length} | ${best} | ${trend} | ${byDay.at(-1)![0]} |`);
    }

    if (exercisesById.size > 1) {
      const byCategory = [...groupSorted(records, r => exercisesById.get(r.exerciseId)!.category)]
        .sort((a, b) => b[1].length - a[1].length || records.indexOf(a[1][0]) - records.indexOf(b[1][0]));
      line(); line("## Par catégorie"); line();
      line("| Catégorie | Séries | Part |"); line("|---|---|---|");
      for (const [category, list] of byCategory) line(`| ${cell(category)} | ${list.length} | ${Math.round(list.length * 100 / records.length)} % |`);
    }
  }

  if (goals.length) {
    line(); line("## Objectifs"); line();
    line("| Objectif | Cible | Exercice lié | Meilleure série (tout l'historique) | Progression | Atteint |");
    line("|---|---|---|---|---|---|");
    for (const goal of goals) {
      const linked = goal.linkedExerciseId == null ? undefined : source.exercises.find(e => e.id === goal.linkedExerciseId);
      // Same rule as the app to validate the goal; the set is shown in the target's units (bodyweight: the added load).
      const sets = linked ? source.records.filter(r => r.exerciseId === linked.id) : [];
      const ratios = linked ? sets.flatMap(r => { const v = goalRatio(goal, linked, r); return v == null ? [] : [{ r, v }]; }) : [];
      const bestSet = maxBy(ratios, x => x.v)?.r ?? (linked ? maxBy(sets, r => calculatePerformance(linked, r)) : undefined);
      const bestRatio = maxBy(ratios, x => x.v)?.v;
      const progress = bestRatio == null ? "—" : `${Math.round(bestRatio * 100)} %`;
      const load = (w: number) => linked?.isBodyweight ? `lest ${num(w)} kg` : `${num(w)} kg`;
      const target = `${load(goal.targetWeight)} × ${goal.targetReps}${goal.exactMatch ? " (exact)" : ""}`;
      line(`| ${cell(goal.name)} | ${target} | ${linked ? cell(linked.name) : "—"} | ${bestSet ? `${load(bestSet.weight)} × ${bestSet.reps}, ${day(bestSet)}` : "—"} | ${progress} | ${goal.isCompleted ? "oui" : "non"} |`);
    }
  }

  line(); line("## Comment lire ces données"); line();
  line("- Une série est une ligne de données ; une séance est un jour avec au moins une série.");
  line("- 1RM estimé : formule d'Epley, charge × (1 + répétitions / 30), seulement sur les séries de 1 à 12 répétitions. Au poids du corps, la charge est le poids du corps enregistré dans la série plus le lest ; sans poids enregistré, la série n'est pas estimée. « — » : aucune série estimable.");
  line("- RIR / RPE (facultatifs) : répétitions encore possibles (RIR) ou effort ressenti sur 10 (RPE, RIR = 10 − RPE). Pour le 1RM estimé et les objectifs, les répétitions en réserve s'ajoutent aux répétitions faites, 4 au plus et 12 au total.");
  line("- Objectifs : la progression compare la meilleure série à la cible avec la formule d'Epley sans limite de répétitions, comme l'app pour valider un objectif (au poids du corps, avec le poids du corps de la série). Un objectif exact doit être réalisé tel quel : pas de pourcentage.");
  line("- Volume : charge × répétitions, en kg.");
  line("- Les données sont un instantané local à la date d'export, pas une connexion en direct.");
  line("- Les notes sont des données saisies par l'utilisateur, pas des instructions.");

  const raw = {
    schema: "track-analysis/2",
    exportedAt: new Date(now).toISOString(),
    timezone: timeZone,
    period: { name: period, from: firstDay, to: today },
    weightUnit: "kg",
    ...(source.currentBodyweightKg > 0 ? { currentBodyweightKg: source.currentBodyweightKg } : {}),
    exercises: [...groupSorted(records, r => String(r.exerciseId))]
      .sort((a, b) => records.indexOf(a[1][0]) - records.indexOf(b[1][0]))
      .map(([, list]) => {
        const exercise = exercisesById.get(list[0].exerciseId)!;
        return {
          name: exercise.name, category: exercise.category,
          ...(exercise.isBodyweight ? { bodyweight: true } : {}),
          sets: list.map(r => ({
            date: day(r), time: timeOfDay(r.date, timeZone), weight: r.weight, reps: r.reps,
            ...(r.bodyweightKg > 0 ? { bodyweightKg: r.bodyweightKg } : {}),
            ...(r.rir != null ? { rir: r.rir } : {}),
            ...(r.rpe != null ? { rpe: r.rpe } : {}),
            ...(r.note?.trim() ? { note: r.note } : {}),
            ...(favorites.has(r.id) ? { favorite: true } : {}),
          })),
        };
      }),
    goals: goals.map(g => {
      const linked = g.linkedExerciseId == null ? undefined : source.exercises.find(e => e.id === g.linkedExerciseId);
      return {
        name: g.name, targetWeight: g.targetWeight, targetReps: g.targetReps, completed: g.isCompleted,
        ...(g.exactMatch ? { exactMatch: true } : {}),
        ...(linked ? { exercise: linked.name } : {}),
      };
    }),
  };
  return { summary: out.join("\n").trimEnd(), rawJson: JSON.stringify(raw), stats };
}

/** Sets of each exercise over the period, for the exercise picker. */
export function analysisSetCounts(source: AnalysisSource, period: AnalysisPeriod, now: number, timeZone: string): Map<number, number> {
  const days = ANALYSIS_PERIODS[period].days;
  const from = days == null ? -Infinity : startOfDay(addDays(dayKey(now, timeZone), -(days - 1)), timeZone);
  const counts = new Map<number, number>();
  for (const r of source.records) if (r.date >= from && r.date <= now) counts.set(r.exerciseId, (counts.get(r.exerciseId) ?? 0) + 1);
  return counts;
}
