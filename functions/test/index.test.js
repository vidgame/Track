'use strict';

// Déclencheur reclaimRetiredBackups avec Firebase simulé : aucune connexion, aucun émulateur.
const test = require('node:test');
const assert = require('node:assert/strict');

const calls = { deleted: [], updates: [], logs: [], options: null };
let handler;
let currentRoot;

function fake(id, exports) {
  require.cache[require.resolve(id)] = { id, filename: id, loaded: true, exports };
}

fake('firebase-functions/v2/firestore', {
  onDocumentWritten(options, fn) {
    calls.options = options;
    handler = fn;
    return fn;
  },
});
fake('firebase-functions', {
  logger: {
    info: (message, data) => calls.logs.push({ message, data }),
    error: (message, data) => calls.logs.push({ message, data }),
  },
});
const callables = {};
class FakeHttpsError extends Error {
  constructor(code, message, details) {
    super(message);
    this.code = code;
    this.details = details;
  }
}
fake('firebase-functions/v2/https', {
  HttpsError: FakeHttpsError,
  onCall(options, fn) {
    const callable = (request) => fn(request);
    callable.options = options;
    return callable;
  },
});
fake('firebase-admin/app', { initializeApp: () => {} });
fake('firebase-admin/firestore', {
  FieldValue: { arrayRemove: (...ids) => ({ arrayRemove: ids }) },
  getFirestore: () => ({
    recursiveDelete: async (ref) => calls.deleted.push(ref.path),
    runTransaction: async (fn) =>
      fn({
        get: async () => ({ exists: currentRoot !== undefined, get: (field) => currentRoot?.[field] }),
        update: (ref, data) => calls.updates.push({ path: ref.path, data }),
      }),
  }),
});

const userRef = {
  path: 'users/u1',
  collection: (name) => ({ doc: (id) => ({ path: `users/u1/${name}/${id}` }) }),
};

function event(after) {
  return {
    params: { uid: 'u1' },
    data: after === undefined ? { after: { exists: false } } : { after: { exists: true, ref: userRef, data: () => after } },
  };
}

function reset(root) {
  calls.deleted = [];
  calls.updates = [];
  calls.logs = [];
  currentRoot = root;
}

const functionsModule = require('../index.js');

test('le déclencheur écoute users/{uid} en Europe, sans nouvelle tentative', () => {
  assert.equal(calls.options.document, 'users/{uid}');
  assert.equal(calls.options.region, 'europe-west1');
  assert.equal(calls.options.retry, false);
  assert.equal(typeof handler, 'function');
});

test('document supprimé ou événement sans données : rien ne se passe', async () => {
  reset(undefined);
  await handler(event(undefined));
  await handler({ params: { uid: 'u1' }, data: undefined });
  assert.deepEqual(calls.deleted, []);
  assert.deepEqual(calls.updates, []);
});

test('efface chaque sauvegarde retirée puis la retire de la liste', async () => {
  const root = { active_backup: 'live', retired_backups: ['old1', 'live', 'old2'] };
  reset(root);
  await handler(event(root));
  assert.deepEqual(calls.deleted, ['users/u1/backups/old1', 'users/u1/backups/old2']);
  assert.deepEqual(calls.updates, [
    { path: 'users/u1', data: { retired_backups: { arrayRemove: ['old1'] } } },
    { path: 'users/u1', data: { retired_backups: { arrayRemove: ['old2'] } } },
  ]);
  assert.equal(calls.logs.length, 2);
  assert.deepEqual(calls.logs[0].data, { uid: 'u1', backup: 'old1' });
});

test("une sauvegarde redevenue active entre-temps n'est pas retirée de la liste", async () => {
  reset({ active_backup: 'old1' });
  await handler(event({ active_backup: 'live', retired_backups: ['old1'] }));
  assert.deepEqual(calls.updates, []);
});

test('document racine disparu pendant le nettoyage : aucune mise à jour', async () => {
  reset(undefined);
  await handler(event({ retired_backups: ['a'] }));
  assert.deepEqual(calls.deleted, ['users/u1/backups/a']);
  assert.deepEqual(calls.updates, []);
});

test('rien à effacer : aucune écriture', async () => {
  reset({ active_backup: 'a', retired_backups: ['a'] });
  await handler(event({ active_backup: 'a', retired_backups: ['a'] }));
  assert.deepEqual(calls.deleted, []);
  assert.deepEqual(calls.updates, []);
});

test('fonctions Amis : connexion non anonyme exigée, erreurs traduites', async () => {
  const names = Object.keys(functionsModule).filter((name) => name.startsWith('social'));
  assert.deepEqual(names.sort(), ['socialLeave', 'socialPublish', 'socialRegenerateCode', 'socialRemove',
    'socialReport', 'socialRespond', 'socialSendRequest', 'socialSetup']);
  for (const name of names) assert.equal(functionsModule[name].options.region, 'europe-west1');
  const call = functionsModule.socialRemove;
  await assert.rejects(call({ data: { uid: 'x' } }), (e) => e.code === 'unauthenticated');
  await assert.rejects(call({ auth: { uid: 'g', token: { firebase: { sign_in_provider: 'anonymous' } } }, data: { uid: 'x' } }),
    (e) => e.code === 'unauthenticated');
  await assert.rejects(call({ auth: { uid: 'a', token: { firebase: { sign_in_provider: 'google.com' } } }, data: { uid: 'a/b' } }),
    (e) => e.code === 'invalid-argument' && e.details.reason === 'invalid-user');
});
