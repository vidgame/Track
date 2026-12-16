// Profile and data (ProfileDialog.kt, DataExportUi.kt): bodyweight, JSON export and import, reading the phone's cloud
// backup, copies kept before an import, install, erase.
import { isEmptySnapshot, type Snapshot } from "../domain/model.ts";
import { fromExportJson, toExportJson } from "../domain/snapshot.ts";
import { parseWeight } from "../domain/workout.ts";
import * as cloud from "../cloud.ts";
import * as store from "../store.ts";
import { eraseAll, restoreCopies } from "../storage.ts";
import { confirmDialog } from "./dialogs.ts";
import { $, errorText, esc, icon, inputNum, toast } from "./dom.ts";

const summary = (s: Snapshot) => `${s.exercises.length} exercice(s), ${s.records.length} série(s), ${s.goals.length} objectif(s)`;
const fullDate = new Intl.DateTimeFormat("fr-FR", { dateStyle: "long", timeStyle: "short" });

/** Chrome / Android offer this event when the site can be installed. */
let installPrompt: (Event & { prompt: () => Promise<void> }) | null = null;
addEventListener("beforeinstallprompt", event => { event.preventDefault(); installPrompt = event as typeof installPrompt; });
const installed = () => matchMedia("(display-mode: standalone)").matches || (navigator as { standalone?: boolean }).standalone === true;

async function replaceWith(next: Snapshot, source: string, what: string) {
  const current = store.data();
  const text = isEmptySnapshot(current)
    ? `${what} : ${summary(next)}.`
    : `${what} : ${summary(next)}. Elles remplacent les données de ce navigateur (${summary(current)}). Une copie de ces dernières est conservée ci-dessous.`;
  if (!await confirmDialog("Remplacer les données ?", text, "Remplacer")) return;
  await store.replaceAll(next, source);
  toast("Données importées ✅");
}

export function profileView(main: HTMLElement) {
  const s = store.data();
  main.innerHTML = `
    <header class="top"><a class="icon-btn" href="#" aria-label="Retour">${icon("back")}</a><h1>Profil</h1></header>
    <section class="card notice">
      <b>Track web · pré-alpha</b>
      <p class="hint">Tes données restent dans ce navigateur. Ce site ne modifie jamais ta sauvegarde cloud : il peut seulement la lire. Exporte régulièrement tes données.</p>
    </section>
    <h2>Mon poids</h2>
    <form class="card" data-weight>
      <label class="field" style="margin-top:0"><span>Poids du corps actuel (kg), proposé dans les séries au poids du corps</span>
        <input type="text" inputmode="decimal" name="kg" value="${s.currentBodyweightKg ? inputNum(s.currentBodyweightKg) : ""}" placeholder="Ex. : 75,5"></label>
      <button class="btn wide">Enregistrer</button>
    </form>
    ${cloud.cloudConfig ? `<h2>Sauvegarde du téléphone</h2>
    <section class="card" data-cloud>
      <p class="hint">Récupère la dernière sauvegarde cloud de l’app Android (compte Google). Lecture seule : rien n’est envoyé au cloud.</p>
      <p class="cloud-user hint"></p>
      <button class="btn wide primary" data-cloud-read>${icon("cloud")} Récupérer ma sauvegarde</button>
      <button class="btn wide" data-cloud-out hidden>Déconnecter le compte Google</button>
    </section>` : ""}
    <h2>Mes données</h2>
    <section class="card">
      <p class="hint">${esc(summary(s))}. Le fichier JSON est le même que l’export du téléphone (Profil → Exporter mes données) : l’app PC Track Analytics le lit aussi.</p>
      <button class="btn wide" data-export>${icon("download")} Exporter (JSON)</button>
      <button class="btn wide" data-import>${icon("upload")} Importer un export du téléphone</button>
      <input type="file" accept="application/json,.json" hidden>
    </section>
    <div class="copies"></div>
    <h2>Application</h2>
    <section class="card">
      ${installed() ? `<p class="hint">Track est installé sur cet appareil.</p>`
        : `<button class="btn wide" data-install>Installer Track sur cet appareil</button>
           <p class="hint">Sur iPhone : bouton Partager, puis « Sur l’écran d’accueil ».</p>`}
      <button class="btn wide danger" data-erase>${icon("trash")} Effacer les données de ce navigateur</button>
      <p class="hint">Track · logiciel libre (GPL-3.0) · <a href="https://github.com/vidgame/Track" style="color:var(--blue)">code source</a> · version ${esc(__APP_VERSION__)}</p>
    </section>`;

  restoreCopies().then(copies => {
    if (!copies.length) return;
    $(".copies", main).innerHTML = `<h2>Copies avant import</h2><section class="card flat">${copies.map(c => `
      <div class="row"><span class="grow">${esc(fullDate.format(c.at))}<small>Avant : ${esc(c.source)} · ${esc(summary(c.snapshot))}</small></span>
      <button class="btn" data-restore="${esc(c.key)}">Restaurer</button></div>`).join("")}</section>`;
    main.addEventListener("click", async event => {
      const key = (event.target as Element).closest<HTMLElement>("[data-restore]")?.dataset.restore;
      const copy = copies.find(c => c.key === key);
      if (copy) await replaceWith(copy.snapshot, "restauration d’une copie", "Copie du " + fullDate.format(copy.at));
    });
  }).catch(() => {});

  const showUser = async () => {
    if (!cloud.cloudConfig) return;
    try {
      const user = await cloud.currentUser();
      $(".cloud-user", main).textContent = user ? `Connecté : ${user.email ?? user.uid}` : "";
      $<HTMLElement>("[data-cloud-out]", main).hidden = !user;
    } catch { /* offline: Firebase not loaded */ }
  };
  // Firebase is only downloaded when the cloud was already used on this device.
  if (localStorage.getItem("track.cloudUsed")) showUser();

  $<HTMLFormElement>("[data-weight]", main).addEventListener("submit", async event => {
    event.preventDefault();
    const text = ((event.target as HTMLFormElement).elements.namedItem("kg") as HTMLInputElement).value;
    const kg = text.trim() ? parseWeight(text) : null;
    if (text.trim() && (kg == null || kg <= 0)) { toast("Poids invalide."); return; }
    await store.setBodyweight(kg);
    toast("Poids enregistré");
  });

  const file = $<HTMLInputElement>("input[type=file]", main);
  file.addEventListener("change", async () => {
    const f = file.files?.[0];
    file.value = "";
    if (!f) return;
    try {
      if (f.size > 100 * 1024 * 1024) throw new Error("Fichier trop volumineux (100 Mo au plus).");
      await replaceWith(fromExportJson(await f.text()), "import d’un fichier", `Fichier « ${f.name} »`);
    } catch (e) { toast(errorText(e)); }
  });

  main.addEventListener("click", async event => {
    const t = event.target as Element;
    if (t.closest("[data-export]")) {
      const blob = new Blob([toExportJson(store.data())], { type: "application/json" });
      const a = document.createElement("a");
      a.href = URL.createObjectURL(blob);
      a.download = `track-donnees-${new Date().toLocaleDateString("sv-SE")}.json`;
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 10_000);
    } else if (t.closest("[data-import]")) file.click();
    else if (t.closest("[data-install]")) {
      if (installPrompt) { await installPrompt.prompt(); installPrompt = null; }
      else toast("Utilise le menu du navigateur : « Installer l’application » ou « Ajouter à l’écran d’accueil ».");
    } else if (t.closest("[data-erase]")) {
      if (await confirmDialog("Effacer les données de ce navigateur ?", "Exercices, séries, objectifs, copies et réglages de ce site seront supprimés de ce navigateur. Ta sauvegarde cloud et le téléphone ne sont pas touchés.", "Effacer")) {
        await eraseAll();
        location.reload();
      }
    } else if (t.closest("[data-cloud-out]")) {
      await cloud.signOut();
      localStorage.removeItem("track.cloudUsed");
      showUser();
    } else if (t.closest("[data-cloud-read]")) {
      const button = t.closest<HTMLButtonElement>("[data-cloud-read]")!;
      button.disabled = true;
      try {
        if (!await cloud.currentUser()) await cloud.signIn();
        localStorage.setItem("track.cloudUsed", "1");
        showUser();
        button.textContent = "Lecture de la sauvegarde…";
        const read = await cloud.readMyBackup();
        if (isEmptySnapshot(read.snapshot)) toast("Aucune donnée dans la sauvegarde cloud de ce compte.");
        else await replaceWith(read.snapshot, "récupération du cloud",
          `Sauvegarde cloud${read.lastSync ? ` du ${fullDate.format(read.lastSync)}` : ""}`);
      } catch (e) { toast(errorText(e)); }
      finally { button.disabled = false; button.innerHTML = `${icon("cloud")} Récupérer ma sauvegarde`; }
    }
  });
}
