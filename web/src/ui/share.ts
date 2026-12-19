// Share card (LiftShare.kt): a 1080 × 810 image drawn on a canvas. The same canvas is previewed, saved and shared;
// the branding is always drawn. Body mass, estimated 1RM and notes never appear (see domain/share.ts).
import type { Exercise, WorkoutRecord } from "../domain/model.ts";
import { categoryOf } from "../domain/catalog.ts";
import { liftShareData, liftShareFileName, type LiftShareData } from "../domain/share.ts";
import { openDialog } from "./dialogs.ts";
import { $, esc, icon, toast, type IconName } from "./dom.ts";

const WIDTH = 1080, HEIGHT = 810;
const FONT = 'Roboto, "Segoe UI", system-ui, sans-serif';
const ACCENT = "#00E5FF";
// Material "EmojiEvents" silhouette, as res/drawable/ic_share_trophy.xml (24 × 24 viewport).
const TROPHY = "M19,4h-4V2H9v2H5c-1.1,0 -2,0.9 -2,2v1c0,2.55 1.92,4.63 4.39,4.94C8.02,13.44 9.37,14.57 11,14.9V18H7v2h10v-2h-4v-3.1c1.63,-0.33 2.98,-1.46 3.61,-2.96C19.08,11.63 21,9.55 21,7V6c0,-1.1 -0.9,-2 -2,-2zM5,7V6h2v3.82C5.84,9.4 5,8.3 5,7zM19,7c0,1.3 -0.84,2.4 -2,2.82V6h2v1z";
const longDate = new Intl.DateTimeFormat("fr-FR", { day: "numeric", month: "long", year: "numeric" });

const images = new Map<string, Promise<HTMLImageElement | null>>();
/** Loads an image once; a missing one is simply left out of the card. */
function loadImage(src: string) {
  let image = images.get(src);
  if (!image) {
    image = new Promise(resolve => {
      const img = new Image();
      img.onload = () => resolve(img);
      img.onerror = () => resolve(null);
      img.src = src;
    });
    images.set(src, image);
  }
  return image;
}

/** Splits a title into at most `maxLines` lines of `maxWidth`, the last one ending with "…" when cut. */
function wrap(ctx: CanvasRenderingContext2D, value: string, maxWidth: number, maxLines: number) {
  const lines: string[] = [];
  let line = "";
  const words = value.trim().split(/\s+/);
  for (let i = 0; i < words.length; i++) {
    const candidate = line ? `${line} ${words[i]}` : words[i];
    if (ctx.measureText(candidate).width <= maxWidth || !line) { line = candidate; continue; }
    lines.push(line);
    line = words[i];
    if (lines.length === maxLines) { line = ""; lines[maxLines - 1] += ` ${words.slice(i).join(" ")}`; break; }
  }
  if (line) lines.push(line);
  return lines.slice(0, maxLines).map(text => {
    if (ctx.measureText(text).width <= maxWidth) return text;
    while (text.length > 1 && ctx.measureText(`${text}…`).width > maxWidth) text = text.slice(0, -1);
    return `${text.trimEnd()}…`;
  });
}

export async function renderLiftShareCard(canvas: HTMLCanvasElement, data: LiftShareData, showDate: boolean, showBadge: boolean) {
  const category = categoryOf(data.category);
  const accent = category?.color ?? ACCENT;
  const [muscle, logo] = await Promise.all([
    category ? loadImage(`img/${category.image}.webp`) : Promise.resolve(null),
    loadImage("img/logo.webp"),
    document.fonts?.ready,
  ]);
  canvas.width = WIDTH; canvas.height = HEIGHT;
  const ctx = canvas.getContext("2d")!;
  const background = ctx.createLinearGradient(0, 0, WIDTH, HEIGHT);
  background.addColorStop(0, "#19232C"); background.addColorStop(1, "#09090B");
  ctx.fillStyle = background;
  ctx.fillRect(0, 0, WIDTH, HEIGHT);
  // Abstract rings evoke motion without pretending to illustrate a specific exercise.
  ctx.strokeStyle = accent; ctx.globalAlpha = 25 / 255; ctx.lineWidth = 2;
  for (const radius of [180, 250, 320, 390]) { ctx.beginPath(); ctx.arc(970, 445, radius, 0, Math.PI * 2); ctx.stroke(); }
  if (muscle) {
    ctx.globalAlpha = 45 / 255;
    const scale = Math.min(320 / muscle.width, 340 / muscle.height);
    const w = muscle.width * scale, h = muscle.height * scale;
    ctx.drawImage(muscle, 865 - w / 2, 420 - h / 2, w, h);
  }
  ctx.globalAlpha = 1;
  ctx.fillStyle = accent;
  ctx.beginPath(); ctx.roundRect(58, 62, 8, 136, 4); ctx.fill();

  const text = (value: string, x: number, y: number, size: number, color: string, bold = false, maxWidth = 936) => {
    ctx.font = `${bold ? "bold " : ""}${size}px ${FONT}`;
    const width = ctx.measureText(value).width;
    if (width > maxWidth) ctx.font = `${bold ? "bold " : ""}${size * maxWidth / width}px ${FONT}`;
    ctx.fillStyle = color;
    ctx.fillText(value, x, y);
  };
  ctx.textBaseline = "alphabetic";
  text(data.category.toLocaleUpperCase("fr-FR"), 94, 87, 25, accent, true, 620);
  ctx.font = `bold 46px ${FONT}`;
  ctx.fillStyle = "#FAFAFA";
  wrap(ctx, data.exerciseName, 900, 3).forEach((line, i) => ctx.fillText(line, 94, 112 + 43 + i * 54));

  if (data.isPersonalRecord && showBadge) {
    ctx.beginPath(); ctx.roundRect(800, 48, 222, 52, 18);
    ctx.fillStyle = "#171810"; ctx.fill();
    ctx.strokeStyle = "#BA9647"; ctx.lineWidth = 2.5; ctx.stroke();
    ctx.font = `bold 31px ${FONT}`;
    const iconSize = 34, gap = 12;
    const groupLeft = 911 - (iconSize + gap + ctx.measureText("PR").width) / 2;
    ctx.save();
    ctx.translate(groupLeft, 74 - iconSize / 2);
    ctx.scale(iconSize / 24, iconSize / 24);
    ctx.fillStyle = "#FFD875";
    ctx.fill(new Path2D(TROPHY));
    ctx.restore();
    ctx.fillStyle = "#FFD875";
    ctx.textBaseline = "middle";
    ctx.fillText("PR", groupLeft + iconSize + gap, 76);
    ctx.textBaseline = "alphabetic";
  }
  text("PERFORMANCE", 62, 326, 24, "#A1A1AA", true);
  text(data.load, 58, 435, 98, "#FAFAFA", true);
  text(`× ${data.repetitions}`, 62, 508, 44, accent, true);
  if (showDate) text(longDate.format(data.date), 62, 578, 30, "#A1A1AA");
  ctx.fillStyle = "#34343A";
  ctx.fillRect(62, 662, 956, 2);
  if (logo) ctx.drawImage(logo, 62, 699, 270, 270 * logo.height / logo.width);
  text("CHAQUE RÉPÉTITION COMPTE", 493, 751, 22, "#A1A1AA", true, 525);
}

const jpeg = (canvas: HTMLCanvasElement) => new Promise<Blob>((resolve, reject) =>
  canvas.toBlob(blob => blob ? resolve(blob) : reject(new Error("toBlob")), "image/jpeg", 0.92));

function download(blob: Blob, name: string) {
  const url = URL.createObjectURL(blob);
  const link = Object.assign(document.createElement("a"), { href: url, download: name });
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

/** LiftShareDialog: preview, date and badge switches, then save or share the image. */
export function liftShareDialog(exercise: Exercise, record: WorkoutRecord, isPersonalRecord: boolean) {
  const data = liftShareData(exercise, record, isPersonalRecord);
  let showDate = true, showBadge = isPersonalRecord, busy = false;
  const toggle = (name: string, label: string, iconName: IconName, on: boolean) => `
    <label class="share-option">${icon(iconName)}<span>${label}</span>
      <span class="toggle"><input type="checkbox" role="switch" name="${name}" aria-label="${label}"${on ? " checked" : ""}><i></i></span></label>`;
  openDialog(`<div class="share-sheet">
      <div class="share-top">
        <button type="button" class="icon-btn" data-close aria-label="Retour">${icon("back")}</button>
        <h3>Aperçu du partage</h3>
      </div>
      <div class="share-preview"><canvas role="img" aria-label="${esc(`Carte : ${data.exerciseName}, ${data.load}, ${data.repetitions}`)}"></canvas></div>
      <div class="share-options">
        ${toggle("date", "Afficher la date", "calendar", showDate)}
        ${isPersonalRecord ? toggle("badge", "Badge record perso", "trophy", showBadge) : ""}
      </div>
      ${exercise.isBodyweight ? `<p class="muted share-privacy">Votre poids reste privé : seuls le lest (+) ou l’assistance (−) sont partagés.</p>` : ""}
      <p class="share-status" role="status"></p>
      <div class="share-actions">
        <button type="button" class="btn" data-save disabled>${icon("download")} Enregistrer</button>
        <button type="button" class="btn primary" data-share disabled>${icon("share")} Partager</button>
      </div>
    </div>`, d => {
    d.classList.add("share-dialog");
    const canvas = $<HTMLCanvasElement>("canvas", d);
    const status = $(".share-status", d);
    const buttons = [$<HTMLButtonElement>("[data-save]", d), $<HTMLButtonElement>("[data-share]", d)];
    const say = (message: string, tone: "ok" | "bad" | "" = "") => { status.textContent = message; status.dataset.tone = tone; };
    const setBusy = (on: boolean) => { busy = on; buttons.forEach(b => { b.disabled = on; }); };
    let drawing = Promise.resolve();
    const draw = () => {
      setBusy(true);
      drawing = renderLiftShareCard(canvas, data, showDate, showBadge)
        .then(() => setBusy(false))
        .catch(() => say("Impossible de créer l’aperçu. Fermez puis réessayez.", "bad"));
    };
    draw();
    d.querySelector<HTMLInputElement>("[name=date]")?.addEventListener("change", e => { showDate = (e.target as HTMLInputElement).checked; say(""); draw(); });
    d.querySelector<HTMLInputElement>("[name=badge]")?.addEventListener("change", e => { showBadge = (e.target as HTMLInputElement).checked; say(""); draw(); });
    buttons[0].addEventListener("click", async () => {
      if (busy) return;
      setBusy(true); say("");
      try {
        await drawing;
        download(await jpeg(canvas), liftShareFileName(data));
        say("Image enregistrée", "ok");
      } catch { say("Impossible d’enregistrer l’image.", "bad"); }
      finally { setBusy(false); }
    });
    buttons[1].addEventListener("click", async () => {
      if (busy) return;
      setBusy(true); say("");
      try {
        await drawing;
        const blob = await jpeg(canvas);
        const file = new File([blob], liftShareFileName(data), { type: "image/jpeg" });
        if (navigator.canShare?.({ files: [file] })) {
          await navigator.share({ files: [file], title: "Partager ma performance" });
        } else {
          // Desktop browsers often cannot share files: the image is saved instead, ready to be sent.
          download(blob, file.name);
          toast("Partage d’image indisponible ici : l’image a été enregistrée.");
          say("Image enregistrée", "ok");
        }
      } catch (e) {
        if ((e as Error).name !== "AbortError") say("Impossible d’ouvrir le partage. Réessayez.", "bad");
      } finally { setBusy(false); }
    });
  });
}
