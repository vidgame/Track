// Dialogs of ExerciseDialogs.kt and GoalDialogs.kt (add or edit an exercise, a set, a goal), on native <dialog>.
import type { Exercise, Goal, WorkoutRecord } from "../domain/model.ts";
import { CATEGORIES, EXERCISE_CATALOG, categoryOf, catalogMatchRanges, catalogSearchKey, filterExerciseCatalog, type CatalogExercise } from "../domain/catalog.ts";
import { dataSummary, summaryLabel, type DataSummary } from "../domain/copies.ts";
import { deletionLoss, isTypedName, needsNameToDelete } from "../domain/deletion.ts";
import { effortLabel, parseSetEffort, formatRpe, type EffortScale } from "../domain/effort.ts";
import { MAX_REPS, MAX_WEIGHT_KG, parseBodyweightLoad, parseWeight } from "../domain/workout.ts";
import * as store from "../store.ts";
import * as cloud from "../cloud/session.ts";
import { pref, setPref } from "../storage.ts";
import { $, esc, errorText, icon, inputNum, num, onSubmit, toast } from "./dom.ts";
import { liftShareDialog } from "./share.ts";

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
      <div class="actions"><button class="btn" data-close>Annuler</button><button class="btn primary${action === "Supprimer" ? " danger" : ""}" data-ok>${esc(action)}</button></div>`,
    (d, close) => $("[data-ok]", d).addEventListener("click", () => { answer = true; close(); }));
    dialog.addEventListener("close", () => resolve(answer));
  });
}

/** Before deleting an exercise: what is lost and, for a long history, its name to type. */
export function deleteExerciseDialog(exercise: Exercise): Promise<boolean> {
  const sets = store.data().records.filter(r => r.exerciseId === exercise.id).length;
  const loss = deletionLoss(exercise.name, sets);
  if (!needsNameToDelete(sets)) return confirmDialog("Supprimer l'exercice ?", loss);
  return new Promise(resolve => {
    let answer = false;
    const dialog = openDialog(`<h3>Supprimer l'exercice ?</h3><p class="muted">${esc(loss)}</p>
      <form method="dialog">
        <label class="field"><span>Pour confirmer, tape le nom de l’exercice</span><input type="text" name="confirm-name" autocomplete="off" autocapitalize="off" spellcheck="false"></label>
        <div class="actions"><button type="button" class="btn" data-close>Annuler</button><button class="btn primary danger" data-ok disabled>Supprimer</button></div>
      </form>`, (d, close) => {
      const input = $<HTMLInputElement>("input", d), ok = $<HTMLButtonElement>("[data-ok]", d);
      input.addEventListener("input", () => { ok.disabled = !isTypedName(input.value, exercise.name); });
      onSubmit($<HTMLFormElement>("form", d), () => { if (isTypedName(input.value, exercise.name)) { answer = true; close(); } });
    });
    dialog.addEventListener("close", () => resolve(answer));
  });
}

export function infoDialog(title: string, paragraphs: string[]) {
  openDialog(`<h3>${esc(title)}</h3>${paragraphs.map(p => `<p class="muted">${esc(p)}</p>`).join("")}
    <div class="actions"><button class="btn primary" data-close>Compris</button></div>`);
}

const lastSetDate = new Intl.DateTimeFormat("fr-FR", { dateStyle: "long" });

/**
 * This browser and the cloud differ and cannot be merged (SyncChoiceUi.kt): both versions are compared, the user picks
 * the one to keep, then confirms. One tap never replaces anything, and the replaced version is kept as a copy.
 */
export function showSyncConflict() {
  const engine = cloud.sync();
  const conflict = engine?.conflict;
  if (!engine || !conflict) return;
  const open = document.querySelector<HTMLDialogElement>("dialog[data-conflict]");
  if (open?.dataset.conflict === conflict.revision) return;
  // The cloud changed while the choice was open: compare again with what it contains now.
  open?.close();
  open?.remove();

  const version = (title: string, s: DataSummary, action: string) => `<section class="version">
      <h4>${title}</h4><b>${esc(summaryLabel(s))}</b>
      ${s.lastRecordAt == null ? "" : `<small>Dernière série : ${esc(lastSetDate.format(s.lastRecordAt))}</small>`}
      <button class="btn" ${action}>Garder celle-ci</button></section>`;
  let stop = () => {};
  const dialog = openDialog("", (d, close) => {
    const compare = () => {
      d.innerHTML = `<h3>Quelle version garder ?</h3><p class="muted">${esc(conflict.message)}</p>
        ${version("CE NAVIGATEUR", dataSummary(store.data()), "data-keep-local")}
        ${version("CLOUD", conflict.cloud, "data-keep-cloud")}
        <div class="actions"><button class="btn" data-close>Plus tard</button></div>`;
      $("[data-keep-local]", d).addEventListener("click", () => confirm(true));
      $("[data-keep-cloud]", d).addEventListener("click", () => confirm(false));
    };
    const confirm = (keepLocal: boolean) => {
      const here = summaryLabel(dataSummary(store.data())), there = summaryLabel(conflict.cloud);
      const [title, text, copy, action] = keepLocal
        ? ["Remplacer le cloud ?", `Contenu actuel du cloud : ${there}. Il sera remplacé par celui de ce navigateur : ${here}.`,
          "Tes autres appareils recevront aussi cette version. Une copie du cloud actuel sera gardée dans ce navigateur : tu pourras la récupérer dans les paramètres.", "Remplacer le cloud"]
        : ["Remplacer les données de ce navigateur ?", `Contenu actuel de ce navigateur : ${here}. Il sera remplacé par celui du cloud : ${there}.`,
          "Une copie des données actuelles sera gardée dans ce navigateur : tu pourras la récupérer dans les paramètres.", "Remplacer ce navigateur"];
      d.innerHTML = `<h3>${title}</h3><p class="muted">${esc(text)}</p><p class="muted">${copy}</p>
        <div class="actions"><button class="btn" data-back>Annuler</button><button class="btn primary orange" data-confirm>${action}</button></div>`;
      $("[data-back]", d).addEventListener("click", compare);
      $("[data-confirm]", d).addEventListener("click", () => {
        close();
        if (keepLocal) void engine.keepLocal(conflict.revision);
        else { engine.dismissConflict(); void engine.restoreFromCloud(); }
      });
      // The keyboard starts on the button that replaces nothing.
      $("[data-back]", d).focus();
    };
    compare();
    d.addEventListener("close", () => stop());
  });
  dialog.dataset.conflict = conflict.revision;
  // Settled meanwhile (another tab, another device): there is nothing left to choose.
  stop = cloud.onChange(() => { if (cloud.sync()?.conflict?.revision !== conflict.revision) dialog.close(); });
}

// ---------- exercise ----------

/** New exercise: pick one from the catalogue or type a name (AddExerciseDialog), or edit an existing one. */
export function exerciseDialog(existing?: Exercise, onCreated?: (e: Exercise) => void) {
  if (!existing) return addExerciseDialog(onCreated);
  openDialog(`
    <div class="dialog-head">
      <span class="dialog-icon">${icon("edit")}</span>
      <h3>Modifier l’exercice</h3>
    </div>
    <form method="dialog" class="log-form">
      <label class="field outlined"><span>Nom</span><input type="text" name="name" maxlength="200" autocomplete="off" required value="${esc(existing.name)}"></label>
      <span class="field-title">Catégorie</span>
      <div class="cat-grid">${categoryGrid(existing.category)}</div>
      <div class="pro-row"><span>Poids de corps</span><label class="toggle"><input type="checkbox" role="switch" name="bw" aria-label="Poids de corps"${existing.isBodyweight ? " checked" : ""}><i></i></label></div>
      <p class="hint">Au poids du corps, la charge d’une série est ton poids + le lest.</p>
      <p class="error" hidden></p>
      <button class="btn primary big">Valider</button>
    </form>`, (d, close) => {
    const form = $<HTMLFormElement>("form", d);
    const name = form.elements.namedItem("name") as HTMLInputElement;
    const bw = form.elements.namedItem("bw") as HTMLInputElement;
    let category = existing.category;
    bindCategoryGrid(d, value => { category = value; });
    onSubmit(form, async () => {
      const error = $(".error", d);
      if (!name.value.trim()) { error.hidden = false; error.textContent = "Donne un nom à l’exercice."; return; }
      try { await store.editExercise(existing.id, name.value, category, bw.checked); close(); }
      catch (e) { error.hidden = false; error.textContent = errorText(e); }
    });
  });
}

/** Muscle groups as a 3-column grid of tiles (custom entry of PremiumAddExerciseDialog). */
const categoryGrid = (selected: string) => CATEGORIES.map(c =>
  `<button type="button" class="cat-tile${c.name === selected ? " on" : ""}" data-cat="${esc(c.name)}" aria-pressed="${c.name === selected}" style="--cat:${c.color}"><img src="img/${c.image}.webp" alt="">${esc(c.name)}</button>`).join("");

function bindCategoryGrid(root: HTMLElement, onPick: (category: string) => void) {
  root.querySelectorAll<HTMLElement>("[data-cat]").forEach(tile => tile.addEventListener("click", () => {
    root.querySelectorAll<HTMLElement>("[data-cat]").forEach(t => { t.classList.toggle("on", t === tile); t.setAttribute("aria-pressed", String(t === tile)); });
    onPick(tile.dataset.cat!);
  }));
}

/** Name with the matched letters highlighted (highlightCatalogMatch). */
function highlighted(label: string, query: string) {
  let html = "", at = 0;
  for (const [from, to] of catalogMatchRanges(label, query)) {
    html += esc(label.slice(at, from)) + `<mark>${esc(label.slice(from, to))}</mark>`;
    at = to;
  }
  return html + esc(label.slice(at));
}

/**
 * New exercise (PremiumAddExerciseDialog): from the catalogue, browsed by muscle or searched, or typed
 * freely. An exercise already in the list cannot be picked again from the catalogue.
 */
function addExerciseDialog(onCreated?: (e: Exercise) => void) {
  const existingKeys = new Set(store.data().exercises.map(e => catalogSearchKey(e.name)));
  const alreadyAdded = (entry: CatalogExercise) => existingKeys.has(catalogSearchKey(entry.name));
  let mode: "catalog" | "custom" = "catalog";
  let query = "";
  let expanded: string | null = null;
  let selected: CatalogExercise | null = null;
  let category = CATEGORIES[0].name;
  let saving = false;
  openDialog(`
    <h3>Nouvel exercice</h3>
    <div class="segmented" role="group" aria-label="Mode de création">
      <button type="button" data-mode="catalog">Catalogue</button><button type="button" data-mode="custom">Saisie libre</button>
    </div>
    <form method="dialog" class="log-form">
      <div data-pane="catalog">
        <label class="search-input">${icon("search")}<input type="search" name="q" autocomplete="off" aria-label="Rechercher un exercice" placeholder="Rechercher un exercice"></label>
        <p class="hint list-hint"></p>
        <div class="muscles" role="list"></div>
      </div>
      <div data-pane="custom" hidden>
        <label class="field outlined"><span>Nom</span><input type="text" name="name" maxlength="200" autocomplete="off"></label>
        <span class="field-title">Catégorie</span>
        <div class="cat-grid">${categoryGrid(category)}</div>
        <div class="pro-row"><span>Poids de corps</span><label class="toggle"><input type="checkbox" role="switch" name="bw" aria-label="Poids de corps"><i></i></label></div>
        <p class="hint bw-hint" hidden>Le poids du corps se définit dans le profil.</p>
      </div>
      <p class="error" hidden></p>
      <button class="btn primary big" data-create>Créer</button>
    </form>`, (d, close) => {
    const form = $<HTMLFormElement>("form", d);
    const search = form.elements.namedItem("q") as HTMLInputElement;
    const name = form.elements.namedItem("name") as HTMLInputElement;
    const bw = form.elements.namedItem("bw") as HTMLInputElement;
    const muscles = $(".muscles", d);
    const create = $<HTMLButtonElement>("[data-create]", d);
    const canCreate = () => !saving && (mode === "catalog" ? selected != null : name.value.trim() !== "");
    const drawButton = () => { create.disabled = !canCreate(); create.textContent = saving ? "Enregistrement…" : "Créer"; };
    const drawMode = () => {
      d.querySelectorAll<HTMLElement>("[data-mode]").forEach(b => { b.classList.toggle("on", b.dataset.mode === mode); b.setAttribute("aria-pressed", String(b.dataset.mode === mode)); });
      d.querySelectorAll<HTMLElement>("[data-pane]").forEach(p => { p.hidden = p.dataset.pane !== mode; });
      drawButton();
    };
    const drawCatalog = () => {
      const results = filterExerciseCatalog(query, null);
      const searching = query.trim() !== "";
      // Only a visible entry not yet added can be created: a search that hides it cancels the choice.
      if (selected && (!results.includes(selected) || alreadyAdded(selected) || (!searching && expanded !== selected.category))) selected = null;
      $(".list-hint", d).textContent = searching ? "Résultats par muscle" : "Choisis un muscle";
      if (!results.length) {
        muscles.innerHTML = `<div class="empty-small"><p class="muted">Aucun exercice trouvé.</p><button type="button" class="link-btn" data-custom>Créer un exercice personnalisé</button></div>`;
        drawButton();
        return;
      }
      muscles.innerHTML = CATEGORIES.map(cat => {
        const entries = results.filter(e => e.category === cat.name);
        if (!entries.length) return "";
        const open = searching || expanded === cat.name;
        const hasSelection = selected?.category === cat.name;
        return `<div class="muscle${open ? " open" : ""}${hasSelection ? " picked" : ""}" style="--cat:${cat.color}" role="listitem">
          <button type="button" class="muscle-head" data-muscle="${esc(cat.name)}" aria-expanded="${open}"${searching ? " disabled" : ""}>
            <span class="muscle-icon"><img src="img/${cat.image}.webp" alt=""></span>
            <span class="muscle-text"><b>${esc(cat.name)}</b><small>${entries.length} exercice${entries.length > 1 ? "s" : ""}</small></span>
            <svg class="i expand" viewBox="0 0 24 24" aria-hidden="true"><path d="m6 9 6 6 6-6"/></svg>
          </button>
          ${open ? `<div class="entries">${entries.map(e => {
            const added = alreadyAdded(e);
            const on = e === selected;
            const details = [e.isBodyweight ? "Poids de corps" : "", added ? "Déjà ajouté" : ""].filter(Boolean).join(" · ");
            return `<button type="button" class="entry${on ? " on" : ""}" data-entry="${esc(e.name)}" aria-pressed="${on}"${added ? " disabled" : ""}>
              <span><span class="entry-name">${highlighted(e.name, query)}</span>${details ? `<small>${details}</small>` : ""}</span>${on ? icon("check") : ""}</button>`;
          }).join("")}</div>` : ""}
        </div>`;
      }).join("");
      drawButton();
    };
    d.querySelectorAll<HTMLElement>("[data-mode]").forEach(b => b.addEventListener("click", () => { mode = b.dataset.mode as typeof mode; drawMode(); }));
    search.addEventListener("input", () => { query = search.value; drawCatalog(); });
    muscles.addEventListener("click", event => {
      const target = event.target as Element;
      if (target.closest("[data-custom]")) { name.value = query.trim(); mode = "custom"; drawMode(); name.focus(); return; }
      const head = target.closest<HTMLElement>("[data-muscle]");
      if (head) {
        expanded = expanded === head.dataset.muscle ? null : head.dataset.muscle!;
        drawCatalog();
        // The opened muscle moves to the top of the list so its exercises are visible.
        muscles.querySelector<HTMLElement>(`[data-muscle="${CSS.escape(expanded ?? "")}"]`)?.scrollIntoView({ block: "start", behavior: matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth" });
        return;
      }
      const entry = target.closest<HTMLElement>("[data-entry]");
      if (entry) {
        const pick = EXERCISE_CATALOG.find(e => e.name === entry.dataset.entry)!;
        selected = selected === pick ? null : pick;
        drawCatalog();
      }
    });
    name.addEventListener("input", drawButton);
    bw.addEventListener("change", () => { $(".bw-hint", d).hidden = !bw.checked; });
    bindCategoryGrid(d, value => { category = value; });
    drawMode();
    drawCatalog();
    onSubmit(form, async () => {
      if (!canCreate()) return;
      const error = $(".error", d);
      const values = mode === "catalog" ? { name: selected!.name, category: selected!.category, bw: selected!.isBodyweight } : { name: name.value, category, bw: bw.checked };
      saving = true; drawButton();
      try {
        const created = await store.addExercise(values.name, values.category, values.bw);
        if (created) onCreated?.(created);
        close();
      } catch (e) { error.hidden = false; error.textContent = errorText(e); }
      finally { saving = false; if (d.open) drawButton(); }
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

/** Actions on one set (RecordActionDialog): favourite, edit, delete, share as an image (LiftShareDialog). Media stay on the phone. */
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
    $("[data-share]", d).addEventListener("click", () => { close(); liftShareDialog(exercise, record, actions.personalRecord); });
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
      "Ta marge est ajoutée aux répétitions faites pour la performance et le 1RM estimé : 100 kg × 5 à RIR 2 compte comme 100 kg × 7. Au-delà de 4 répétitions en réserve (RPE inférieur à 6), seules 4 sont comptées.",
      "⚠️ Évaluer sa marge est difficile : une mauvaise estimation fausse tes records et ton 1RM estimé. Ce mode est fait pour les pratiquants expérimentés.",
    ]));
    onSubmit(form, async () => {
      const error = $(".error", d);
      const show = (text: string) => { error.hidden = false; error.textContent = text; };
      const weightText = field("weight")!.value;
      // At bodyweight the load can be negative (assistance): otherwise an assisted set made on another device could
      // not be edited here.
      const weight = exercise.isBodyweight ? (weightText.trim() ? parseBodyweightLoad(weightText) : 0) : parseWeight(weightText);
      const reps = /^\s*\d+\s*$/.test(field("reps")!.value) ? Number(field("reps")!.value) : null;
      const bodyweight = exercise.isBodyweight ? parseWeight(field("bodyweight")!.value) : 0;
      const date = new Date(field("date")!.value).getTime();
      const effort = proMode ? parseSetEffort(scale, field("effort")!.value) : { rir: null, rpe: null };
      if (weight == null || reps == null || reps < 1 || reps > MAX_REPS || bodyweight == null || !Number.isFinite(date)
        || (exercise.isBodyweight && (bodyweight <= 0 || bodyweight + weight < 0))) {
        return show(`Saisis un poids valide (${num(MAX_WEIGHT_KG)} kg au plus) et de 1 à ${num(MAX_REPS)} répétitions. En poids de corps, renseigne aussi ton poids (supérieur à 0).`);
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
/** Picks the exercise linked to a goal (ExerciseSearchDialog): searched by name, accents ignored. */
function exerciseSearchDialog(selectedId: number | null, onPick: (exercise: Exercise | null) => void) {
  const exercises = store.data().exercises.toSorted((a, b) => a.name.localeCompare(b.name, "fr"));
  openDialog(`
    <h3>Rechercher un exo</h3>
    <label class="search-input">${icon("search")}<input type="search" name="q" autocomplete="off" aria-label="Nom de l'exercice" placeholder="Nom de l'exercice"></label>
    <div class="pick-list" role="list"></div>
    <div class="actions"><button type="button" class="btn" data-none>Aucun</button><button type="button" class="btn" data-close>Fermer</button></div>`, (d, close) => {
    const search = $<HTMLInputElement>("input", d);
    const list = $(".pick-list", d);
    const draw = () => {
      const q = catalogSearchKey(search.value);
      const shown = exercises.filter(e => !q || catalogSearchKey(e.name).includes(q));
      // Each entry stays a button inside its list item: a button given the role of a list item is no longer announced as
      // something to press.
      list.innerHTML = shown.length ? shown.map(e => `<div role="listitem" class="pick-item"><button type="button" class="entry${e.id === selectedId ? " on" : ""}" data-id="${e.id}" style="--cat:${categoryOf(e.category)?.color ?? "var(--blue)"}">
          <span><span class="entry-name">${highlighted(e.name, search.value)}</span><small>${esc(e.category)}${e.id === selectedId ? " · Sélection actuelle" : ""}</small></span>${e.id === selectedId ? icon("check") : ""}</button></div>`).join("")
        : `<p class="muted empty-small">Aucun exercice trouvé.</p>`;
    };
    search.addEventListener("input", draw);
    list.addEventListener("click", event => {
      const id = (event.target as Element).closest<HTMLElement>("[data-id]")?.dataset.id;
      if (id) { onPick(exercises.find(e => String(e.id) === id) ?? null); close(); }
    });
    $("[data-none]", d).addEventListener("click", () => { onPick(null); close(); });
    draw();
    search.focus();
  });
}

/**
 * Add or edit a goal (PremiumGoalDialog): name, target weight × reps, optional linked exercise. Linking
 * an exercise turns on automatic validation, by equivalent performance (Epley) or exact match.
 */
export function goalDialog(existing?: Goal) {
  const exercises = store.data().exercises;
  let linked = exercises.find(e => e.id === existing?.linkedExerciseId) ?? null;
  let autoValidate = existing?.autoValidate ?? false;
  let exactMatch = existing?.exactMatch ?? false;
  let warning = false;
  let attempted = false;
  openDialog(`
    <div class="goal-head"><span class="goal-icon">${icon("trophy")}</span><h3>${existing ? "Modifier l’objectif" : "Nouvel objectif"}</h3></div>
    <form method="dialog" class="log-form goal-form">
      <label class="field outlined"><span>Nom de l’objectif</span><input type="text" name="name" maxlength="200" autocomplete="off" value="${esc(existing?.name ?? "")}" autofocus></label>
      <div class="grid2">
        <label class="field outlined"><span class="weight-label"></span><span class="with-suffix"><input type="text" inputmode="decimal" name="weight" autocomplete="off" value="${existing ? inputNum(existing.targetWeight) : ""}"><em>kg</em></span></label>
        <label class="field outlined"><span>Répétitions</span><input type="text" inputmode="numeric" name="reps" autocomplete="off" value="${existing?.targetReps ?? ""}"></label>
      </div>
      <p class="hint bw-hint" hidden>Pour un exercice au poids du corps, ce champ représente le lest.</p>
      <span class="field-title small">Lier un exo (facultatif)</span>
      <div class="link-card">
        <button type="button" class="link-main" data-search><span class="link-name"></span><small class="link-cat"></small></button>
        <button type="button" class="icon-btn" data-search aria-label="Rechercher">${icon("search")}</button>
        <button type="button" class="link-btn danger" data-unlink>Retirer</button>
      </div>
      <div class="auto-card">
        <span><b>Validation auto</b><small class="auto-state"></small></span>
        <label class="toggle purple"><input type="checkbox" role="switch" name="auto" aria-label="Validation auto"><i></i></label>
      </div>
      <div class="chips match-chips"><button type="button" class="chip" data-exact="false">Équivalente</button><button type="button" class="chip" data-exact="true">Précise</button></div>
      <p class="goal-hint"></p>
      <p class="error" hidden></p>
      <button class="btn big goal-submit">${existing ? "Mettre à jour" : "Créer"}</button>
    </form>`, (d, close) => {
    const form = $<HTMLFormElement>("form", d);
    const get = (n: string) => form.elements.namedItem(n) as HTMLInputElement;
    const auto = get("auto");
    const complete = () => get("name").value.trim() !== "" && parseWeight(get("weight").value) != null && /^\s*\d+\s*$/.test(get("reps").value) && Number(get("reps").value) > 0;
    const draw = () => {
      const can = linked != null;
      $(".weight-label", d).textContent = linked?.isBodyweight ? "Lest cible" : "Poids cible";
      $(".bw-hint", d).hidden = !linked?.isBodyweight;
      $(".link-name", d).textContent = linked?.name ?? "Aucun exercice lié";
      $(".link-cat", d).textContent = linked?.category ?? "";
      $<HTMLElement>("[data-unlink]", d).hidden = !can;
      $(".link-card", d).classList.toggle("warn", warning && !can);
      auto.checked = can && autoValidate;
      $(".auto-card", d).classList.toggle("off", !can);
      $(".auto-state", d).textContent = can ? (autoValidate ? "Active" : "Désactivée") : "Exercice requis";
      $<HTMLElement>(".match-chips", d).hidden = !(can && autoValidate);
      d.querySelectorAll<HTMLElement>("[data-exact]").forEach(b => {
        const on = (b.dataset.exact === "true") === exactMatch;
        b.classList.toggle("on", on); b.setAttribute("aria-pressed", String(on));
      });
      const hint = $(".goal-hint", d);
      hint.dataset.tone = !can ? "none" : !autoValidate ? "off" : exactMatch ? "exact" : "equivalent";
      hint.textContent = !can ? "Ajoute un exercice pour activer la validation auto."
        : !autoValidate ? "Active la validation auto pour ne pas devoir valider toi même."
        : exactMatch ? "Même charge et même nombre de répétitions." : "Valide si la performance est au moins équivalente.";
      $(".goal-submit", d).classList.toggle("ready", complete());
      for (const n of ["name", "weight", "reps"]) {
        const bad = attempted && (n === "name" ? !get(n).value.trim() : n === "weight" ? parseWeight(get(n).value) == null : !(Number(get(n).value) > 0));
        get(n).closest(".field")!.classList.toggle("bad", bad);
      }
    };
    const setAuto = (on: boolean) => { if (linked) autoValidate = on; else warning = true; draw(); };
    d.querySelectorAll("[data-search]").forEach(b => b.addEventListener("click", () => exerciseSearchDialog(linked?.id ?? null, pick => {
      linked = pick; warning = false; autoValidate = pick != null; draw();
    })));
    $("[data-unlink]", d).addEventListener("click", () => { linked = null; warning = false; draw(); });
    auto.addEventListener("change", () => setAuto(auto.checked));
    const card = $(".auto-card", d);
    // The whole card is a large target for the pointer; the switch inside it is the one control for the keyboard and
    // screen readers (a focusable card around it would nest one control in another).
    card.addEventListener("click", event => { if (!(event.target as Element).closest(".toggle")) setAuto(!autoValidate); });
    d.querySelectorAll<HTMLElement>("[data-exact]").forEach(b => b.addEventListener("click", () => { exactMatch = b.dataset.exact === "true"; draw(); }));
    form.addEventListener("input", draw);
    draw();
    onSubmit(form, async () => {
      if (!complete()) { attempted = true; draw(); return; }
      const input = {
        name: get("name").value.trim(), targetWeight: parseWeight(get("weight").value)!, targetReps: Number(get("reps").value),
        linkedExerciseId: linked?.id ?? null, autoValidate: linked != null && autoValidate, exactMatch,
      };
      try {
        const goal = existing ? await store.updateGoal(existing.id, input) : await store.addGoal(input);
        close();
        if (goal?.isCompleted && !existing?.isCompleted) toast("🎯 Déjà atteint avec une de tes séries !");
      } catch (e) { const error = $(".error", d); error.hidden = false; error.textContent = errorText(e); }
    });
  });
}
