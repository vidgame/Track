import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
const require = createRequire(import.meta.url);
const { fingerprint } = require('../electron/snapshot-integrity.cjs');
function client(fetch, shell = {}) {
  const context = {
    module: { exports: {} },
    require: (n) =>
      n === './firebase-config.json'
        ? { apiKey: 'test-api-key', projectId: 'demo-track' }
        : n === 'electron'
          ? { shell }
          : n === './snapshot-integrity.cjs'
            ? require('../electron/snapshot-integrity.cjs')
            : require(n),
    fetch,
    AbortSignal,
    URLSearchParams,
    URL,
    Buffer,
    setTimeout,
    clearTimeout,
    console,
    __dirname: fileURLToPath(new URL('../electron/', import.meta.url)),
  };
  vm.runInNewContext(readFileSync(new URL('../electron/cloud.cjs', import.meta.url), 'utf8'), context);
  return context.module.exports;
}
function value(v) {
  return fields({ v }).fields.v;
}
function fields(x) {
  return {
    fields: Object.fromEntries(
      Object.entries(x).map(([k, v]) => [
        k,
        Array.isArray(v)
          ? { arrayValue: { values: v.map(value) } }
          : v === null
            ? { nullValue: null }
            : typeof v === 'string'
              ? { stringValue: v }
              : typeof v === 'number'
                ? { integerValue: String(v) }
                : typeof v === 'boolean'
                  ? { booleanValue: v }
                  : { mapValue: fields(v) },
      ]),
    ),
  };
}
const auth = { uid: 'user', idToken: 'test', refreshToken: 'refresh', expiresAt: Date.now() + 3600000 };
const rootUrl =
  'https://firestore.googleapis.com/v1/projects/demo-track/databases/(default)/documents/users/user';
const exercise = { id: 1, name: 'Test', category: 'Dos' };
const record = { id: 1, exerciseId: 1, date: 1700000000000, weight: 40, reps: 5 };
function fake(routes) {
  const calls = [];
  const fetch = async (url, options) => {
    calls.push({ url: String(url), options });
    let value = routes[String(url)];
    if (typeof value === 'function') value = value();
    if (value === undefined) throw Error('Unexpected request ' + url);
    return {
      ok: !value.status || value.status === 200,
      status: value.status || 200,
      json: async () => value.body ?? value,
    };
  };
  return { calls, fetch };
}
test('cloud reader paginates legacy data, supplies IDs, and performs GET only', async () => {
  const { id: ignored, ...withoutId } = record;
  const { fetch, calls } = fake({
    [rootUrl]: fields({ last_sync: 1700000000000 }),
    [rootUrl + '/exercises?pageSize=1000']: { documents: [{ ...fields(exercise), name: 'exercises/1' }] },
    [rootUrl + '/records?pageSize=1000']: {
      documents: [{ ...fields(withoutId), name: 'records/1' }],
      nextPageToken: 'next',
    },
    [rootUrl + '/records?pageSize=1000&pageToken=next']: { documents: [] },
    [rootUrl + '/goals?pageSize=1000']: {},
  });
  // Real documents omit a missing id rather than storing undefined.
  const wrapped = async (u, o) => {
    const r = await fetch(u, o);
    const j = await r.json();
    for (const d of j.documents || []) if (d.fields?.id === undefined) delete d.fields.id;
    return { ...r, json: async () => j };
  };
  const result = await client(wrapped).readCloud(auth);
  assert.equal(result.data.records.length, 1);
  assert.equal(result.data.records[0].id, 1);
  assert.equal(result.data.exercises[0].name, 'Test');
  assert.ok(calls.every((c) => !c.options.method));
  assert.ok(calls.every((c) => c.options.headers.Authorization === 'Bearer test'));
});
test('versioned data is selected and differing historical data preserved', async () => {
  const routes = {
    [rootUrl]: fields({
      active_backup: 'v1',
      last_sync: 1700000000000,
      counts: { exercises: 1, records: 1, goals: 0 },
    }),
  };
  for (const parent of [rootUrl, rootUrl + '/backups/v1']) {
    routes[parent + '/exercises?pageSize=1000'] = { documents: [fields(exercise)] };
    routes[parent + '/records?pageSize=1000'] = {
      documents: [fields({ ...record, weight: parent === rootUrl ? 30 : 40 })],
    };
    routes[parent + '/goals?pageSize=1000'] = {};
  }
  routes[rootUrl + '/backups/v1'] = fields({
    fingerprint: fingerprint({ exercises: [exercise], records: [record], goals: [] }, 1),
  });
  const result = await client(fake(routes).fetch).readCloud(auth);
  assert.equal(result.data.records[0].weight, 40);
  assert.equal(result.alternative.records[0].weight, 30);
});
test('cloud pointer changes reject inconsistent snapshots', async () => {
  let n = 0;
  const routes = { [rootUrl]: () => fields({ last_sync: ++n }) };
  for (const k of ['exercises', 'records', 'goals']) routes[rootUrl + '/' + k + '?pageSize=1000'] = {};
  await assert.rejects(() => client(fake(routes).fetch).readCloud(auth), /changé/);
});
test('permission errors are actionable', async () => {
  await assert.rejects(
    () => client(fake({ [rootUrl]: { status: 403, body: {} } }).fetch).readCloud(auth),
    /même compte Google/,
  );
});

function versionedRoutes(data, legacy, metadata) {
  const routes = {
    [rootUrl]: fields({ active_backup: 'v2', last_sync: 1700000000000 }),
    [rootUrl + '/backups/v2']: fields(metadata),
  };
  for (const [parent, snapshot] of [
    [rootUrl, legacy],
    [rootUrl + '/backups/v2', data],
  ])
    for (const key of ['exercises', 'records', 'goals'])
      routes[parent + '/' + key + '?pageSize=1000'] = { documents: snapshot[key].map(fields) };
  return routes;
}
test('historical changes to exercises without any sets are still offered', async () => {
  const data = { exercises: [exercise], records: [], goals: [] },
    legacy = { ...data, exercises: [{ ...exercise, name: 'Ancien nom' }] };
  const result = await client(
    fake(
      versionedRoutes(data, legacy, { fingerprint_v2: fingerprint(data), fingerprint: fingerprint(data, 1) }),
    ).fetch,
  ).readCloud(auth);
  assert.equal(result.alternative.exercises[0].name, 'Ancien nom');
});
test('matching valid v1 cannot mask corrupted v2 metadata', async () => {
  const data = { exercises: [exercise], records: [record], goals: [] };
  await assert.rejects(
    () =>
      client(
        fake(versionedRoutes(data, data, { fingerprint: fingerprint(data, 1), fingerprint_v2: 'v2:invalid' }))
          .fetch,
      ).readCloud(auth),
    /Empreinte/,
  );
});
test('modified content with an unchanged fingerprint is refused', async () => {
  const data = { exercises: [exercise], records: [record], goals: [] },
    altered = { ...data, records: [{ ...record, weight: 99 }] };
  await assert.rejects(
    () =>
      client(fake(versionedRoutes(altered, data, { fingerprint: fingerprint(data, 1) })).fetch).readCloud(
        auth,
      ),
    /Empreinte/,
  );
});

test('current profile weight is restored from cloud metadata and covered by integrity', async () => {
  const legacy = { exercises: [exercise], records: [record], goals: [] };
  const data = { ...legacy, currentBodyweightKg: 72.35 };
  const metadata = {
    currentBodyweightKg: 72.35,
    fingerprint: fingerprint(data, 1),
    fingerprint_v2: fingerprint(legacy),
    fingerprint_v3: fingerprint(data),
  };
  const result = await client(fake(versionedRoutes(data, legacy, metadata)).fetch).readCloud(auth);
  assert.equal(result.data.currentBodyweightKg, 72.35);
  assert.equal(result.alternative, null, 'profile metadata alone is not a divergence in legacy workouts');
  await assert.rejects(
    () =>
      client(fake(versionedRoutes(data, legacy, { ...metadata, currentBodyweightKg: 75 })).fetch).readCloud(
        auth,
      ),
    /Empreinte/,
  );
});

test('favorites published by Android are read from cloud metadata without affecting integrity', async () => {
  const legacy = { exercises: [exercise], records: [record], goals: [] };
  const metadata = {
    fingerprint: fingerprint(legacy, 1),
    fingerprint_v2: fingerprint(legacy),
    fingerprint_v4: 'v4:android',
    favorite_record_ids: [record.id, 999],
  };
  const result = await client(fake(versionedRoutes(legacy, legacy, metadata)).fetch).readCloud(auth);
  assert.deepEqual(result.data.favoriteRecordIds, [record.id], 'orphan favorites are dropped');
  assert.equal(result.alternative, null, 'favorites alone are not a divergence in legacy workouts');
});

test('old backups keep an unknown profile weight rather than inventing zero', async () => {
  const data = { exercises: [exercise], records: [record], goals: [] };
  const result = await client(
    fake(
      versionedRoutes(data, data, { fingerprint: fingerprint(data, 1), fingerprint_v2: fingerprint(data) }),
    ).fetch,
  ).readCloud(auth);
  assert.equal(result.data.currentBodyweightKg, undefined);
});
test('token refresh uses the token endpoint and preserves account identity', async () => {
  const { fetch, calls } = fake({
    'https://securetoken.googleapis.com/v1/token?key=test-api-key': {
      id_token: 'new',
      refresh_token: 'new-refresh',
      expires_in: '3600',
    },
  });
  const refreshed = await client(fetch).refresh({ ...auth, expiresAt: 0 });
  assert.equal(refreshed.uid, 'user');
  assert.equal(refreshed.idToken, 'new');
  assert.equal(calls[0].options.method, 'POST');
});
test(
  'loopback login serves only the nonce page and verifies Google tokens before returning',
  { timeout: 10000 },
  async () => {
    let opened;
    const urlReady = new Promise((resolve) => (opened = resolve));
    const c = client(
      async () => ({
        ok: true,
        json: async () => ({
          users: [
            {
              localId: 'owner',
              email: 'test@example.invalid',
              providerUserInfo: [{ providerId: 'google.com' }],
            },
          ],
        }),
      }),
      { openExternal: async (url) => opened(url) },
    );
    const pending = c.login();
    pending.catch(() => {});
    try {
      const url = new URL(await urlReady),
        page = await fetch(url);
      assert.equal(page.status, 200);
      assert.ok((await page.text()).includes('Continuer avec Google'));
      assert.equal((await fetch(url.origin + '/wrong')).status, 404);
      const endpoint = url.origin + '/complete' + url.pathname;
      assert.equal(
        (
          await fetch(endpoint, {
            method: 'POST',
            headers: { Origin: 'http://untrusted.invalid' },
            body: '{}',
          })
        ).status,
        404,
      );
      const complete = await fetch(endpoint, {
        method: 'POST',
        headers: { Origin: url.origin, 'Content-Type': 'application/json' },
        body: JSON.stringify({ idToken: 'verified-token', refreshToken: 'refresh' }),
      });
      assert.equal(complete.status, 200);
      const result = await pending;
      assert.equal(result.uid, 'owner');
      assert.equal(result.idToken, 'verified-token');
    } finally {
      c.cancelLogin();
    }
  },
);

test('an unchanged backup is not read again', async () => {
  const { fetch, calls } = fake({ [rootUrl]: fields({ active_backup: 'v3', last_sync: 1700000000000 }) });
  const previous = { uid: 'user', active: 'v3', lastSync: 1700000000000 };
  assert.equal((await client(fetch).readCloud(auth, previous)).unchanged, true);
  assert.equal(calls.length, 1);
  // Une autre synchro, un autre pointeur ou un autre compte relisent tout.
  for (const other of [
    { ...previous, lastSync: 1 },
    { ...previous, active: 'v2' },
    { ...previous, uid: 'other' },
  ])
    await assert.rejects(
      () =>
        client(
          fake({ [rootUrl]: fields({ active_backup: 'v3', last_sync: 1700000000000 }) }).fetch,
        ).readCloud(auth, other),
      /Unexpected request/,
    );
});
