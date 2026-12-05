// Pure, shared analytics. No network, DOM, or hidden data dependencies.
export const DAY = 86400000;
export const sum = (xs) => xs.reduce((a, b) => a + b, 0);
export const mean = (xs) => (xs.length ? sum(xs) / xs.length : null);
export const median = (xs) => {
  const a = [...xs].sort((a, b) => a - b);
  return a.length ? (a[Math.floor((a.length - 1) / 2)] + a[Math.ceil((a.length - 1) / 2)]) / 2 : null;
};
export const pct = (a, b) => (b > 0 ? ((a - b) / b) * 100 : null);
const dayFormatters = new Map();
/** Fuseau du système, utilisé quand la sauvegarde ne précise pas le sien. */
export function systemTimeZone() {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
  } catch {
    return 'UTC';
  }
}
export function dayKey(ms, timezone = systemTimeZone()) {
  if (!dayFormatters.has(timezone))
    dayFormatters.set(
      timezone,
      new Intl.DateTimeFormat('en-CA', {
        timeZone: timezone,
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
      }),
    );
  return dayFormatters.get(timezone).format(ms);
}
export function weekKey(ms, timezone) {
  const d = new Date(dayKey(ms, timezone) + 'T12:00:00Z');
  d.setUTCDate(d.getUTCDate() - ((d.getUTCDay() + 6) % 7));
  return d.toISOString().slice(0, 10);
}
export function normalize(raw) {
  if (!raw || typeof raw !== 'object' || !Array.isArray(raw.exercises) || !Array.isArray(raw.records))
    throw Error('Ce fichier n’est pas un export Track : exercices et séries sont requis.');
  if (raw.weightUnit && raw.weightUnit !== 'kg') throw Error('Seuls les exports en kg sont pris en charge.');
  if (raw.schemaVersion != null && raw.schemaVersion !== 1)
    throw Error('Version d’export non prise en charge.');
  if (raw.exercises.length > 20000 || raw.records.length > 500000)
    throw Error('Export trop volumineux (maximum 500 000 séries).');
  const timezoneSource = raw.timezone ? 'data' : 'system';
  let timezone = raw.timezone || systemTimeZone();
  try {
    dayKey(Date.now(), timezone);
  } catch {
    throw Error('Fuseau horaire invalide dans le fichier.');
  }
  const warnings = [],
    ids = new Set();
  const exercises = raw.exercises.map((e) => {
    if (!Number.isInteger(e.id) || e.id < 1 || ids.has(e.id) || typeof e.name !== 'string')
      throw Error('Identifiant d’exercice invalide ou dupliqué.');
    ids.add(e.id);
    return {
      id: e.id,
      name: e.name,
      category: String(e.category || 'Autres'),
      isBodyweight: e.isBodyweight === true,
      bodyweightKg: Number(e.bodyweightKg) || 0,
    };
  });
  const exerciseById = new Map(exercises.map((e) => [e.id, e]));
  const recordIds = new Set();
  let rejected = 0;
  const records = [];
  for (const r of raw.records) {
    if (!Number.isInteger(r.id) || recordIds.has(r.id))
      throw Error('Identifiant de série invalide ou dupliqué.');
    recordIds.add(r.id);
    if (
      !ids.has(r.exerciseId) ||
      !Number.isFinite(r.date) ||
      r.date < 946684800000 ||
      r.date > Date.now() + DAY ||
      !Number.isFinite(r.weight) ||
      !Number.isInteger(r.reps) ||
      r.reps <= 0 ||
      r.reps > 1000 ||
      !Number.isFinite(r.bodyweightKg ?? 0) ||
      (r.bodyweightKg ?? 0) < 0
    ) {
      rejected++;
      continue;
    }
    // Negative assistance is valid only for bodyweight exercises.
    if (r.weight < 0 && !exerciseById.get(r.exerciseId).isBodyweight) {
      rejected++;
      continue;
    }
    records.push({
      ...r,
      bodyweightKg: r.bodyweightKg || 0,
      note: typeof r.note === 'string' ? r.note : '',
      date: r.date,
    });
  }
  if (rejected)
    warnings.push(`${rejected} série(s) historique(s) invalide(s) ou sans exercice exclue(s) des calculs.`);
  records.sort((a, b) => a.date - b.date || a.id - b.id);
  const dailyActivity = (Array.isArray(raw.dailyActivity) ? raw.dailyActivity : [])
    .filter((a) => /^\d{4}-\d{2}-\d{2}$/.test(a.day) && Number.isFinite(a.steps) && a.steps >= 0)
    .map((a) => ({
      day: a.day,
      steps: a.steps,
      caloriesKcal: Number.isFinite(a.caloriesKcal) && a.caloriesKcal > 0 ? a.caloriesKcal : null,
    }));
  const activityMap = new Map(dailyActivity.map((a) => [a.day, a]));
  return {
    exercises,
    records,
    goals: Array.isArray(raw.goals) ? raw.goals : [],
    dailyActivity: [...activityMap.values()].sort((a, b) => a.day.localeCompare(b.day)),
    timezone,
    timezoneSource,
    currentBodyweightKg: Number(raw.currentBodyweightKg) || null,
    exportedAt: raw.exportedAt || null,
    favoriteRecordIds: Array.isArray(raw.favoriteRecordIds) ? raw.favoriteRecordIds : [],
    warnings,
    rejected,
  };
}
export function loadFor(e, r) {
  return e.isBodyweight ? (r.bodyweightKg > 0 ? Math.max(0, r.bodyweightKg + r.weight) : null) : r.weight;
}
export function e1rm(e, r) {
  const w = loadFor(e, r);
  return w === null || r.reps > 12 ? null : r.reps === 1 ? w : w * (1 + r.reps / 30);
}
export function sessions(records, gapMinutes = 120) {
  const out = [];
  for (const r of [...records].sort((a, b) => a.date - b.date)) {
    let s = out.at(-1);
    if (!s || r.date - s.end > gapMinutes * 60000) {
      s = { start: r.date, end: r.date, records: [] };
      out.push(s);
    }
    s.end = r.date;
    s.records.push(r);
  }
  return out;
}
export function regression(points) {
  if (points.length < 3) return null;
  const first = points[0].x,
    data = points.map((p) => ({ x: (p.x - first) / DAY, y: p.y }));
  const mx = mean(data.map((p) => p.x)),
    my = mean(data.map((p) => p.y));
  const xx = sum(data.map((p) => (p.x - mx) ** 2));
  if (!xx) return null;
  const slope = sum(data.map((p) => (p.x - mx) * (p.y - my))) / xx,
    intercept = my - slope * mx;
  const total = sum(data.map((p) => (p.y - my) ** 2)),
    res = sum(data.map((p) => (p.y - intercept - slope * p.x) ** 2));
  return {
    slope,
    intercept,
    r2: total ? Math.max(0, 1 - res / total) : 1,
    first,
    n: points.length,
    spanDays: (points.at(-1).x - first) / DAY,
  };
}
export function correlation(pairs) {
  if (pairs.length < 7) return null;
  const mx = mean(pairs.map((p) => p[0])),
    my = mean(pairs.map((p) => p[1]));
  const xx = sum(pairs.map((p) => (p[0] - mx) ** 2)),
    yy = sum(pairs.map((p) => (p[1] - my) ** 2));
  return xx && yy
    ? { r: sum(pairs.map((p) => (p[0] - mx) * (p[1] - my))) / Math.sqrt(xx * yy), n: pairs.length }
    : null;
}
export function performanceFactors(exercise, records, timezone = systemTimeZone()) {
  const rs = records.filter((r) => r.exerciseId === exercise.id).sort((a, b) => a.date - b.date);
  const days = [...groupBy(rs, (r) => dayKey(r.date, timezone))].map(([day, rows]) => {
    const valid = rows.map((r) => e1rm(exercise, r)).filter((v) => v !== null && v > 0);
    return {
      day,
      date: rows[0].date,
      best: valid.length ? Math.max(...valid) : null,
      sets: rows.length,
      bodyweight: median(rows.filter((r) => r.bodyweightKg > 0).map((r) => r.bodyweightKg)),
    };
  });
  return days.map((d, i) => {
    const prior = days[i - 1],
      sevenDays = days.filter((p) => p.day < d.day && Date.parse(d.day) - Date.parse(p.day) <= 7 * DAY);
    return {
      ...d,
      gap: prior ? (Date.parse(d.day) - Date.parse(prior.day)) / DAY : null,
      previous7Sets: sum(sevenDays.map((p) => p.sets)),
      relative: d.bodyweight && d.best ? d.best / d.bodyweight : null,
      change: prior?.best && d.best ? pct(d.best, prior.best) : null,
    };
  });
}
export function sessionRetention(exercise, records, gapMinutes = 120) {
  return sessions(
    records.filter((r) => r.exerciseId === exercise.id),
    gapMinutes,
  ).flatMap((s) => {
    if (s.records.length < 2) return [];
    const first = s.records[0],
      last = s.records.at(-1),
      a = loadFor(exercise, first),
      b = loadFor(exercise, last);
    if (first.reps !== last.reps || !a || b === null) return [];
    return [
      { date: s.start, first: a, last: b, reps: first.reps, change: pct(b, a), sets: s.records.length },
    ];
  });
}
function groupBy(xs, key) {
  const m = new Map();
  for (const x of xs) {
    const k = key(x);
    if (!m.has(k)) m.set(k, []);
    m.get(k).push(x);
  }
  return m;
}
export function analyze(
  data,
  { from = -Infinity, to = Infinity, category = '', exerciseId = null, gapMinutes = 120 } = {},
) {
  const em = new Map(data.exercises.map((e) => [e.id, e]));
  const records = data.records.filter(
    (r) =>
      r.date >= from &&
      r.date <= to &&
      (!category || em.get(r.exerciseId).category === category) &&
      (!exerciseId || r.exerciseId === Number(exerciseId)),
  );
  const ss = sessions(records, gapMinutes),
    days = groupBy(records, (r) => dayKey(r.date, data.timezone));
  const weekly = [...groupBy(records, (r) => weekKey(r.date, data.timezone))]
    .map(([day, rs]) => ({
      day,
      sets: rs.length,
      reps: sum(rs.map((r) => r.reps)),
      volume: sum(rs.map((r) => (loadFor(em.get(r.exerciseId), r) || 0) * r.reps)),
      days: new Set(rs.map((r) => dayKey(r.date, data.timezone))).size,
    }))
    .sort((a, b) => a.day.localeCompare(b.day));
  const muscles = [...groupBy(records, (r) => em.get(r.exerciseId).category)]
    .map(([name, rs]) => ({
      name,
      sets: rs.length,
      volume: sum(rs.map((r) => (loadFor(em.get(r.exerciseId), r) || 0) * r.reps)),
      days: new Set(rs.map((r) => dayKey(r.date, data.timezone))).size,
    }))
    .sort((a, b) => b.sets - a.sets);
  const byExercise = groupBy(records, (r) => r.exerciseId),
    allByExercise = groupBy(data.records, (r) => r.exerciseId);
  const exercises = data.exercises
    .filter((e) => (!category || e.category === category) && (!exerciseId || e.id === Number(exerciseId)))
    .map((e) => {
      const rs = byExercise.get(e.id) || [];
      const daily = [...groupBy(rs, (r) => dayKey(r.date, data.timezone))].map(([day, rs]) => ({
        day,
        date: rs[0].date,
        sets: rs.length,
        volume: sum(rs.map((r) => (loadFor(e, r) || 0) * r.reps)),
        best: Math.max(0, ...rs.map((r) => e1rm(e, r) || 0)),
        weight: Math.max(...rs.map((r) => r.weight)),
        reps: sum(rs.map((r) => r.reps)),
      }));
      const valid = daily.filter((d) => d.best > 0),
        trend = regression(valid.map((d) => ({ x: d.date, y: d.best })));
      const previous = valid.slice(0, -3).slice(-3),
        recent = valid.slice(-3);
      const change =
        previous.length === 3 && recent.length === 3
          ? pct(mean(recent.map((d) => d.best)), mean(previous.map((d) => d.best)))
          : null;
      const repBests = [...groupBy(rs, (r) => r.reps)]
        .map(([reps, rs]) => ({ reps, weight: Math.max(...rs.map((r) => r.weight)) }))
        .sort((a, b) => a.reps - b.reps);
      let best = 0,
        periodBest = 0;
      const prs = [];
      for (const r of allByExercise.get(e.id) || [])
        if (r.date < from) best = Math.max(best, e1rm(e, r) || 0);
      for (const r of rs) {
        const v = e1rm(e, r);
        periodBest = Math.max(periodBest, v || 0);
        if (v !== null && v > best) {
          if (best > 0) prs.push({ ...r, performance: v, improvement: v - best });
          best = v;
        }
      }
      return {
        ...e,
        records: rs,
        daily,
        trend,
        change,
        repBests,
        prs,
        best: periodBest || null,
        sets: rs.length,
        volume: sum(daily.map((d) => d.volume)),
        last: rs.at(-1)?.date || null,
        missingBodyweight: rs.filter((r) => e.isBodyweight && !r.bodyweightKg).length,
      };
    })
    .sort((a, b) => b.sets - a.sets);
  const last = records.at(-1)?.date;
  const boundedFrom = Number.isFinite(from) ? from : records[0]?.date;
  const boundedTo = Number.isFinite(to) ? to : last;
  const span = records.length
    ? Math.max(
        1,
        (Date.parse(dayKey(boundedTo, data.timezone)) - Date.parse(dayKey(boundedFrom, data.timezone))) /
          DAY +
          1,
      )
    : 0;
  const gaps = [...days.keys()]
    .sort()
    .map((d, i, a) => (i ? (Date.parse(d) - Date.parse(a[i - 1])) / DAY : null))
    .filter((x) => x !== null);
  const slots = Array.from({ length: 7 }, () => Array(24).fill(0));
  for (const s of ss) {
    const d = dayKey(s.start, data.timezone),
      date = new Date(d + 'T12:00Z');
    const h = Number(
      new Intl.DateTimeFormat('en-GB', { timeZone: data.timezone, hour: '2-digit', hourCycle: 'h23' }).format(
        s.start,
      ),
    );
    slots[(date.getUTCDay() + 6) % 7][h]++;
  }
  const repZones = [
    { name: '1–5 reps', test: (r) => r.reps <= 5 },
    { name: '6–12 reps', test: (r) => r.reps >= 6 && r.reps <= 12 },
    { name: '13–20 reps', test: (r) => r.reps >= 13 && r.reps <= 20 },
    { name: '21+ reps', test: (r) => r.reps > 20 },
  ].map((z) => ({ name: z.name, sets: records.filter(z.test).length }));
  const quality = {
    missingBodyweight: exercises.reduce((n, e) => n + e.missingBodyweight, 0),
    highReps: records.filter((r) => r.reps > 12).length,
    notes: records.filter((r) => r.note).length,
  };
  const bodyDays = [
    ...groupBy(
      records.filter((r) => r.bodyweightKg > 0),
      (r) => dayKey(r.date, data.timezone),
    ),
  ].map(([day, rs]) => ({ day, value: median(rs.map((r) => r.bodyweightKg)) }));
  const activity = data.dailyActivity.filter(
    (a) => Date.parse(a.day + 'T12:00:00Z') >= from && Date.parse(a.day + 'T12:00:00Z') <= to,
  );
  const activityPairs = activity.filter((a) => days.has(a.day)).map((a) => [a.steps, days.get(a.day).length]);
  return {
    records,
    sessions: ss,
    days,
    weekly,
    muscles,
    exercises,
    slots,
    repZones,
    quality,
    bodyDays,
    activity,
    activityCorrelation: correlation(activityPairs),
    sets: records.length,
    trainingDays: days.size,
    frequency: span ? (days.size / span) * 7 : 0,
    span,
    volume: sum(exercises.map((e) => e.volume)),
    reps: sum(records.map((r) => r.reps)),
    medianGap: median(gaps),
    maxGap: gaps.length ? Math.max(...gaps) : null,
    prs: exercises
      .flatMap((e) => e.prs.map((r) => ({ ...r, exercise: e.name })))
      .sort((a, b) => b.date - a.date),
    unknownVolume: quality.missingBodyweight,
  };
}
export function goalProgress(goal, data) {
  const e = data.exercises.find((e) => e.id === goal.linkedExerciseId);
  if (!e) return { goal, progress: null, label: 'Objectif sans exercice lié' };
  const targetWeight = Number(goal.targetWeight ?? goal.target),
    targetReps = Number(goal.targetReps ?? 1);
  if (!Number.isFinite(targetWeight) || targetWeight <= 0 || !Number.isInteger(targetReps) || targetReps < 1)
    return { goal, progress: null, label: 'Cible non calculable' };
  const rs = data.records.filter((r) => r.exerciseId === e.id);
  const eligible = rs.filter((r) => (goal.exactMatch ? r.reps === targetReps : r.reps >= targetReps));
  const best = eligible.length ? Math.max(...eligible.map((r) => r.weight)) : 0;
  const achieved = eligible.some((r) =>
    goal.exactMatch ? r.weight === targetWeight : r.weight >= targetWeight,
  );
  return {
    goal,
    exercise: e,
    progress: Math.min(100, Math.max(0, (best / targetWeight) * 100)),
    best,
    achieved,
    label: `${best} / ${targetWeight} kg × ${targetReps}${goal.exactMatch ? ' (exact)' : '+'}`,
  };
}
export function insights(a) {
  const out = [];
  if (!a.sets)
    return [
      {
        kind: 'info',
        title: 'Aucune série sur cette période',
        text: 'Élargis la période ou importe ton historique Track.',
      },
    ];
  const rising = a.exercises
    .filter((e) => e.change !== null && e.change > 2)
    .sort((x, y) => y.change - x.change);
  const falling = a.exercises
    .filter((e) => e.change !== null && e.change < -2)
    .sort((x, y) => x.change - y.change);
  if (rising.length)
    out.push({
      kind: 'good',
      title: `${rising[0].name} en progression`,
      text: `+${rising[0].change.toFixed(1)} % de 1RM estimé moyen sur les 3 derniers jours d’entraînement, comparés aux 3 précédents.`,
    });
  if (falling.length)
    out.push({
      kind: 'attention',
      title: `${falling[0].name} : baisse observée`,
      text: `${falling[0].change.toFixed(1)} % entre les deux blocs de 3 jours. Vérifie les charges, répétitions et notes avant de conclure à une fatigue.`,
    });
  const flat = a.exercises.find((e) => e.change !== null && Math.abs(e.change) <= 2);
  if (flat)
    out.push({
      kind: 'info',
      title: `${flat.name} : performance stable`,
      text: 'Variation de moins de 2 % entre les deux blocs de 3 jours. Le volume et les répétitions peuvent évoluer malgré un 1RM stable.',
    });
  if (a.muscles.length > 1) {
    const m = a.muscles[0];
    out.push({
      kind: 'info',
      title: `${m.name} concentre ${Math.round((m.sets / a.sets) * 100)} % des séries`,
      text: 'Répartition selon la catégorie Track de chaque exercice. Les muscles secondaires et la proximité de l’échec ne sont pas renseignés.',
    });
  }
  if (a.quality.missingBodyweight)
    out.push({
      kind: 'attention',
      title: 'Poids du corps manquant',
      text: `${a.quality.missingBodyweight} série(s) sans poids du corps historique : tonnage et 1RM exclus pour ces séries. Le poids actuel n’est pas utilisé rétroactivement.`,
    });
  out.push({
    kind: 'info',
    title: `${a.frequency.toFixed(1)} jours d’entraînement par semaine`,
    text: `${a.trainingDays} jours actifs sur ${Math.ceil(a.span)} jours observés. Les jours sans saisie ne prouvent pas une absence d’activité.`,
  });
  return out;
}
export function demoData() {
  let seed = 42;
  const random = () => (seed = (seed * 1664525 + 1013904223) >>> 0) / 4294967296;
  const exercises = [
    { id: 1, name: 'Développé couché', category: 'Pectoraux' },
    { id: 2, name: 'Squat', category: 'Jambes' },
    { id: 3, name: 'Tractions lestées', category: 'Dos', isBodyweight: true },
    { id: 4, name: 'Développé militaire', category: 'Épaules' },
    { id: 5, name: 'Rowing barre', category: 'Dos' },
    { id: 6, name: 'Curl incliné', category: 'Biceps' },
    { id: 7, name: 'Extension triceps', category: 'Triceps' },
    { id: 8, name: 'Soulevé de terre', category: 'Jambes' },
  ];
  const records = [],
    dailyActivity = [];
  let id = 1;
  const now = new Date();
  now.setHours(12, 0, 0, 0);
  for (let i = 167; i >= 0; i--) {
    const date = now.getTime() - i * DAY,
      week = (167 - i) / 7,
      bw = 77 + week * 0.04 + random() * 0.5;
    dailyActivity.push({
      day: dayKey(date),
      steps: Math.round(4000 + random() * 8000),
      caloriesKcal: Math.round(280 + random() * 400),
    });
    if ([1, 3, 5, 6].includes(new Date(date).getDay())) {
      const plan = new Date(date).getDay() % 2 ? [1, 3, 4, 6, 7] : [2, 5, 8];
      for (const ex of plan)
        for (let s = 0; s < 3; s++) {
          const start = [0, 55, 75, 5, 30, 40, 12, 22, 90][ex];
          const weight =
            Math.round(
              (start + week * [0, 0.75, 1, 0.4, 0.35, 0.55, 0.15, 0.2, 1.1][ex] + random() * 2) / 2.5,
            ) * 2.5;
          records.push({
            id: id++,
            exerciseId: ex,
            date: date + 6 * 3600000 + plan.indexOf(ex) * 15 * 60000 + s * 3 * 60000,
            weight,
            reps: 6 + Math.floor(random() * 5),
            bodyweightKg: +bw.toFixed(1),
            note: s === 2 && random() > 0.7 ? 'Dernière série difficile, technique propre.' : '',
          });
        }
    }
  }
  return normalize({
    exercises,
    records,
    dailyActivity,
    currentBodyweightKg: 78.2,
    exportedAt: new Date().toISOString(),
    timezone: 'Europe/Brussels',
    goals: [
      { id: 'g1', name: 'Cap des 100 kg au couché', linkedExerciseId: 1, targetWeight: 100, targetReps: 6 },
      { id: 'g2', name: 'Squat 120 kg', linkedExerciseId: 2, targetWeight: 120, targetReps: 5 },
    ],
  });
}
