// A new version of the site while the page stays open (an installed app brought back from the background can run
// the same code for days). The service worker takes over at once (skipWaiting) but the page keeps its old code: a bar
// offers to reload. Never forced: the user may be typing a set.
const CHECK_EVERY = 30 * 60_000;
let lastCheck = Date.now();

export function showUpdate() {
  if (document.getElementById("update")) return;
  const bar = document.createElement("div");
  bar.id = "update";
  bar.setAttribute("role", "status");
  bar.innerHTML = `<span>Nouvelle version de Track disponible.</span>
    <button type="button" data-act="reload">Recharger</button>
    <button type="button" data-act="later" class="icon-btn" aria-label="Plus tard" title="Plus tard">✕</button>`;
  bar.addEventListener("click", e => {
    const act = (e.target as HTMLElement).closest<HTMLElement>("button")?.dataset.act;
    if (act === "reload") location.reload();
    else if (act === "later") bar.remove();
  });
  document.body.append(bar);
}

export function watchForUpdates() {
  if (!("serviceWorker" in navigator)) return;
  // No controller yet: this is the first visit, the worker installing now is not an update.
  if (navigator.serviceWorker.controller) navigator.serviceWorker.addEventListener("controllerchange", showUpdate, { once: true });
  const check = () => {
    if (document.hidden || !navigator.onLine || Date.now() - lastCheck < CHECK_EVERY) return;
    lastCheck = Date.now();
    navigator.serviceWorker.getRegistration().then(r => r?.update()).catch(() => {});
  };
  document.addEventListener("visibilitychange", check);
  setInterval(check, 5 * 60_000);
}

/** Hands the worker the build files this page already loaded, so the first visit is enough to work offline. */
export function keepLoadedFiles() {
  if (!("serviceWorker" in navigator)) return;
  navigator.serviceWorker.ready.then(registration => {
    const keep = performance.getEntriesByType("resource").map(entry => entry.name).filter(url => new URL(url).origin === location.origin && url.includes("/assets/"));
    registration.active?.postMessage({ keep });
  }).catch(() => {});
}
