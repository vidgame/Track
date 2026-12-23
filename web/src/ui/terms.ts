// Agreement to the terms before using Track without an account (LoginScreen.kt and LegalAcceptanceController.kt: the
// phone asks for it before guest mode too). Shown at the first visit, and again when a new major version is in force.
// A signed-in user is not asked here: the account has its own agreement (cloud/session.ts).
import * as cloud from "../cloud/session.ts";
import { isEmptySnapshot } from "../domain/model.ts";
import * as store from "../store.ts";
import { $, onSubmit } from "./dom.ts";
import { exportData, legalSentence } from "./profile.ts";

let shown: Promise<void> | null = null;

/** Resolves once the terms are accepted. The dialog has no way out but the agreement: Escape and Back do not close it. */
function termsDialog(again: boolean): Promise<void> {
  return shown ??= new Promise<void>(resolve => {
    const dialog = document.createElement("dialog");
    dialog.dataset.terms = ""; // main.ts keeps it open when the page changes
    dialog.setAttribute("aria-labelledby", "terms-title");
    // What is already in this browser stays the user's: it can be taken away without accepting.
    const hasData = !isEmptySnapshot(store.data());
    dialog.innerHTML = `<h3 id="terms-title">${again ? "Nouvelles conditions" : "Avant de commencer"}</h3>
      <p class="muted">${again ? "Les conditions d’utilisation ont changé. Lis-les et accepte-les pour continuer." : "Lis et accepte les conditions pour utiliser Track."}
        Sans compte, tes données et ton accord restent dans ce navigateur.</p>
      <form method="dialog">
        <label class="switch legal"><input type="checkbox" name="terms" autofocus><span>${legalSentence()}</span></label>
        <div class="actions">${hasData ? `<button type="button" class="btn" data-export-first>Exporter mes données</button>` : ""}<button class="btn primary" disabled>Continuer</button></div>
      </form>`;
    const box = $<HTMLInputElement>("input", dialog), go = $<HTMLButtonElement>(".primary", dialog);
    let done = false;
    const finish = () => {
      done = true;
      removeEventListener("storage", acceptedElsewhere);
      dialog.close();
      dialog.remove();
      shown = null;
      resolve();
    };
    // Accepted in another tab: this one follows.
    const before = cloud.guestAcceptance()?.acceptedAtMillis;
    const acceptedElsewhere = () => { const now = cloud.guestAcceptance(); if (now && now.acceptedAtMillis !== before) finish(); };
    addEventListener("storage", acceptedElsewhere);
    box.addEventListener("change", () => { go.disabled = !box.checked; });
    onSubmit($<HTMLFormElement>("form", dialog), () => { if (box.checked) { cloud.acceptAsGuest(); finish(); } });
    dialog.querySelector("[data-export-first]")?.addEventListener("click", exportData);
    dialog.addEventListener("cancel", event => event.preventDefault());
    // Chrome closes a dialog at the second Escape in a row whatever the page says: it opens again.
    dialog.addEventListener("close", () => { if (!done) dialog.showModal(); });
    document.body.append(dialog);
    dialog.showModal();
  });
}

/** Asks for the agreement if this browser's user has none. `session`: the previous visit's account, being resumed. */
export async function askForTerms(session: Promise<unknown>) {
  // First visit: at once, nothing else shows before. Where the cloud was used, the account may have accepted already.
  if (cloud.guestAcceptance() || cloud.usedHere()) await session;
  if (cloud.currentAccount() || cloud.sessionUnknown()) return;
  if (!cloud.guestAcceptance()) await termsDialog(false);
  else if (await cloud.guestMustAcceptAgain()) await termsDialog(true);
}
