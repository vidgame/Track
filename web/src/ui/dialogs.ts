// Dialogs of ExerciseDialogs.kt and GoalDialogs.kt (add or edit an exercise, a set, a goal), on native <dialog>.
import type { Exercise, Goal, WorkoutRecord } from "../domain/model.ts";
import { CATEGORIES, filterExerciseCatalog, type CatalogExercise } from "../domain/catalog.ts";
import { effortLabel, parseSetEffort, formatRpe, type EffortScale } from "../domain/effort.ts";
import { parseWeight } from "../domain/workout.ts";
import * as store from "../store.ts";
import * as cloud from "../cloud/session.ts";
import { pref, setPref } from "../storage.ts";
import { $, esc, errorText, icon, inputNum, toast } from "./dom.ts";

/** Opens a modal dialog; it is removed from the page once closed. */
export function openDialog(html: string, setup: (dialog: HTMLDialogElement, close: () => void) => void = () => {}) {
  const dialog = document.createElement("dialog");
  dialog.innerHTML = html;
  document.body.append(dialog);
  const close = () => dialog.close();
  dialog.addEventListener("close", () => dialog.remove());
  dialog.addEventListener("click", event => {
    if (event.target === dialog || (event.target as Element).closest("[data-close]")) close();
  });
  setup(dialog, close);
  dialog.showModal();
  return dialog;
}

export function confirmDialog(title: string, text: string, action = "Supprimer"): Promise<boolean> {
  return new Promise(resolve => {
    let answer = false;
    const dialog = openDialog(`<h3>${esc(title)}</h3><p class="muted">${esc(text)}</p>
      <div class="actions"><button class="btn" data-close>Annuler</button><button class="btn primary" data-ok>${esc(action)}</button></div>`,
    (d, close) => $("[data-ok]", d).addEventListener("click", () => { answer = true; close(); }));
    dialog.addEventListener("close", () => resolve(answer));
  });
}

export function infoDialog(title: string, paragraphs: string[]) {
  openDialog(`<h3>${esc(title)}</h3>${paragraphs.map(p => `<p class="muted">${esc(p)}</p>`).join("")}
    <div class="actions"><button class="btn primary" data-close>Compris</button></div>`);
}

/** "Different backups" (GymApp.kt): keep this browser's data or the cloud's; the other is kept as a copy. */
export function showSyncConflict() {
  const engine = cloud.sync();
  const conflict = engine?.conflict;
  if (!engine || !conflict || document.querySelector("dialog[data-conflict]")) return;
  const dialog = openDialog(`<h3>Sauvegardes différentes</h3>
    <p class="muted">${esc(conflict.message)}</p>
    <div class="stack">
      <button class="btn wide" data-keep-local>Remplacer le cloud par ce navigateur</button>
      <button class="btn wide" data-keep-cloud>Remplacer ce navigateur par le cloud</button>
    </div>
    <div class="actions"><button class="btn" data-close>Plus tard</button></div>`, (d, close) => {
    $("[data-keep-local]", d).addEventListener("click", () => { close(); void engine.keepLocal(conflict.revision); });
    $("[data-keep-cloud]", d).addEventListener("click", () => { close(); engine.dismissConflict(); void engine.restoreFromCloud(); });
  });
  dialog.dataset.conflict = "";
}

const categoryOptions = (selected: string) =>
  CATEGORIES.map(c => `<option value="${esc(c.name)}"${c.name === selected ? " selected" : ""}>${esc(c.name)}</option>`).join("");

// ---------- exercise ----------

/** New exercise: pick one from the catalogue or type a name (AddExerciseDialog), or edit an existing one. */
export function exerciseDialog(existing?: Exercise, onCreated?: (e: Exercise) => void) {
  openDialog(`
    <h3>${existing ? "Modifier l’exercice" : "Nouvel exercice"}</h3>
    <form method="dialog">
      <label class="field"><span>Nom</span><input type="text" name="name" maxlength="200" autocomplete="off" required value="${esc(existing?.name ?? "")}" placeholder="Rechercher ou saisir un nom"></label>
      ${existing ? "" : `<div class="catalog" role="listbox" aria-label="Exercices du catalogue"></div>`}
      <label class="field"><span>Groupe musculaire</span><select name="category">${categoryOptions(existing?.category ?? CATEGORIES[0].name)}</select></label>
      <label class="switch"><input type="checkbox" name="bw"${existing?.isBodyweight ? " checked" : ""}> Exercice au poids du corps</label>
      <p class="hint">Au poids du corps, la charge d’une série est ton poids + le lest.</p>
      <p class="error" hidden></p>
      <div class="actions"><button type="button" class="btn" data-close>Annuler</button><button class="btn primary">${existing ? "Valider" : "Créer"}</button></div>
    </form>`, (d, close) => {
    const form = $<HTMLFormElement>("form", d);
    const name = form.elements.namedItem("name") as HTMLInputElement;
    const category = form.elements.namedItem("category") as HTMLSelectElement;
    const bw = form.elements.namedItem("bw") as HTMLInputElement;
    const list = d.querySelector<HTMLElement>(".catalog");
    let shown: CatalogExercise[] = [];
    const drawCatalog = () => {
      if (!list) return;
      shown = filterExerciseCatalog(name.value, null).slice(0, 60);
      list.hidden = !shown.length;
      list.innerHTML = shown.map((c, i) => `<button type="button" data-i="${i}">${esc(c.name)}<small>${esc(c.category)}${c.isBodyweight ? " · PDC" : ""}</small></button>`).join("");
    };
    list?.addEventListener("click", event => {
      const button = (event.target as Element).closest<HTMLElement>("[data-i]");
      if (!button) return;
      const pick = shown[Number(button.dataset.i)];
      name.value = pick.name; category.value = pick.category; bw.checked = pick.isBodyweight;
      list.querySelectorAll(".on").forEach(b => b.classList.remove("on"));
      button.classList.add("on");
    });
    name.addEventListener("input", drawCatalog);
    drawCatalog();
    form.addEventListener("submit", async event => {
      event.preventDefault();
      const error = $(".error", d);
      if (!name.value.trim()) { error.hidden = false; error.textContent = "Donne un nom à l’exercice."; return; }
      try {
        if (existing) await store.editExercise(existing.id, name.value, category.value, bw.checked);
        else {
          const created = await store.addExercise(name.value, category.value, bw.checked);
          if (created) onCreated?.(created);
        }
        close();
      } catch (e) { error.hidden = false; error.textContent = errorText(e); }
    });
  });
}

// ---------- set ----------

const localInputValue = (millis: number) => {
  const d = new Date(millis);
  return new Date(d.getTime() - d.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
};

/** Add or edit a set (AddRecordDialog): weight, reps, bodyweight for bodyweight exercises, note, pro mode. */
const fullDate = new Intl.DateTimeFormat("fr-FR", { day: "2-digit", month: "long", year: "numeric" });

export interface RecordActions {
  label: string;
  personalRecord: boolean;
  onEdit: () => void;
  onDelete: () => void;
  /** Personal record sheet (PersonalRecordSheet): exercise name, category and performance on top. */
  title?: string;
  category?: string;
  performance?: string;
  onOpenExercise?: () => void;
}

/** Actions on one set (RecordActionDialog): favourite, edit, delete, share. Media stay on the phone. */
export function recordActionDialog(exercise: Exercise, record: WorkoutRecord, actions: RecordActions) {
  const effort = effortLabel(record);
  const favorite = () => (store.data().favoriteRecordIds ?? []).includes(record.id);
  openDialog(`<div class="record-actions">
      ${actions.title ? `<p class="record-kicker">RECORD PERSONNEL</p><p class="record-exercise">${esc(actions.title)}</p>
        <p class="muted">${esc(actions.category ?? "")}</p>` : ""}
      <p class="record-title">${esc(actions.label)}</p>
      ${actions.performance ? `<p class="record-perf">Performance : <b>${esc(actions.performance)}</b></p>` : ""}
      ${effort ? `<p class="record-effort">${esc(effort)}</p>` : ""}
      <p class="muted">${esc(fullDate.format(record.date))}</p>
      ${record.note?.trim() ? `<p class="record-note">${esc(record.note)}</p>` : ""}
      <button class="btn wide fav" data-fav></button>
      <button class="btn wide" data-edit-set>${icon("edit")} Modifier</button>
      <button class="btn wide danger-soft" data-delete-set>${icon("trash")} Supprimer</button>
      <button class="btn wide" data-share>${icon("share")} Partager</button>
      ${actions.onOpenExercise ? `<button class="btn wide" data-open-exercise>${icon("chevron")} Voir l’exercice</button>` : ""}
      <button class="btn text" data-close>Fermer</button>
    </div>`, (d, close) => {
    const drawFavorite = () => {
      const on = favorite(), button = $("[data-fav]", d);
      button.classList.toggle("on", on);
      button.setAttribute("aria-pressed", String(on));
      button.innerHTML = `${icon(on ? "heartOn" : "heart")} ${on ? "Retirer des Favoris" : "Ajouter aux Favoris"}`;
    };
    drawFavorite();
    $("[data-fav]", d).addEventListener("click", async () => { await store.toggleFavorite(record.id); drawFavorite(); });
    $("[data-edit-set]", d).addEventListener("click", () => { close(); actions.onEdit(); });
    $("[data-delete-set]", d).addEventListener("click", () => { close(); actions.onDelete(); });
    d.querySelector("[data-open-exercise]")?.addEventListener("click", () => { close(); actions.onOpenExercise?.(); });
    $("[data-share]", d).addEventListener("click", async () => {
      const text = `${actions.personalRecord ? "🏆 Record personnel" : "💪 Série"} sur ${exercise.name} : ${actions.label}${effort ? ` (${effort})` : ""}, le ${fullDate.format(record.date)}. Suivi avec Track.`;
      try {
        if (navigator.share) await navigator.share({ title: "Track", text });
        else { await navigator.clipboard.writeText(text); toast("Texte copié : colle-le où tu veux le partager."); }
      } catch (e) { if ((e as Error).name !== "AbortError") toast("Partage impossible sur ce navigateur."); }
    });
  });
}

export function recordDialog(exercise: Exercise, existing?: WorkoutRecord) {
  const s = store.data();
  const defaultBodyweight = existing && existing.bodyweightKg > 0 ? existing.bodyweightKg
    : (s.currentBodyweightKg ?? 0) > 0 ? s.currentBodyweightKg! : exercise.bodyweightKg > 0 ? exercise.bodyweightKg : null;
  // The last set of this exercise prefills a new one: most sets repeat it.
  const last = existing ?? s.records.filter(r => r.exerciseId === exercise.id).sort((a, b) => b.date - a.date || b.id - a.id)[0];
  let proMode = existing ? existing.rir != null || existing.rpe != null || pref("proMode", false) : pref("proMode", false);
  let scale: EffortScale = existing?.rpe != null ? "RPE" : existing?.rir != null ? "RIR" : pref<EffortScale>("effortScale", "RIR");
  const effortValue = existing?.rir != null ? String(existing.rir) : existing?.rpe != null ? formatRpe(existing.rpe) : "";
  // A set that already has a RIR / RPE opens in pro mode on its own scale; changing them then does
  // not touch the device preferences (as on Android).
  const savedEffort = existing != null && (existing.rir != null || existing.rpe != null);
  const kg = (name: string, value: string, label: string, placeholder = "", extra = "") =>
    `<label class="field outlined"><span>${label}</span><span class="with-suffix"><input type="text" inputmode="decimal" name="${name}" autocomplete="off" value="${value}" placeholder="${placeholder}"${extra}><em>kg</em></span></label>`;
  openDialog(`
    <div class="dialog-head">
      <span class="dialog-icon">${icon(existing ? "edit" : "plus")}</span>
      <h3>${existing ? "Modifier la série" : "Nouvelle série"}</h3>
      <p class="muted">${esc(exercise.name)}</p>
    </div>
    <form method="dialog" class="log-form">
      <label class="date-card">${icon("calendar")}<input type="datetime-local" name="date" required aria-label="Date de la série" value="${localInputValue(existing?.date ?? Date.now())}"></label>
      <div class="grid2">
        ${kg("weight", last ? inputNum(last.weight) : "", exercise.isBodyweight ? "Lest" : "Poids", exercise.isBodyweight ? "0" : "", " autofocus")}
        <label class="field outlined"><span>Reps</span><input type="text" inputmode="numeric" name="reps" autocomplete="off" value="${last ? last.reps : ""}"></label>
      </div>
      ${exercise.isBodyweight ? kg("bodyweight", defaultBodyweight ? inputNum(defaultBodyweight) : "", "Poids du corps") : ""}
      <div class="pro-row">
        <span>Mode pro</span>
        <button type="button" class="icon-btn" data-info aria-label="À propos du RIR et du RPE">${icon("info")}</button>
        <label class="toggle"><input type="checkbox" role="switch" name="pro" aria-label="Mode pro"${proMode ? " checked" : ""}><i></i></label>
      </div>
      <div class="pro" ${proMode ? "" : "hidden"}>
        <div class="chips"><button type="button" class="chip" data-scale="RIR">RIR</button><button type="button" class="chip" data-scale="RPE">RPE</button></div>
        <label class="field outlined"><span class="effort-label"></span><input type="text" inputmode="decimal" name="effort" autocomplete="off" value="${esc(effortValue)}"></label>
        <p class="hint effort-hint"></p>
      </div>
      <label class="field outlined"><span>Notes</span><textarea name="note" maxlength="5000" rows="2">${esc(existing?.note ?? "")}</textarea></label>
      <p class="error" hidden></p>
      <button class="btn primary big">${existing ? "Valider" : "Enregistrer"}</button>
    </form>`, (d, close) => {
    const form = $<HTMLFormElement>("form", d);
    const field = (n: string) => form.elements.namedItem(n) as HTMLInputElement | null;
    let effortError = false;
    const drawScale = () => {
      d.querySelectorAll<HTMLElement>("[data-scale]").forEach(b => {
        b.classList.toggle("on", b.dataset.scale === scale);
        b.setAttribute("aria-pressed", String(b.dataset.scale === scale));
      });
      $(".effort-label", d).textContent = scale === "RIR" ? "RIR (facultatif)" : "RPE (facultatif)";
      const hint = $(".effort-hint", d);
      hint.classList.toggle("bad", effortError);
      hint.textContent = effortError
        ? (scale === "RIR" ? "Le RIR doit être un nombre entier entre 0 et 10." : "Le RPE doit être entre 1 et 10, par pas de 0,5.")
        : scale === "RIR"
          ? "Répétitions encore possibles avant l'échec. Laisse vide si tu ne le notes pas."
          : "Effort ressenti sur 10, demi-points acceptés (9,5). 10 = échec. Laisse vide si tu ne le notes pas.";
    };
    drawScale();
    d.querySelectorAll<HTMLElement>("[data-scale]").forEach(b => b.addEventListener("click", () => {
      if (b.dataset.scale === scale) return;
      scale = b.dataset.scale as EffortScale;
      field("effort")!.value = "";
      effortError = false;
      if (!savedEffort) setPref("effortScale", scale);
      drawScale();
    }));
    // Same filtering as the Android field: digits only for a RIR, a decimal separator for a RPE.
    field("effort")!.addEventListener("input", () => {
      const input = field("effort")!;
      input.value = scale === "RIR" ? input.value.replace(/\D/g, "").slice(0, 2) : input.value.replace(/[^\d.,]/g, "").slice(0, 4);
      if (effortError) { effortError = false; drawScale(); }
    });
    field("pro")!.addEventListener("change", () => {
      proMode = field("pro")!.checked;
      if (!savedEffort) setPref("proMode", proMode);
      effortError = false; drawScale();
      $<HTMLElement>(".pro", d).hidden = !proMode;
    });
    $("[data-info]", d).addEventListener("click", () => infoDialog("Mode pro : RIR et RPE", [
      "Note l'effort de ta série avec l'une des deux échelles : RIR = répétitions que tu aurais encore pu faire (RIR 2 = il en restait 2) ; RPE = effort ressenti sur 10 (RPE 10 = plus aucune répétition possible, RPE 8 = il en restait 2).",
      "Ta marge est ajoutée aux répétitions faites pour le 1RM estimé : 100 kg × 5 à RIR 2 compte comme 100 kg × 7. Au-delà de 4 répétitions en réserve (RPE inférieur à 6), seules 4 sont comptées.",
      "⚠️ Évaluer sa marge est difficile : une mauvaise estimation fausse ton 1RM estimé. Ce mode est fait pour les pratiquants expérimentés.",
    ]));
    form.addEventListener("submit", async event => {
      event.preventDefault();
      const error = $(".error", d);
      const show = (text: string) => { error.hidden = false; error.textContent = text; };
      const weightText = field("weight")!.value;
      const weight = exercise.isBodyweight && !weightText.trim() ? 0 : parseWeight(weightText);
      const reps = /^\s*\d+\s*$/.test(field("reps")!.value) ? Number(field("reps")!.value) : null;
      const bodyweight = exercise.isBodyweight ? parseWeight(field("bodyweight")!.value) : 0;
      const date = new Date(field("date")!.value).getTime();
      const effort = proMode ? parseSetEffort(scale, field("effort")!.value) : { rir: null, rpe: null };
      if (weight == null || reps == null || reps <= 0 || bodyweight == null || (exercise.isBodyweight && bodyweight <= 0) || !Number.isFinite(date)) {
        return show("Saisis un poids valide et au moins 1 répétition. En poids de corps, renseigne aussi ton poids (supérieur à 0).");
      }
      if (!effort) { effortError = true; drawScale(); return field("effort")!.focus(); }
      const note = (form.elements.namedItem("note") as HTMLTextAreaElement).value.trim() || null;
      const values = { exerciseId: exercise.id, date, weight, reps, bodyweightKg: bodyweight, note, rir: effort.rir, rpe: effort.rpe };
      try {
        const before = store.data().goals.filter(g => g.isCompleted).length;
        const saved = existing ? await store.updateRecord({ ...existing, ...values }) : await store.addRecord(values);
        if (!saved) return show("Série refusée : vérifie les valeurs.");
        close();
        if (store.data().goals.filter(g => g.isCompleted).length > before) toast("🎯 Objectif atteint !");
      } catch (e) { show(errorText(e)); }
    });
  });
}

// ---------- goal ----------

/** Add or edit a goal (GoalDialogs.kt): target weight × reps, linked exercise, automatic or manual, exact or equivalent. */
export function goalDialog(existing?: Goal) {
  const exercises = store.data().exercises.toSorted((a, b) => a.name.localeCompare(b.name, "fr"));
  openDialog(`
    <h3>${existing ? "Modifier l’objectif" : "Nouvel objectif"}</h3>
    <form method="dialog">
      <label class="field"><span>Exercice</span><select name="exercise">
        <option value="">Aucun (objectif libre)</option>
        ${exercises.map(e => `<option value="${e.id}"${e.id === existing?.linkedExerciseId ? " selected" : ""}>${esc(e.name)}</option>`).join("")}
      </select></label>
      <label class="field"><span>Nom</span><input type="text" name="name" maxlength="200" value="${esc(existing?.name ?? "")}" placeholder="Ex. : Squat à 100 kg"></label>
      <div class="grid2">
        <label class="field"><span>Poids visé (kg)</span><input type="text" inputmode="decimal" name="weight" value="${existing ? inputNum(existing.targetWeight) : ""}"></label>
        <label class="field"><span>Répétitions</span><input type="text" inputmode="numeric" name="reps" value="${existing?.targetReps ?? 1}"></label>
      </div>
      <label class="switch"><input type="checkbox" name="auto"${existing?.autoValidate ?? true ? " checked" : ""}> Validation automatique</label>
      <label class="switch"><input type="checkbox" name="exact"${existing?.exactMatch ? " checked" : ""}> Exactement ce poids et ces répétitions</label>
      <p class="hint">Sinon, une performance équivalente (Epley) suffit : 110 kg × 3 valide 100 kg × 5.</p>
      <p class="error" hidden></p>
      <div class="actions"><button type="button" class="btn" data-close>Annuler</button><button class="btn primary">${existing ? "Valider" : "Ajouter"}</button></div>
    </form>`, (d, close) => {
    const form = $<HTMLFormElement>("form", d);
    const get = (n: string) => form.elements.namedItem(n) as HTMLInputElement;
    const exerciseSelect = form.elements.namedItem("exercise") as HTMLSelectElement;
    const autoName = () => {
      const e = exercises.find(x => String(x.id) === exerciseSelect.value);
      const w = parseWeight(get("weight").value);
      if (e && !existing) get("name").placeholder = `${e.name}${w != null ? ` · ${inputNum(w)} kg × ${get("reps").value || 1}` : ""}`;
    };
    form.addEventListener("input", autoName);
    form.addEventListener("submit", async event => {
      event.preventDefault();
      const error = $(".error", d);
      const weight = parseWeight(get("weight").value);
      const reps = /^\s*\d+\s*$/.test(get("reps").value) ? Number(get("reps").value) : null;
      const linked = exerciseSelect.value ? Number(exerciseSelect.value) : null;
      const name = get("name").value.trim() || (linked != null ? get("name").placeholder : "");
      if (!name || weight == null || reps == null || reps <= 0) {
        error.hidden = false; error.textContent = "Saisis un nom, un poids valide et au moins 1 répétition."; return;
      }
      const input = { name, targetWeight: weight, targetReps: reps, linkedExerciseId: linked, autoValidate: linked != null && get("auto").checked, exactMatch: get("exact").checked };
      const goal = existing ? await store.updateGoal(existing.id, input) : await store.addGoal(input);
      close();
      if (goal?.isCompleted && !existing?.isCompleted) toast("🎯 Déjà atteint avec une de tes séries !");
    });
  });
}
