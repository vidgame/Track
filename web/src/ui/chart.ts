// Performance curve of an exercise (WorkoutChartUi.kt, simplified): the best performance of each day, as SVG.
import { esc, num, shortDay } from "./dom.ts";

export interface Point { date: number; value: number }

export function lineChart(points: Point[]): string {
  if (points.length < 2) return `<p class="empty">${points.length ? "Une seule séance sur cette période : la courbe apparaîtra à la suivante." : "Aucune série sur cette période"}</p>`;
  const W = 340, H = 190, left = 36, right = 10, top = 14, bottom = 24;
  const xs = points.map(p => p.date), ys = points.map(p => p.value);
  const [x0, x1] = [Math.min(...xs), Math.max(...xs)];
  let [y0, y1] = [Math.min(...ys), Math.max(...ys)];
  if (y1 - y0 < 1) { y0 -= 1; y1 += 1; }
  const pad = (y1 - y0) * 0.12; y0 = Math.max(0, y0 - pad); y1 += pad;
  const x = (v: number) => left + (x1 === x0 ? 0.5 : (v - x0) / (x1 - x0)) * (W - left - right);
  const y = (v: number) => top + (1 - (v - y0) / (y1 - y0)) * (H - top - bottom);
  const path = points.map((p, i) => `${i ? "L" : "M"}${x(p.date).toFixed(1)},${y(p.value).toFixed(1)}`).join("");
  const area = `${path}L${x(x1).toFixed(1)},${H - bottom}L${x(x0).toFixed(1)},${H - bottom}Z`;
  const ticks = [y0, (y0 + y1) / 2, y1];
  return `<svg viewBox="0 0 ${W} ${H}" role="img" aria-label="Performance de ${esc(num(ys[0], 0))} à ${esc(num(ys.at(-1)!, 0))} kg">
    <defs><linearGradient id="fade" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stop-color="#06b6d4" stop-opacity=".35"/><stop offset="1" stop-color="#06b6d4" stop-opacity="0"/></linearGradient></defs>
    ${ticks.map(t => `<line class="axis" x1="${left}" x2="${W - right}" y1="${y(t).toFixed(1)}" y2="${y(t).toFixed(1)}"/><text x="${left - 6}" y="${(y(t) + 4).toFixed(1)}" text-anchor="end">${num(t, 0)}</text>`).join("")}
    <path class="area" d="${area}"/><path class="curve" d="${path}"/>
    ${points.length <= 40 ? points.map(p => `<circle class="dot" r="3.5" cx="${x(p.date).toFixed(1)}" cy="${y(p.value).toFixed(1)}"><title>${esc(shortDay(p.date))} · ${num(p.value, 1)} kg</title></circle>`).join("") : ""}
    <text x="${left}" y="${H - 6}">${esc(shortDay(x0))}</text><text x="${W - right}" y="${H - 6}" text-anchor="end">${esc(shortDay(x1))}</text>
  </svg>`;
}
