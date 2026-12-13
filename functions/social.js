'use strict';

// Fonction Amis : codes ami, demandes, liste d'amis, records partagés, signalements.
//
// Toutes les écritures passent par ces fonctions (Cloud Functions « callable ») : les
// règles Firestore interdisent aux clients d'écrire dans social, friend_codes, pr_shares
// et social_reports. Un client ne peut donc ni s'ajouter seul à la liste d'amis de
// quelqu'un, ni publier un texte qui n'a pas été modéré.
//
// Documents :
//   social/{uid}          profil privé (lu par son seul propriétaire) : code, pseudo, amis,
//                         demandes reçues et envoyées, comptes bloqués, compteurs anti-abus
//   friend_codes/{code}   code ami → uid (jamais lu par un client)
//   pr_shares/{uid}       records partagés, lisibles par les uid listés dans readers (les amis)
//   social_reports/{id}   signalements (lus par les administrateurs)
//
// Aucun texte libre n'est échangé : seuls un pseudo et des noms d'exercices, modérés
// (moderation.js), et des nombres.

const crypto = require('node:crypto');
const { cleanName } = require('./moderation');

const LIMITS = Object.freeze({
  friends: 50,
  incoming: 50,
  outgoing: 20,
  blocked: 500,
  records: 300,
  name: 40,
  pseudo: 24,
  codeTriesPerHour: 10,
  reportsPerDay: 20,
});

const CATEGORIES = ['Pecs', 'Dos', 'Bras', 'Jambes', 'Épaules', 'Abdos'];
const OTHER_CATEGORY = 'Autre';
const REASONS = ['insult', 'threat', 'inappropriate_name', 'spam', 'other'];
const CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const CODE_LENGTH = 8;
const DEFAULT_PSEUDO = 'Athlète';
const HOUR = 60 * 60 * 1000;
const DAY = 24 * HOUR;
const OLDEST_RECORD = Date.UTC(2000, 0, 1);

/** Erreur renvoyée au client : code gRPC et raison stable, traduite par l'application. */
class SocialError extends Error {
  constructor(code, reason) {
    super(reason);
    this.code = code;
    this.reason = reason;
  }
}

const paths = {
  profile: (uid) => `social/${uid}`,
  code: (code) => `friend_codes/${code}`,
  share: (uid) => `pr_shares/${uid}`,
  report: (reporter, reported) => `social_reports/${reporter}_${reported}`,
};

function newCode() {
  let code = '';
  for (let i = 0; i < CODE_LENGTH; i += 1) code += CODE_ALPHABET[crypto.randomInt(CODE_ALPHABET.length)];
  return code;
}

/** « trk-7qf4 m2xa » → « 7QF4M2XA » ; null si ce n'est pas un code valide. */
function parseCode(value) {
  if (typeof value !== 'string' || value.length > 40) return null;
  let code = value.toUpperCase().replace(/[^A-Z0-9]/g, '');
  if (code.length === CODE_LENGTH + 3 && code.startsWith('TRK')) code = code.slice(3);
  if (code.length !== CODE_LENGTH || [...code].some((c) => !CODE_ALPHABET.includes(c))) return null;
  return code;
}

function cleanPseudo(value) {
  return cleanName(value, LIMITS.pseudo) || DEFAULT_PSEUDO;
}

function requireUid(value) {
  if (typeof value !== 'string' || value.length === 0 || value.length > 128 || value.includes('/')) {
    throw new SocialError('invalid-argument', 'invalid-user');
  }
  return value;
}

function emptyProfile(code, pseudo, now) {
  return {
    code, pseudo, sharing: false, friends: {}, incoming: {}, outgoing: {}, blocked: [],
    codeTries: { window: 0, count: 0 }, reports: { window: 0, count: 0 }, createdAt: now,
  };
}

function withDefaults(data) {
  return {
    ...data,
    friends: { ...(data.friends || {}) },
    incoming: { ...(data.incoming || {}) },
    outgoing: { ...(data.outgoing || {}) },
    blocked: [...(data.blocked || [])],
    codeTries: { window: 0, count: 0, ...(data.codeTries || {}) },
    reports: { window: 0, count: 0, ...(data.reports || {}) },
  };
}

/**
 * Transaction en deux temps : toutes les lectures, puis toutes les écritures (exigence
 * de Firestore). `work` lit avec tx.get et renvoie la liste d'écritures et un résultat.
 * Une erreur « après écriture » (rejected) est levée une fois la transaction validée :
 * le compteur d'essais d'un mauvais code est ainsi enregistré.
 */
async function transact(db, work) {
  const outcome = await db.runTransaction(async (tx) => {
    const read = async (path) => {
      const snap = await tx.get(db.doc(path));
      return snap.exists ? snap.data() : null;
    };
    const result = await work(read);
    for (const [path, data] of result.writes || []) {
      if (data === null) tx.delete(db.doc(path));
      else tx.set(db.doc(path), data);
    }
    return result;
  });
  if (outcome.rejected) throw outcome.rejected;
  return outcome.value;
}

async function readProfile(read, uid) {
  const data = await read(paths.profile(uid));
  if (!data) throw new SocialError('failed-precondition', 'no-profile');
  return withDefaults(data);
}

function relationWith(profile, other) {
  return Boolean(profile.friends[other] || profile.incoming[other] || profile.outgoing[other]);
}

function forget(profile, other) {
  delete profile.friends[other];
  delete profile.incoming[other];
  delete profile.outgoing[other];
}

/** Les lecteurs des records partagés sont toujours exactement les amis. */
function shareWrite(uid, profile, share) {
  if (!share) return [];
  return [[paths.share(uid), { ...share, readers: Object.keys(profile.friends) }]];
}

// --- Profil -------------------------------------------------------------------------

/** Crée le profil social (et son code ami) s'il n'existe pas ; met à jour le pseudo. */
async function setup(db, uid, data, now) {
  const pseudo = cleanPseudo(data?.pseudo);
  return transact(db, async (read) => {
    const existing = await read(paths.profile(uid));
    if (existing) {
      const profile = withDefaults(existing);
      if (profile.pseudo === pseudo) return { value: { code: profile.code, pseudo } };
      profile.pseudo = pseudo;
      const writes = [[paths.profile(uid), profile]];
      // Le pseudo est recopié chez les amis et dans les demandes, pour leur liste.
      const others = Object.keys(profile.friends).concat(Object.keys(profile.incoming), Object.keys(profile.outgoing));
      for (const other of [...new Set(others)]) {
        const theirs = await read(paths.profile(other));
        if (!theirs) continue;
        const them = withDefaults(theirs);
        for (const key of ['friends', 'incoming', 'outgoing']) {
          if (them[key][uid]) them[key][uid] = { ...them[key][uid], pseudo };
        }
        writes.push([paths.profile(other), them]);
      }
      const share = await read(paths.share(uid));
      if (share) writes.push([paths.share(uid), { ...share, pseudo }]);
      return { value: { code: profile.code, pseudo }, writes };
    }
    let code = null;
    for (let i = 0; i < 5 && !code; i += 1) {
      const candidate = newCode();
      if (!(await read(paths.code(candidate)))) code = candidate;
    }
    if (!code) throw new SocialError('unavailable', 'try-again');
    return {
      value: { code, pseudo },
      writes: [[paths.profile(uid), emptyProfile(code, pseudo, now)], [paths.code(code), { uid, createdAt: now }]],
    };
  });
}

/** Nouveau code ami : l'ancien ne fonctionne plus. */
async function regenerateCode(db, uid, data, now) {
  return transact(db, async (read) => {
    const profile = await readProfile(read, uid);
    let code = null;
    for (let i = 0; i < 5 && !code; i += 1) {
      const candidate = newCode();
      if (!(await read(paths.code(candidate)))) code = candidate;
    }
    if (!code) throw new SocialError('unavailable', 'try-again');
    const old = profile.code;
    profile.code = code;
    return {
      value: { code },
      writes: [
        ...(old ? [[paths.code(old), null]] : []),
        [paths.code(code), { uid, createdAt: now }],
        [paths.profile(uid), profile],
      ],
    };
  });
}

// --- Demandes et amis ----------------------------------------------------------------

function befriend(uid, me, other, them, now) {
  forget(me, other);
  forget(them, uid);
  me.friends[other] = { pseudo: them.pseudo, since: now };
  them.friends[uid] = { pseudo: me.pseudo, since: now };
}

async function sendRequest(db, uid, data, now) {
  return transact(db, async (read) => {
    const me = await readProfile(read, uid);
    if (now - me.codeTries.window > HOUR) me.codeTries = { window: now, count: 0 };
    if (me.codeTries.count >= LIMITS.codeTriesPerHour) throw new SocialError('resource-exhausted', 'rate-limited');
    me.codeTries.count += 1;
    const keepTries = [[paths.profile(uid), me]];
    const reject = (code, reason) => ({ writes: keepTries, rejected: new SocialError(code, reason) });

    const code = parseCode(data?.code);
    if (!code) return reject('invalid-argument', 'invalid-code');
    const owner = await read(paths.code(code));
    if (!owner) return reject('not-found', 'invalid-code');
    const other = owner.uid;
    if (other === uid) return reject('invalid-argument', 'self');
    const theirs = await read(paths.profile(other));
    if (!theirs) return reject('not-found', 'invalid-code');
    const them = withDefaults(theirs);
    if (me.friends[other]) return reject('already-exists', 'already-friends');
    if (me.outgoing[other]) return { value: { status: 'pending' }, writes: keepTries };

    // L'autre avait déjà envoyé une demande : on devient amis directement.
    if (me.incoming[other] && !them.blocked.includes(uid)) {
      if (Object.keys(me.friends).length >= LIMITS.friends) return reject('resource-exhausted', 'friends-full');
      if (Object.keys(them.friends).length >= LIMITS.friends) return reject('resource-exhausted', 'target-full');
      const [myShare, theirShare] = [await read(paths.share(uid)), await read(paths.share(other))];
      befriend(uid, me, other, them, now);
      return {
        value: { status: 'friends' },
        writes: [[paths.profile(uid), me], [paths.profile(other), them],
          ...shareWrite(uid, me, myShare), ...shareWrite(other, them, theirShare)],
      };
    }

    if (Object.keys(me.outgoing).length >= LIMITS.outgoing) return reject('resource-exhausted', 'outgoing-full');
    if (Object.keys(me.friends).length >= LIMITS.friends) return reject('resource-exhausted', 'friends-full');
    me.blocked = me.blocked.filter((id) => id !== other);
    me.outgoing[other] = { pseudo: them.pseudo, at: now };
    const writes = [[paths.profile(uid), me]];
    // Un compte qui m'a bloqué, ou dont la boîte est pleine, ne reçoit rien ; je n'en sais rien.
    if (!them.blocked.includes(uid) && Object.keys(them.incoming).length < LIMITS.incoming) {
      them.incoming[uid] = { pseudo: me.pseudo, at: now };
      writes.push([paths.profile(other), them]);
    }
    return { value: { status: 'pending' }, writes };
  });
}

async function respond(db, uid, data, now) {
  const other = requireUid(data?.uid);
  const accept = data?.accept === true;
  return transact(db, async (read) => {
    const me = await readProfile(read, uid);
    if (!me.incoming[other]) throw new SocialError('not-found', 'no-request');
    const theirs = await read(paths.profile(other));
    if (!theirs) {
      delete me.incoming[other];
      return { value: { status: 'gone' }, writes: [[paths.profile(uid), me]] };
    }
    const them = withDefaults(theirs);
    if (!accept) {
      delete me.incoming[other];
      delete them.outgoing[uid];
      return { value: { status: 'declined' }, writes: [[paths.profile(uid), me], [paths.profile(other), them]] };
    }
    if (Object.keys(me.friends).length >= LIMITS.friends) throw new SocialError('resource-exhausted', 'friends-full');
    if (Object.keys(them.friends).length >= LIMITS.friends) throw new SocialError('resource-exhausted', 'target-full');
    const [myShare, theirShare] = [await read(paths.share(uid)), await read(paths.share(other))];
    befriend(uid, me, other, them, now);
    return {
      value: { status: 'friends' },
      writes: [[paths.profile(uid), me], [paths.profile(other), them],
        ...shareWrite(uid, me, myShare), ...shareWrite(other, them, theirShare)],
    };
  });
}

/** Retire un ami, annule une demande envoyée ou refuse une demande reçue, des deux côtés. */
async function remove(db, uid, data) {
  const other = requireUid(data?.uid);
  return transact(db, async (read) => {
    const me = await readProfile(read, uid);
    const theirs = await read(paths.profile(other));
    const [myShare, theirShare] = [await read(paths.share(uid)), await read(paths.share(other))];
    forget(me, other);
    const writes = [[paths.profile(uid), me], ...shareWrite(uid, me, myShare)];
    if (theirs) {
      const them = withDefaults(theirs);
      forget(them, uid);
      writes.push([paths.profile(other), them], ...shareWrite(other, them, theirShare));
    }
    return { value: { status: 'removed' }, writes };
  });
}

// --- Records partagés ----------------------------------------------------------------

function cleanRecord(raw, now) {
  if (!raw || typeof raw !== 'object') return null;
  const name = cleanName(raw.n, LIMITS.name);
  const weight = Number(raw.w);
  const reps = Number(raw.r);
  const date = Number(raw.d);
  if (!name || !Number.isFinite(weight) || weight < -500 || weight > 2000) return null;
  if (!Number.isInteger(reps) || reps < 1 || reps > 1000) return null;
  if (!Number.isInteger(date) || date < OLDEST_RECORD || date > now + DAY) return null;
  return {
    n: name,
    c: CATEGORIES.includes(raw.c) ? raw.c : OTHER_CATEGORY,
    b: raw.b === true,
    w: Math.round(weight * 100) / 100,
    r: reps,
    d: date,
  };
}

/** Publie (ou retire, si enabled est faux) les meilleurs records, visibles des seuls amis. */
async function publish(db, uid, data, now) {
  const enabled = data?.enabled === true;
  const raw = Array.isArray(data?.records) ? data.records.slice(0, LIMITS.records) : [];
  const records = enabled ? raw.map((r) => cleanRecord(r, now)).filter(Boolean) : [];
  return transact(db, async (read) => {
    const me = await readProfile(read, uid);
    me.sharing = enabled;
    if (!enabled) return { value: { sharing: false }, writes: [[paths.profile(uid), me], [paths.share(uid), null]] };
    return {
      value: { sharing: true, count: records.length },
      writes: [
        [paths.profile(uid), me],
        [paths.share(uid), { pseudo: me.pseudo, updatedAt: now, readers: Object.keys(me.friends), records }],
      ],
    };
  });
}

// --- Signalement ---------------------------------------------------------------------

/**
 * Signale un profil (ami ou auteur d'une demande) avec une raison choisie dans une liste.
 * Le signalement garde une copie du pseudo et des noms publiés pour la modération.
 * Avec block, la relation est rompue et le compte ne peut plus envoyer de demande
 * (jusqu'à ce qu'on lui en envoie une soi-même avec son code).
 */
async function report(db, uid, data, now) {
  const other = requireUid(data?.uid);
  if (other === uid) throw new SocialError('invalid-argument', 'self');
  if (!REASONS.includes(data?.reason)) throw new SocialError('invalid-argument', 'invalid-reason');
  const block = data?.block === true;
  return transact(db, async (read) => {
    const me = await readProfile(read, uid);
    if (!relationWith(me, other) && !me.blocked.includes(other)) throw new SocialError('not-found', 'no-relation');
    if (now - me.reports.window > DAY) me.reports = { window: now, count: 0 };
    if (me.reports.count >= LIMITS.reportsPerDay) throw new SocialError('resource-exhausted', 'rate-limited');
    me.reports.count += 1;

    const theirs = await read(paths.profile(other));
    const theirShare = await read(paths.share(other));
    const myShare = await read(paths.share(uid));
    const previous = await read(paths.report(uid, other));
    const known = me.friends[other] || me.incoming[other] || me.outgoing[other];
    const writes = [];
    if (!previous || now - previous.at >= DAY) {
      writes.push([paths.report(uid, other), {
        reporter: uid,
        reported: other,
        reason: data.reason,
        at: now,
        count: (previous?.count || 0) + 1,
        status: 'open',
        pseudo: theirShare?.pseudo || theirs?.pseudo || known?.pseudo || '',
        names: (theirShare?.records || []).map((r) => r.n).slice(0, LIMITS.records),
      }]);
    }
    if (block) {
      forget(me, other);
      me.blocked = [...me.blocked.filter((id) => id !== other), other].slice(-LIMITS.blocked);
      writes.push(...shareWrite(uid, me, myShare));
      if (theirs) {
        const them = withDefaults(theirs);
        forget(them, uid);
        writes.push([paths.profile(other), them], ...shareWrite(other, them, theirShare));
      }
    }
    writes.push([paths.profile(uid), me]);
    return { value: { reported: true, blocked: block }, writes };
  });
}

// --- Départ --------------------------------------------------------------------------

/** Efface toute trace sociale du compte (désactivation complète ou suppression du compte). */
async function leave(db, uid) {
  return transact(db, async (read) => {
    const existing = await read(paths.profile(uid));
    if (!existing) return { value: { status: 'left' }, writes: [[paths.share(uid), null]] };
    const me = withDefaults(existing);
    const others = [...new Set([...Object.keys(me.friends), ...Object.keys(me.incoming), ...Object.keys(me.outgoing)])];
    const writes = [];
    for (const other of others) {
      const theirs = await read(paths.profile(other));
      if (!theirs) continue;
      const theirShare = await read(paths.share(other));
      const them = withDefaults(theirs);
      forget(them, uid);
      writes.push([paths.profile(other), them], ...shareWrite(other, them, theirShare));
    }
    writes.push([paths.profile(uid), null], [paths.share(uid), null]);
    if (me.code) writes.push([paths.code(me.code), null]);
    return { value: { status: 'left' }, writes };
  });
}

module.exports = {
  LIMITS, CATEGORIES, REASONS, SocialError, parseCode, cleanRecord,
  setup, regenerateCode, sendRequest, respond, remove, publish, report, leave,
};
