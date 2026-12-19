// "Analyse avec une IA" (TrackAnalysisExport.kt): choose an analysis, the exercises and a period, then send one text
// file to an AI chat. The site cannot hand a file to another app: for a named assistant it saves the file, copies
// the request and opens that assistant's web chat; "Autre app" uses the system share sheet when there is one.
import type { Exercise } from "../domain/model.ts";
import {
  ANALYSIS_ASSISTANTS, ANALYSIS_PERIODS, ANALYSIS_PRESETS, analysisChoiceFromJson, analysisChoiceToJson, analysisDocument,
  analysisFileName, analysisPrompt, analysisSetCounts, assistantLabel, buildAnalysisData,
  type AnalysisAssistant, type AnalysisChoice, type AnalysisPeriod, type AnalysisPreset, type AnalysisSource,
} from "../domain/analysis.ts";
import { dayKey } from "../domain/history.ts";
import * as store from "../store.ts";
import * as cloud from "../cloud/session.ts";
import { pref, setPref } from "../storage.ts";
import { openDialog } from "./dialogs.ts";
import { $, esc, icon } from "./dom.ts";

const PREVIEW_RAW_CHARS = 4_000;
const zone = () => Intl.DateTimeFormat().resolvedOptions().timeZone;
const plural = (n: number, one: string, other: string) => `${n} ${n < 2 ? one : other}`;
/** Each account keeps its own last analysis on this browser, as on the phone. */
const owner = () => cloud.currentAccount()?.uid ?? "guest";
const lastKey = () => `analysis.last.${owner()}`;

function analysisSource(): AnalysisSource {
  const s = store.data();
  return {
    exercises: s.exercises, records: s.records, goals: s.goals,
    favoriteRecordIds: s.favoriteRecordIds ?? [], currentBodyweightKg: s.currentBodyweightKg ?? 0,
  };
}

function sizeLabel(bytes: number) {
  if (bytes < 1024) return `${bytes} o`;
  if (bytes < 1024 * 1024) return `${Math.ceil(bytes / 1024)} Ko`;
  return `${(bytes / 1048576).toFixed(1)} Mo`;
}

function daysAgo(at: number) {
  const days = Math.max(0, Math.round((Date.parse(dayKey(Date.now())) - Date.parse(dayKey(at))) / 86_400_000));
  return days === 0 ? "aujourd'hui" : days === 1 ? "hier" : `il y a ${days} jours`;
}

function saveText(text: string, name: string) {
  const url = URL.createObjectURL(new Blob([text], { type: "text/plain;charset=utf-8" }));
  const link = Object.assign(document.createElement("a"), { href: url, download: name });
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

const copy = (text: string) => navigator.clipboard?.writeText(text).then(() => true, () => false) ?? Promise.resolve(false);
const bytes = (text: string) => new TextEncoder().encode(text).length;

/** Opens the analysis; `exercise` limits it to that exercise (opened from its page), otherwise the whole account. */
export function analysisDialog(exercise?: Exercise) {
  const last = analysisChoiceFromJson(pref<string | null>(lastKey(), null));
  const previous = last && (!exercise || (last.exerciseIds.length === 1 && last.exerciseIds[0] === exercise.id)) ? last : null;
  let preset: AnalysisPreset = previous?.preset ?? "Review";
  let question = previous?.preset === "Custom" ? previous.question : "";
  let period: AnalysisPeriod = previous?.period ?? (exercise ? "All" : "ThreeMonths");
  let assistant: AnalysisAssistant = previous?.assistant ?? "ChatGpt";
  // Empty: every exercise. From an exercise page, the export stays on that exercise.
  let selected = new Set<number>(exercise ? [exercise.id] : previous?.exerciseIds ?? []);
  let showDetails = false, busy = false;

  /** An exercise deleted since the last analysis simply leaves the selection. */
  const chosen = () => store.data().exercises.filter(e => selected.has(e.id))
    .sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()));
  const current = (): AnalysisChoice => ({ preset, period, assistant, question: question.trim(), exerciseIds: chosen().map(e => e.id), at: 0 });

  /** Builds the export of `choice` from the data as they are now, never from a stale preview. */
  function prepare(choice: AnalysisChoice) {
    const source = analysisSource();
    const scoped = choice.exerciseIds.map(id => {
      const found = source.exercises.find(e => e.id === id);
      if (!found) throw new Error("Cet exercice n'existe plus. Choisis une autre analyse.");
      return found;
    }).sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()));
    const ask = analysisPrompt(choice.preset, choice.question, scoped.map(e => e.name));
    if (ask == null) throw new Error("Écris ta question.");
    const data = buildAnalysisData(source, choice.period, choice.exerciseIds, Date.now(), zone());
    const label = scoped.length === 0 ? null : scoped.length === 1 ? scoped[0].name : plural(scoped.length, "exercice", "exercices");
    return { ask, text: analysisDocument(data, ask), name: analysisFileName(dayKey(Date.now()), label) };
  }
  const remember = (choice: AnalysisChoice) => setPref(lastKey(), analysisChoiceToJson({ ...choice, at: Date.now() }));

  openDialog(`<div class="analysis">
      <div class="analysis-top">
        <button type="button" class="icon-btn round" data-close aria-label="${exercise ? "Retour à l'exercice" : "Retour au profil"}">${icon("back")}</button>
        <span><h3>Analyse avec une IA</h3>${exercise ? `<small>${esc(exercise.name)}</small>` : ""}</span>
      </div>
      <div data-body></div>
    </div>`, d => {
    d.classList.add("analysis-dialog");
    const body = $("[data-body]", d);
    let message = "";

    const draw = () => {
      const names = chosen();
      const data = buildAnalysisData(analysisSource(), period, names.map(e => e.id), Date.now(), zone());
      const prompt = analysisPrompt(preset, question, names.map(e => e.name));
      const size = prompt == null ? null : bytes(analysisDocument(data, prompt));
      const brand = ANALYSIS_ASSISTANTS[assistant].brand;
      const scopeName = (choice: AnalysisChoice) => exercise || !choice.exerciseIds.length ? null
        : choice.exerciseIds.length === 1 ? store.data().exercises.find(e => e.id === choice.exerciseIds[0])?.name ?? null
        : plural(choice.exerciseIds.length, "exercice", "exercices");
      body.innerHTML = `
        ${previous ? `<button type="button" class="analysis-replay" data-replay${busy ? " disabled" : ""}>${icon("replay")}
          <span><b>Relancer ma dernière analyse</b><small>${esc([`${ANALYSIS_PRESETS[previous.preset].emoji} ${ANALYSIS_PRESETS[previous.preset].label}`,
            scopeName(previous), ANALYSIS_PERIODS[previous.period].label, assistantLabel(previous.assistant), daysAgo(previous.at)].filter(Boolean).join(" · "))}</small></span>
          ${icon("chevron")}</button>` : ""}
        <p class="analysis-title">Que veux-tu savoir ?</p>
        <div class="preset-grid" role="radiogroup" aria-label="Que veux-tu savoir ?">${(Object.keys(ANALYSIS_PRESETS) as AnalysisPreset[]).map(key =>
          `<button type="button" class="preset${key === preset ? " on" : ""}" role="radio" aria-checked="${key === preset}" data-preset="${key}">
            <span aria-hidden="true">${ANALYSIS_PRESETS[key].emoji}</span><span class="grow">${esc(ANALYSIS_PRESETS[key].label)}</span>${key === preset ? icon("check") : ""}</button>`).join("")}</div>
        ${preset === "Custom" ? `<textarea name="question" rows="3" maxlength="1000" aria-label="Ta question" placeholder="Ex. : pourquoi mon squat n'avance plus ?">${esc(question)}</textarea>` : ""}
        ${exercise ? "" : `<p class="analysis-title">Exercices</p>
          <button type="button" class="analysis-pick${names.length ? " on" : ""}" data-pick>${icon("dumbbell")}
            <span class="grow">${esc(names.length ? names.map(e => e.name).join(", ") : "Tous les exercices")}</span><em>Choisir</em>${icon("chevron")}</button>`}
        <p class="analysis-title">Période</p>
        <div class="chips">${(Object.keys(ANALYSIS_PERIODS) as AnalysisPeriod[]).map(key =>
          `<button type="button" class="chip ghost${key === period ? " on" : ""}" aria-pressed="${key === period}" data-period="${key}">${esc(ANALYSIS_PERIODS[key].label)}</button>`).join("")}</div>
        <p class="analysis-title">Envoyer à</p>
        <div class="chips">${(Object.keys(ANALYSIS_ASSISTANTS) as AnalysisAssistant[]).map(key =>
          `<button type="button" class="chip ghost${key === assistant ? " on" : ""}" aria-pressed="${key === assistant}" data-assistant="${key}">${esc(assistantLabel(key))}</button>`).join("")}</div>
        <div class="analysis-file">
          <p>${icon("file")}<span data-stats>${esc([plural(data.stats.sessions, "séance", "séances"), plural(data.stats.exercises, "exercice", "exercices"),
            plural(data.stats.sets, "série", "séries"), plural(data.stats.goals, "objectif", "objectifs")].join(" · ") + (size == null ? "" : ` · ${sizeLabel(size)}`))}</span></p>
          ${data.stats.sets === 0 ? `<p class="analysis-warn">Aucune série sur cette période : choisis une période plus longue.</p>` : ""}
          <div class="analysis-links">
            <button type="button" class="link-btn" data-preview${prompt == null ? " disabled" : ""}>Voir le contenu</button>
            <button type="button" class="link-btn muted" data-details aria-expanded="${showDetails}">${showDetails ? "Masquer les détails" : "Quelles données sont partagées ?"}</button>
          </div>
          ${showDetails ? `<p class="hint">Un résumé chiffré (séances, records, volume, objectifs) puis le détail des séries de la période : charges, répétitions, notes et favoris. Sans photos, vidéos ni identifiants de compte. Le fichier est un instantané : refais un export pour actualiser l'analyse.</p>` : ""}
        </div>
        <p class="analysis-message" role="status">${esc(message)}</p>
        <div class="analysis-actions">
          <button type="button" class="btn primary" data-send${busy || prompt == null ? " disabled" : ""}>${icon("share")} ${esc(busy ? "Préparation…" : brand ? `Envoyer à ${brand}` : "Partager le fichier")}</button>
          <button type="button" class="btn" data-save${busy || prompt == null ? " disabled" : ""}>${icon("download")} Enregistrer</button>
        </div>
        <p class="hint">${brand ? `Le fichier est enregistré et la demande copiée : dans ${esc(brand)}, joins le fichier avec +, puis colle la demande.`
          : "La demande est aussi copiée : si elle n'apparaît pas dans le chat, colle-la."}</p>`;
    };

    const run = async (block: () => Promise<string>) => {
      busy = true; message = ""; draw();
      try { message = await block(); }
      catch (e) { message = e instanceof Error && e.message ? e.message : "Export impossible. Réessaie."; }
      finally { busy = false; draw(); }
    };

    const send = (choice: AnalysisChoice) => run(async () => {
      const { ask, text, name } = prepare(choice);
      const copied = copy(ask);
      const url = ANALYSIS_ASSISTANTS[choice.assistant].url;
      remember(choice);
      if (url) {
        saveText(text, name);
        window.open(url, "_blank", "noopener");
        return (await copied) ? `Fichier enregistré et demande copiée : joins « ${name} » avec + dans le chat, puis colle la demande.`
          : `Fichier enregistré : joins « ${name} » avec + dans le chat, puis écris ta demande.`;
      }
      const file = new File([text], name, { type: "text/plain" });
      if (navigator.canShare?.({ files: [file] })) {
        try { await navigator.share({ files: [file], text: ask, title: name }); }
        catch (e) { if ((e as Error).name === "AbortError") return ""; throw e; }
        return (await copied) ? "Demande copiée : colle-la dans le chat si elle n'apparaît pas." : "";
      }
      saveText(text, name);
      return "Partage indisponible sur ce navigateur : le fichier est enregistré. Joins-le dans le chat avec +, puis colle la demande copiée.";
    });

    body.addEventListener("click", event => {
      const t = event.target as Element;
      if (busy) return;
      const presetButton = t.closest<HTMLElement>("[data-preset]");
      if (presetButton) {
        preset = presetButton.dataset.preset as AnalysisPreset;
        draw();
        if (preset === "Custom") d.querySelector<HTMLTextAreaElement>("[name=question]")?.focus();
        return;
      }
      const periodButton = t.closest<HTMLElement>("[data-period]");
      if (periodButton) { period = periodButton.dataset.period as AnalysisPeriod; draw(); return; }
      const assistantButton = t.closest<HTMLElement>("[data-assistant]");
      if (assistantButton) { assistant = assistantButton.dataset.assistant as AnalysisAssistant; draw(); return; }
      if (t.closest("[data-details]")) { showDetails = !showDetails; draw(); return; }
      if (t.closest("[data-replay]") && previous) { void send(previous); return; }
      if (t.closest("[data-send]")) { void send(current()); return; }
      if (t.closest("[data-save]")) {
        void run(async () => {
          const choice = current();
          const { ask, text, name } = prepare(choice);
          saveText(text, name);
          remember(choice);
          return (await copy(ask)) ? "Fichier enregistré. Joins-le dans le chat avec +, puis colle la demande copiée." : "Fichier enregistré. Joins-le dans le chat avec +.";
        });
        return;
      }
      if (t.closest("[data-preview]")) {
        try { const { text } = prepare(current()); previewDialog(text); }
        catch (e) { message = (e as Error).message; draw(); }
        return;
      }
      if (t.closest("[data-pick]")) exercisePicker(period, selected, ids => { selected = ids; draw(); });
    });
    body.addEventListener("input", event => {
      const area = event.target as HTMLTextAreaElement;
      if (area.name !== "question") return;
      question = area.value;
      // Only the parts that depend on the question: redrawing would lose the caret.
      const prompt = analysisPrompt(preset, question, chosen().map(e => e.name));
      d.querySelectorAll<HTMLButtonElement>("[data-send], [data-save], [data-preview]").forEach(b => { b.disabled = prompt == null; });
    });
    draw();
  });
}

/** The file as the AI will receive it; the raw data are cut to stay quick to read. */
function previewDialog(text: string) {
  const cut = Math.max(text.indexOf("```json"), 0) + PREVIEW_RAW_CHARS;
  const shown = text.length <= cut ? text : `${text.slice(0, cut)}\n…\n(aperçu tronqué : le fichier contient toutes les séries de la période)`;
  openDialog(`<div class="analysis-preview">
      <div class="analysis-top"><h3>Contenu du fichier</h3><button type="button" class="icon-btn plain" data-close aria-label="Fermer">${icon("close")}</button></div>
      <pre tabindex="0">${esc(shown)}</pre>
    </div>`, d => d.classList.add("analysis-dialog"));
}

/** Exercises to analyse. Nothing ticked: every exercise. Set counts follow the period; most trained first. */
function exercisePicker(period: AnalysisPeriod, initial: Set<number>, onConfirm: (ids: Set<number>) => void) {
  const source = analysisSource();
  const counts = analysisSetCounts(source, period, Date.now(), zone());
  const used = new Set(source.records.map(r => r.exerciseId));
  const exercises = source.exercises.filter(e => used.has(e.id) || initial.has(e.id))
    .sort((a, b) => (counts.get(b.id) ?? 0) - (counts.get(a.id) ?? 0) || a.name.toLowerCase().localeCompare(b.name.toLowerCase()));
  const selection = new Set(initial);
  openDialog(`<div class="analysis-picker">
      <div class="analysis-top">
        <button type="button" class="icon-btn round" data-close aria-label="Retour">${icon("back")}</button>
        <h3>Exercices à analyser</h3>
      </div>
      ${exercises.length > 8 ? `<label class="search-field">${icon("search")}<input type="search" name="q" maxlength="60" placeholder="Rechercher un exercice" aria-label="Rechercher un exercice"></label>` : ""}
      <label class="pick-row all"><input type="checkbox" data-all><b>Tous les exercices</b></label>
      <div class="pick-list">${exercises.map(e => `<label class="pick-row" data-name="${esc(e.name.toLowerCase())}">
        <input type="checkbox" value="${e.id}"><span><span class="pick-name">${esc(e.name)}</span>
        <small>${esc(e.category)} · ${plural(counts.get(e.id) ?? 0, "série", "séries")}</small></span></label>`).join("")}</div>
      <button type="button" class="btn primary big" data-confirm></button>
    </div>`, (d, close) => {
    d.classList.add("analysis-dialog");
    const sync = () => {
      $<HTMLInputElement>("[data-all]", d).checked = selection.size === 0;
      d.querySelectorAll<HTMLInputElement>(".pick-list input").forEach(box => { box.checked = selection.has(Number(box.value)); });
      $("[data-confirm]", d).textContent = selection.size === 0 ? "Analyser tous les exercices"
        : `Analyser ${plural(selection.size, "exercice", "exercices")}`;
    };
    $("[data-all]", d).addEventListener("change", () => { selection.clear(); sync(); });
    d.querySelector(".pick-list")!.addEventListener("change", event => {
      const box = event.target as HTMLInputElement;
      if (box.checked) selection.add(Number(box.value)); else selection.delete(Number(box.value));
      sync();
    });
    d.querySelector<HTMLInputElement>("[name=q]")?.addEventListener("input", event => {
      const q = (event.target as HTMLInputElement).value.trim().toLowerCase();
      d.querySelectorAll<HTMLElement>(".pick-list .pick-row").forEach(row => { row.hidden = q !== "" && !row.dataset.name!.includes(q); });
    });
    $("[data-confirm]", d).addEventListener("click", () => { onConfirm(new Set(selection)); close(); });
    sync();
  });
}
