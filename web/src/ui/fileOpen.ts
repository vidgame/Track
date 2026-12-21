// Opening a Track export without going through the settings: a file dropped on the page, or, once the app is
// installed, "Open with Track" on a .json file (file_handlers in the manifest, read through window.launchQueue).
import { importFile } from "./profile.ts";
import { toast } from "./dom.ts";

interface LaunchParams { files?: readonly FileSystemFileHandle[] }
declare global { interface Window { launchQueue?: { setConsumer(consumer: (params: LaunchParams) => void): void } } }

let importing = false;

async function open(file: File) {
  // One file at a time: a second drop while the first is being confirmed is ignored.
  if (importing) return;
  importing = true;
  try { await importFile(file); } finally { importing = false; }
}

const hasFiles = (event: DragEvent) => event.dataTransfer?.types.includes("Files") ?? false;

/** Starts accepting files; call once the data is loaded (the import compares with it). */
export function acceptFiles() {
  const zone = document.createElement("div");
  zone.className = "drop-zone";
  zone.hidden = true;
  zone.setAttribute("aria-hidden", "true");
  zone.innerHTML = `<p><strong>Dépose ton export Track</strong><span>Le fichier JSON de l’app (Profil → Exporter mes données)</span></p>`;
  document.body.append(zone);
  // dragenter and dragleave fire for every element crossed: count them to know when the file leaves the window.
  let depth = 0;
  const hide = () => { depth = 0; zone.hidden = true; };
  // The page shows the zone only when nothing else is open: a dialog stays in front of it.
  const ready = () => !importing && !document.querySelector("dialog[open]");
  addEventListener("dragenter", event => {
    if (!hasFiles(event)) return;
    depth++;
    if (ready()) zone.hidden = false;
  });
  addEventListener("dragleave", event => {
    if (hasFiles(event) && --depth <= 0) hide();
  });
  // Without preventDefault the browser would leave the app to show the dropped file.
  addEventListener("dragover", event => {
    if (!hasFiles(event)) return;
    event.preventDefault();
    if (event.dataTransfer) event.dataTransfer.dropEffect = ready() ? "copy" : "none";
  });
  addEventListener("drop", event => {
    if (!hasFiles(event)) return;
    event.preventDefault();
    hide();
    const files = [...event.dataTransfer?.files ?? []];
    if (!files.length || !ready()) return;
    if (files.length > 1) toast("Un seul fichier à la fois : seul le premier est importé.");
    void open(files[0]);
  });
  addEventListener("dragend", hide);
  window.launchQueue?.setConsumer(params => {
    const handle = params.files?.[0];
    if (handle) void handle.getFile().then(open, () => toast("Ce fichier ne peut pas être lu."));
  });
}
