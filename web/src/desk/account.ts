// Profile and settings on one page: what each part is about on the left, its settings on the right. The actions are
// those of the phone's profile (ui/profile.ts), found by their data attributes.
import * as cloud from "../cloud/session.ts";
import { isUpToDate, syncLabel } from "../cloud/sync-engine.ts";
import * as store from "../store.ts";
import { esc, icon, inputNum, num, versionLabel } from "../ui/dom.ts";
import { PRIVACY, TERMS, fullDate, installed, legalAccepted, legalCheckbox, legalNotice, signInProblemHtml } from "../ui/profile.ts";
import { pageHead } from "./shell.ts";

const count = (n: number, name: string) => `${num(n)} ${name}${n > 1 ? "s" : ""}`;
const setting = (title: string, text: string, control: string) => `<div class="d-setting"><div><b>${title}</b>${text ? `<p>${text}</p>` : ""}</div>${control}</div>`;
const group = (title: string, text: string, content: string) => `<section class="d-group"><div><h2>${title}</h2><p>${text}</p></div><div class="d-panel">${content}</div></section>`;

export function drawAccount(main: HTMLElement) {
  const user = cloud.currentAccount(), status = cloud.status(), engine = cloud.sync(), last = engine?.lastBackup();
  const busy = ["syncing", "restoring", "signingIn"].includes(status.kind);
  const tone = !cloud.autoSync() || status.kind === "error" || status.kind === "choiceRequired" ? "bad" : isUpToDate(status) ? "ok" : "";
  const data = store.data(), kg = data.currentBodyweightKg ?? 0, spinner = '<span class="spinner" aria-hidden="true"></span>';
  const account = user ? `
      <div class="d-who">${user.photo ? `<img src="${esc(user.photo)}" alt="" referrerpolicy="no-referrer">` : `<span>${icon("user")}</span>`}
        <div><b>${esc(user.name ?? "Compte Google")}</b><p>${esc(user.email ?? "")}</p></div><button class="d-btn" data-cloud-out>Se déconnecter</button></div>
      ${legalNotice()}
      ${setting("Synchronisation", `<span class="d-status ${tone}" role="status">${esc(syncLabel(status))}</span>${last ? `<br>Dernière sauvegarde : ${esc(fullDate.format(last))}` : ""}`,
        `<button class="d-btn" data-sync${busy ? " disabled" : ""}>${busy ? spinner : ""}Synchroniser</button>`)}
      ${engine?.conflict ? setting("Sauvegardes différentes", "Ce navigateur et le cloud ont tous les deux changé.", `<button class="d-btn primary" data-choice>Choisir</button>`) : ""}
      ${setting("Sauvegarde auto", "Après chaque modification et à chaque retour sur le site.", `<label class="toggle"><input type="checkbox" role="switch" data-auto aria-label="Sauvegarde auto"${cloud.autoSync() ? " checked" : ""}><i></i></label>`)}`
    : cloud.available() ? `${legalNotice()}<div class="d-signin"><b>Mode invité</b><p>Connecte-toi avec le compte Google de l’app Android : ce navigateur et le téléphone partageront les mêmes exercices, séries, objectifs et favoris.</p>
        ${legalCheckbox()}
        <button class="d-btn primary" data-cloud-in${busy || !legalAccepted() ? " disabled" : ""}>${busy ? `${spinner} Connexion…` : "Se connecter avec Google"}</button>${signInProblemHtml()}</div>`
    : setting("Mode invité", "La synchronisation cloud n’est pas configurée pour ce site.", "");
  main.innerHTML = `${pageHead("Compte et paramètres")}
    <div class="d-account">
    ${group("Compte", "Retrouve tes données sur tous tes appareils.", account)}
    ${group("Entraînement", "Ton poids et tes bilans.", `
      ${setting("Poids du corps", "Proposé dans les séries des exercices au poids du corps.", `<span class="d-value">${kg > 0 ? `${esc(inputNum(kg))} kg` : "Non défini"}</span><button class="d-btn" data-bodyweight>Modifier</button>`)}
      ${setting("Mes rewinds", "Le bilan de chaque mois et de chaque année.", `<button class="d-btn" data-rewinds>Ouvrir</button>`)}
      ${setting("Analyser avec une IA", "Prépare un fichier de tes séances pour l’assistant de ton choix.", `<button class="d-btn" data-analysis>Ouvrir</button>`)}`)}
    ${group("Données", `${count(data.exercises.length, "exercice")}, ${count(data.records.length, "série")}, ${count(data.goals.length, "objectif")}.`, `
      ${setting("Exporter", "Un fichier JSON, lu aussi par le téléphone et par Track Analytics.", `<button class="d-btn" data-export>${icon("download")} Exporter mes données</button>`)}
      ${setting("Importer", "L’export du téléphone. Tu peux aussi glisser le fichier sur la page.", `<button class="d-btn" data-import>${icon("upload")} Importer un export</button>`)}
      <input type="file" accept="application/json,.json" aria-label="Fichier d’export" hidden><div class="copies"></div>
      ${setting("Effacer", "Supprime tout ce que ce navigateur garde. Le cloud et le téléphone ne sont pas touchés.", `<button class="d-btn danger" data-erase>Effacer les données</button>`)}`)}
    ${group("Application", `Track web, version ${esc(versionLabel(__APP_VERSION__))}.`, `
      ${installed() ? "" : setting("Installer Track", "Dans sa propre fenêtre, et utilisable hors ligne.", `<button class="d-btn" data-install>Installer</button>`)}
      <div class="d-links"><a href="${TERMS}" target="_blank" rel="noopener">Conditions d’utilisation</a><a href="${PRIVACY}" target="_blank" rel="noopener">Politique de confidentialité</a><a href="https://github.com/vidgame/Track">Code source (GPL-3.0)</a></div>`)}
    </div>`;
}
