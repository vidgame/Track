'use strict';

// Logique de la fonction Amis contre une base Firestore simulée en mémoire.
const test = require('node:test');
const assert = require('node:assert/strict');
const social = require('../social');

function fakeDb() {
  const docs = new Map();
  const clone = (value) => (value === undefined ? undefined : JSON.parse(JSON.stringify(value)));
  return {
    docs,
    get: (path) => clone(docs.get(path)),
    doc: (path) => ({ path }),
    async runTransaction(fn) {
      const writes = [];
      let wrote = false;
      const result = await fn({
        get: async (ref) => {
          assert.equal(wrote, false, 'lecture après une écriture dans la transaction');
          const data = docs.get(ref.path);
          return { exists: data !== undefined, data: () => clone(data) };
        },
        set: (ref, data) => { wrote = true; writes.push([ref.path, clone(data)]); },
        delete: (ref) => { wrote = true; writes.push([ref.path, undefined]); },
      });
      for (const [path, data] of writes) {
        if (data === undefined) docs.delete(path);
        else docs.set(path, data);
      }
      return result;
    },
  };
}

const NOW = Date.UTC(2026, 11, 13);
const reason = (r) => (error) => error instanceof social.SocialError && error.reason === r;

async function twoUsers() {
  const db = fakeDb();
  const alice = await social.setup(db, 'alice', { pseudo: 'Alice' }, NOW);
  const bob = await social.setup(db, 'bob', { pseudo: 'Bob' }, NOW);
  return { db, alice, bob };
}

async function friends() {
  const ctx = await twoUsers();
  await social.sendRequest(ctx.db, 'alice', { code: ctx.bob.code }, NOW);
  await social.respond(ctx.db, 'bob', { uid: 'alice', accept: true }, NOW);
  return ctx;
}

test('profil : code ami unique, pseudo modéré', async () => {
  const db = fakeDb();
  const a = await social.setup(db, 'alice', { pseudo: 'Connard' }, NOW);
  assert.match(a.code, /^[A-HJ-NP-Z2-9]{8}$/);
  assert.equal(a.pseudo, '@@@@@@@');
  assert.deepEqual(db.get(`friend_codes/${a.code}`), { uid: 'alice', createdAt: NOW });
  const again = await social.setup(db, 'alice', { pseudo: '' }, NOW);
  assert.equal(again.code, a.code);
  assert.equal(again.pseudo, 'Athlète');
});

test('le code se lit avec ou sans préfixe, tirets et minuscules', () => {
  assert.equal(social.parseCode('trk-7qf4-m2xa'), '7QF4M2XA');
  assert.equal(social.parseCode('7QF4M2XA'), '7QF4M2XA');
  assert.equal(social.parseCode('7QF4M2X0'), null); // 0 n'existe pas dans l'alphabet
  assert.equal(social.parseCode('court'), null);
  assert.equal(social.parseCode({}), null);
});

test('demande puis acceptation : amitié des deux côtés', async () => {
  const { db, bob } = await twoUsers();
  assert.deepEqual(await social.sendRequest(db, 'alice', { code: `TRK-${bob.code}` }, NOW), { status: 'pending' });
  assert.equal(db.get('social/bob').incoming.alice.pseudo, 'Alice');
  assert.equal(db.get('social/alice').outgoing.bob.pseudo, 'Bob');
  await social.respond(db, 'bob', { uid: 'alice', accept: true }, NOW);
  assert.deepEqual(Object.keys(db.get('social/alice').friends), ['bob']);
  assert.deepEqual(Object.keys(db.get('social/bob').friends), ['alice']);
  assert.deepEqual(db.get('social/alice').outgoing, {});
  assert.deepEqual(db.get('social/bob').incoming, {});
});

test('demandes croisées : amis directement', async () => {
  const { db, alice, bob } = await twoUsers();
  await social.sendRequest(db, 'alice', { code: bob.code }, NOW);
  assert.deepEqual(await social.sendRequest(db, 'bob', { code: alice.code }, NOW), { status: 'friends' });
  assert.ok(db.get('social/alice').friends.bob);
});

test('refus : la demande disparaît des deux côtés', async () => {
  const { db, bob } = await twoUsers();
  await social.sendRequest(db, 'alice', { code: bob.code }, NOW);
  await social.respond(db, 'bob', { uid: 'alice', accept: false }, NOW);
  assert.deepEqual(db.get('social/bob').incoming, {});
  assert.deepEqual(db.get('social/alice').outgoing, {});
});

test('on ne peut pas accepter une demande inexistante (forcer une amitié)', async () => {
  const { db } = await twoUsers();
  await assert.rejects(social.respond(db, 'bob', { uid: 'alice', accept: true }, NOW), reason('no-request'));
  assert.deepEqual(db.get('social/bob').friends, {});
});

test('mauvais code, son propre code, déjà amis', async () => {
  const { db, alice, bob } = await friends();
  await assert.rejects(social.sendRequest(db, 'alice', { code: 'AAAAAAAA' }, NOW), reason('invalid-code'));
  await assert.rejects(social.sendRequest(db, 'alice', { code: alice.code }, NOW), reason('self'));
  await assert.rejects(social.sendRequest(db, 'alice', { code: bob.code }, NOW), reason('already-friends'));
});

test('essais de codes limités à 10 par heure, compteur conservé malgré les erreurs', async () => {
  const { db, bob } = await twoUsers();
  for (let i = 0; i < 10; i += 1) {
    await assert.rejects(social.sendRequest(db, 'alice', { code: 'AAAAAAAA' }, NOW), reason('invalid-code'));
  }
  await assert.rejects(social.sendRequest(db, 'alice', { code: bob.code }, NOW), reason('rate-limited'));
  assert.deepEqual(await social.sendRequest(db, 'alice', { code: bob.code }, NOW + 61 * 60 * 1000), { status: 'pending' });
});

test('nouveau code : l\'ancien ne marche plus', async () => {
  const { db, bob } = await twoUsers();
  const { code } = await social.regenerateCode(db, 'bob', {}, NOW);
  assert.notEqual(code, bob.code);
  assert.equal(db.get(`friend_codes/${bob.code}`), undefined);
  await assert.rejects(social.sendRequest(db, 'alice', { code: bob.code }, NOW), reason('invalid-code'));
  assert.deepEqual(await social.sendRequest(db, 'alice', { code }, NOW), { status: 'pending' });
});

test('publication : nombres validés, textes modérés, pas de note ni de poids de corps', async () => {
  const { db } = await friends();
  await social.publish(db, 'alice', {
    enabled: true,
    records: [
      { n: 'Développé couché', c: 'Pecs', b: false, w: 100.123, r: 5, d: NOW - 1000, note: 'texte privé', bw: 80 },
      { n: 'Curl connard', c: 'Bras', b: false, w: 20, r: 10, d: NOW },
      { n: 'Tractions', c: 'Inventée', b: true, w: 10, r: 8, d: NOW },
      { n: 'Futur', c: 'Dos', w: 10, r: 8, d: NOW + 10 * 24 * 3600 * 1000 },
      { n: 'Reps', c: 'Dos', w: 10, r: 1.5, d: NOW },
      { n: '', c: 'Dos', w: 10, r: 2, d: NOW },
      { n: 'Infini', c: 'Dos', w: 'Infinity', r: 2, d: NOW },
    ],
  }, NOW);
  const share = db.get('pr_shares/alice');
  assert.deepEqual(share.readers, ['bob']);
  assert.equal(share.pseudo, 'Alice');
  assert.deepEqual(share.records, [
    { n: 'Développé couché', c: 'Pecs', b: false, w: 100.12, r: 5, d: NOW - 1000 },
    { n: 'Curl @@@@@@@', c: 'Bras', b: false, w: 20, r: 10, d: NOW },
    { n: 'Tractions', c: 'Autre', b: true, w: 10, r: 8, d: NOW },
  ]);
  assert.equal(db.get('social/alice').sharing, true);
});

test('publication bornée à 300 records', async () => {
  const { db } = await friends();
  const records = Array.from({ length: 400 }, (_, i) => ({ n: `Exo ${i}`, c: 'Dos', w: 10, r: 5, d: NOW }));
  assert.equal((await social.publish(db, 'alice', { enabled: true, records }, NOW)).count, 300);
});

test('désactiver le partage supprime les records publiés', async () => {
  const { db } = await friends();
  await social.publish(db, 'alice', { enabled: true, records: [{ n: 'Squat', c: 'Jambes', w: 100, r: 5, d: NOW }] }, NOW);
  await social.publish(db, 'alice', { enabled: false }, NOW);
  assert.equal(db.get('pr_shares/alice'), undefined);
  assert.equal(db.get('social/alice').sharing, false);
});

test('les lecteurs suivent la liste d\'amis (ajout et retrait)', async () => {
  const { db, bob } = await twoUsers();
  await social.publish(db, 'alice', { enabled: true, records: [] }, NOW);
  assert.deepEqual(db.get('pr_shares/alice').readers, []);
  await social.sendRequest(db, 'alice', { code: bob.code }, NOW);
  assert.deepEqual(db.get('pr_shares/alice').readers, [], 'une demande ne donne pas accès');
  await social.respond(db, 'bob', { uid: 'alice', accept: true }, NOW);
  assert.deepEqual(db.get('pr_shares/alice').readers, ['bob']);
  await social.remove(db, 'bob', { uid: 'alice' });
  assert.deepEqual(db.get('pr_shares/alice').readers, []);
  assert.deepEqual(db.get('social/alice').friends, {});
});

test('signalement : copie pour la modération, blocage, plus de nouvelle demande', async () => {
  const { db, alice } = await friends();
  await social.publish(db, 'alice', { enabled: true, records: [{ n: 'Squat', c: 'Jambes', w: 100, r: 5, d: NOW }] }, NOW);
  await assert.rejects(social.report(db, 'bob', { uid: 'alice', reason: 'texte libre' }, NOW), reason('invalid-reason'));
  await social.report(db, 'bob', { uid: 'alice', reason: 'insult', block: true }, NOW);
  const saved = db.get('social_reports/bob_alice');
  assert.equal(saved.reason, 'insult');
  assert.equal(saved.pseudo, 'Alice');
  assert.deepEqual(saved.names, ['Squat']);
  assert.deepEqual(db.get('social/bob').blocked, ['alice']);
  assert.deepEqual(db.get('social/alice').friends, {});
  assert.deepEqual(db.get('pr_shares/alice').readers, []);
  // Alice ne sait pas qu'elle est bloquée, mais Bob ne reçoit rien.
  await social.sendRequest(db, 'alice', { code: db.get('social/bob').code }, NOW);
  assert.deepEqual(db.get('social/bob').incoming, {});
  assert.ok(alice.code);
});

test('signalement : seulement un profil connu, une fois par jour', async () => {
  const { db } = await friends();
  await social.setup(db, 'carol', { pseudo: 'Carol' }, NOW);
  await assert.rejects(social.report(db, 'bob', { uid: 'carol', reason: 'spam' }, NOW), reason('no-relation'));
  await social.report(db, 'bob', { uid: 'alice', reason: 'spam' }, NOW);
  await social.report(db, 'bob', { uid: 'alice', reason: 'threat' }, NOW + 1000);
  assert.equal(db.get('social_reports/bob_alice').reason, 'spam');
  await social.report(db, 'bob', { uid: 'alice', reason: 'threat' }, NOW + 25 * 3600 * 1000);
  assert.equal(db.get('social_reports/bob_alice').count, 2);
});

test('changement de pseudo recopié chez les amis et dans les records publiés', async () => {
  const { db } = await friends();
  await social.publish(db, 'alice', { enabled: true, records: [] }, NOW);
  await social.setup(db, 'alice', { pseudo: 'Alice B' }, NOW);
  assert.equal(db.get('social/bob').friends.alice.pseudo, 'Alice B');
  assert.equal(db.get('pr_shares/alice').pseudo, 'Alice B');
});

test('départ : plus aucune trace, chez soi comme chez les amis', async () => {
  const { db, alice } = await friends();
  await social.publish(db, 'alice', { enabled: true, records: [] }, NOW);
  await social.publish(db, 'bob', { enabled: true, records: [] }, NOW);
  await social.leave(db, 'alice');
  assert.equal(db.get('social/alice'), undefined);
  assert.equal(db.get('pr_shares/alice'), undefined);
  assert.equal(db.get(`friend_codes/${alice.code}`), undefined);
  assert.deepEqual(db.get('social/bob').friends, {});
  assert.deepEqual(db.get('pr_shares/bob').readers, []);
  assert.deepEqual(await social.leave(db, 'alice'), { status: 'left' });
});

test('limite de 50 amis', async () => {
  const db = fakeDb();
  const host = await social.setup(db, 'host', { pseudo: 'Hôte' }, NOW);
  for (let i = 0; i < 50; i += 1) {
    await social.setup(db, `u${i}`, { pseudo: `U${i}` }, NOW);
    await social.sendRequest(db, `u${i}`, { code: host.code }, NOW);
    if (i < 49) await social.respond(db, 'host', { uid: `u${i}`, accept: true }, NOW);
  }
  await social.setup(db, 'extra', {}, NOW);
  // u49 attend encore ; on remplit la 50e place avec lui, puis plus rien.
  await social.respond(db, 'host', { uid: 'u49', accept: true }, NOW);
  await social.sendRequest(db, 'extra', { code: host.code }, NOW);
  await assert.rejects(social.respond(db, 'host', { uid: 'extra', accept: true }, NOW), reason('friends-full'));
});

test('sans profil : erreur claire', async () => {
  const db = fakeDb();
  await assert.rejects(social.publish(db, 'nobody', { enabled: true }, NOW), reason('no-profile'));
  await assert.rejects(social.remove(db, 'nobody', { uid: 'x' }), reason('no-profile'));
});
