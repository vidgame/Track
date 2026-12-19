// Muscle groups (AppTheme.kt CATEGORIES) and the exercise catalogue offered on creation (ExerciseCatalog.kt).

export interface GymCategory { name: string; color: string; image: string }

/** Same order and colours as the Android app; images are the app's drawables, resized (public/img). */
export const CATEGORIES: GymCategory[] = [
  { name: "Pecs", color: "#F43F5E", image: "chest" },
  { name: "Dos", color: "#06B6D4", image: "back" },
  { name: "Bras", color: "#10B981", image: "arms" },
  { name: "Jambes", color: "#F97316", image: "legs" },
  { name: "Épaules", color: "#B47AF9", image: "shoulders" },
  { name: "Abdos", color: "#14B8A6", image: "abs" },
];

export const categoryOf = (name: string) => CATEGORIES.find(c => c.name === name);

export interface CatalogExercise { name: string; category: string; isBodyweight: boolean }
const ex = (name: string, category: string, isBodyweight = false): CatalogExercise => ({ name, category, isBodyweight });

/** Generated from ExerciseCatalog.kt (tools/sync-catalog.py): edit the Kotlin list, then rerun the script. */
export const EXERCISE_CATALOG: CatalogExercise[] = [
  ex("Développé couché", "Pecs"),
  ex("Développé incliné", "Pecs"),
  ex("Développé décliné", "Pecs"),
  ex("Développé couché haltères", "Pecs"),
  ex("Développé incliné haltères", "Pecs"),
  ex("Écarté haltères", "Pecs"),
  ex("Écarté à la poulie", "Pecs"),
  ex("Pec deck", "Pecs"),
  ex("Pompes", "Pecs", true),
  ex("Dips", "Pecs", true),
  ex("Tractions", "Dos", true),
  ex("Tractions supination", "Dos", true),
  ex("Tirage vertical", "Dos"),
  ex("Tirage horizontal", "Dos"),
  ex("Rowing barre", "Dos"),
  ex("Rowing haltère", "Dos"),
  ex("Rowing T-bar", "Dos"),
  ex("Soulevé de terre", "Dos"),
  ex("Pull-over à la poulie", "Dos"),
  ex("Shrug", "Dos"),
  ex("Curl barre", "Bras"),
  ex("Curl haltères", "Bras"),
  ex("Curl marteau", "Bras"),
  ex("Curl pupitre", "Bras"),
  ex("Curl à la poulie", "Bras"),
  ex("Barre au front", "Bras"),
  ex("Extension triceps à la poulie", "Bras"),
  ex("Extension triceps au-dessus de la tête", "Bras"),
  ex("Développé couché prise serrée", "Bras"),
  ex("Dips entre deux bancs", "Bras", true),
  ex("Squat", "Jambes"),
  ex("Squat avant", "Jambes"),
  ex("Presse à cuisses", "Jambes"),
  ex("Fentes", "Jambes"),
  ex("Squat bulgare", "Jambes"),
  ex("Soulevé de terre jambes tendues", "Jambes"),
  ex("Leg extension", "Jambes"),
  ex("Leg curl", "Jambes"),
  ex("Hip thrust", "Jambes"),
  ex("Mollets debout", "Jambes"),
  ex("Développé militaire", "Épaules"),
  ex("Développé haltères assis", "Épaules"),
  ex("Développé Arnold", "Épaules"),
  ex("Élévations latérales", "Épaules"),
  ex("Élévations frontales", "Épaules"),
  ex("Oiseau", "Épaules"),
  ex("Face pull", "Épaules"),
  ex("Rowing menton", "Épaules"),
  ex("Crunch", "Abdos", true),
  ex("Crunch à la poulie", "Abdos"),
  ex("Relevés de jambes suspendu", "Abdos", true),
  ex("Gainage", "Abdos", true),
  ex("Roue abdominale", "Abdos", true),
  ex("Russian twist", "Abdos", true),
];

/** Comparable text: no case, accents or extra punctuation (catalogSearchKey). */
export const catalogSearchKey = (text: string) =>
  text.normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase().replace(/[^a-z0-9]+/g, " ").trim();

/** Catalogue entries matching a query and a category (all when null), by category then name. */
export function filterExerciseCatalog(query: string, category: string | null, catalog = EXERCISE_CATALOG): CatalogExercise[] {
  const q = catalogSearchKey(query);
  const order = CATEGORIES.map(c => c.name);
  return catalog
    .filter(e => category == null || e.category === category)
    .filter(e => !q || catalogSearchKey(e.name).includes(q))
    .toSorted((a, b) => order.indexOf(a.category) - order.indexOf(b.category) ||
      (catalogSearchKey(a.name) < catalogSearchKey(b.name) ? -1 : catalogSearchKey(a.name) > catalogSearchKey(b.name) ? 1 : 0));
}

/** Where a search matches a displayed name, as [start, end) ranges, accents ignored (catalogMatchRanges). */
export function catalogMatchRanges(text: string, query: string): [number, number][] {
  const q = catalogSearchKey(query);
  if (!q) return [];
  const folded = Array.from(text, c => { const k = catalogSearchKey(c); return k.length === 1 ? k : " "; }).join("");
  const ranges: [number, number][] = [];
  for (let from = 0, i; (i = folded.indexOf(q, from)) >= 0; from = i + q.length) ranges.push([i, i + q.length]);
  return ranges;
}
