// Règles de la fonction Amis (sans Cloud Functions) : chaque écriture de l'application
// est vérifiée ici. Les lots reproduisent ceux de FriendsData.kt.
import test, { before } from 'node:test';
import assert from 'node:assert/strict';

import { project, base, OWNER, token, str, int, bool, list, map, doc, read, write, remove } from './helpers.mjs';

const alice = token('alice', { email: 'alice@example.invalid' });
const bob = token('bob', { email: 'bob@example.invalid' });
const carol = token('carol', { email: 'carol@example.invalid' });
const anonymousBob = token('bob', { provider: 'anonymous' });
const claimAdmin = token('claim-admin', { email: 'admin@example.invalid', claims: { admin: true } });

const CODES = { alice: 'AAAAAAAAAA', bob: 'BBBBBBBBBB', carol: 'CCCCCCCCCC' };
const name = (path) => `projects/${project}/databases/(default)/documents/${path}`;

/** Lot d'écritures (comme WriteBatch) ; `time` : champs mis à l'heure du serveur. */
async function batch(auth, writes) {
  const response = await fetch(base.replace(/documents\/$/, 'documents:commit'), {
    method: 'POST',
    headers: { ...(auth ? { Authorization: `Bearer ${auth}` } : {}), 'Content-Type': 'application/json' },
    body: JSON.stringify({
      writes: writes.map((w) => (w.delete
        ? { delete: name(w.delete) }
        : {
          update: { name: name(w.path), fields: w.fields || {} },
          ...(w.mask ? { updateMask: { fieldPaths: w.mask } } : {}),
          updateTransforms: (w.time || []).map((fieldPath) => ({ fieldPath, setToServerValue: 'REQUEST_TIME' })),
        })),
    }),
  });
  await response.text();
  return response.status;
}

async function query(auth, field, value) {
  const response = await fetch(base.replace(/documents\/$/, 'documents:runQuery'), {
    method: 'POST',
    headers: { Authorization: `Bearer ${auth}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ structuredQuery: {
      from: [{ collectionId: 'friend_requests' }],
      where: { fieldFilter: { field: { fieldPath: field }, op: 'EQUAL', value: str(value) } },
    } }),
  });
  await response.text();
  return response.status;
}

// --- Les lots de l'application -------------------------------------------------------

const setup = (auth, uid, pseudo = uid, code = CODES[uid]) => batch(auth, [
  { path: `social/${uid}`, fields: { code: str(code), pseudo: str(pseudo) } },
  { path: `friend_codes/${code}`, fields: { uid: str(uid) } },
]);

const sendRequest = (auth, from, to, code = CODES[to], pseudo = from) => batch(auth, [
  { path: `friend_requests/${from}_${to}`, fields: { from: str(from), to: str(to), code: str(code), pseudo: str(pseudo) }, time: ['at'] },
]);

// Le destinataire (me) accepte la demande de other : deux entrées et la demande supprimée.
const accept = (auth, me, other, pseudos = {}) => batch(auth, [
  { path: `social/${me}/friends/${other}`, fields: { pseudo: str(pseudos[other] ?? other) }, time: ['since'] },
  { path: `social/${other}/friends/${me}`, fields: { pseudo: str(pseudos[me] ?? me) }, time: ['since'] },
  { delete: `friend_requests/${other}_${me}` },
]);

const unfriend = (auth, me, other) => batch(auth, [
  { delete: `social/${me}/friends/${other}` },
  { delete: `social/${other}/friends/${me}` },
]);

const share = (auth, uid, fields = {}) => batch(auth, [{
  path: `pr_shares/${uid}`,
  fields: { pseudo: str(uid), records: list([map({ n: str('Squat'), c: str('Jambes'), b: bool(false), w: int(100), r: int(5), d: int(1700000000000) })]), ...fields },
  time: ['updatedAt'],
}]);

const report = (auth, reporter, reported, extra = [], fields = {}) => batch(auth, [...extra, {
  path: `social_reports/${reporter}_${reported}`,
  fields: { reporter: str(reporter), reported: str(reported), reason: str('insult'), status: str('open'), pseudo: str(reported), names: list([str('Squat')]), ...fields },
  time: ['at'],
}]);

before(async () => {
  assert.equal(await setup(alice, 'alice'), 200);
  assert.equal(await setup(bob, 'bob'), 200);
  assert.equal(await setup(carol, 'carol'), 200);
});

// --- Profil et code -----------------------------------------------------------------

test('profil : propriétaire seulement, code et pseudo validés', async () => {
  assert.equal(await read('social/alice', alice), 200);
  assert.equal(await read('social/alice', bob), 403);
  assert.equal(await write('social/alice', bob, doc({ code: str(CODES.alice), pseudo: str('x') })), 403);
  assert.equal(await write('social/alice', alice, doc({ code: str('court'), pseudo: str('Alice') })), 403);
  assert.equal(await write('social/alice', alice, doc({ code: str(CODES.alice), pseudo: str('<script>') })), 403);
  assert.equal(await write('social/alice', alice, doc({ code: str(CODES.alice), pseudo: str('x'.repeat(25)) })), 403);
  assert.equal(await write('social/alice', alice, doc({ code: str(CODES.alice), pseudo: str('Alice'), email: str('a@b') })), 403);
  assert.equal(await write('social/alice', anonymousBob, doc({ code: str(CODES.alice), pseudo: str('x') })), 403);
});

test('code ami : lu un par un, jamais parcouru ni volé', async () => {
  assert.equal(await read(`friend_codes/${CODES.bob}`, alice), 200);
  assert.equal(await read(`friend_codes/${CODES.bob}`, anonymousBob), 403);
  assert.equal(await read(`friend_codes/${CODES.bob}`, null), 403);
  const listing = await fetch(`${base}friend_codes`, { headers: { Authorization: `Bearer ${alice}` } });
  assert.equal(listing.status, 403);
  // Un code pour quelqu'un d'autre, ou qui n'est pas le code du profil : refusé.
  assert.equal(await batch(alice, [{ path: 'friend_codes/DDDDDDDDDD', fields: { uid: str('bob') } }]), 403);
  assert.equal(await batch(alice, [{ path: 'friend_codes/DDDDDDDDDD', fields: { uid: str('alice') } }]), 403);
  assert.equal(await remove(`friend_codes/${CODES.bob}`, alice), 403);
});

// --- Demandes et amitiés --------------------------------------------------------------

test('demande : code exact du destinataire exigé', async () => {
  assert.equal(await sendRequest(alice, 'alice', 'bob', CODES.carol), 403);
  assert.equal(await sendRequest(alice, 'alice', 'bob', 'ZZZZZZZZZZ'), 403);
  assert.equal(await sendRequest(alice, 'alice', 'alice', CODES.alice), 403);
  assert.equal(await sendRequest(carol, 'alice', 'bob'), 403, 'au nom de quelqu\'un d\'autre');
  assert.equal(await sendRequest(alice, 'alice', 'bob', CODES.bob, 'Insulte <b>'), 403);
  assert.equal(await batch(alice, [{ path: 'friend_requests/alice_bob',
    fields: { from: str('alice'), to: str('bob'), code: str(CODES.bob), pseudo: str('A'), message: str('salut') }, time: ['at'] }]), 403,
    'aucun champ de texte en plus');
});

test('demande, acceptation, puis lecture des records et retrait', async () => {
  assert.equal(await share(alice, 'alice'), 200);
  assert.equal(await read('pr_shares/alice', bob), 403, 'pas encore amis');

  assert.equal(await sendRequest(alice, 'alice', 'bob'), 200);
  assert.equal(await read('friend_requests/alice_bob', bob), 200);
  assert.equal(await read('friend_requests/alice_bob', carol), 403);
  assert.equal(await query(bob, 'to', 'bob'), 200);
  assert.equal(await query(carol, 'to', 'bob'), 403);
  assert.equal(await read('pr_shares/alice', bob), 403, 'une demande ne donne pas accès');

  assert.equal(await accept(bob, 'bob', 'alice'), 200);
  assert.equal(await read('pr_shares/alice', bob), 200);
  assert.equal(await read('pr_shares/alice', carol), 403);
  assert.equal(await read('social/alice/friends/bob', alice), 200);
  assert.equal(await read('social/alice/friends/bob', bob), 403, 'liste d\'amis privée');
  assert.equal(await sendRequest(alice, 'alice', 'bob'), 403, 'déjà amis');

  // Bob met à jour son pseudo chez Alice, rien d'autre.
  assert.equal(await batch(bob, [{ path: 'social/alice/friends/bob', fields: { pseudo: str('Bobby') }, mask: ['pseudo'] }]), 200);
  assert.equal(await batch(carol, [{ path: 'social/alice/friends/bob', fields: { pseudo: str('x') }, mask: ['pseudo'] }]), 403);

  assert.equal(await unfriend(bob, 'bob', 'alice'), 200);
  assert.equal(await read('pr_shares/alice', bob), 403);
});

test('on ne peut pas forcer une amitié', async () => {
  // Sans demande d'Alice, Carol ne peut s'ajouter nulle part.
  assert.equal(await accept(carol, 'carol', 'alice'), 403);
  assert.equal(await batch(carol, [{ path: 'social/alice/friends/carol', fields: { pseudo: str('c') }, time: ['since'] }]), 403);
  assert.equal(await batch(carol, [{ path: 'social/carol/friends/alice', fields: { pseudo: str('a') }, time: ['since'] }]), 403);
  // Carol envoie une demande : elle ne peut pas l'accepter elle-même du côté d'Alice.
  assert.equal(await sendRequest(carol, 'carol', 'alice'), 200);
  assert.equal(await batch(carol, [{ path: 'social/alice/friends/carol', fields: { pseudo: str('c') }, time: ['since'] }]), 403);
  // Date imposée par le serveur.
  assert.equal(await batch(alice, [{ path: 'social/alice/friends/carol', fields: { pseudo: str('c'), since: int(1) } }]), 403);
  assert.equal(await remove('friend_requests/carol_alice', bob), 403);
  assert.equal(await remove('friend_requests/carol_alice', alice), 200, 'refus');
});

test('blocage : plus aucune demande du compte bloqué', async () => {
  assert.equal(await batch(bob, [{ path: 'social/bob/blocked/carol', time: ['at'] }]), 200);
  assert.equal(await batch(carol, [{ path: 'social/bob/blocked/alice', time: ['at'] }]), 403);
  assert.equal(await sendRequest(carol, 'carol', 'bob'), 403);
  assert.equal(await remove('social/bob/blocked/carol', bob), 200);
  assert.equal(await sendRequest(carol, 'carol', 'bob'), 200);
  assert.equal(await remove('friend_requests/carol_bob', carol), 200, 'annulation');
});

// --- Records partagés ------------------------------------------------------------------

test('records partagés : écrits par le propriétaire, bornés', async () => {
  assert.equal(await share(bob, 'alice'), 403);
  assert.equal(await share(alice, 'alice', { pseudo: str('x'.repeat(30)) }), 403);
  assert.equal(await share(alice, 'alice', { records: list(Array.from({ length: 301 }, () => int(1))) }), 403);
  assert.equal(await share(alice, 'alice', { notes: str('privé') }), 403);
  assert.equal(await batch(alice, [{ path: 'pr_shares/alice', fields: { pseudo: str('a'), records: list([]), updatedAt: int(1) } }]), 403);
  assert.equal(await remove('pr_shares/alice', bob), 403);
  const listing = await fetch(`${base}pr_shares`, { headers: { Authorization: `Bearer ${bob}` } });
  assert.equal(listing.status, 403);
});

// --- Signalements ----------------------------------------------------------------------

test('signalement : profil connu seulement, raison fermée, lu par les admins', async () => {
  assert.equal(await report(bob, 'bob', 'alice'), 403, 'aucune relation');
  assert.equal(await sendRequest(alice, 'alice', 'bob'), 200);
  assert.equal(await report(bob, 'bob', 'alice', [], { reason: str('texte libre') }), 403);
  assert.equal(await report(bob, 'bob', 'alice', [], { comment: str('texte libre') }), 403);
  assert.equal(await report(carol, 'bob', 'alice'), 403, 'au nom de quelqu\'un d\'autre');
  // Signaler et bloquer dans le même lot, comme l'application.
  assert.equal(await report(bob, 'bob', 'alice', [
    { delete: 'friend_requests/alice_bob' },
    { path: 'social/bob/blocked/alice', time: ['at'] },
  ]), 200);
  assert.equal(await report(bob, 'bob', 'alice'), 200, 'nouveau signalement du même profil');
  assert.equal(await read('social_reports/bob_alice', bob), 403);
  assert.equal(await read('social_reports/bob_alice', claimAdmin), 200);
  assert.equal(await batch(claimAdmin, [{ path: 'social_reports/bob_alice', fields: { status: str('reviewed') }, mask: ['status'] }]), 200);
  assert.equal(await batch(claimAdmin, [{ path: 'social_reports/bob_alice', fields: { reason: str('spam') }, mask: ['reason'] }]), 403);
  assert.equal(await remove('social_reports/bob_alice', claimAdmin), 403);
});

// --- Modération ----------------------------------------------------------------------

test('exclusion par un admin : plus de demande, d\'acceptation, de publication ni de lecture', async () => {
  const erin = token('erin');
  const frank = token('frank');
  assert.equal(await setup(erin, 'erin', 'Erin', 'EEEEEEEEEE'), 200);
  assert.equal(await setup(frank, 'frank', 'Frank', 'FFFFFFFFFF'), 200);
  assert.equal(await sendRequest(erin, 'erin', 'frank', 'FFFFFFFFFF'), 200);
  assert.equal(await accept(frank, 'frank', 'erin'), 200);
  assert.equal(await share(frank, 'frank'), 200);
  assert.equal(await share(erin, 'erin'), 200);
  assert.equal(await read('pr_shares/frank', erin), 200);

  const ban = (auth, fields = {}) => batch(auth, [{ path: 'social_bans/erin',
    fields: { reason: str('threat'), by: str('claim-admin'), ...fields }, time: ['at'] }]);
  assert.equal(await ban(frank, { by: str('frank') }), 403, 'seul un admin exclut');
  assert.equal(await ban(claimAdmin, { reason: str('texte libre') }), 403);
  assert.equal(await ban(claimAdmin, { by: str('quelqu-un') }), 403);
  assert.equal(await ban(claimAdmin), 200);
  assert.equal(await read('social_bans/erin', erin), 200, 'le compte voit son exclusion');
  assert.equal(await read('social_bans/erin', frank), 403);

  assert.equal(await read('pr_shares/frank', erin), 403);
  assert.equal(await share(erin, 'erin'), 403);
  assert.equal(await sendRequest(erin, 'erin', 'carol'), 403);
  assert.equal(await remove('pr_shares/erin', frank), 403);
  assert.equal(await remove('pr_shares/erin', claimAdmin), 200, 'un admin retire les records publiés');
  assert.equal(await remove('pr_shares/erin', erin), 200, 'le compte peut toujours effacer ses données');

  assert.equal(await remove('social_bans/erin', erin), 403);
  assert.equal(await remove('social_bans/erin', claimAdmin), 200);
  assert.equal(await share(erin, 'erin'), 200);
});

test('signalements : liste des signalements ouverts pour les admins seulement', async () => {
  const listReports = async (auth) => {
    const response = await fetch(base.replace(/documents\/$/, 'documents:runQuery'), {
      method: 'POST',
      headers: { Authorization: `Bearer ${auth}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ structuredQuery: { from: [{ collectionId: 'social_reports' }],
        where: { fieldFilter: { field: { fieldPath: 'status' }, op: 'EQUAL', value: str('open') } } } }),
    });
    await response.text();
    return response.status;
  };
  assert.equal(await listReports(claimAdmin), 200);
  assert.equal(await listReports(alice), 403);
});

// --- Départ ------------------------------------------------------------------------------

test('départ : le propriétaire efface tout ce qui le concerne', async () => {
  assert.equal(await setup(token('dan'), 'dan', 'Dan', 'DDDDDDDDDD'), 200);
  const dan = token('dan');
  assert.equal(await sendRequest(dan, 'dan', 'carol'), 200);
  assert.equal(await accept(carol, 'carol', 'dan'), 200);
  assert.equal(await share(dan, 'dan'), 200);
  assert.equal(await batch(dan, [
    { delete: 'social/carol/friends/dan' },
    { delete: 'social/dan/friends/carol' },
    { delete: 'pr_shares/dan' },
    { delete: 'friend_codes/DDDDDDDDDD' },
    { delete: 'social/dan' },
  ]), 200);
  assert.equal(await read('social/carol/friends/dan', carol), 404);
});
