// Bornes et types des règles Firestore : chaque limite est testée juste en dessous et juste au-dessus.
// Utilisateurs dédiés (limits-ivy, limits-jack) pour ne pas interférer avec firestore-rules.test.mjs.
import test, { beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import {
  OWNER, token, str, int, dbl, bool, nul, list, map, doc, read, write, remove, exercise, record, goal,
} from './helpers.mjs';

const ivy = token('limits-ivy', { email: 'limits-ivy@example.invalid' });
const jack = token('limits-jack', { email: 'limits-jack@example.invalid' });
const ivyAnonymous = token('limits-ivy', { provider: 'anonymous' });
const admin = token('limits-admin', { email: 'limits@example.invalid', claims: { admin: true } });
const B = 'users/limits-ivy/backups/b1';

// Les écritures (PATCH sans updateMask) remplacent le document entier : l'état de départ est
// remis avant chaque test, pour qu'aucun test ne dépende de ce qu'un autre a laissé.
beforeEach(async () => {
  assert.equal(await write('users/limits-ivy', OWNER, doc({ active_backup: str('b1') })), 200);
  assert.equal(await write(B, OWNER, doc({ fingerprint: str('x') })), 200);
});

test("un compte anonyme n'écrit ni ne lit ses propres données, même avec le bon uid", async () => {
  assert.equal(await read('users/limits-ivy', ivyAnonymous), 403);
  assert.equal(await write('users/limits-ivy', ivyAnonymous, doc({ has_data: bool(true) })), 403);
  assert.equal(await write(`${B}/records/1`, ivyAnonymous, record(1)), 403);
});

test('identifiant de sauvegarde : 64 caractères au plus', async () => {
  assert.equal(await write(`users/limits-ivy/backups/${'a'.repeat(64)}`, ivy, doc({ fingerprint: str('x') })), 200);
  assert.equal(await write(`users/limits-ivy/backups/${'a'.repeat(65)}`, ivy, doc({ fingerprint: str('x') })), 403);
});

test('identifiant de ligne : 200 caractères au plus', async () => {
  assert.equal(await write(`${B}/records/${'1'.repeat(200)}`, ivy, record(1)), 200);
  assert.equal(await write(`${B}/records/${'1'.repeat(201)}`, ivy, record(1)), 403);
  assert.equal(await write(`users/limits-ivy/records/${'1'.repeat(201)}`, ivy, record(1)), 403);
});

test('RIR / RPE : mêmes bornes que l\'app, jamais les deux', async () => {
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rir: int(0) })), 200);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rir: int(10) })), 200);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rir: int(11) })), 403);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rir: int(-1) })), 403);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rir: dbl(2.5) })), 403);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rpe: dbl(8.5) })), 200);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rpe: dbl(10) })), 200);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rpe: int(7) })), 200, 'un entier est un nombre');
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rpe: dbl(8.3) })), 403);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rpe: dbl(0.5) })), 403);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rpe: dbl(10.5) })), 403);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rir: int(2), rpe: dbl(8) })), 403);
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rir: nul(), rpe: nul() })), 200, 'champs nuls');
  assert.equal(await write(`${B}/records/5`, ivy, record(5, { rir: int(2), rpe: nul() })), 200);
});

test('version minimale : refuse les sauvegardes des versions trop anciennes', async () => {
  // Sans version minimale, une ancienne version (sans app_version) synchronise comme avant.
  assert.equal(await write(B, ivy, doc({ fingerprint: str('x') })), 200);
  assert.equal(await write('users/limits-ivy/records/1', ivy, record(1)), 200);
  assert.equal(await write(B, ivy, doc({ fingerprint: str('x'), app_version: str('10300') })), 403, 'entier attendu');
  assert.equal(await write(B, ivy, doc({ fingerprint: str('x'), app_version: int(-1) })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ active_backup: str('b1'), min_app_version: str('10300') })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ active_backup: str('b1'), min_app_version: int(10300) })), 200);
  // Compte qui exige la 1.3 : les versions antérieures (sans app_version, ou plus basse) sont refusées.
  assert.equal(await write(B, ivy, doc({ fingerprint: str('x') })), 403);
  assert.equal(await write(B, ivy, doc({ fingerprint: str('x'), app_version: int(10202) })), 403);
  assert.equal(await write('users/limits-ivy/backups/b2', ivy, doc({ fingerprint: str('x') })), 403);
  assert.equal(await write('users/limits-ivy/records/1', ivy, record(1)), 403, 'collections historiques');
  // La 1.3 et les suivantes publient.
  assert.equal(await write(B, ivy, doc({ fingerprint: str('x'), app_version: int(10300) })), 200);
  assert.equal(await write('users/limits-ivy/backups/b2', ivy, doc({ fingerprint: str('x'), app_version: int(10405) })), 200);
  // La version minimale monte mais ne baisse pas, et ne se retire pas.
  assert.equal(await write('users/limits-ivy', ivy, doc({ active_backup: str('b1'), min_app_version: int(10500) })), 200);
  assert.equal(await write(B, ivy, doc({ fingerprint: str('x'), app_version: int(10300) })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ active_backup: str('b1'), min_app_version: int(10300) })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ active_backup: str('b1') })), 403);
  assert.equal(await remove('users/limits-ivy', ivy), 200, 'la suppression du compte l\'efface');
});

test("version minimale : un compte sans document racine n'exige rien", async () => {
  assert.equal(await remove('users/limits-ivy', OWNER), 200);
  // Une ancienne version écrit avant de créer le document racine.
  assert.equal(await write('users/limits-ivy/records/1', ivy, record(1)), 200, 'collections historiques');
  assert.equal(await write('users/limits-ivy/backups/b2', ivy, doc({ fingerprint: str('x') })), 200);
});

test('note : 5000 caractères au plus', async () => {
  assert.equal(await write(`${B}/records/2`, ivy, record(2, { note: str('n'.repeat(5000)) })), 200);
  assert.equal(await write(`${B}/records/2`, ivy, record(2, { note: str('n'.repeat(5001)) })), 403);
  assert.equal(await write(`${B}/records/2`, ivy, record(2, { note: int(5) })), 403);
});

test('types numériques des séries', async () => {
  assert.equal(await write(`${B}/records/3`, ivy, record(3, { weight: int(80) })), 200, 'un entier est un nombre');
  assert.equal(await write(`${B}/records/3`, ivy, record(3, { reps: dbl(8.5) })), 403, 'répétitions entières');
  assert.equal(await write(`${B}/records/3`, ivy, record(3, { weight: str('80') })), 403);
  assert.equal(await write(`${B}/records/3`, ivy, record(3, { date: dbl(1.5) })), 403);
  assert.equal(await write(`${B}/records/3`, ivy, record(3, { exerciseId: str('1') })), 403);
  assert.equal(await write(`${B}/records/3`, ivy, record(3, { bodyweightKg: bool(true) })), 403);
  assert.equal(await write(`${B}/records/3`, ivy, record(3, { weight: nul(), reps: nul(), bodyweightKg: nul() })), 200, 'champs facultatifs nuls');
});

test('douze champs au plus par ligne', async () => {
  const extra = Object.fromEntries(Array.from({ length: 5 }, (_, i) => [`x${i}`, int(i)]));
  assert.equal(await write(`${B}/records/4`, ivy, record(4, extra)), 200, '7 + 5 = 12 champs');
  assert.equal(await write(`${B}/records/4`, ivy, record(4, { ...extra, x5: int(5) })), 403);
});

test("exercices : nom de 200 et groupe de 100 caractères au plus, drapeau booléen", async () => {
  assert.equal(await write(`${B}/exercises/1`, ivy, exercise(1, { name: str('e'.repeat(200)), category: str('c'.repeat(100)) })), 200);
  assert.equal(await write(`${B}/exercises/1`, ivy, exercise(1, { category: str('c'.repeat(101)) })), 403);
  assert.equal(await write(`${B}/exercises/1`, ivy, exercise(1, { isBodyweight: str('oui') })), 403);
  assert.equal(await write(`${B}/exercises/1`, ivy, exercise(1, { id: dbl(1.5) })), 403);
});

test('objectifs : types et longueurs', async () => {
  assert.equal(await write(`${B}/goals/g`, ivy, goal('g')), 200);
  assert.equal(await write(`${B}/goals/g`, ivy, goal('g', { targetReps: dbl(1.5) })), 403);
  assert.equal(await write(`${B}/goals/g`, ivy, goal('g', { name: str('g'.repeat(201)) })), 403);
  assert.equal(await write(`${B}/goals/g`, ivy, goal('g', { exactMatch: int(1) })), 403);
  assert.equal(await write(`${B}/goals/g`, ivy, goal('g', { linkedExerciseId: dbl(1) })), 403);
});

test('métadonnées de sauvegarde : empreintes de 100 caractères au plus', async () => {
  assert.equal(await write(B, ivy, doc({ fingerprint: str('f'.repeat(100)), created_at: int(1) })), 200);
  assert.equal(await write(B, ivy, doc({ fingerprint_v4: str('f'.repeat(101)) })), 403);
  assert.equal(await write(B, ivy, doc({ created_at: dbl(1.5) })), 403);
  assert.equal(await write(B, ivy, doc({ currentBodyweightKg: str('80') })), 403);
});

test('favoris : 20 000 au plus', async () => {
  const ids = (n) => list(Array.from({ length: n }, (_, i) => int(i)));
  assert.equal(await write(B, ivy, doc({ favorite_record_ids: ids(20000) })), 200);
  assert.equal(await write(B, ivy, doc({ favorite_record_ids: ids(20001) })), 403);
});

test('document racine : bornes des listes, des champs et des textes', async () => {
  const ids = (n) => list(Array.from({ length: n }, (_, i) => str(`b${i}`)));
  assert.equal(await write('users/limits-ivy', ivy, doc({ retired_backups: ids(200), pending_backups: ids(200) })), 200);
  assert.equal(await write('users/limits-ivy', ivy, doc({ retired_backups: ids(201) })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ pending_backups: ids(201) })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ retired_backups: str('b1') })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ counts: int(3) })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ email: str(`${'e'.repeat(308)}@example.inv`) })), 200, '320 caractères');
  assert.equal(await write('users/limits-ivy', ivy, doc({ email: str(`${'e'.repeat(309)}@example.inv`) })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ active_backup: str('a'.repeat(65)) })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ timezone: str('t'.repeat(65)) })), 403);
  assert.equal(await write('users/limits-ivy', ivy, doc({ has_data: str('oui') })), 403);
  const fields = (n) => Object.fromEntries(Array.from({ length: n }, (_, i) => [`f${i}`, int(i)]));
  assert.equal(await write('users/limits-ivy', ivy, doc(fields(20))), 200);
  assert.equal(await write('users/limits-ivy', ivy, doc(fields(21))), 403);
});

test("personne n'écrit dans les données d'un autre utilisateur, même valides", async () => {
  assert.equal(await write('users/limits-ivy', jack, doc({ has_data: bool(true) })), 403);
  assert.equal(await write(`${B}/records/9`, jack, record(9)), 403);
  assert.equal(await write('users/limits-ivy/records/9', jack, record(9)), 403);
  assert.equal(await write('users/limits-ivy/backups/b1', admin, doc({ fingerprint: str('x') })), 403, "même un administrateur");
  assert.equal(await read('users/limits-ivy', admin), 403);
});

test('intégrations retirées : lecture et suppression par le propriétaire, aucune écriture', async () => {
  assert.equal(await write('users/limits-ivy/integrations/chatgpt/sub/1', OWNER, doc({ x: int(1) })), 200);
  assert.equal(await write('users/limits-ivy/integrations/chatgpt', ivy, doc({ enabled: bool(true) })), 403);
  assert.equal(await read('users/limits-ivy/integrations/chatgpt/sub/1', jack), 403);
  assert.equal(await read('users/limits-ivy/integrations/chatgpt/sub/1', ivy), 200);
  assert.equal(await remove('users/limits-ivy/integrations/chatgpt/sub/1', ivy), 200);
});

test('anciens grants : seul le propriétaire désigné les lit ou les efface', async () => {
  assert.equal(await write('chatgpt_grants/g-limits-ivy', OWNER, doc({ ownerUid: str('limits-ivy') })), 200);
  assert.equal(await read('chatgpt_grants/g-limits-ivy', jack), 403);
  assert.equal(await read('chatgpt_grants/g-limits-ivy', null), 403);
  assert.equal(await read('chatgpt_grants/g-limits-ivy', ivy), 200);
  assert.equal(await write('chatgpt_grants/g-limits-ivy', ivy, doc({ ownerUid: str('limits-ivy') })), 403);
  assert.equal(await read('chatgpt_grants/absent', ivy), 403, 'document inexistant');
  assert.equal(await remove('chatgpt_grants/g-limits-ivy', ivy), 200);
});

test('configuration de mise à jour : versions, longueurs et suppression', async () => {
  const config = (fields = {}) => doc({ targetVersion: str('v1.2.3'), updateType: str('soft'), ...fields });
  assert.equal(await write('app_config/update', admin, config()), 200);
  assert.equal(await write('app_config/update', admin, config({ targetVersion: str('2') })), 200);
  assert.equal(await write('app_config/update', admin, config({ targetVersion: str('1.2.3.4') })), 403);
  assert.equal(await write('app_config/update', admin, config({ targetVersion: int(2) })), 403);
  assert.equal(await write('app_config/update', admin, config({ downloadUrl: str('') })), 200, 'lien vide pour une mise à jour facultative');
  assert.equal(await write('app_config/update', admin, config({ downloadUrl: str('javascript:alert(1)') })), 403);
  assert.equal(await write('app_config/update', admin, config({ title: str('t'.repeat(200)) })), 200);
  assert.equal(await write('app_config/update', admin, config({ title: str('t'.repeat(201)) })), 403);
  assert.equal(await write('app_config/update', admin, config({ message: str('m'.repeat(2001)) })), 403);
  assert.equal(await write('app_config/update', admin, config({ whatsNew: str('w'.repeat(10001)) })), 403);
  assert.equal(await write('app_config/update', admin, config({ title: nul() })), 200);
  assert.equal(await remove('app_config/update', ivy), 403);
  assert.equal(await remove('app_config/update', null), 403);
  assert.equal(await remove('app_config/update', admin), 200);
  assert.equal(await read('app_config/update', null), 404, 'supprimée');
  assert.equal(await write('app_config/update', admin, config()), 200);
});

test("un administrateur anonyme par custom claim n'a aucun droit", async () => {
  const anonymousAdmin = token('anon-admin', { provider: 'anonymous', claims: { admin: true } });
  assert.equal(await write('app_config/update', anonymousAdmin, doc({ targetVersion: str('v1') })), 403);
  assert.equal(await read('app_config/admins', anonymousAdmin), 403);
  const falseClaim = token('false-admin', { email: 'x@example.invalid', claims: { admin: 'true' } });
  assert.equal(await write('app_config/update', falseClaim, doc({ targetVersion: str('v1') })), 403, 'claim textuel refusé');
});

test("l'acceptation des conditions n'est pas modifiable par une écriture simple", async () => {
  // Sans horodatage serveur, accepted_at ne vaut jamais request.time.
  const acceptance = map({ terms_version: str('1.0'), privacy_version: str('1.0'), accepted_at: { timestampValue: '2020-01-01T00:00:00Z' } });
  assert.equal(await write('users/limits-jack', jack, doc({ legal_acceptance: acceptance })), 403);
});
