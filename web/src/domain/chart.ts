// Pure geometry of the exercise charts (WorkoutChartCurve.kt): rounded axis ticks and shape-preserving slopes.

export interface ChartScale { minimum: number; maximum: number; ticks: number[] }

/** Rounded ticks with breathing room above and below every sample, including flat series. */
export function workoutChartScale(values: number[]): ChartScale {
  if (!values.length) return { minimum: 0, maximum: 1, ticks: [0, 0.25, 0.5, 0.75, 1] };
  const low = Math.min(...values), high = Math.max(...values);
  const padding = Math.max((high - low) * 0.12, Math.abs(high) * 0.025, 0.25);
  const lower = Math.max(0, low - padding), upper = high + padding;
  const roughStep = (upper - lower) / 4;
  const magnitude = 10 ** Math.floor(Math.log10(roughStep));
  const step = [1, 2, 2.5, 5, 10].find(m => m * magnitude >= roughStep)! * magnitude;
  // Rounded to 10 significant digits so that 0.1 steps print as "72.5", not "72.50000000001".
  const round = (value: number) => +value.toPrecision(10);
  const minimum = round(Math.floor(lower / step) * step), maximum = round(Math.ceil(upper / step) * step);
  const count = Math.round((maximum - minimum) / step);
  return { minimum, maximum, ticks: Array.from({ length: count + 1 }, (_, i) => round(minimum + i * step)) };
}

/** Shape-preserving slopes (harmonic mean) for equally spaced samples; no smoothing away of data points. */
export function workoutChartTangents(values: number[]): number[] {
  if (values.length < 2) return values.map(() => 0);
  const slopes = values.slice(1).map((v, i) => v - values[i]);
  return values.map((_, i) => {
    if (i === 0) return slopes[0];
    if (i === values.length - 1) return slopes.at(-1)!;
    const before = slopes[i - 1], after = slopes[i];
    if (before === 0 || after === 0 || (before > 0) !== (after > 0)) return 0;
    return 2 * before * after / (before + after);
  });
}

/** Indices that get a date label under the progression chart: all of them up to 3, else first, middle and last. */
export const progressionLabelIndices = (count: number) =>
  count <= 3 ? Array.from({ length: count }, (_, i) => i) : [0, Math.trunc(count / 2), count - 1];

/** Relative day label of the history (getRelativeTime in AppComponents.kt). */
export function relativeTime(timestamp: number, now = Date.now()): string {
  const days = Math.trunc((now - timestamp) / 86_400_000);
  if (days === 0) return "Aujourd'hui";
  if (days === 1) return "Hier";
  if (days < 30) return `Il y a ${days} jrs`;
  if (days < 365) return `Il y a ${Math.trunc(days / 30)} mois`;
  return `Il y a ${Math.trunc(days / 365)} ans`;
}
