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
const listedAdmin = token('listed-admin', { email: 'Admin@example.invalid' });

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
  fields: { pseudo: str(uid), records: str('Squat|Jambes|0|100|5|1700000000000;'), ...fields },
  time: ['updatedAt'],
}]);

const report = (auth, reporter, reported, extra = [], fields = {}) => batch(auth, [...extra, {
  path: `social_reports/${reporter}_${reported}`,
  fields: { reporter: str(reporter), reported: str(reported), reason: str('insult'), status: str('open'), pseudo: str(reported), names: str('Squat;'), ...fields },
  time: ['at'],
}]);

before(async () => {
  assert.equal(await write('app_config/admins', OWNER, doc({ emails: list([str('Admin@example.invalid')]) })), 200);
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

test('textes : lettres latines seulement (pas de sosie cyrillique ni de lettre mathématique)', async () => {
  const pseudo = (value) => write('social/alice', alice, doc({ code: str(CODES.alice), pseudo: str(value) }));
  assert.equal(await pseudo('sаlope'), 403, '« а » cyrillique');
  assert.equal(await pseudo('𝐟𝐮𝐜𝐤'), 403, 'lettres mathématiques');
  assert.equal(await pseudo('ｆｕｃｋ'), 403, 'pleine largeur');
  assert.equal(await pseudo('Ωmega'), 403, 'grec');
  assert.equal(await pseudo('Squat ①'), 403, 'chiffre entouré');
  assert.equal(await pseudo('é'.repeat(24)), 200, '24 lettres accentuées tiennent dans la limite');
  assert.equal(await pseudo('Ærøskøbing Łódź Ḁỿ'), 200);
  assert.equal(await pseudo("J-P. O'Neil (2) &/+ @@"), 200);
  assert.equal(await pseudo('alice'), 200);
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
  assert.equal(await batch(bob, [{ path: 'social/bob/blocked/carol', time: ['at'] }]), 403, 'aucune relation avec carol');
  assert.equal(await sendRequest(carol, 'carol', 'bob'), 200);
  assert.equal(await batch(bob, [
    { delete: 'friend_requests/carol_bob' },
    { path: 'social/bob/blocked/carol', time: ['at'] },
  ]), 200, 'bloquer l\'auteur d\'une demande reçue');
  assert.equal(await batch(carol, [{ path: 'social/bob/blocked/alice', time: ['at'] }]), 403);
  assert.equal(await sendRequest(carol, 'carol', 'bob'), 403);
  assert.equal(await remove('social/bob/blocked/carol', bob), 200);
  assert.equal(await sendRequest(carol, 'carol', 'bob'), 200);
  assert.equal(await remove('friend_requests/carol_bob', carol), 200, 'annulation');
});

test('demande déjà disparue : sa suppression ne fait pas échouer le lot', async () => {
  // Carol envoie puis annule : chez Bob, la liste locale montre encore la demande.
  assert.equal(await sendRequest(carol, 'carol', 'bob'), 200);
  assert.equal(await remove('friend_requests/carol_bob', carol), 200);
  assert.equal(await remove('friend_requests/carol_bob', bob), 200, 'refus d\'une demande déjà annulée');
  assert.equal(await batch(bob, [
    { delete: 'friend_requests/carol_bob' },
    { delete: 'friend_requests/bob_carol' },
  ]), 200, 'départ : demandes relues puis disparues');
  // Une demande qui existe reste protégée.
  assert.equal(await sendRequest(carol, 'carol', 'alice'), 200);
  assert.equal(await remove('friend_requests/carol_alice', bob), 403);
  assert.equal(await remove('friend_requests/carol_alice', carol), 200);
});

// --- Records partagés ------------------------------------------------------------------

test('records partagés : écrits par le propriétaire, bornés', async () => {
  assert.equal(await share(bob, 'alice'), 403);
  assert.equal(await share(alice, 'alice', { pseudo: str('x'.repeat(30)) }), 403);
  assert.equal(await share(alice, 'alice', { notes: str('privé') }), 403);
  assert.equal(await batch(alice, [{ path: 'pr_shares/alice', fields: { pseudo: str('a'), records: str(''), updatedAt: int(1) } }]), 403);
});

test('records partagés : chaque record est vérifié, aucun texte libre', async () => {
  const records = (value) => share(alice, 'alice', { records: value });
  assert.equal(await records(str('')), 200, 'aucun record');
  assert.equal(await records(str("Développé couché (barre)|Pecs|0|102.5|5|1700000000000;Tractions lestées|Dos|1|-12.25|10|0;Curl||0|22|12|3;")), 200);
  const entry = 'Squat|Jambes|0|100|5|1700000000000;';
  assert.equal(await records(str(entry.repeat(300))), 200, '300 records');
  assert.equal(await records(str('x'.repeat(40) + '|Dos|0|1|1|1;')), 200, 'nom de 40 caractères');
  // L'ancien format (liste de cartes) ne pouvait pas être vérifié élément par élément.
  assert.equal(await records(list([map({ n: str('Squat'), note: str('texte libre https://exemple.com') })])), 403, 'liste');
  for (const [value, why] of [
    ['x'.repeat(41) + '|Dos|0|1|1|1;', 'nom trop long'],
    ['|Dos|0|1|1|1;', 'nom vide'],
    ['Squat <b>|Dos|0|1|1|1;', 'caractère interdit'],
    ['sаlope|Dos|0|1|1|1;', 'sosie cyrillique'],
    ['Squat|Dos|0|1|1|1', 'record non terminé'],
    ['Squat|Dos|0|1|1|1|texte libre;', 'champ en plus'],
    ['Squat|Dos|0|1|1;', 'champ manquant'],
    ['Squat|Dos|2|1|1|1;', 'poids du corps hors 0/1'],
    ['Squat|Dos|0|1e9|1|1;', 'charge non décimale'],
    ['Squat|Dos|0|123456|1|1;', 'charge trop grande'],
    ['Squat|Dos|0|1.234|1|1;', 'trois décimales'],
    ['Squat|Dos|0|1|0|1;', 'zéro répétition'],
    ['Squat|Dos|0|1|10000|1;', 'trop de répétitions'],
    ['Squat|Dos|0|1|1|-1;', 'date négative'],
    ['Squat|' + 'x'.repeat(21) + '|0|1|1|1;', 'catégorie trop longue'],
    ['Squat|Dos 2|0|1|1|1;', 'catégorie avec chiffre'],
    ['Squat|Dos|0|1|1|1;\nhttps://exemple.com', 'texte après les records'],
  ]) assert.equal(await records(str(value)), 403, why);
  assert.equal(await records(str('a||0|1|1|1;'.repeat(2600))), 403, 'taille bornée (environ 300 records)');
  assert.equal(await records(str(entry)), 200);
  assert.equal(await remove('pr_shares/alice', bob), 403);
  const listing = await fetch(`${base}pr_shares`, { headers: { Authorization: `Bearer ${bob}` } });
  assert.equal(listing.status, 403);
});

// --- Signalements ----------------------------------------------------------------------

test('signalement : profil connu seulement, raison fermée, lu par les admins', async () => {
  assert.equal(await report(bob, 'bob', 'alice'), 403, 'aucune relation');
  assert.equal(await report(bob, 'bob', 'alice', [{ path: 'social/bob/blocked/alice', time: ['at'] }]), 403,
    'bloquer n\'importe qui pour pouvoir le signaler');
  assert.equal(await sendRequest(alice, 'alice', 'bob'), 200);
  assert.equal(await report(bob, 'bob', 'alice', [], { reason: str('texte libre') }), 403);
  assert.equal(await report(bob, 'bob', 'alice', [], { comment: str('texte libre') }), 403);
  assert.equal(await report(bob, 'bob', 'alice', [], { pseudo: str('<b>Alice</b>') }), 403, 'pseudo avec caractères interdits');
  assert.equal(await report(bob, 'bob', 'alice', [], { names: list([str('Squat')]) }), 403, 'noms en liste');
  assert.equal(await report(bob, 'bob', 'alice', [], { names: str('x'.repeat(41) + ';') }), 403, 'nom trop long');
  assert.equal(await report(bob, 'bob', 'alice', [], { names: str('Squat;https://exemple.com') }), 403, 'texte libre après les noms');
  assert.equal(await report(bob, 'bob', 'alice', [], { names: str('Squat|1;') }), 403, 'séparateur interdit');
  assert.equal(await report(carol, 'bob', 'alice'), 403, 'au nom de quelqu\'un d\'autre');
  // Signaler et bloquer dans le même lot, comme l'application.
  assert.equal(await report(bob, 'bob', 'alice', [
    { delete: 'friend_requests/alice_bob' },
    { path: 'social/bob/blocked/alice', time: ['at'] },
  ]), 200);
  assert.equal(await report(bob, 'bob', 'alice'), 200, 'nouveau signalement du même profil');
  assert.equal(await read('social_reports/bob_alice', bob), 200, 'le signaleur lit son signalement');
  assert.equal(await read('social_reports/bob_alice', alice), 403, 'le compte signalé ne le lit pas');
  assert.equal(await read('social_reports/bob_alice', carol), 403);
  assert.equal(await read('social_reports/bob_alice', claimAdmin), 200);
  assert.equal(await batch(claimAdmin, [{ path: 'social_reports/bob_alice', fields: { status: str('reviewed') }, mask: ['status'] }]), 200);
  assert.equal(await report(bob, 'bob', 'alice', [], { reason: str('spam'), names: str('') }), 403,
    'un signalement traité ne peut pas être rouvert ni réécrit dans les 24 heures');
  assert.equal(await batch(claimAdmin, [{ path: 'social_reports/bob_alice', fields: { reason: str('spam') }, mask: ['reason'] }]), 403);
  assert.equal(await remove('social_reports/bob_alice', claimAdmin), 403);

  // Plus de 24 heures après : de nouveaux faits peuvent être signalés, le signalement est rouvert.
  assert.equal(await batch(OWNER, [{ path: 'social_reports/bob_alice',
    fields: { at: { timestampValue: '2020-01-01T00:00:00Z' } }, mask: ['at'] }]), 200);
  assert.equal(await report(bob, 'bob', 'alice', [], { reason: str('threat'), names: str('') }), 200,
    'un signalement traité peut être rouvert après 24 heures');
  assert.equal(await report(bob, 'bob', 'alice', [], { status: str('reviewed') }), 403, 'rouvert, jamais déjà traité');
});

test('signalement : le signaleur retrouve et efface les siens, jamais ceux qui le visent', async () => {
  const listReports = async (auth, reporter) => {
    const response = await fetch(base.replace(/documents\/$/, 'documents:runQuery'), {
      method: 'POST',
      headers: { Authorization: `Bearer ${auth}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ structuredQuery: { from: [{ collectionId: 'social_reports' }],
        where: { fieldFilter: { field: { fieldPath: 'reporter' }, op: 'EQUAL', value: str(reporter) } } } }),
    });
    await response.text();
    return response.status;
  };
  const lea = token('lea');
  const max = token('max');
  assert.equal(await setup(lea, 'lea', 'Lea', 'LLLLLLLLLL'), 200);
  assert.equal(await setup(max, 'max', 'Max', 'MMMMMMMMMM'), 200);
  assert.equal(await sendRequest(lea, 'lea', 'max', 'MMMMMMMMMM'), 200);
  assert.equal(await report(max, 'max', 'lea'), 200);
  assert.equal(await report(lea, 'lea', 'max'), 200);

  assert.equal(await listReports(lea, 'lea'), 200, 'ses propres signalements');
  assert.equal(await listReports(lea, 'max'), 403, 'pas ceux des autres');
  assert.equal(await remove('social_reports/max_lea', lea), 403, 'le compte visé n\'efface pas les preuves');
  assert.equal(await remove('social_reports/lea_max', max), 403);
  assert.equal(await remove('social_reports/lea_max', lea), 200, 'le signaleur efface le sien');
  assert.equal(await read('social_reports/max_lea', claimAdmin), 200, 'le signalement qui vise Lea reste');
  assert.equal(await remove('friend_requests/lea_max', lea), 200);
});

test('signalement : une demande envoyée suffit', async () => {
  const gus = token('gus');
  const hal = token('hal');
  assert.equal(await setup(gus, 'gus', 'Gus', 'GGGGGGGGGG'), 200);
  assert.equal(await setup(hal, 'hal', 'Hal', 'HHHHHHHHHH'), 200);
  assert.equal(await report(gus, 'gus', 'hal'), 403);
  assert.equal(await sendRequest(gus, 'gus', 'hal', 'HHHHHHHHHH'), 200);
  assert.equal(await report(gus, 'gus', 'hal'), 200);
  assert.equal(await remove('friend_requests/gus_hal', gus), 200);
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

test('exclusion : amitiés figées, demandes en attente inutilisables, preuves lisibles par l\'admin', async () => {
  const ida = token('ida');
  const jon = token('jon');
  const kim = token('kim');
  assert.equal(await setup(ida, 'ida', 'Ida', 'JJJJJJJJJA'), 200);
  assert.equal(await setup(jon, 'jon', 'Jon', 'JJJJJJJJJB'), 200);
  assert.equal(await setup(kim, 'kim', 'Kim', 'JJJJJJJJJC'), 200);
  assert.equal(await sendRequest(ida, 'ida', 'jon', 'JJJJJJJJJB'), 200);
  assert.equal(await accept(jon, 'jon', 'ida'), 200);
  assert.equal(await sendRequest(ida, 'ida', 'kim', 'JJJJJJJJJC'), 200, 'demande en attente avant l\'exclusion');
  assert.equal(await share(ida, 'ida'), 200);

  // Preuves : un admin lit le profil et les records réels, pas les autres comptes.
  assert.equal(await read('social/ida', listedAdmin), 200);
  assert.equal(await read('pr_shares/ida', listedAdmin), 200);
  assert.equal(await read('social/ida/friends', listedAdmin), 200);
  assert.equal(await read('social/ida', kim), 403);
  assert.equal(await read('social/ida/friends', jon), 403);
  assert.equal(await query(listedAdmin, 'from', 'ida'), 200);

  assert.equal(await batch(claimAdmin, [{ path: 'social_bans/ida',
    fields: { reason: str('insult'), by: str('claim-admin') }, time: ['at'] }]), 200);

  assert.equal(await batch(ida, [{ path: 'social/jon/friends/ida', fields: { pseudo: str('Nouveau') }, mask: ['pseudo'] }]), 403,
    'plus de changement de pseudo chez ses amis');
  assert.equal(await accept(kim, 'kim', 'ida'), 403, 'une demande en attente ne peut plus être acceptée');
  assert.equal(await sendRequest(kim, 'kim', 'ida', 'JJJJJJJJJA'), 403, 'plus de demande vers un compte exclu');
  assert.equal(await report(ida, 'ida', 'jon'), 403, 'un compte exclu ne signale plus');
  assert.equal(await report(jon, 'jon', 'ida'), 200, 'il peut toujours être signalé');

  // L'admin coupe tout : amitiés des deux côtés et demandes (l'admin listé passe par app_config/admins).
  assert.equal(await batch(jon, [{ delete: 'friend_requests/ida_kim' }]), 403);
  assert.equal(await batch(listedAdmin, [
    { delete: 'social/ida/friends/jon' },
    { delete: 'social/jon/friends/ida' },
    { delete: 'friend_requests/ida_kim' },
    { delete: 'pr_shares/ida' },
    ...Array.from({ length: 40 }, (_, i) => ({ delete: `social/ida/friends/absent${i}` })),
  ]), 200);
  assert.equal(await read('social/jon/friends/ida', jon), 404);
  assert.equal(await remove('social_bans/ida', claimAdmin), 200);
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
