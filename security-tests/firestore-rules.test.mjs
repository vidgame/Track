// Tests des règles Firestore contre l'émulateur local (jamais la production).
// Lancement : `npm test` dans ce dossier (voir README.md).
import test, { before } from 'node:test';
import assert from 'node:assert/strict';

const project = process.env.GCLOUD_PROJECT || 'demo-track-audit';
const host = process.env.FIRESTORE_EMULATOR_HOST || '127.0.0.1:8088';
const base = `http://${host}/v1/projects/${project}/databases/(default)/documents/`;

function token(uid, { email, verified = true, provider = 'google.com', claims = {} } = {}) {
  const now = Math.floor(Date.now() / 1000);
  const enc = (x) => Buffer.from(JSON.stringify(x)).toString('base64url');
  const payload = {
    aud: project, iss: `https://securetoken.google.com/${project}`, sub: uid, user_id: uid,
    iat: now, exp: now + 3600, auth_time: now, email, email_verified: verified,
    firebase: { identities: {}, sign_in_provider: provider }, ...claims,
  };
  return `${enc({ alg: 'none', typ: 'JWT' })}.${enc(payload)}.`;
}

// « owner » est le jeton spécial de l'émulateur qui contourne les règles (préparation des données).
const OWNER = 'owner';
const listedAdmin = token('admin', { email: 'Admin@example.invalid' });
const claimAdmin = token('claim-admin', { email: 'other@example.invalid', claims: { admin: true } });
const alice = token('alice', { email: 'alice@example.invalid' });
const bob = token('bob', { email: 'bob@example.invalid' });
const unverified = token('pretender', { email: 'Admin@example.invalid', verified: false, provider: 'password' });
const anonymous = token('guest', { email: 'Admin@example.invalid', provider: 'anonymous' });

const str = (v) => ({ stringValue: v });
const int = (v) => ({ integerValue: String(v) });
const dbl = (v) => ({ doubleValue: v });
const bool = (v) => ({ booleanValue: v });
const nul = () => ({ nullValue: null });
const doc = (fields) => ({ fields });

async function request(path, auth, body, method) {
  const response = await fetch(base + path, {
    method: method || (body ? 'PATCH' : 'GET'),
    headers: { ...(auth ? { Authorization: `Bearer ${auth}` } : {}), 'Content-Type': 'application/json' },
    ...(body ? { body: JSON.stringify(body) } : {}),
  });
  await response.text();
  return response.status;
}
const read = (path, auth) => request(path, auth);
const write = (path, auth, body) => request(path, auth, body);
const remove = (path, auth) => request(path, auth, undefined, 'DELETE');

const exercise = (id) => doc({ id: int(id), name: str('Développé couché'), category: str('Pectoraux'), isBodyweight: bool(false), bodyweightKg: dbl(0) });
const record = (id) => doc({ id: int(id), exerciseId: int(1), date: int(1700000000000), weight: dbl(80), reps: int(8), bodyweightKg: dbl(0), note: nul() });
const goal = (id) => doc({ id: str(id), name: str('100 kg'), targetWeight: dbl(100), targetReps: int(1), isCompleted: bool(false), linkedExerciseId: int(1), autoValidate: bool(true), exactMatch: bool(false) });
const root = () => doc({ active_backup: str('kept'), last_sync: int(1), has_data: bool(true), counts: { mapValue: { fields: { records: int(1) } } }, timezone: str('Europe/Paris') });
const updateConfig = (fields = {}) => doc({ targetVersion: str('v1.2'), updateType: str('soft'), downloadUrl: str('https://github.com/o/r/releases/download/v1.2/Track.apk'), title: str('Mise à jour'), ...fields });

before(async () => {
  assert.equal(await write('app_config/admins', OWNER, doc({ emails: { arrayValue: { values: [str('Admin@example.invalid')] } } })), 200);
  assert.equal(await write('users/alice', OWNER, root()), 200);
  assert.equal(await write('users/alice/backups/kept', OWNER, doc({ fingerprint: str('x'), created_at: int(1) })), 200);
  assert.equal(await write('users/alice/backups/kept/records/1', OWNER, record(1)), 200);
  assert.equal(await write('app_config/update', OWNER, updateConfig()), 200);
});

for (const [name, auth, allowed] of [
  ['admin listé (e-mail vérifié)', listedAdmin, true],
  ['admin par custom claim', claimAdmin, true],
  ['e-mail non vérifié', unverified, false],
  ['anonyme', anonymous, false],
  ['autre utilisateur', alice, false],
  ['déconnecté', null, false],
  ['casse différente', token('case', { email: 'admin@example.invalid' }), false],
]) {
  test(`${name} : lecture de la liste admin et écriture de la configuration`, async () => {
    assert.equal(await read('app_config/admins', auth), allowed ? 200 : 403);
    assert.equal(await write('app_config/update', auth, updateConfig()), allowed ? 200 : 403);
  });
}

test('personne ne peut modifier la liste des administrateurs depuis un client', async () => {
  const list = doc({ emails: { arrayValue: { values: [str('Admin@example.invalid'), str('bob@example.invalid')] } } });
  assert.equal(await write('app_config/admins', listedAdmin, list), 403);
  assert.equal(await write('app_config/admins', claimAdmin, list), 403);
  assert.equal(await write('app_config/admins', alice, list), 403);
});

test('la configuration de mise à jour est validée', async () => {
  assert.equal(await write('app_config/update', listedAdmin, updateConfig({ updateType: str('bloquant') })), 403);
  assert.equal(await write('app_config/update', listedAdmin, updateConfig({ downloadUrl: str('http://exemple/track.apk') })), 403);
  assert.equal(await write('app_config/update', listedAdmin, updateConfig({ targetVersion: str('1.2-beta') })), 403);
  assert.equal(await write('app_config/update', listedAdmin, updateConfig({ updateType: str('mandatory'), downloadUrl: str('') })), 403);
  assert.equal(await write('app_config/update', listedAdmin, updateConfig({ inconnu: str('x') })), 403);
  assert.equal(await write('app_config/update', listedAdmin, updateConfig({ updateType: str('mandatory') })), 200);
});

test('la configuration de mise à jour reste lisible sans authentification', async () => {
  assert.equal(await read('app_config/update', null), 200);
});

test('seul le propriétaire accède à ses sauvegardes', async () => {
  assert.equal(await read('users/alice/backups/kept', alice), 200);
  assert.equal(await read('users/alice/backups/kept/records/1', alice), 200);
  assert.equal(await read('users/alice/backups/kept', bob), 403);
  assert.equal(await read('users/alice/backups/kept', listedAdmin), 403);
  assert.equal(await read('users/alice/backups/kept', anonymous), 403);
  assert.equal(await read('users/alice', null), 403);
  assert.equal(await write('users/alice/backups/new', bob, doc({ fingerprint: str('x') })), 403);
});

test('le propriétaire écrit une sauvegarde complète valide', async () => {
  assert.equal(await write('users/alice/backups/new', alice, doc({ fingerprint: str('a'), fingerprint_v2: str('v2:b'), fingerprint_v3: str('v3:c'), created_at: int(2), legacy_fingerprint: nul(), legacy_fingerprint_v2: nul(), currentBodyweightKg: dbl(80.5) })), 200);
  assert.equal(await write('users/alice/backups/new/exercises/1', alice, exercise(1)), 200);
  assert.equal(await write('users/alice/backups/new/records/2', alice, record(2)), 200);
  assert.equal(await write('users/alice/backups/new/goals/g1', alice, goal('g1')), 200);
  assert.equal(await write('users/alice', alice, root()), 200);
  assert.equal(await remove('users/alice/backups/new/records/2', alice), 200);
});

test('les favoris sont acceptés dans les métadonnées de sauvegarde', async () => {
  const list = (values) => ({ arrayValue: { values } });
  assert.equal(await write('users/alice/backups/fav', alice, doc({ fingerprint: str('a'), fingerprint_v2: str('v2:b'), fingerprint_v4: str('v4:d'), created_at: int(3), favorite_record_ids: list([int(2), int(5)]) })), 200);
  assert.equal(await write('users/alice/backups/fav', alice, doc({ fingerprint: str('a'), created_at: int(4), favorite_record_ids: list([]) })), 200);
  assert.equal(await write('users/alice/backups/fav', alice, doc({ fingerprint: str('a'), favorite_record_ids: str('2,5') })), 403);
});

test('les anciennes collections restent écrites par les anciennes versions', async () => {
  assert.equal(await write('users/alice/records/3', alice, record(3)), 200);
  assert.equal(await write('users/alice/goals/old', alice, doc({ id: str('old'), name: str('Ancien'), target: dbl(50) })), 200);
});

test('les écritures hors schéma sont refusées', async () => {
  assert.equal(await write('users/alice/inconnue/1', alice, record(1)), 403);
  assert.equal(await write('users/alice/backups/new/inconnue/1', alice, record(1)), 403);
  assert.equal(await write('users/alice/backups/new/records/9', alice, doc({ id: str('9'), exerciseId: int(1), date: int(1) })), 403);
  assert.equal(await write('users/alice/backups/new/records/9', alice, doc({ id: int(9), exerciseId: int(1), date: int(1), note: str('x'.repeat(6000)) })), 403);
  assert.equal(await write('users/alice/backups/new/exercises/9', alice, doc({ id: int(9), name: str('x'.repeat(300)), category: str('c') })), 403);
  assert.equal(await write('users/alice/backups/new', alice, doc({ fingerprint: str('a'), autre: str('x') })), 403);
  assert.equal(await write('users/alice', alice, doc({ active_backup: int(3) })), 403);
  assert.equal(await write('users/alice', alice, doc({ last_sync: str('hier') })), 403);
});

test('la délégation ChatGPT retirée ne donne plus aucun accès', async () => {
  const connector = token('connector', { verified: false, provider: 'anonymous' });
  const grant = doc({ ownerUid: str('alice'), connectionId: str('pairing'), enabled: bool(true) });
  const consent = doc({ connectionId: str('pairing'), enabled: bool(true) });
  // Un ancien grant présent en base (créé avant le retrait).
  assert.equal(await write('chatgpt_grants/connector', OWNER, grant), 200);
  assert.equal(await write('users/alice/integrations/chatgpt', OWNER, consent), 200);
  assert.equal(await read('users/alice', connector), 403);
  assert.equal(await read('users/alice/backups/kept', connector), 403);
  assert.equal(await read('users/alice/backups/kept/records/1', connector), 403);
  assert.equal(await read('users/alice/integrations/chatgpt', connector), 403);
  // Plus personne ne peut créer de grant ; le propriétaire peut nettoyer les anciens.
  assert.equal(await write('chatgpt_grants/other', alice, grant), 403);
  assert.equal(await read('chatgpt_grants/connector', connector), 403);
  assert.equal(await read('users/alice/integrations/chatgpt', alice), 200);
  assert.equal(await remove('users/alice/integrations/chatgpt', alice), 200);
  assert.equal(await remove('chatgpt_grants/connector', bob), 403);
  assert.equal(await remove('chatgpt_grants/connector', alice), 200);
});

test("le propriétaire peut supprimer toutes ses données (suppression de compte)", async () => {
  assert.equal(await write('users/carol', OWNER, root()), 200);
  assert.equal(await write('users/carol/backups/b1', OWNER, doc({ fingerprint: str('x') })), 200);
  assert.equal(await write('users/carol/backups/b1/records/1', OWNER, record(1)), 200);
  assert.equal(await write('users/carol/records/1', OWNER, record(1)), 200);
  const carol = token('carol', { email: 'carol@example.invalid' });
  for (const path of ['users/carol/backups/b1/records/1', 'users/carol/backups/b1', 'users/carol/records/1', 'users/carol']) {
    assert.equal(await remove(path, bob), 403);
    assert.equal(await remove(path, carol), 200);
  }
});

// --- Acceptation versionnée des conditions (issue #40) -----------------------------------

// Équivalent REST de `set(..., SetOptions.merge())` avec `FieldValue.serverTimestamp()`.
async function commit(path, auth, fields, { mask, serverTime = [] } = {}) {
  const name = `projects/${project}/databases/(default)/documents/${path}`;
  const response = await fetch(base.replace(/documents\/$/, 'documents:commit'), {
    method: 'POST',
    headers: { ...(auth ? { Authorization: `Bearer ${auth}` } : {}), 'Content-Type': 'application/json' },
    body: JSON.stringify({
      writes: [{
        update: { name, fields },
        ...(mask ? { updateMask: { fieldPaths: mask } } : {}),
        updateTransforms: serverTime.map((fieldPath) => ({ fieldPath, setToServerValue: 'REQUEST_TIME' })),
      }],
    }),
  });
  await response.text();
  return response.status;
}

const legal = (fields = {}) => ({ mapValue: { fields: { terms_version: str('2.0'), privacy_version: str('2.0'), app_version: str('1.2'), client_accepted_at: int(1700000000000), ...fields } } });
const acceptLegal = (path, auth, fields) => commit(path, auth, { legal_acceptance: legal(fields) }, { mask: ['legal_acceptance'], serverTime: ['legal_acceptance.accepted_at'] });

test("le propriétaire enregistre la version acceptée avec l'heure du serveur", async () => {
  const dave = token('dave', { email: 'dave@example.invalid' });
  // Nouvel utilisateur : le document racine est créé par l'acceptation.
  assert.equal(await acceptLegal('users/dave', dave), 200);
  assert.equal(await read('users/dave', dave), 200);
  // Nouvelle version acceptée plus tard (autre appareil, par exemple).
  assert.equal(await acceptLegal('users/dave', dave, { terms_version: str('2.1'), privacy_version: str('2.0.1') }), 200);
  // Champs facultatifs absents.
  assert.equal(await commit('users/dave', dave, { legal_acceptance: { mapValue: { fields: { terms_version: str('3'), privacy_version: str('3') } } } },
    { mask: ['legal_acceptance'], serverTime: ['legal_acceptance.accepted_at'] }), 200);
});

test("la synchronisation ne touche pas à l'acceptation déjà enregistrée", async () => {
  const erin = token('erin', { email: 'erin@example.invalid' });
  assert.equal(await acceptLegal('users/erin', erin), 200);
  // Écriture fusionnée de la sauvegarde : l'ancien `accepted_at` n'est pas revalidé.
  assert.equal(await commit('users/erin', erin, { active_backup: str('b1'), last_sync: int(5), has_data: bool(true) },
    { mask: ['active_backup', 'last_sync', 'has_data'] }), 200);
  assert.equal(await commit('users/erin', erin, { last_sync: int(6) }, { mask: ['last_sync'] }), 200);
  // Retirer le champ seul est refusé ; il part avec le document (suppression du compte).
  assert.equal(await commit('users/erin', erin, {}, { mask: ['legal_acceptance'] }), 403);
  assert.equal(await commit('users/erin', erin, { legal_acceptance: nul() }, { mask: ['legal_acceptance'] }), 403);
});

test("l'acceptation est validée strictement", async () => {
  const frank = token('frank', { email: 'frank@example.invalid' });
  // Horodatage fourni par le client au lieu de celui du serveur : antidatage impossible.
  assert.equal(await commit('users/frank', frank, { legal_acceptance: legal({ accepted_at: { timestampValue: '2020-01-01T00:00:00Z' } }) },
    { mask: ['legal_acceptance'] }), 403);
  assert.equal(await commit('users/frank', frank, { legal_acceptance: legal() }, { mask: ['legal_acceptance'] }), 403);
  assert.equal(await acceptLegal('users/frank', frank, { terms_version: str('2.0-beta') }), 403);
  assert.equal(await acceptLegal('users/frank', frank, { terms_version: int(2) }), 403);
  assert.equal(await acceptLegal('users/frank', frank, { privacy_version: str('') }), 403);
  assert.equal(await acceptLegal('users/frank', frank, { app_version: str('x'.repeat(40)) }), 403);
  assert.equal(await acceptLegal('users/frank', frank, { client_accepted_at: str('hier') }), 403);
  assert.equal(await acceptLegal('users/frank', frank, { inconnu: str('x') }), 403);
  assert.equal(await commit('users/frank', frank, { legal_acceptance: { mapValue: { fields: { terms_version: str('2.0') } } } },
    { mask: ['legal_acceptance'], serverTime: ['legal_acceptance.accepted_at'] }), 403);
  assert.equal(await commit('users/frank', frank, { legal_acceptance: str('2.0') }, { mask: ['legal_acceptance'] }), 403);
  assert.equal(await acceptLegal('users/frank', frank), 200);
});

test("personne d'autre ne lit ni n'écrit l'acceptation d'un utilisateur", async () => {
  const gina = token('gina', { email: 'gina@example.invalid' });
  assert.equal(await acceptLegal('users/gina', gina), 200);
  assert.equal(await acceptLegal('users/gina', bob), 403);
  assert.equal(await acceptLegal('users/gina', anonymous), 403);
  assert.equal(await acceptLegal('users/gina', listedAdmin), 403);
  assert.equal(await acceptLegal('users/gina', null), 403);
  assert.equal(await read('users/gina', bob), 403);
  assert.equal(await read('users/gina', listedAdmin), 403);
  // Suppression du compte : l'acceptation part avec le document racine.
  assert.equal(await remove('users/gina', gina), 200);
  assert.equal(await read('users/gina', OWNER), 404);
});

// --- Suppression de compte : seul le propriétaire, jamais quelqu'un d'autre ---------------------

test("personne d'autre que le propriétaire ne peut effacer ou vider un compte", async () => {
  const victim = 'victim';
  const paths = [
    `users/${victim}/backups/b1/exercises/1`, `users/${victim}/backups/b1/records/1`, `users/${victim}/backups/b1/goals/g1`,
    `users/${victim}/backups/b1`, `users/${victim}/exercises/1`, `users/${victim}/records/1`, `users/${victim}/goals/g1`,
    `users/${victim}/integrations/chatgpt`, `users/${victim}`,
  ];
  const seed = async () => {
    assert.equal(await write(`users/${victim}`, OWNER, root()), 200);
    assert.equal(await write(`users/${victim}/backups/b1`, OWNER, doc({ fingerprint: str('x'), created_at: int(1) })), 200);
    for (const parent of [`users/${victim}/backups/b1`, `users/${victim}`]) {
      assert.equal(await write(`${parent}/exercises/1`, OWNER, exercise(1)), 200);
      assert.equal(await write(`${parent}/records/1`, OWNER, record(1)), 200);
      assert.equal(await write(`${parent}/goals/g1`, OWNER, goal('g1')), 200);
    }
    assert.equal(await write(`users/${victim}/integrations/chatgpt`, OWNER, doc({ enabled: bool(false) })), 200);
  };
  await seed();
  const attackers = [
    ['autre utilisateur', bob],
    ['admin listé', listedAdmin],
    ['admin par custom claim', claimAdmin],
    ['même uid mais connexion anonyme', token(victim, { provider: 'anonymous' })],
    ['uid en majuscules', token(victim.toUpperCase())],
    ['uid préfixe', token(victim.slice(0, 3))],
    ['uid avec espace', token(`${victim} `)],
    ['connecteur ChatGPT', token('connector', { verified: false, provider: 'anonymous' })],
    ['déconnecté', null],
  ];
  for (const [name, auth] of attackers) {
    for (const path of paths) {
      assert.equal(await remove(path, auth), 403, `${name} a pu supprimer ${path}`);
    }
    // Écraser le document racine pour le vider (pointer vers rien) est aussi refusé.
    assert.equal(await write(`users/${victim}`, auth, doc({ has_data: bool(false) })), 403, `${name} a pu écraser la racine`);
    assert.equal(await write(`users/${victim}/backups/b1`, auth, doc({ fingerprint: str('vide') })), 403, `${name} a pu écraser la sauvegarde`);
    // Suppression groupée (commit avec plusieurs effacements) : refusée en bloc.
    const response = await fetch(base.replace(/documents\/$/, 'documents:commit'), {
      method: 'POST',
      headers: { ...(auth ? { Authorization: `Bearer ${auth}` } : {}), 'Content-Type': 'application/json' },
      body: JSON.stringify({ writes: paths.map((p) => ({ delete: `projects/${project}/databases/(default)/documents/${p}` })) }),
    });
    await response.text();
    assert.equal(response.status, 403, `${name} a pu supprimer en lot`);
  }
  // Tout est encore là.
  for (const path of paths) assert.equal(await read(path, OWNER), 200, `${path} a disparu`);
  // Le propriétaire, lui, peut tout supprimer.
  const owner = token(victim, { email: 'victim@example.invalid' });
  for (const path of paths) assert.equal(await remove(path, owner), 200);
  for (const path of paths) assert.equal(await read(path, OWNER), 404);
});

test("supprimer un compte n'efface jamais celui d'un autre", async () => {
  const keep = ['users/alice', 'users/alice/backups/kept', 'users/alice/backups/kept/records/1'];
  for (const path of keep) assert.equal(await read(path, OWNER), 200);
  const zoe = token('zoe', { email: 'zoe@example.invalid' });
  assert.equal(await write('users/zoe', OWNER, root()), 200);
  assert.equal(await write('users/zoe/backups/kept/records/1', OWNER, record(1)), 200);
  // Zoé supprime tout ce qui lui appartient (même identifiant de sauvegarde qu'Alice).
  for (const path of ['users/zoe/backups/kept/records/1', 'users/zoe']) assert.equal(await remove(path, zoe), 200);
  // Et ne peut rien toucher chez Alice.
  for (const path of keep) assert.equal(await remove(path, zoe), 403);
  for (const path of keep) assert.equal(await read(path, OWNER), 200);
});
