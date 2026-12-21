// The exercise charts (WorkoutPlot in WorkoutChartUi.kt): a value header, a monotone curve with a soft area and
// halo, rounded axis ticks, and a point selected by tapping (or with the arrow keys) anywhere above it.
import { workoutChartScale, workoutChartTangents } from "../domain/chart.ts";
import { esc, num } from "./dom.ts";

export interface PlotOptions {
  values: number[];
  /** Labels under the curve, by point index (dates or repetitions). */
  labels: Map<number, string>;
  accent: string;
  seriesLabel: string;
  footer: string;
  /** Line under the big value, for the shown point (null: nothing selected). */
  header: (selected: number | null) => string;
  /** Big value of the shown point, "72,5 kg". */
  valueLabel: (index: number) => string;
  summary?: string;
  /** Point shown while nothing is selected (the last one by default). */
  defaultIndex?: number;
  onSelect?: (index: number | null) => void;
  testId?: string;
}

const HEIGHT = 184; // on phones; larger screens set --plot-h (styles.css)
const RIGHT = 24, TOP = 12, BOTTOM = 30;
const LABEL_CHAR = 5.9; // average width of a 10px label character, to keep labels apart without measuring
const SURFACE = "#11161d";

/** `#rrggbb` moved `amount` of the way to white (Compose lerp(accent, White, amount)). */
const towardWhite = (hex: string, amount: number) => "#" + [1, 3, 5]
  .map(i => Math.round(parseInt(hex.slice(i, i + 2), 16) * (1 - amount) + 255 * amount).toString(16).padStart(2, "0")).join("");

const heightOf = (host: HTMLElement) => parseInt(getComputedStyle(host).getPropertyValue("--plot-h")) || HEIGHT;

/** Draws the chart into `host` and keeps it sized to the host's width (and to the screen's --plot-h); returns a function that stops it. */
export function mountPlot(host: HTMLElement, options: PlotOptions): () => void {
  let selected: number | null = null;
  const draw = () => {
    const hadFocus = host.contains(document.activeElement);
    host.innerHTML = plotHtml(options, selected, Math.max(260, Math.round(host.clientWidth) || 340), heightOf(host));
    if (hadFocus) host.querySelector<SVGElement>("svg")?.focus();
  };
  const select = (index: number | null) => {
    if (index === selected) { if (index != null) options.onSelect?.(index); return; }
    selected = index;
    draw();
    options.onSelect?.(index);
  };
  // The point under a tap, with the curve drawn now: a redraw between press and release (the chart fits its width
  // once laid out) replaces the curve, and the browser then fires no click at all. The tap is read from the press
  // and the release on the host; click stays for screen readers and other clicks without a pointer.
  const pick = (clientX: number, clientY: number) => {
    const svg = host.querySelector<SVGElement>("svg");
    if (!svg) return;
    const box = svg.getBoundingClientRect(), width = Number(svg.dataset.width), height = Number(svg.dataset.height);
    if (clientX < box.left || clientX > box.right || clientY < box.top || clientY > box.bottom) return;
    const x = (clientX - box.left) * width / box.width, y = (clientY - box.top) * height / box.height;
    const positions = JSON.parse(svg.dataset.x!) as number[];
    const left = Number(svg.dataset.left);
    const inPlot = x >= left - 12 && x <= width - RIGHT + 12 && y >= TOP - 12 && y <= height - BOTTOM;
    // Nearest point by horizontal position, so small markers remain easy to reach.
    select(inPlot ? positions.reduce((best, p, i) => Math.abs(p - x) < Math.abs(positions[best] - x) ? i : best, 0) : null);
  };
  let press: { id: number; x: number; y: number } | null = null, tappedAt = -Infinity;
  host.addEventListener("pointerdown", event => {
    press = event.button === 0 && (event.target as Element).closest("svg") ? { id: event.pointerId, x: event.clientX, y: event.clientY } : null;
  });
  host.addEventListener("pointercancel", () => { press = null; });
  host.addEventListener("pointerup", event => {
    const p = press;
    press = null;
    // A drag (scrolling the page on a phone) is not a tap.
    if (!p || p.id !== event.pointerId || Math.hypot(event.clientX - p.x, event.clientY - p.y) > 10) return;
    tappedAt = event.timeStamp;
    pick(event.clientX, event.clientY);
  });
  host.addEventListener("click", event => {
    if (event.timeStamp - tappedAt < 1000 || !(event.target as Element).closest("svg")) return;
    pick(event.clientX, event.clientY);
  });
  host.addEventListener("keydown", event => {
    if (!(event.target as Element).closest("svg")) return;
    const last = options.values.length - 1, current = selected ?? options.defaultIndex ?? last;
    const next = { ArrowLeft: current - 1, ArrowRight: current + 1, Home: 0, End: last }[event.key];
    if (next != null) { event.preventDefault(); selected = Math.min(last, Math.max(0, next)); draw(); }
    else if (event.key === "Enter" && selected != null) options.onSelect?.(selected);
    else if (event.key === "Escape" && selected != null) { selected = null; draw(); }
  });
  draw();
  const observer = new ResizeObserver(() => {
    const svg = host.querySelector<SVGElement>("svg");
    if (svg && Math.abs(Number(svg.dataset.width) - host.clientWidth) > 1) draw();
  });
  observer.observe(host);
  // The height follows the window, whose resize can leave the host's width as it was.
  const resized = () => { if (Number(host.querySelector<SVGElement>("svg")?.dataset.height) !== heightOf(host)) draw(); };
  addEventListener("resize", resized);
  return () => { observer.disconnect(); removeEventListener("resize", resized); };
}

export function plotHtml(o: PlotOptions, selected: number | null, width: number, height = HEIGHT): string {
  const { values, accent } = o;
  if (!values.length) return "";
  const scale = workoutChartScale(values), range = scale.maximum - scale.minimum;
  const tangents = workoutChartTangents(values);
  const axisLabels = scale.ticks.toReversed().map(t => num(t));
  const left = Math.max(44, Math.max(...axisLabels.map(l => l.length * LABEL_CHAR)) + 30);
  const bottom = height - BOTTOM, plotWidth = Math.max(0, width - left - RIGHT), plotHeight = bottom - TOP;
  const points = values.map((v, i) => ({
    x: left + (values.length === 1 ? 0.5 : i / (values.length - 1)) * plotWidth,
    y: TOP + (1 - (v - scale.minimum) / range) * plotHeight,
  }));
  const f = (n: number) => n.toFixed(1);
  const valueToY = plotHeight / range / 3;
  let line = `M${f(points[0].x)},${f(points[0].y)}`;
  for (let i = 1; i < points.length; i++) {
    const a = points[i - 1], b = points[i], control = (b.x - a.x) / 3;
    line += `C${f(a.x + control)},${f(a.y - tangents[i - 1] * valueToY)} ${f(b.x - control)},${f(b.y + tangents[i] * valueToY)} ${f(b.x)},${f(b.y)}`;
  }
  const marker = selected ?? o.defaultIndex ?? values.length - 1;
  const shown = points[marker];
  const grid = axisLabels.map((label, i) => {
    const y = TOP + plotHeight * i / (axisLabels.length - 1), base = i === axisLabels.length - 1;
    return `<line x1="${f(left)}" x2="${f(width - RIGHT)}" y1="${f(y)}" y2="${f(y)}" stroke="#fff" stroke-opacity="${base ? 0.1 : 0.065}" stroke-width=".75"${base ? "" : ' stroke-dasharray="3 5"'}/>
      <text x="${f(left - 12)}" y="${f(y + 3)}" text-anchor="end">${esc(label)}</text>`;
  }).join("");
  let previousEnd = -Infinity;
  const xLabels = [...o.labels].sort((a, b) => a[0] - b[0]).map(([index, label]) => {
    const p = points[index];
    if (!p) return "";
    const w = label.length * LABEL_CHAR, x = Math.min(Math.max(0, p.x - w / 2), Math.max(0, width - w));
    if (x < previousEnd + 8) return "";
    previousEnd = x + w;
    return `<text x="${f(x)}" y="${height - 9}">${esc(label)}</text>`;
  }).join("");
  const dots = points.length <= 12 ? points.map((p, i) => i === marker ? "" :
    `<circle cx="${f(p.x)}" cy="${f(p.y)}" r="3.5" fill="${SURFACE}"/><circle cx="${f(p.x)}" cy="${f(p.y)}" r="2" fill="${accent}" fill-opacity=".8"/>`).join("") : "";
  const value = o.valueLabel(marker);
  const id = `g${Math.random().toString(36).slice(2, 8)}`;
  return `<div class="plot" style="--accent:${accent}"${o.testId ? ` data-testid="${esc(o.testId)}"` : ""}>
    <div class="plot-head">
      <span class="plot-series"><i></i>${esc(o.seriesLabel)}</span>
      <div class="plot-value" aria-live="polite">${esc(value.replace(/ kg$/, ""))}${value.endsWith(" kg") ? "<small> kg</small>" : ""}</div>
      <div class="plot-sub"><span>${esc(o.header(selected))}</span>${o.summary ? `<b class="plot-pill">${esc(o.summary)}</b>` : ""}</div>
    </div>
    <svg viewBox="0 0 ${width} ${height}" width="${width}" height="${height}" tabindex="0" role="img"
      aria-label="${esc(`${o.seriesLabel}, ${o.header(selected)}, ${value}. ${values.length} points. Flèches gauche et droite pour parcourir.`)}"
      data-width="${width}" data-height="${height}" data-left="${f(left)}" data-x="${esc(JSON.stringify(points.map(p => Math.round(p.x))))}">
      <defs>
        <linearGradient id="${id}a" x1="0" x2="0" y1="${TOP}" y2="${bottom}" gradientUnits="userSpaceOnUse">
          <stop offset="0" stop-color="${accent}" stop-opacity=".22"/><stop offset=".5" stop-color="${accent}" stop-opacity=".06"/><stop offset="1" stop-color="${accent}" stop-opacity="0"/></linearGradient>
        <linearGradient id="${id}l" x1="${f(left)}" x2="${f(width - RIGHT)}" y1="0" y2="0" gradientUnits="userSpaceOnUse">
          <stop offset="0" stop-color="${accent}" stop-opacity=".7"/><stop offset=".5" stop-color="${accent}"/><stop offset="1" stop-color="${towardWhite(accent, 0.25)}"/></linearGradient>
      </defs>
      ${grid}
      ${points.length > 1 ? `<path d="${line}L${f(points.at(-1)!.x)},${f(bottom)}L${f(points[0].x)},${f(bottom)}Z" fill="url(#${id}a)"/>
        <path d="${line}" fill="none" stroke="${accent}" stroke-opacity=".035" stroke-width="11" stroke-linecap="round"/>
        <path d="${line}" fill="none" stroke="${accent}" stroke-opacity=".09" stroke-width="6" stroke-linecap="round"/>
        <path d="${line}" fill="none" stroke="url(#${id}l)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/>` : ""}
      ${shown ? `<line x1="${f(shown.x)}" x2="${f(shown.x)}" y1="${f(shown.y)}" y2="${f(bottom)}" stroke="${accent}" stroke-opacity=".25" stroke-dasharray="3 5"/>` : ""}
      ${dots}
      ${shown ? `<circle cx="${f(shown.x)}" cy="${f(shown.y)}" r="12" fill="${accent}" fill-opacity=".08"/>
        <circle cx="${f(shown.x)}" cy="${f(shown.y)}" r="8" fill="${accent}" fill-opacity=".16"/>
        <circle cx="${f(shown.x)}" cy="${f(shown.y)}" r="5" fill="${SURFACE}"/>
        <circle cx="${f(shown.x)}" cy="${f(shown.y)}" r="3.5" fill="${accent}"/>
        <circle cx="${f(shown.x)}" cy="${f(shown.y)}" r="1.5" fill="#fff" fill-opacity=".95"/>` : ""}
      ${xLabels}
    </svg>
    <p class="plot-foot">${esc(o.footer)}</p>
  </div>`;
}
