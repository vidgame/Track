import {
  systemTimeZone,
  normalize,
  analyze,
  demoData,
  insights,
  goalProgress,
  loadFor,
  e1rm,
  dayKey,
  DAY,
  mean,
  median,
  pct,
  performanceFactors,
  sessionRetention,
  correlation,
} from './analysis.mjs';
const $ = (s) => document.querySelector(s),
  $$ = (s) => [...document.querySelectorAll(s)],
  api = window.trackDesktop;
const esc = (x) =>
  String(x ?? '').replace(
    /[&<>"']/g,
    (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c],
  );
// Locale du système pour les nombres et les dates (l'interface reste en français).
const LOCALE = navigator.language || undefined;
const nf = new Intl.NumberFormat(LOCALE, { maximumFractionDigits: 1 });
const fmt = (x) => (x == null || !Number.isFinite(x) ? '—' : nf.format(x));
const date = (x, short = false) =>
  x
    ? new Intl.DateTimeFormat(LOCALE, {
        timeZone: dataZone(),
        day: '2-digit',
        month: short ? 'short' : 'long',
        ...(short ? {} : { year: 'numeric' }),
      }).format(typeof x === 'string' ? Date.parse(x + 'T12:00Z') : x)
    : '—';
const time = (x) =>
  new Intl.DateTimeFormat(LOCALE, { timeZone: dataZone(), hour: '2-digit', minute: '2-digit' }).format(x);
const colors = ['#b8ed80', '#74cedb', '#afa0ed', '#e9b67a', '#e598b7', '#7eace7', '#c7cf91', '#a9b5c7'];
const state = {
  page: 'overview',
  data: null,
  payload: null,
  account: null,
  period: '84',
  category: '',
  from: '',
  to: '',
  exercise: null,
  query: '',
  recordQuery: '',
  recordPage: 0,
  recordSort: 'date-desc',
  onlyFavorites: false,
  gap: 120,
  metric: 'best',
  busy: false,
  compareA: '',
  compareB: '',
  compareLength: 28,
  alternative: false,
};
const icons = {
  overview: 'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
  exercises: 'M3 9v6 M6 6v12 M18 6v12 M21 9v6 M6 12h12',
  sessions: 'M5 5h14v16H5z M8 2v6 M16 2v6 M5 10h14 M8 14h3 M14 14h2 M8 18h3',
  volume: 'M4 20V10h4v10 M10 20V4h4v16 M16 20V7h4v13',
  activity: 'M2 12h5l3-8 4 16 3-8h5',
  compare: 'M4 6h16 M16 2l4 4-4 4 M20 18H4 M8 14l-4 4 4 4',
  goals: 'M12 3a9 9 0 1 0 9 9 M12 7a5 5 0 1 0 5 5 M12 12l8-8 M16 4h4v4',
  records: 'M4 4h16v16H4z M4 9h16 M9 9v11',
  methods: 'M12 16v-5 M12 7v1 M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0',
};
const pages = {
  overview: ['Vue d’ensemble', 'Comprendre le travail accompli. Voir la progression se dessiner.'],
  exercises: ['Exercices', 'Chaque mouvement a son histoire. Explore la tienne.'],
  sessions: ['Séances & régularité', 'Le rythme de ton entraînement, au fil des semaines.'],
  volume: ['Volume & répartition', 'Où va ton effort ? Observe les charges, séries et répétitions.'],
  activity: ['Corps & activité', 'Mets ton entraînement en perspective avec les mesures disponibles.'],
  compare: ['Comparer les périodes', 'Deux périodes. Des repères communs pour mesurer le changement.'],
  goals: ['Objectifs', 'Relie tes ambitions aux performances réellement enregistrées.'],
  records: ['Journal des séries', 'Toutes les séries, les notes et les détails de ton historique.'],
  methods: ['Données & méthodes', 'Des calculs transparents. Des limites visibles.'],
};
pages.lab = ['Laboratoire', 'Explore les facteurs associés à tes performances, exercice par exercice.'];
icons.lab = 'M9 3h6 M10 3v7L4 20h16l-6-10V3 M8 14h8';
state.factor = 'gap';
state.labExercise = null;
const navOrder = [
  'overview',
  'exercises',
  'sessions',
  'volume',
  'activity',
  'compare',
  'goals',
  'lab',
  'records',
  'methods',
];
$('#nav').innerHTML = navOrder
  .map(
    (k, i) =>
      `${i === 8 ? '<div class="nav-divider"></div>' : ''}<button data-page="${k}" class="${k === 'overview' ? 'active' : ''}"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${icons[k]}"/></svg>${pages[k][0]}</button>`,
  )
  .join('');
function toast(message, error = false) {
  const el = $('#toast');
  el.textContent = message;
  el.classList.toggle('error', error);
  el.hidden = false;
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => (el.hidden = true), error ? 12000 : 4500);
}
async function task(fn) {
  if (state.busy) return;
  state.busy = true;
  updateBusy();
  try {
    return await fn();
  } catch (e) {
    toast(e.message, true);
  } finally {
    state.busy = false;
    updateBusy();
  }
}
function updateBusy() {
  $('#import-button').disabled = state.busy;
  $('#refresh').disabled = state.busy || !state.account;
  $('#google-login').disabled = state.busy;
  $('#dialog-import').disabled = state.busy;
  $('#google-login').textContent = state.busy ? 'Connexion / lecture en cours…' : 'Continuer avec Google';
}
function sourceDialog() {
  renderAccount();
  $('#source-dialog').showModal();
}
function renderAccount() {
  const el = $('#account-box');
  el.innerHTML = state.account
    ? `<div class="info-box">Connecté : <strong>${esc(state.account.email)}</strong><br><button id="account-sync" class="text-button">Lire la sauvegarde cloud →</button> <button id="account-logout" class="text-button danger">Déconnecter</button></div>`
    : '';
  $('#google-login').hidden = !!state.account;
  $('#forget').hidden = !state.data || state.payload?.source === 'demo';
}
function accept(payload) {
  state.payload = payload;
  state.data = normalize(payload.data);
  state.alternative = false;
  state.exercise = null;
  state.recordPage = 0;
  populateCategories();
  setDates();
  render();
}
function populateCategories() {
  const categories = [...new Set(state.data?.exercises.map((e) => e.category) || [])].sort();
  if (!categories.includes(state.category)) state.category = '';
  $('#category').innerHTML =
    '<option value="">Tous les groupes</option>' +
    categories
      .map((c) => `<option ${state.category === c ? 'selected' : ''} value="${esc(c)}">${esc(c)}</option>`)
      .join('');
}
function setDates() {
  const end = Date.now(),
    endKey = dayKey(end, state.data?.timezone);
  if (state.period !== 'custom') {
    state.to = endKey;
    state.from =
      state.period === 'all'
        ? state.data?.records[0]
          ? dayKey(state.data.records[0].date, state.data.timezone)
          : endKey
        : new Date(Date.parse(endKey + 'T12:00Z') - (Number(state.period) - 1) * DAY)
            .toISOString()
            .slice(0, 10);
  }
  $('#from').value = state.from;
  $('#to').value = state.to;
  $$('#periods button').forEach((b) => b.classList.toggle('selected', b.dataset.days === state.period));
}
// Boundaries use the export timezone, including daylight-saving changes.
function midnight(key) {
  const zone = dataZone();
  let t = Date.parse(key + 'T00:00:00Z');
  for (let i = 0; i < 3; i++) {
    const parts = new Intl.DateTimeFormat('en-GB', {
      timeZone: zone,
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
      hourCycle: 'h23',
    }).formatToParts(t);
    const p = Object.fromEntries(parts.map((p) => [p.type, p.value]));
    const local = Date.UTC(+p.year, +p.month - 1, +p.day, +p.hour, +p.minute, +p.second);
    t += Date.parse(key + 'T00:00Z') - local;
  }
  return t;
}
function nextKey(key, days = 1) {
  return new Date(Date.parse(key + 'T12:00Z') + days * DAY).toISOString().slice(0, 10);
}
function options(extra = {}) {
  return {
    from: midnight(state.from),
    to: midnight(nextKey(state.to)) - 1,
    category: state.category,
    gapMinutes: state.gap,
    ...extra,
  };
}
function current() {
  return analyze(state.data, options());
}
// Textes échappés ici : un appelant ne peut plus injecter de HTML par oubli (#35).
function metric(label, value, unit, detail = '', accent = false) {
  return `<div class="metric ${accent ? 'accent' : ''}"><div class="metric-label">${esc(label)}<span class="metric-icon">↗</span></div><div class="metric-value">${esc(value)}<small>${esc(unit)}</small></div><div class="metric-detail">${esc(detail)}</div></div>`;
}
// title et subtitle sont du texte (échappé) ; body et extra sont du HTML construit par l'appelant.
function card(title, subtitle, body, extra = '', className = '') {
  return `<section class="card ${esc(className)}"><div class="card-head"><div><h2>${esc(title)}</h2><p class="card-subtitle">${esc(subtitle)}</p></div>${extra}</div>${body}</section>`;
}
function delta(value) {
  return value === null
    ? '<span class="muted">—</span>'
    : `<span class="delta ${value >= 0 ? 'positive' : 'negative'}">${value >= 0 ? '↗ +' : '↘ '}${fmt(value)} %</span>`;
}
function lineChart(points, { color = colors[0], unit = '', height = 205, zero = false, second = null } = {}) {
  const valid = points.filter((p) => Number.isFinite(p.y) && Number.isFinite(p.x));
  if (!valid.length) return '<div class="chart-empty">Pas assez de données pour ce graphique.</div>';
  const all = [...valid, ...(second || []).filter((p) => Number.isFinite(p.y) && Number.isFinite(p.x))];
  const w = 720,
    h = height,
    l = 48,
    r = 12,
    top = 16,
    bottom = 32;
  let ymin = zero ? 0 : Math.min(...all.map((p) => p.y)),
    ymax = Math.max(...all.map((p) => p.y));
  if (ymax === ymin) {
    const pad = Math.max(1, Math.abs(ymin) * 0.05);
    ymin = zero ? 0 : ymin - pad;
    ymax += pad;
  } else if (!zero) {
    const pad = (ymax - ymin) * 0.15;
    ymin = ymin >= 0 ? Math.max(0, ymin - pad) : ymin - pad;
    ymax += pad;
  }
  let xmin = Math.min(...all.map((p) => p.x)),
    xmax = Math.max(...all.map((p) => p.x));
  if (xmax === xmin) xmax += DAY;
  const x = (v) => l + ((v - xmin) / (xmax - xmin)) * (w - l - r),
    y = (v) => h - bottom - ((v - ymin) / (ymax - ymin)) * (h - top - bottom);
  const path = (ps) =>
    ps.map((p, i) => `${i ? 'L' : 'M'}${x(p.x).toFixed(1)},${y(p.y).toFixed(1)}`).join(' ');
  const grids = Array.from({ length: 4 }, (_, i) => {
    const v = ymin + ((ymax - ymin) * i) / 3;
    return `<line class="gridline" x1="${l}" x2="${w - r}" y1="${y(v)}" y2="${y(v)}"/><text x="${l - 10}" y="${y(v) + 3}" text-anchor="end">${fmt(v)}</text>`;
  }).join('');
  const markers = (ps, c) =>
    ps
      .map(
        (p) =>
          `<circle cx="${x(p.x)}" cy="${y(p.y)}" r="${ps.length > 100 ? 1.8 : 3}" fill="${c}" stroke="#12161e" stroke-width="1.5"><title>${esc(p.label || date(p.x, true))} : ${fmt(p.y)} ${esc(unit)}</title></circle>`,
      )
      .join('');
  const labels = [xmin, (xmin + xmax) / 2, xmax]
    .map(
      (v) =>
        `<text x="${x(v)}" y="${h - 5}" text-anchor="${v === xmin ? 'start' : v === xmax ? 'end' : 'middle'}">${esc(date(v, true))}</text>`,
    )
    .join('');
  return `<svg class="chart" viewBox="0 0 ${w} ${h}" role="img" aria-label="Évolution de ${esc(unit)} : ${valid.length} points, de ${fmt(valid[0].y)} à ${fmt(valid.at(-1).y)}"><defs><linearGradient id="fill-${color.slice(1)}" x1="0" x2="0" y1="0" y2="1"><stop stop-color="${color}" stop-opacity=".12"/><stop offset="1" stop-color="${color}" stop-opacity="0"/></linearGradient></defs>${grids}<path d="${path(valid)} L${x(valid.at(-1).x)},${h - bottom} L${x(valid[0].x)},${h - bottom} Z" fill="url(#fill-${color.slice(1)})"/><path d="${path(valid)}" fill="none" stroke="${color}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>${markers(valid, color)}${second?.length ? `<path d="${path(second)}" fill="none" stroke="${colors[1]}" stroke-width="2" stroke-dasharray="5 4"/>${markers(second, colors[1])}` : ''}${labels}</svg>`;
}
function bars(rows, field = 'sets', unit = 'séries') {
  const max = Math.max(1, ...rows.map((m) => m[field]));
  return (
    rows
      .map(
        (m, i) =>
          `<div class="muscle-row"><div class="muscle-top"><span>${esc(m.name)}</span><span>${fmt(m[field])} ${unit}</span></div><div class="bar-track"><div class="bar-fill" style="width:${(m[field] / max) * 100}%;background:${colors[i % colors.length]}"></div></div></div>`,
      )
      .join('') || '<p class="muted">Aucune donnée.</p>'
  );
}
function spark(daily) {
  const values = daily.filter((d) => d.best > 0).map((d) => d.best);
  if (values.length < 2) return '<span class="muted">—</span>';
  const min = Math.min(...values),
    max = Math.max(...values),
    pts = values
      .map((v, i) => `${(i / (values.length - 1)) * 104 + 3},${26 - ((v - min) / (max - min || 1)) * 22}`)
      .join(' ');
  return `<svg class="spark" viewBox="0 0 110 30" aria-hidden="true"><polyline points="${pts}" fill="none" stroke="${values.at(-1) >= values[0] ? colors[0] : colors[3]}" stroke-width="1.7"/></svg>`;
}
function exerciseTable(exercises, limit = Infinity) {
  return `<div class="table-wrap"><table><thead><tr><th>EXERCICE</th><th>SÉRIES</th><th>MEILLEUR 1RM EST.</th><th>TENDANCE</th><th>3 JOURS / 3 JOURS</th></tr></thead><tbody>${exercises
    .filter((e) => e.sets)
    .slice(0, limit)
    .map(
      (e, i) =>
        `<tr><td><button class="table-link" data-exercise="${e.id}"><span class="rank">${String(i + 1).padStart(2, '0')}</span><strong>${esc(e.name)}</strong></button><small>${esc(e.category)}</small></td><td class="numeric">${fmt(e.sets)}</td><td class="numeric">${fmt(e.best)} <span class="muted">kg</span></td><td>${spark(e.daily)}</td><td>${delta(e.change)}</td></tr>`,
    )
    .join('')}</tbody></table></div>`;
}
function calendar(a) {
  let from = state.from,
    to = state.to;
  const span = (Date.parse(to) - Date.parse(from)) / DAY;
  if (span > 370) from = nextKey(to, -370);
  const start = new Date(from + 'T12:00Z');
  start.setUTCDate(start.getUTCDate() - ((start.getUTCDay() + 6) % 7));
  let cursor = start.toISOString().slice(0, 10),
    weeks = '';
  while (cursor <= to) {
    let cells = '';
    for (let d = 0; d < 7; d++) {
      const n = a.days.get(cursor)?.length || 0,
        level = n > 15 ? 4 : n > 8 ? 3 : n > 3 ? 2 : n ? 1 : 0;
      cells += `<div class="calendar-day ${level ? 'l' + level : ''}" title="${cursor} · ${n} séries" aria-label="${cursor} : ${n} séries"></div>`;
      cursor = nextKey(cursor);
    }
    weeks += `<div class="calendar-week">${cells}</div>`;
  }
  return `<div class="calendar-months"><span>${esc(date(from, true))}</span><span>${esc(date(to, true))}</span></div><div class="calendar" role="img" aria-label="Calendrier des jours d’entraînement">${weeks}</div><div class="chart-caption"><span>${a.trainingDays} jours actifs${span > 370 ? ' · calendrier limité aux 371 derniers jours' : ''}</span><span>Moins ▪ ▪ ▪ ▪ Plus</span></div>`;
}
function fillWeeks(a) {
  if (!a.records.length) return [];
  const map = new Map(a.weekly.map((w) => [w.day, w]));
  const first = a.weekly[0].day,
    last = a.weekly.at(-1).day,
    out = [];
  for (let d = first; d <= last; d = nextKey(d, 7))
    out.push(map.get(d) || { day: d, sets: 0, volume: 0, days: 0, reps: 0 });
  return out;
}
function weeklyPoints(a, metric = 'volume') {
  return fillWeeks(a).map((w) => ({
    x: Date.parse(w.day + 'T12:00Z'),
    y: w[metric],
    label: 'Semaine du ' + date(w.day, true),
  }));
}
function overview(a) {
  const recent = a.prs.length;
  return `<div class="grid metrics">${metric('Jours d’entraînement', fmt(a.trainingDays), 'jours', `${fmt(a.frequency)} jours / semaine sur la période`, true)}${metric('Volume total', fmt(a.volume / 1000), 'tonnes', `${fmt(a.reps)} répétitions enregistrées`)}${metric('Séries enregistrées', fmt(a.sets), 'séries', `${a.exercises.filter((e) => e.sets).length} exercices pratiqués`)}${metric('Nouveaux records estimés', fmt(recent), 'PR', 'Après le premier repère de chaque exercice')}</div>
  <div class="grid cols-main">${card('Le travail s’accumule', 'Tonnage hebdomadaire · charge effective × répétitions', lineChart(weeklyPoints(a), { unit: 'kg', zero: true }) + '<div class="chart-caption"><span>Chaque point représente une semaine civile.</span><span>Survole les points pour les détails</span></div>', '<span class="pill green">VOLUME · KG</span>')}${card('Répartition de l’effort', 'Séries enregistrées par groupe musculaire', bars(a.muscles.slice(0, 7)) + '<p class="mini-note">Catégories Track. Chaque série compte une fois, sans pondération des muscles secondaires.</p>', '<span class="pill">SÉRIES</span>')}</div>
  <div class="section-title"><span>CE QUE TES DONNÉES RACONTENT</span><span>OBSERVATIONS CALCULÉES</span></div><div class="grid insights-grid">${insights(
    a,
  )
    .slice(0, 3)
    .map(
      (i) =>
        `<article class="insight ${i.kind}"><div class="insight-kind">${i.kind === 'good' ? '↗ PROGRESSION' : i.kind === 'attention' ? '◈ À EXPLORER' : '⌁ PERSPECTIVE'}</div><h3>${esc(i.title)}</h3><p>${esc(i.text)}</p></article>`,
    )
    .join('')}</div>
  ${card('Tes mouvements, en perspective', 'Le 1RM estimé est calculé sur les séries de 1 à 12 répétitions.', exerciseTable(a.exercises, 6), '<button class="text-button" data-page="exercises">Explorer les exercices ↗</button>')}
  <div class="section-spacer">${card('La régularité fait son chemin', 'Un carré = un jour. L’intensité représente le nombre de séries.', calendar(a), '<span class="pill">HISTORIQUE</span>')}</div>`;
}
function exercisesView(a) {
  const available = a.exercises.filter((e) =>
    e.name.toLocaleLowerCase().includes(state.query.toLocaleLowerCase()),
  );
  const selected =
    a.exercises.find((e) => e.id === Number(state.exercise)) || available.find((e) => e.sets) || available[0];
  if (!selected) return card('Aucun exercice', 'Essaie un autre groupe musculaire.', '');
  state.exercise = selected.id;
  const e = selected;
  const metrics = {
    best: ['1RM estimé', 'kg'],
    weight: ['Charge enregistrée', 'kg'],
    volume: ['Volume par jour', 'kg'],
    sets: ['Séries par jour', 'séries'],
    reps: ['Répétitions par jour', 'reps'],
  };
  const points = e.daily
    .filter((d) => state.metric !== 'best' || d.best > 0)
    .map((d) => ({ x: d.date, y: d[state.metric], label: date(d.date) }));
  const trend = e.trend;
  const trendText =
    trend && trend.spanDays >= 14
      ? `${fmt(trend.slope * 7)} kg / semaine · R² ${fmt(trend.r2)} · ${trend.n} jours. Tendance descriptive, sans prévision garantie.`
      : 'Au moins 3 jours répartis sur 14 jours sont nécessaires pour afficher une tendance.';
  return `<div class="toolbar"><label for="exercise-search">Rechercher</label><input id="exercise-search" type="search" placeholder="Nom d’un exercice…" value="${esc(state.query)}"><select id="exercise-select" aria-label="Exercice">${available.map((e) => `<option value="${e.id}" ${e.id === selected.id ? 'selected' : ''}>${esc(e.name)} (${e.sets} séries)</option>`).join('')}</select></div>
  <div class="grid metrics">${metric('Meilleur 1RM estimé', fmt(e.best), 'kg', 'Séries de 1 à 12 répétitions', true)}${metric('Meilleure charge', e.records.length ? fmt(Math.max(...e.records.map((r) => r.weight))) : '—', 'kg', e.isBodyweight ? 'Charge ajoutée ou assistance' : 'Charge réellement enregistrée')}${metric('Volume cumulé', fmt(e.volume / 1000), 't', 'Charge effective × répétitions')}${metric('Évolution récente', e.change === null ? '—' : (e.change >= 0 ? '+' : '') + fmt(e.change), '%', 'Moyenne des 3 derniers jours / 3 précédents')}</div>
  ${card(
    e.name,
    `${e.category}${e.isBodyweight ? ' · poids du corps + charge ajoutée' : ''}`,
    lineChart(points, {
      unit: metrics[state.metric][1],
      zero: ['volume', 'sets', 'reps'].includes(state.metric),
    }) + `<p class="mini-note">${esc(trendText)}</p>`,
    `<select id="exercise-metric" aria-label="Mesure du graphique">${Object.entries(metrics)
      .map(([k, [name]]) => `<option value="${k}" ${k === state.metric ? 'selected' : ''}>${name}</option>`)
      .join('')}</select>`,
  )}
  <div class="grid cols-equal section-spacer">${card('Records par nombre de répétitions', 'Charge maximale réellement enregistrée à chaque nombre de répétitions.', `<div class="table-wrap"><table><thead><tr><th>RÉPÉTITIONS</th><th>${e.isBodyweight ? 'CHARGE AJOUTÉE' : 'CHARGE'}</th></tr></thead><tbody>${e.repBests.map((r) => `<tr><td>${r.reps}</td><td>${fmt(r.weight)} kg</td></tr>`).join('')}</tbody></table></div>`)}${card(
    'Chronologie des records estimés',
    'Chaque nouvelle meilleure performance après la première série de référence.',
    e.prs.length
      ? `<div class="table-wrap"><table><thead><tr><th>DATE</th><th>SÉRIE</th><th>1RM EST.</th></tr></thead><tbody>${[
          ...e.prs,
        ]
          .reverse()
          .slice(0, 12)
          .map(
            (r) =>
              `<tr><td>${date(r.date, true)}</td><td>${fmt(r.weight)} kg × ${r.reps}</td><td class="positive">${fmt(r.performance)} kg</td></tr>`,
          )
          .join('')}</tbody></table></div>`
      : '<p class="prose">Aucun nouveau record après le premier repère sur cette période.</p>',
  )}</div>
  ${card(
    'Détail des derniers jours',
    'Sélection actuelle · jusqu’à 30 jours d’entraînement.',
    `<div class="table-wrap"><table><thead><tr><th>DATE</th><th>SÉRIES</th><th>REPS</th><th>VOLUME</th><th>1RM EST.</th></tr></thead><tbody>${[
      ...e.daily,
    ]
      .reverse()
      .slice(0, 30)
      .map(
        (d) =>
          `<tr><td>${date(d.date, true)}</td><td>${d.sets}</td><td>${d.reps}</td><td>${fmt(d.volume)} kg</td><td>${d.best ? fmt(d.best) + ' kg' : '—'}</td></tr>`,
      )
      .join('')}</tbody></table></div>`,
  )}
  <div class="section-spacer">${card('Tous les mouvements', 'Clique sur un exercice pour ouvrir son analyse.', exerciseTable(a.exercises))}</div>`;
}
function recordTable(rs, includeExercise = true) {
  const em = new Map(state.data.exercises.map((e) => [e.id, e]));
  return `<div class="table-wrap"><table><thead><tr><th>DATE</th>${includeExercise ? '<th>EXERCICE</th>' : ''}<th>CHARGE</th><th>REPS</th><th>PDC</th><th>1RM EST.</th><th>NOTE</th></tr></thead><tbody>${rs
    .map((r) => {
      const e = em.get(r.exerciseId);
      return `<tr><td>${date(r.date, true)}<small>${time(r.date)}</small></td>${includeExercise ? `<td><button class="table-link" data-exercise="${e.id}">${esc(e.name)}</button><small>${esc(e.category)}</small></td>` : ''}<td>${fmt(r.weight)} kg${e.isBodyweight ? '<small>ajout / assistance</small>' : ''}</td><td>${r.reps}</td><td>${r.bodyweightKg ? fmt(r.bodyweightKg) + ' kg' : '—'}</td><td>${fmt(e1rm(e, r))} kg</td><td class="record-note">${state.data.favoriteRecordIds.includes(r.id) ? '<span class="positive">★ </span>' : ''}${esc(r.note) || '<span class="muted">—</span>'}</td></tr>`;
    })
    .join('')}</tbody></table></div>`;
}
function sessionsView(a) {
  const names = new Map(state.data.exercises.map((e) => [e.id, e.name])),
    exerciseName = (id) => names.get(id) ?? '';
  const minutes = a.sessions.filter((s) => s.end > s.start).map((s) => (s.end - s.start) / 60000);
  const max = Math.max(1, ...a.slots.flat());
  const heat =
    '<div class="heat-grid"><span></span>' +
    Array.from({ length: 24 }, (_, i) => `<span>${i % 3 === 0 ? i + 'h' : ''}</span>`).join('') +
    a.slots
      .map(
        (hs, d) =>
          `<span>${['Lun', 'Mar', 'Mer', 'Jeu', 'Ven', 'Sam', 'Dim'][d]}</span>` +
          hs
            .map(
              (n, h) =>
                `<div class="heat-cell" style="background:${n ? `rgba(184,237,128,${0.15 + (0.85 * n) / max})` : '#242b35'}" title="${['Lundi', 'Mardi', 'Mercredi', 'Jeudi', 'Vendredi', 'Samedi', 'Dimanche'][d]} ${h} h : ${n} séances estimées"></div>`,
            )
            .join(''),
      )
      .join('') +
    '</div>';
  const list = [...a.sessions]
    .reverse()
    .slice(0, 60)
    .map((s) => {
      const names = [...new Set(s.records.map((r) => exerciseName(r.exerciseId)))];
      return `<details class="session-detail"><summary><span>${date(s.start)} <small>· ${time(s.start)}–${time(s.end)}</small></span><span>${s.records.length} séries <small>· ${names.length} exercices</small></span></summary><p class="prose">${names.map(esc).join(' · ')}</p>${recordTable(s.records)}</details>`;
    })
    .join('');
  return `<div class="toolbar"><label for="session-gap">Nouvelle séance après une pause de</label><select id="session-gap">${[60, 90, 120, 180, 240].map((n) => `<option value="${n}" ${state.gap === n ? 'selected' : ''}>${n} minutes</option>`).join('')}</select><span class="search-hint">Regroupement estimé à partir des horaires des séries filtrées.</span></div><div class="grid metrics">${metric('Séances estimées', fmt(a.sessions.length), '', 'Regroupées par intervalle horaire', true)}${metric('Jours actifs', fmt(a.trainingDays), 'jours', `${fmt(a.frequency)} jours / semaine`)}${metric('Écart médian', fmt(a.medianGap), 'jours', 'Entre deux jours avec saisie')}${metric('Fenêtre de saisie médiane', fmt(median(minutes)), 'min', 'Première → dernière série ; pas une durée mesurée')}</div>
  ${card('Ton calendrier d’entraînement', 'Lundi en haut, dimanche en bas.', calendar(a))}<div class="grid cols-equal section-spacer">${card('Les rendez-vous avec la barre', 'Heure de début des séances estimées, dans le fuseau de l’export.', heat)}${card('Jours d’entraînement par semaine', 'Semaines civiles ; les semaines aux extrémités peuvent être partielles.', lineChart(weeklyPoints(a, 'days'), { unit: 'jours', color: colors[1], zero: true, height: 180 }))}</div>
  ${card('Remonter le fil des séances', `Les ${Math.min(60, a.sessions.length)} dernières séances estimées. Ouvre une ligne pour voir les séries.`, list || '<p class="prose">Aucune séance sur cette période.</p>')}`;
}
function volumeView(a) {
  const weeks = fillWeeks(a),
    average = mean(weeks.map((w) => w.sets));
  const groups = a.muscles.map((m) => ({
    name: m.name,
    sets: m.sets,
    volume: m.volume,
    days: m.days,
    weekly: m.sets / Math.max(1, a.span / 7),
  }));
  return `<div class="grid metrics">${metric('Tonnage', fmt(a.volume / 1000), 't', 'Somme charge effective × répétitions', true)}${metric('Séries / semaine', fmt(average), '', 'Moyenne des semaines civiles affichées')}${metric('Répétitions totales', fmt(a.reps), 'reps', 'Toutes les séries valides sélectionnées')}${metric('Charge effective moyenne', fmt(a.reps ? a.volume / a.reps : null), 'kg / rep', 'Partielle si poids du corps manquant')}</div>
  <div class="grid cols-equal">${card('Le volume au fil du temps', 'Tonnage hebdomadaire, incluant le poids du corps lorsqu’il est renseigné.', lineChart(weeklyPoints(a), { unit: 'kg', zero: true }))}${card('Combien de séries ?', 'Volume de pratique hebdomadaire, sans qualification de « séries efficaces ».', lineChart(weeklyPoints(a, 'sets'), { unit: 'séries', color: colors[1], zero: true }))}</div>
  <div class="grid cols-equal">${card('L’équilibre entre les groupes', 'Nombre de séries attribuées à chaque catégorie Track.', bars(a.muscles))}${card('Les plages de répétitions', 'Répartition des séries. La proximité de l’échec n’est pas enregistrée.', bars(a.repZones))}</div>
  ${card('Répartition détaillée', 'Le tonnage ne permet pas de comparer directement des exercices ou des machines différents.', `<div class="table-wrap"><table><thead><tr><th>GROUPE</th><th>SÉRIES</th><th>PART</th><th>SÉRIES / 7 JOURS</th><th>JOURS ACTIFS</th><th>TONNAGE</th></tr></thead><tbody>${groups.map((g) => `<tr><td>${esc(g.name)}</td><td>${g.sets}</td><td>${fmt(a.sets ? (g.sets / a.sets) * 100 : 0)} %</td><td>${fmt(g.weekly)}</td><td>${g.days}</td><td>${fmt(g.volume / 1000)} t</td></tr>`).join('')}</tbody></table></div>`)}
  <div class="info-box">${a.unknownVolume ? `${a.unknownVolume} série(s) au poids du corps sans mesure historique sont exclues du tonnage. ` : ''}Une variation de tonnage peut venir d’un changement de choix d’exercices, de répétitions, de charge ou de saisie. Elle ne mesure pas directement une prise de muscle.</div>`;
}
function activityView(a) {
  const body = a.bodyDays,
    first = body[0]?.value,
    last = body.at(-1)?.value,
    corr = a.activityCorrelation;
  const steps = mean(a.activity.map((d) => d.steps)),
    cal = mean(a.activity.filter((d) => d.caloriesKcal !== null).map((d) => d.caloriesKcal));
  return `<div class="grid metrics">${metric('Dernier poids historique', fmt(last), 'kg', body.length ? date(body.at(-1).day) : 'Aucun poids enregistré dans les séries', true)}${metric('Évolution sur la période', first && last ? fmt(last - first) : '—', 'kg', `${body.length} jours de mesure · médiane par jour`)}${metric('Pas moyens', fmt(steps), 'pas / jour', `${a.activity.length} jours renseignés`)}${metric('Calories disponibles', fmt(cal), 'kcal / jour', 'Moyenne des valeurs positives fournies par Track')}</div>
  ${card(
    'Le poids du corps dans le temps',
    'Médiane des poids enregistrés dans les séries de chaque jour. Aucun remplissage des jours manquants.',
    lineChart(
      body.map((d) => ({ x: Date.parse(d.day + 'T12:00Z'), y: d.value })),
      { unit: 'kg', color: colors[1] },
    ),
  )}
  <div class="grid cols-equal section-spacer">${card(
    'Les pas, jour après jour',
    'Historique d’activité fourni par l’export local.',
    lineChart(
      a.activity.map((d) => ({ x: Date.parse(d.day + 'T12:00Z'), y: d.steps })),
      { unit: 'pas', zero: true },
    ),
  )}${card(
    'Calories enregistrées',
    'Le fichier ne distingue pas toujours calories actives et totales.',
    lineChart(
      a.activity
        .filter((d) => d.caloriesKcal !== null)
        .map((d) => ({ x: Date.parse(d.day + 'T12:00Z'), y: d.caloriesKcal })),
      { unit: 'kcal', color: colors[3], zero: true },
    ),
  )}</div>
  <div class="grid cols-equal">${card('Activité et entraînement', 'Corrélation de Pearson entre pas et nombre de séries, sur les jours ayant les deux mesures.', corr ? `<p class="big-number">${fmt(corr.r)} <small>r de Pearson</small></p><p class="prose">${corr.n} jours communs. Une corrélation ne démontre pas de causalité et ne permet pas d’expliquer les performances.</p>` : '<p class="prose">Il faut au moins 7 jours avec activité et entraînement, et des valeurs variables, pour calculer une corrélation.</p>')}${card('Ce qui est disponible', 'Données effectivement présentes dans la source.', `<div class="stat-line"><span>Poids actuel fourni par Track</span><strong>${fmt(state.data.currentBodyweightKg)} kg</strong></div><div class="stat-line"><span>Jours de poids historique</span><strong>${body.length}</strong></div><div class="stat-line"><span>Jours d’activité</span><strong>${a.activity.length}</strong></div><p class="mini-note">Le cloud contient les exercices, séries et objectifs. Pour les pas, calories, favoris et le poids actuel, importe un fichier Track. Le poids actuel n’est jamais appliqué aux séries passées.</p>`)}</div>`;
}
function compareView() {
  if (!state.compareA) state.compareA = nextKey(state.to, -state.compareLength * 2 + 1);
  if (!state.compareB) state.compareB = nextKey(state.to, -state.compareLength + 1);
  const length = state.compareLength,
    endA = nextKey(state.compareA, length - 1),
    endB = nextKey(state.compareB, length - 1);
  const a = analyze(state.data, options({ from: midnight(state.compareA), to: midnight(nextKey(endA)) - 1 }));
  const b = analyze(state.data, options({ from: midnight(state.compareB), to: midnight(nextKey(endB)) - 1 }));
  const rows = [
    ['Jours actifs', a.trainingDays, b.trainingDays, 'jours'],
    ['Séances estimées', a.sessions.length, b.sessions.length, ''],
    ['Séries', a.sets, b.sets, ''],
    ['Tonnage', a.volume / 1000, b.volume / 1000, 't'],
    ['Répétitions', a.reps, b.reps, ''],
    ['Nouveaux records estimés', a.prs.length, b.prs.length, ''],
  ];
  const overlap = state.compareA <= endB && state.compareB <= endA;
  return `<div class="card"><div class="compare-selectors"><label>A commence le <input type="date" id="compare-a" value="${state.compareA}"></label><label>B commence le <input type="date" id="compare-b" value="${state.compareB}"></label><label>Durée <select id="compare-length">${[7, 14, 28, 56, 84].map((n) => `<option value="${n}" ${n === length ? 'selected' : ''}>${n} jours</option>`).join('')}</select></label></div><p class="card-subtitle">A : ${date(state.compareA, true)} → ${date(endA, true)} · B : ${date(state.compareB, true)} → ${date(endB, true)}${overlap ? ' · Attention : ces périodes se chevauchent.' : ''}</p><div class="compare-grid"><div class="compare-label">INDICATEUR</div><div class="compare-label">PÉRIODE A</div><div class="compare-label">PÉRIODE B</div><div class="compare-label">ÉVOLUTION B / A</div>${rows.map(([name, x, y, u]) => `<div>${name}</div><div>${fmt(x)} ${u}</div><div>${fmt(y)} ${u}</div><div>${delta(pct(y, x))}</div>`).join('')}</div></div>
  <div class="section-spacer">${card(
    'Même exercice, deux périodes',
    'Meilleur 1RM estimé dans chaque période. Une hausse ne prouve pas à elle seule une adaptation.',
    `<div class="table-wrap"><table><thead><tr><th>EXERCICE</th><th>SÉRIES A / B</th><th>1RM A</th><th>1RM B</th><th>ÉVOLUTION</th></tr></thead><tbody>${a.exercises
      .map((e) => {
        const eb = b.exercises.find((x) => x.id === e.id);
        return e.sets || eb.sets
          ? `<tr><td>${esc(e.name)}</td><td>${e.sets} / ${eb.sets}</td><td>${fmt(e.best)} kg</td><td>${fmt(eb.best)} kg</td><td>${delta(e.best !== null && eb.best !== null ? pct(eb.best, e.best) : null)}</td></tr>`
          : '';
      })
      .join('')}</tbody></table></div>`,
  )}</div><p class="mini-note">Les filtres de groupe restent actifs. La durée est identique pour les deux périodes ; aucun changement n’est calculé lorsque la référence vaut zéro.</p>`;
}
function goalsView() {
  const data = state.data,
    goals = data.goals.map((g) => goalProgress(g, data));
  return `<div class="info-box">Les objectifs sont évalués sur l’historique complet importé, indépendamment du filtre de dates. La progression compare les charges réellement effectuées au nombre de répétitions demandé ; elle n’utilise pas une conversion de 1RM.</div>${goals.length ? goals.map((g) => `<section class="card goal-card"><div class="goal-heading"><div><h3>${esc(g.goal.name)}</h3><p>${esc(g.exercise?.name || 'Aucun exercice associé')} · ${esc(g.label)}</p></div><span class="pill ${g.achieved ? 'green' : ''}">${g.achieved ? 'Cible observée' : g.goal.isCompleted ? 'Marqué terminé dans Track' : 'En progression'}</span></div>${g.progress === null ? '' : `<div class="bar-track progress"><div class="bar-fill" style="width:${g.progress}%"></div></div><p class="mini-note">${fmt(g.progress)} % de la charge cible${g.exercise?.isBodyweight ? ' · charge ajoutée uniquement' : ''}. ${g.goal.isCompleted && !g.achieved ? 'Track indique un objectif terminé ; aucune série importée ne vérifie actuellement la cible.' : ''}</p>`}</section>`).join('') : card('Aucun objectif dans cette source', 'Ajoute un objectif dans Track puis actualise la source.', '')}`;
}
function journalView(a) {
  const em = new Map(state.data.exercises.map((e) => [e.id, e])),
    q = state.recordQuery.toLocaleLowerCase();
  const rows = a.records.filter(
    (r) =>
      (!q || `${em.get(r.exerciseId).name} ${r.note}`.toLocaleLowerCase().includes(q)) &&
      (!state.onlyFavorites || state.data.favoriteRecordIds.includes(r.id)),
  );
  const [key, dir] = state.recordSort.split('-');
  rows.sort((a, b) => (a[key] - b[key]) * (dir === 'desc' ? -1 : 1));
  const pageSize = 40,
    total = Math.max(1, Math.ceil(rows.length / pageSize));
  state.recordPage = Math.min(state.recordPage, total - 1);
  return `<div class="card"><div class="toolbar"><input id="record-search" type="search" placeholder="Rechercher un exercice ou une note…" value="${esc(state.recordQuery)}" aria-label="Rechercher dans les séries"><select id="record-sort" aria-label="Trier les séries">${[
    ['date-desc', 'Plus récentes'],
    ['date-asc', 'Plus anciennes'],
    ['weight-desc', 'Charge décroissante'],
    ['reps-desc', 'Répétitions décroissantes'],
  ]
    .map(([v, l]) => `<option value="${v}" ${v === state.recordSort ? 'selected' : ''}>${l}</option>`)
    .join(
      '',
    )}</select><label><input type="checkbox" id="favorites" ${state.onlyFavorites ? 'checked' : ''}> Favoris</label></div>${recordTable(rows.slice(state.recordPage * pageSize, (state.recordPage + 1) * pageSize))}<div class="pagination"><span>${fmt(rows.length)} séries · page ${state.recordPage + 1} / ${total}</span><div><button class="button subtle" data-record-page="-1" ${state.recordPage === 0 ? 'disabled' : ''}>← Précédent</button><button class="button subtle" data-record-page="1" ${state.recordPage === total - 1 ? 'disabled' : ''}>Suivant →</button></div></div></div>`;
}
function scatter(points, xlabel, ylabel) {
  if (points.length < 2)
    return '<div class="chart-empty">Au moins deux jours avec les deux mesures sont nécessaires.</div>';
  const w = 720,
    h = 265,
    l = 52,
    r = 18,
    t = 18,
    b = 42;
  let xmin = Math.min(...points.map((p) => p.x)),
    xmax = Math.max(...points.map((p) => p.x)),
    ymin = Math.min(...points.map((p) => p.y)),
    ymax = Math.max(...points.map((p) => p.y));
  if (xmin === xmax) {
    xmin -= 1;
    xmax += 1;
  }
  if (ymin === ymax) {
    ymin -= 1;
    ymax += 1;
  }
  const x = (v) => l + ((v - xmin) / (xmax - xmin)) * (w - l - r),
    y = (v) => h - b - ((v - ymin) / (ymax - ymin)) * (h - t - b);
  return `<svg class="chart" viewBox="0 0 ${w} ${h}" role="img" aria-label="Nuage de ${points.length} points : ${esc(xlabel)} et ${esc(ylabel)}">${[
    0, 1, 2, 3,
  ]
    .map((i) => {
      const yy = ymin + ((ymax - ymin) * i) / 3,
        xx = xmin + ((xmax - xmin) * i) / 3;
      return `<line class="gridline" x1="${l}" x2="${w - r}" y1="${y(yy)}" y2="${y(yy)}"/><text x="${l - 10}" y="${y(yy) + 4}" text-anchor="end">${fmt(yy)}</text><text x="${x(xx)}" y="${h - 22}" text-anchor="middle">${fmt(xx)}</text>`;
    })
    .join(
      '',
    )}${points.map((p, i) => `<circle cx="${x(p.x)}" cy="${y(p.y)}" r="5" fill="${colors[0]}" fill-opacity="${0.25 + (0.7 * i) / points.length}"><title>${esc(date(p.day, true))} : ${fmt(p.x)} ${esc(xlabel)} ; ${fmt(p.y)} ${esc(ylabel)}</title></circle>`).join('')}<text x="${w / 2}" y="${h - 2}" text-anchor="middle">${esc(xlabel)}</text></svg>`;
}
function laboratoryView(a) {
  const e =
    a.exercises.find((e) => e.id === Number(state.labExercise)) ||
    a.exercises.find((e) => e.sets) ||
    a.exercises[0];
  if (!e) return card('Aucun exercice', 'Choisis un autre groupe.', '');
  state.labExercise = e.id;
  const factors = performanceFactors(e, a.records, dataZone());
  const config = {
    gap: ['Écart depuis le jour précédent', 'jours'],
    bodyweight: ['Poids du corps historique', 'kg'],
    previous7Sets: ['Séries de l’exercice sur les 7 jours précédents', 'séries'],
    sets: ['Séries le même jour', 'séries'],
  };
  const points = factors
    .filter((d) => d.best !== null && d[state.factor] !== null)
    .map((d) => ({ day: d.day, x: d[state.factor], y: d.best }));
  const corr = correlation(points.map((p) => [p.x, p.y])),
    retention = sessionRetention(e, a.records, state.gap),
    relative = factors.filter((d) => d.relative !== null);
  const validDayCount = factors.filter((d) => d.best !== null).length;
  return `<div class="toolbar"><label for="lab-exercise">Exercice</label><select id="lab-exercise">${a.exercises.map((x) => `<option value="${x.id}" ${x.id === e.id ? 'selected' : ''}>${esc(x.name)}</option>`).join('')}</select><label for="lab-factor">Facteur à explorer</label><select id="lab-factor">${Object.entries(
    config,
  )
    .map(([k, [n]]) => `<option value="${k}" ${k === state.factor ? 'selected' : ''}>${n}</option>`)
    .join('')}</select></div>
  <div class="grid metrics">${metric('Jours de performance', fmt(validDayCount), 'jours', 'Au moins un 1RM estimable par jour', true)}${metric('Corrélation observée', fmt(corr?.r), 'r de Pearson', corr ? `${corr.n} jours avec les deux mesures` : 'Minimum 7 paires avec variance')}${metric('Force relative récente', fmt(relative.at(-1)?.relative), '× PDC', 'Meilleur 1RM / médiane du poids du jour')}${metric('Écart première → dernière', fmt(mean(retention.map((r) => r.change))), '%', `${retention.length} séances à répétitions identiques`)}</div>
  ${card(`${e.name} · explorer une association`, `${config[state.factor][0]} (${config[state.factor][1]}) → meilleur 1RM estimé du jour (kg)`, scatter(points, config[state.factor][1], 'kg') + '<p class="mini-note">Chaque point est un jour. Plus le point est clair, plus il est récent. Une tendance commune dans le temps peut créer une corrélation sans lien causal.</p>', '<span class="pill">EXPLORATOIRE</span>')}
  <div class="grid cols-equal section-spacer">${card(
    'Force relative au poids du corps',
    'Meilleur 1RM estimé quotidien / médiane des masses historiques du jour.',
    lineChart(
      relative.map((d) => ({ x: d.date, y: d.relative })),
      { unit: '× PDC', color: colors[1] },
    ),
  )}${card(
    'Première et dernière série d’une séance',
    'Comparaison de charge effective à nombre de répétitions identique.',
    lineChart(
      retention.map((d) => ({ x: d.date, y: d.change })),
      { unit: '%', color: colors[3] },
    ) +
      '<p class="mini-note">Cette variation n’est pas un score de fatigue : échauffement, séries dégressives, ordre et intention peuvent l’expliquer. Regroupement identique au seuil choisi dans Séances.</p>',
  )}</div>
  <div class="grid cols-equal">${card('Repères de charge théoriques', 'Charges calculées en inversant Epley à partir du meilleur 1RM observé.', e.best ? `<div class="table-wrap"><table><thead><tr><th>RÉPÉTITIONS</th><th>CHARGE EFFECTIVE ESTIMÉE</th></tr></thead><tbody>${[1, 3, 5, 6, 8, 10, 12].map((reps) => `<tr><td>${reps}</td><td>${fmt(reps === 1 ? e.best : e.best / (1 + reps / 30))} kg</td></tr>`).join('')}</tbody></table></div><p class="mini-note">Modèle mathématique, sans prise en compte du RIR, de la technique ou du jour de forme. Pour le poids du corps, ces valeurs représentent la charge totale, pas uniquement le lest.</p>` : '<p class="prose">Aucun 1RM estimable sur cette période.</p>')}${card('Lire ces résultats', 'Les associations décrivent ton historique ; elles n’établissent pas une cause.', `<p class="prose">L’écart entre jours concerne cet exercice, pas le repos global. Le volume précédent ne compte que cet exercice et les jours présents dans la période choisie ; ses premiers jours peuvent être incomplets.</p><p class="prose">Les associations ne contrôlent pas la progression au fil des mois, les différences de répétitions, le sommeil ou l’alimentation. Elles ne permettent pas d’identifier une durée de récupération optimale.</p>`)}</div>`;
}
function methodsView(a) {
  const sections = [
    [
      'Une série ≠ une séance',
      `Chaque entrée records est une série. Les séances sont des regroupements estimés : une pause de plus de ${state.gap} minutes sépare deux séances. La fenêtre de saisie n’est pas la durée réelle de l’entraînement. Les filtres sont appliqués avant le regroupement.`,
    ],
    [
      '1RM estimé, formule d’Epley',
      'Pour 2 à 12 répétitions : charge × (1 + répétitions / 30). Pour une répétition : charge réelle. Au-delà de 12 répétitions, aucun 1RM n’est calculé. Il ne s’agit pas d’un maximum testé.',
    ],
    [
      'Poids du corps & assistance',
      'Charge effective = poids historique du corps + charge ajoutée, avec un minimum de zéro. Les charges négatives représentent une assistance. Sans poids historique, 1RM et tonnage sont exclus ; les séries et répétitions restent comptées.',
    ],
    [
      'Tendance et records',
      'La tendance est une régression linéaire des meilleurs 1RM de chaque jour. R² décrit la qualité d’ajustement, sans garantir le futur. L’évolution récente compare 3 jours d’entraînement aux 3 précédents. Le premier repère n’est pas compté comme nouveau record.',
    ],
    [
      'Volume et catégories',
      'Tonnage = somme de la charge effective × répétitions. Les catégories proviennent de Track ; aucun muscle secondaire n’est inféré. Les séries ne sont pas qualifiées d’efficaces : RIR, RPE, amplitude et technique ne sont pas enregistrés.',
    ],
    [
      'Dates et données absentes',
      `Les journées et semaines sont calculées dans ${dataZone()}. Les semaines commencent le lundi. Les jours sans saisie ne sont pas remplis, sauf les semaines intermédiaires sans séries, affichées à zéro. Les semaines de bord peuvent être partielles.`,
    ],
    [
      'Activité et corrélation',
      'Le poids quotidien est la médiane des poids des séries de la journée. Les calories nulles ou égales à zéro ne sont pas interprétées comme une mesure. La corrélation exige au moins 7 jours communs ; aucune causalité n’est déduite.',
    ],
    [
      'Confidentialité et sauvegarde',
      'Les analyses s’exécutent sur ce PC. Une copie locale est conservée pour la réouverture hors ligne. Les jetons Google sont chiffrés avec le stockage Windows lorsqu’il est disponible. Le cloud est lu via les droits de ton compte ; aucune donnée d’entraînement n’est écrite dans Firebase.',
    ],
  ];
  return `<div class="grid metrics">${metric('Historique valide', fmt(state.data.records.length), 'séries', 'Source complète, avant filtres', true)}${metric('Exercices', fmt(state.data.exercises.length), '', 'Catalogue de la source')}${metric('Séries exclues', fmt(state.data.rejected), '', 'Données invalides ou orphelines')}${metric('Séries annotées', fmt(a.quality.notes), '', 'Sur la période sélectionnée')}</div><div class="grid method-grid">${sections.map(([h, p]) => `<section class="card"><h3>${h}</h3><p>${esc(p)}</p></section>`).join('')}</div><div class="info-box">Source : ${esc(sourceName())}. Export / sauvegarde : ${state.data.exportedAt ? esc(new Date(state.data.exportedAt).toLocaleString(LOCALE)) : 'date non renseignée'}.${state.data.warnings.length ? ' ' + state.data.warnings.map(esc).join(' ') : ''}</div>`;
}
function dataZone() {
  return state.data?.timezone || systemTimeZone();
}
function sourceName() {
  return state.payload?.source === 'demo'
    ? 'Démonstration · données fictives'
    : state.payload?.source === 'cloud'
      ? `Cloud · ${state.payload.email || 'compte Google'}`
      : state.payload?.filename || 'Fichier Track';
}
function welcome() {
  return `<section class="card empty"><div class="welcome-graphic">↗</div><div class="eyebrow" style="margin-top:30px">TON HISTORIQUE A PLUS À RACONTER</div><h2>Fais parler tes entraînements.</h2><p>Retrouve tes données Track sur ton PC. Explore tes performances, compare tes périodes et prends du recul sur ta progression.</p><div class="empty-actions"><button class="button primary" data-action="connect">Connecter mon compte Google</button><button class="button" data-action="import">Ouvrir un export Track</button></div><button class="text-button" data-action="demo">Découvrir avec une démonstration →</button></section><div class="grid insights-grid section-spacer">${[
    ['01', 'Chaque mouvement', 'Courbes de force, records par répétition et historique détaillé.'],
    ['02', 'Une vue d’ensemble', 'Volume, régularité et répartition de ton entraînement.'],
    ['03', 'De vrais repères', 'Compare les périodes avec des calculs expliqués et vérifiables.'],
  ]
    .map(
      ([n, t, p]) =>
        `<div class="insight"><div class="insight-kind">${n} / ANALYSE</div><h3>${t}</h3><p>${p}</p></div>`,
    )
    .join('')}</div>`;
}
function render() {
  $$('#nav button').forEach((b) => b.classList.toggle('active', b.dataset.page === state.page));
  const [title, description] = pages[state.page];
  $('#page-title').innerHTML = title + '<span>.</span>';
  $('#page-description').textContent = description;
  $('#page-crumb').textContent = title;
  $('#filterbar').hidden = !state.data || ['goals', 'methods', 'compare'].includes(state.page);
  $('#export-button').disabled = !state.data;
  $('#source-status').textContent = state.data ? sourceName() : 'Aucune source';
  $('#source-label').textContent = state.data ? sourceName() : 'Connecter mes données';
  $('#footer-meta').textContent = state.data
    ? `${dataZone()} · ${state.from} — ${state.to}`
    : 'LOCAL · PRIVÉ · PERSONNEL';
  const notices = [];
  if (state.payload?.source === 'demo')
    notices.push(
      'DÉMONSTRATION · Ces données sont fictives. Importe tes données Track pour afficher ta progression réelle.',
    );
  if (state.payload?.source === 'cloud')
    notices.push(
      `Sauvegarde cloud du ${state.payload.lastSync ? new Date(state.payload.lastSync).toLocaleString(LOCALE) : 'jour non renseigné'}. Synchronise d’abord sur le téléphone pour lire ses dernières séries.`,
    );
  if (state.data && state.data.timezoneSource === 'system' && state.payload?.source !== 'demo')
    notices.push(
      `Fuseau horaire non précisé par la sauvegarde : celui de ce PC (${esc(dataZone())}) sert à rattacher les séries aux jours.`,
    );
  if (state.payload?.alternative)
    notices.push(
      `Deux historiques cloud différents existent. Source affichée : ${state.alternative ? 'collections historiques' : 'sauvegarde active'}.<button class="button subtle" data-action="alternative">Voir ${state.alternative ? 'la sauvegarde active' : 'l’autre historique'}</button>`,
    );
  if (state.data?.warnings.length) notices.push(state.data.warnings.map(esc).join(' '));
  $('#notice').innerHTML = notices.join('<br>');
  $('#notice').hidden = !notices.length;
  if (!state.data) {
    $('#content').innerHTML = welcome();
    return;
  }
  const a = current();
  const views = {
    overview: overview,
    exercises: exercisesView,
    sessions: sessionsView,
    volume: volumeView,
    activity: activityView,
    compare: compareView,
    goals: goalsView,
    records: journalView,
    methods: methodsView,
    lab: laboratoryView,
  };
  $('#content').innerHTML = views[state.page](a);
  updateBusy();
}
async function importFile() {
  await task(async () => {
    const payload = await api.importFile();
    if (payload) {
      accept(payload);
      $('#source-dialog').close();
      toast('Historique Track importé. Les analyses sont prêtes.');
    }
  });
}
async function sync() {
  await task(async () => {
    const payload = await api.sync();
    accept(payload);
    $('#source-dialog').close();
    toast('Dernière sauvegarde Track chargée.');
  });
}
function demo() {
  accept({ data: demoData(), source: 'demo' });
  $('#source-dialog').close();
}
$('#source-button').onclick = sourceDialog;
$('#import-button').onclick = importFile;
$('#dialog-import').onclick = importFile;
$('#demo').onclick = demo;
$('#refresh').onclick = sync;
$('#google-login').onclick = () =>
  task(async () => {
    $('#cancel-login').hidden = false;
    try {
      state.account = await api.login();
      renderAccount();
      const payload = await api.sync();
      accept(payload);
      $('#source-dialog').close();
      toast('Compte connecté et sauvegarde Track chargée.');
    } finally {
      $('#cancel-login').hidden = true;
      renderAccount();
    }
  });
$('#cancel-login').onclick = () => api.cancelLogin();
$('#forget').onclick = () =>
  task(async () => {
    await api.forget();
    state.data = null;
    state.payload = null;
    render();
    renderAccount();
    toast('Copie locale effacée.');
  });
$('#export-button').onclick = () => $('#export-dialog').showModal();
$$('.close-dialog').forEach((b) => (b.onclick = () => b.closest('dialog').close()));
document.addEventListener('click', (event) => {
  const page = event.target.closest('[data-page]');
  if (page) {
    state.page = page.dataset.page;
    render();
    window.scrollTo(0, 0);
  }
  const ex = event.target.closest('[data-exercise]');
  if (ex) {
    state.exercise = Number(ex.dataset.exercise);
    state.page = 'exercises';
    state.query = '';
    render();
    window.scrollTo(0, 0);
  }
  const action = event.target.closest('[data-action]')?.dataset.action;
  if (action === 'connect') sourceDialog();
  if (action === 'import') importFile();
  if (action === 'demo') demo();
  if (action === 'alternative') {
    state.alternative = !state.alternative;
    state.data = normalize(state.alternative ? state.payload.alternative : state.payload.data);
    state.exercise = null;
    populateCategories();
    render();
  }
  if (event.target.closest('#account-sync')) sync();
  if (event.target.closest('#account-logout'))
    task(async () => {
      await api.logout();
      state.account = null;
      if (state.payload?.source === 'cloud') {
        state.data = null;
        state.payload = null;
      }
      renderAccount();
      render();
    });
  const pg = event.target.closest('[data-record-page]');
  if (pg) {
    state.recordPage += Number(pg.dataset.recordPage);
    render();
  }
  const period = event.target.closest('[data-days]');
  if (period) {
    state.period = period.dataset.days;
    state.recordPage = 0;
    setDates();
    render();
  }
  const exp = event.target.closest('[data-export]');
  if (exp) exportData(exp.dataset.export);
});
function validDate(s) {
  return /^\d{4}-\d{2}-\d{2}$/.test(s) && Number.isFinite(Date.parse(s));
}
$('#category').onchange = (e) => {
  state.category = e.target.value;
  state.exercise = null;
  state.recordPage = 0;
  render();
};
for (const id of ['from', 'to'])
  $('#' + id).onchange = (e) => {
    if (!validDate(e.target.value)) {
      setDates();
      return;
    }
    const value = e.target.value;
    if ((id === 'from' && value > state.to) || (id === 'to' && value < state.from)) {
      toast('La date de début doit précéder la date de fin.', true);
      setDates();
      return;
    }
    state[id] = value;
    state.period = 'custom';
    state.recordPage = 0;
    setDates();
    render();
  };
document.addEventListener('change', (e) => {
  const id = e.target.id,
    v = e.target.value;
  if (id === 'exercise-select') state.exercise = Number(v);
  else if (id === 'exercise-metric') state.metric = v;
  else if (id === 'lab-exercise') state.labExercise = Number(v);
  else if (id === 'lab-factor') state.factor = v;
  else if (id === 'session-gap') state.gap = Number(v);
  else if (id === 'record-sort') state.recordSort = v;
  else if (id === 'favorites') {
    state.onlyFavorites = e.target.checked;
    state.recordPage = 0;
  } else if (id === 'compare-a' || id === 'compare-b') {
    if (!validDate(v)) return;
    state[id === 'compare-a' ? 'compareA' : 'compareB'] = v;
  } else if (id === 'compare-length') state.compareLength = Number(v);
  else return;
  render();
});
document.addEventListener('input', (e) => {
  if (!['exercise-search', 'record-search'].includes(e.target.id)) return;
  const id = e.target.id,
    v = e.target.value,
    pos = e.target.selectionStart;
  if (id === 'exercise-search') state.query = v;
  else {
    state.recordQuery = v;
    state.recordPage = 0;
  }
  render();
  const input = $('#' + id);
  input.focus();
  input.setSelectionRange(pos, pos);
});
function csvCell(v) {
  let s = String(v ?? '');
  if (/^[=+\-@\t\r]/.test(s)) s = "'" + s;
  return '"' + s.replaceAll('"', '""') + '"';
}
async function exportData(kind) {
  await task(async () => {
    if (!state.data) return;
    const a = current();
    let content = '';
    if (kind === 'pdf') {
      await api.pdf();
      $('#export-dialog').close();
      return;
    }
    if (kind === 'json')
      content = JSON.stringify(
        { ...state.data, records: state.data.records, desktopSource: sourceName() },
        null,
        2,
      );
    if (kind === 'csv') {
      const em = new Map(state.data.exercises.map((e) => [e.id, e]));
      content = [
        [
          'id',
          'date_iso',
          'exercice',
          'groupe',
          'charge_kg',
          'repetitions',
          'poids_corps_kg',
          'charge_effective_kg',
          '1rm_estime_kg',
          'note',
        ],
        ...a.records.map((r) => {
          const e = em.get(r.exerciseId);
          return [
            r.id,
            new Date(r.date).toISOString(),
            e.name,
            e.category,
            r.weight,
            r.reps,
            r.bodyweightKg || '',
            loadFor(e, r) ?? '',
            e1rm(e, r) ?? '',
            r.note,
          ];
        }),
      ]
        .map((row) => row.map(csvCell).join(';'))
        .join('\r\n');
    }
    if (kind === 'md')
      content = `# Analyse Track${state.payload.source === 'demo' ? ' — DÉMONSTRATION' : ''}\n\nSource : ${sourceName()}\nPériode : ${state.from} → ${state.to}\nGroupe : ${state.category || 'Tous'}\nFuseau : ${dataZone()}\n\n- Jours actifs : ${a.trainingDays}\n- Séances estimées : ${a.sessions.length} (pause > ${state.gap} minutes)\n- Séries : ${a.sets}\n- Répétitions : ${a.reps}\n- Tonnage : ${fmt(a.volume)} kg\n\n## Observations\n\n${insights(
        a,
      )
        .map((i) => `### ${i.title}\n\n${i.text}`)
        .join(
          '\n\n',
        )}\n\n## Méthodes et limites\n\n1RM : Epley, 1 à 12 répétitions uniquement. Les séances sont estimées à partir des horaires. Les séries au poids du corps sans poids historique n’entrent pas dans les calculs de charge. Le tonnage ne mesure pas la prise de muscle. Les observations sont descriptives et ne prouvent pas de causalité.\n`;
    if (await api.exportFile(kind, content)) toast('Export enregistré.');
    $('#export-dialog').close();
  });
}
window.runSmokeTest = async () => {
  const errors = [],
    report = {};
  accept({ data: demoData(), source: 'demo' });
  for (const key of Object.keys(pages)) {
    try {
      state.page = key;
      render();
      if ($('#content').textContent.length < 100) errors.push(key + ': contenu manquant');
      if ($('#content').innerHTML.includes('NaN') || $('#content').innerHTML.includes('undefined'))
        errors.push(key + ': valeur invalide');
      report[key] = { textLength: $('#content').textContent.length, charts: $$('#content svg').length };
    } catch (e) {
      errors.push(key + ': ' + e.stack);
    }
  }
  try {
    state.page = 'exercises';
    state.exercise = 3;
    render();
    $('#exercise-metric').value = 'volume';
    $('#exercise-metric').dispatchEvent(new Event('change', { bubbles: true }));
    if (state.metric !== 'volume') errors.push('Changement de métrique échoué');
    state.page = 'records';
    state.recordQuery = 'technique';
    render();
    if (!$('#content').textContent.includes('technique')) errors.push('Recherche journal échouée');
  } catch (e) {
    errors.push(e.message);
  }
  try {
    const d = normalize({
      exercises: [{ id: 1, name: '<img src=x onerror=alert(1)>', category: 'Test' }],
      records: [
        { id: 1, exerciseId: 1, date: Date.now(), weight: 20, reps: 5, note: '<script>evil()</script>' },
      ],
    });
    accept({ data: d, source: 'file' });
    state.page = 'records';
    state.recordQuery = '';
    render();
    if ($('#content img') || $('#content script')) errors.push('Échappement HTML échoué');
  } catch (e) {
    errors.push(e.message);
  }
  accept({ data: demoData(), source: 'demo' });
  state.page = 'overview';
  state.period = '84';
  setDates();
  render();
  return { errors, pages: report, sets: current().sets, timezone: dataZone(), title: document.title };
};
window.snapshotSmokePage = (page) => {
  state.page = page;
  render();
  window.scrollTo(0, 0);
  return { page, width: document.documentElement.scrollWidth, viewport: window.innerWidth };
};
window.runNativeSmokeTest = async () => {
  const errors = [],
    files = [];
  try {
    const payload = await api.importFile();
    if (!payload?.data.records.length) errors.push('Import IPC : séries manquantes');
    const restored = await api.restore();
    if (restored.snapshot?.filename !== 'fixture.json') errors.push('Persistance IPC : fichier manquant');
  } catch (e) {
    errors.push('Import/persistance : ' + e.message);
  }
  for (const kind of ['csv', 'md', 'json']) {
    try {
      await exportData(kind);
      files.push(kind);
    } catch (e) {
      errors.push('Export ' + kind + ' : ' + e.message);
    }
  }
  try {
    await api.pdf();
    files.push('pdf');
  } catch (e) {
    errors.push('Export PDF : ' + e.message);
  }
  try {
    await api.forget();
    const restored = await api.restore();
    if (restored.snapshot !== null) errors.push('Effacement de la copie locale échoué');
  } catch (e) {
    errors.push('Effacement : ' + e.message);
  }
  return { errors, exports: files };
};
setDates();
render();
if (api)
  api
    .restore()
    .then(({ snapshot, account }) => {
      state.account = account;
      if (snapshot) accept(snapshot);
      else render();
      updateBusy();
    })
    .catch((e) => toast('La copie locale n’a pas pu être relue : ' + e.message, true));
