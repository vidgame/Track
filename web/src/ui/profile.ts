// Profile and data (ProfileDialog.kt, DataExportUi.kt): bodyweight, Google account and cloud sync, JSON export and
// import, copies kept before an import, install, erase.
import { isEmptySnapshot, type Snapshot } from "../domain/model.ts";
import { fromExportJson, toExportJson } from "../domain/snapshot.ts";
import { parseWeight } from "../domain/workout.ts";
import * as cloud from "../cloud/session.ts";
import { isUpToDate, syncLabel } from "../cloud/sync-engine.ts";
import * as store from "../store.ts";
import { eraseAll, restoreCopies } from "../storage.ts";
import { confirmDialog, showSyncConflict } from "./dialogs.ts";
import { $, errorText, esc, icon, inputNum, toast } from "./dom.ts";

const summary = (s: Snapshot) => `${s.exercises.length} exercice(s), ${s.records.length} série(s), ${s.goals.length} objectif(s)`;
const fullDate = new Intl.DateTimeFormat("fr-FR", { dateStyle: "long", timeStyle: "short" });
/** The terms checkbox of the sign-in card, kept while the card is redrawn. */
let legalChecked = false;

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

/** Returns the function that stops following the cloud status when the screen is left. */
export function profileView(main: HTMLElement): () => void {
  const s = store.data();
  main.innerHTML = `
    <header class="top"><a class="icon-btn" href="#" aria-label="Retour">${icon("back")}</a><h1>Profil</h1></header>
    <section class="card notice">
      <b>Track web · pré-alpha</b>
      <p class="hint">${cloud.available()
        ? "Tes données sont gardées dans ce navigateur et, si tu te connectes avec ton compte Google, synchronisées avec l’app Android comme sur un deuxième téléphone."
        : "Tes données restent dans ce navigateur. Exporte-les régulièrement."}</p>
    </section>
    <h2>Mon poids</h2>
    <form class="card" data-weight>
      <label class="field" style="margin-top:0"><span>Poids du corps actuel (kg), proposé dans les séries au poids du corps</span>
        <input type="text" inputmode="decimal" name="kg" value="${s.currentBodyweightKg ? inputNum(s.currentBodyweightKg) : ""}" placeholder="Ex. : 75,5"></label>
      <button class="btn wide">Enregistrer</button>
    </form>
    ${cloud.available() ? `<h2>Sauvegarde cloud</h2><section class="card" data-cloud></section>` : ""}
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

  const cloudCard = main.querySelector<HTMLElement>("[data-cloud]");
  // The sign-in checkbox (LoginScreen on the phone): the versions it names come from the site when it can be read.
  if (cloudCard && !cloud.currentAccount()) void cloud.fetchPublishedLegal().then(published => { if (published) drawCloud(); });
  const drawCloud = () => {
    if (!cloudCard) return;
    const user = cloud.currentAccount();
    const status = cloud.status();
    const engine = cloud.sync();
    const last = engine?.lastBackup();
    const busy = ["syncing", "restoring", "signingIn"].includes(status.kind);
    const [terms, privacy] = cloud.legalVersionsForSignIn();
    cloudCard.innerHTML = user ? `
      <div class="row account">${user.photo ? `<img src="${esc(user.photo)}" alt="" referrerpolicy="no-referrer">` : icon("user")}
        <span class="grow">${esc(user.name ?? "Compte Google")}<small>${esc(user.email ?? "")}</small></span></div>
      <p class="sync-state ${isUpToDate(status) ? "ok" : status.kind === "error" || status.kind === "choiceRequired" ? "bad" : ""}" role="status">
        ${busy ? '<span class="spinner" aria-hidden="true"></span>' : icon(isUpToDate(status) ? "check" : "cloud")} ${esc(syncLabel(status))}</p>
      ${last ? `<p class="hint">Dernière sauvegarde : ${esc(fullDate.format(last))}</p>` : ""}
      <label class="switch"><input type="checkbox" data-auto${cloud.autoSync() ? " checked" : ""}> Synchronisation automatique</label>
      <p class="hint">Après chaque modification et à chaque retour sur le site. Sans elle, utilise le bouton ci-dessous.</p>
      <button class="btn wide primary" data-sync${busy ? " disabled" : ""}>${icon("cloud")} Synchroniser maintenant</button>
      ${engine?.conflict ? `<button class="btn wide" data-choice>Choisir la version à conserver</button>` : ""}
      <button class="btn wide" data-cloud-out>Se déconnecter</button>
      <p class="hint">La déconnexion arrête la synchronisation ; tes données restent dans ce navigateur.</p>`
      : `<p class="hint">Connecte-toi avec le compte Google de l’app Android : ce navigateur et le téléphone partageront les mêmes exercices, séries, objectifs et favoris. Les modifications des deux côtés sont fusionnées ; en cas de vrai conflit, tu choisis.</p>
      <label class="switch legal"><input type="checkbox" data-legal${legalChecked ? " checked" : ""}>
        <span>J’ai lu et j’accepte les <a href="https://track-44dc4.web.app/terms.html" target="_blank" rel="noopener">conditions d’utilisation</a> (v${esc(terms)})
        et la <a href="https://track-44dc4.web.app/privacy.html" target="_blank" rel="noopener">politique de confidentialité</a> (v${esc(privacy)}) de Track.</span></label>
      <button class="btn wide primary" data-cloud-in${busy || !legalChecked ? " disabled" : ""}>${busy ? '<span class="spinner" aria-hidden="true"></span> Connexion…' : `${icon("cloud")} Se connecter avec Google`}</button>`;
    if (user) {
      const legal = cloud.legalState();
      if (legal.kind !== "upToDate") cloudCard.insertAdjacentHTML("afterbegin", `<div class="legal-notice">
        <b>${legal.kind === "required" || legal.inForce ? "Nouvelles conditions d’utilisation en vigueur" : `Nouvelles conditions le ${esc(legal.published.effectiveAt ?? "")}`}</b>
        <p>Version ${esc(legal.published.terms)}. Lis-les et accepte-les.
          <a href="https://track-44dc4.web.app/terms.html" target="_blank" rel="noopener">Conditions</a> ·
          <a href="https://track-44dc4.web.app/privacy.html" target="_blank" rel="noopener">Confidentialité</a></p>
        <button class="btn wide primary" data-legal-accept>J’accepte</button></div>`);
    }
  };
  drawCloud();
  const stopCloud = cloud.onChange(drawCloud);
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

  main.addEventListener("change", event => {
    const t = event.target as HTMLInputElement;
    if (t.matches("[data-auto]")) cloud.setAutoSync(t.checked);
    if (t.matches("[data-legal]")) {
      legalChecked = t.checked;
      main.querySelector<HTMLButtonElement>("[data-cloud-in]")!.disabled = !legalChecked || cloud.isSigningIn();
    }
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
      if (await confirmDialog("Se déconnecter ?", "La synchronisation s’arrête. Tes données restent dans ce navigateur et dans le cloud.", "Se déconnecter")) {
        try { await cloud.signOut(); } catch (e) { toast(errorText(e)); }
      }
    } else if (t.closest("[data-legal-accept]")) {
      try { await cloud.acceptLegal(); toast("Merci, c’est enregistré."); } catch (e) { toast(errorText(e)); }
    } else if (t.closest("[data-cloud-in]")) {
      try { await cloud.signIn(); } catch (e) { toast(errorText(e)); }
    } else if (t.closest("[data-sync]")) {
      void cloud.sync()?.triggerSync();
    } else if (t.closest("[data-choice]")) {
      showSyncConflict();
    }
  });
  return stopCloud;
}
