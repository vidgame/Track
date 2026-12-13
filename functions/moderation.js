'use strict';

// Modération des textes de la fonction Amis (pseudo, noms d'exercices). Seuls ces deux
// textes circulent entre amis : ils sont nettoyés ici, côté serveur, avant d'être publiés.
// L'application applique le même algorithme (SocialModeration.kt) à l'affichage ;
// les deux implémentations partagent test/moderation-vectors.json.

const blocklist = require('./moderation/blocklist.json');

const CENSOR = '@';
const TOKEN = /[\p{L}\p{M}\p{N}@$]+/gu;
const LEET = { 0: 'o', 1: 'i', 3: 'e', 4: 'a', 5: 's', 7: 't', '@': 'a', $: 's' };

function normalizeToken(token) {
  return token
    .toLowerCase()
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .replace(/[013457@$]/g, (c) => LEET[c]);
}

// « fuuuuck » → « fuck » et « fuuck » : seules les répétitions de 3 lettres ou plus sont réduites.
function variants(normalized) {
  return [...new Set([
    normalized,
    normalized.replace(/(.)\1{2,}/gu, '$1'),
    normalized.replace(/(.)\1{2,}/gu, '$1$1'),
  ])];
}

function tokenize(text) {
  return [...text.matchAll(TOKEN)].map((m) => ({ start: m.index, end: m.index + m[0].length, norm: normalizeToken(m[0]) }));
}

function compile(list) {
  const single = new Set();
  const phrases = [];
  for (const term of list.terms) {
    const parts = tokenize(term).map((t) => t.norm);
    if (parts.length === 1) single.add(parts[0]);
    else if (parts.length > 1) phrases.push(parts);
  }
  return { single, phrases, roots: list.roots.map(normalizeToken) };
}

const compiled = compile(blocklist);

function isBad(norm, rules) {
  return variants(norm).some((v) => rules.single.has(v) || rules.roots.some((r) => v.includes(r)));
}

function tokenMatches(norm, expected) {
  return variants(norm).includes(expected);
}

// Limites de mot explicites : même comportement en JavaScript et en Java (SocialModeration.kt).
const B = '(?<![\\p{L}\\p{N}])';
const E = '(?![\\p{L}\\p{N}])';
const URL_PATTERN = new RegExp(`${B}(https?|www)${E}|[\\p{L}\\p{N}-]+\\s*(\\.|${B}dot${E}|${B}point${E})\\s*(com|fr|net|org|io|gg|ly|xyz|app|link|tv|uk)${E}`, 'giu');
// Suite de chiffres (espaces, points, tirets admis) : masquée à partir de 7 chiffres (numéro de téléphone).
const NUMBER_RUN = /\d[\d\s.-]*\d/gu;
const MIN_HIDDEN_DIGITS = 7;

/** Remplace par des arobases les mots interdits, les liens et les numéros (7 chiffres ou plus). */
function censor(text, rules = compiled) {
  if (typeof text !== 'string' || text.length === 0) return '';
  // Indices en unités UTF-16, comme les String de Kotlin.
  const joined = text.normalize('NFC');
  const mask = new Array(joined.length).fill(false);
  const hide = (start, end) => { for (let i = start; i < end; i += 1) mask[i] = true; };

  const tokens = tokenize(joined);
  tokens.forEach((t) => { if (isBad(t.norm, rules)) hide(t.start, t.end); });

  for (let i = 0; i < tokens.length; i += 1) {
    for (const phrase of rules.phrases) {
      if (i + phrase.length > tokens.length) continue;
      if (phrase.every((p, k) => tokenMatches(tokens[i + k].norm, p))) hide(tokens[i].start, tokens[i + phrase.length - 1].end);
    }
  }

  // Lettres espacées : « f u c k ».
  for (let i = 0; i < tokens.length;) {
    let j = i;
    while (j < tokens.length && tokens[j].norm.length === 1) j += 1;
    if (j - i >= 3 && isBad(tokens.slice(i, j).map((t) => t.norm).join(''), rules)) hide(tokens[i].start, tokens[j - 1].end);
    i = Math.max(j, i + 1);
  }

  for (const m of joined.matchAll(URL_PATTERN)) hide(m.index, m.index + m[0].length);
  for (const m of joined.matchAll(NUMBER_RUN)) {
    if (m[0].replace(/\D/gu, '').length >= MIN_HIDDEN_DIGITS) hide(m.index, m.index + m[0].length);
  }

  let out = '';
  for (let i = 0; i < joined.length; i += 1) {
    out += mask[i] && !/\s/u.test(joined[i]) ? CENSOR : joined[i];
  }
  return out;
}

// Caractères admis dans un nom publié : lettres, chiffres, espace et ponctuation simple.
const DISALLOWED = /[^\p{L}\p{M}\p{N} \-'.,()/+&]/gu;

/** Nettoie un texte reçu d'un client (caractères, espaces, longueur) puis le censure. */
function cleanName(value, maxLength) {
  if (typeof value !== 'string') return '';
  const plain = [...value.normalize('NFC').replace(DISALLOWED, ' ').replace(/\s+/gu, ' ').trim()]
    .slice(0, maxLength).join('').trim();
  return censor(plain);
}

module.exports = { censor, cleanName, normalizeToken, compile };
