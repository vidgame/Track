import test from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { fingerprint, verifySnapshot } = require('../electron/snapshot-integrity.cjs');
const data = {
  exercises: [{ id: 1, name: 'Squat été', category: 'Jambes', bodyweightKg: 72.35 }],
  records: [
    { id: 2, exerciseId: 1, date: 1700000000000, weight: 0.1, reps: 5, bodyweightKg: 72.35, note: null },
  ],
  goals: [],
};
test('typed hash is identical to the Android golden including binary32 and UTF-8', () => {
  assert.equal(fingerprint(data), 'v2:2e6ae7247cc357b78b5b992727f11be30d1541e88d2f228137c6f41e40612c7b');
  assert.equal(fingerprint(data, 1), '1238c84ee19af44aba46b45669b8808df7c8db2ada771cb951ae6dca4093e35b');
});
test('both old and additive new backups are verified; altered content is rejected', () => {
  verifySnapshot(data, { fingerprint: fingerprint(data, 1) });
  verifySnapshot(data, { fingerprint: fingerprint(data, 1), fingerprint_v2: fingerprint(data) });
  const altered = { ...data, records: [{ ...data.records[0], weight: 100 }] };
  assert.throws(() => verifySnapshot(altered, { fingerprint: fingerprint(data, 1) }), /historique invalide/);
  assert.throws(() => verifySnapshot(altered, { fingerprint_v2: fingerprint(data) }), /invalide/);
  assert.throws(() => verifySnapshot(data, {}), /historique invalide/);
});
test('null and literal null differ under v2 even when legacy hashes collide', () => {
  const literal = { ...data, records: [{ ...data.records[0], note: '<null>' }] };
  assert.equal(fingerprint(data, 1), fingerprint(literal, 1));
  assert.notEqual(fingerprint(data), fingerprint(literal));
});

test('optional profile weight is protected by v3 while older workout hashes remain compatible', () => {
  const withWeight = { ...data, currentBodyweightKg: 72.35 };
  assert.notEqual(fingerprint(withWeight), fingerprint(data));
  assert.equal(fingerprint(withWeight, 1), fingerprint(data, 1));
  assert.ok(fingerprint(withWeight).startsWith('v3:'));
  const metadata = {
    fingerprint: fingerprint(data, 1),
    fingerprint_v2: fingerprint(data),
    fingerprint_v3: fingerprint(withWeight),
  };
  verifySnapshot(withWeight, metadata);
  assert.throws(() => verifySnapshot({ ...withWeight, currentBodyweightKg: 75 }, metadata), /invalide/);
  assert.throws(() => verifySnapshot(withWeight, { fingerprint_v2: fingerprint(data) }), /manquante/);
  verifySnapshot(data, metadata.fingerprint_v2 ? { fingerprint_v2: metadata.fingerprint_v2 } : {});
  for (const currentBodyweightKg of [-1, Infinity, NaN, '72', 1e99])
    assert.throws(() => fingerprint({ ...data, currentBodyweightKg }), /invalide/);
});
test('order is irrelevant and numeric record IDs sort numerically', () => {
  const expanded = { ...data, records: [data.records[0], { ...data.records[0], id: 10, note: 'été' }] };
  assert.equal(fingerprint(expanded), fingerprint({ ...expanded, records: [...expanded.records].reverse() }));
});
test('legacy hashes preserve Java rounding ties, subnormals, exponents and signed zero', () => {
  for (const [bits, hash] of [
    ['00000001', '9e39879842c3579293006e1e69693817ea2182078c4aa7eba09f57b66fe77616'],
    ['00800000', '191261f0399f8a24d2f26d3a58c23b0e840a105ca861cc1ce183f4a9aed1647b'],
    ['7f7fffff', 'dc46df81563030bd9c0f7a0b0e4cee8d6d3c4c027710140f9a2a20a9e0f09ca4'],
    ['38d1b717', '9dc208ef3ea4078a83c4ab2c1db3be007999c503ed852417bb76edce6964dee8'],
    ['80000000', '2695ecc24ed614bfe7e0bb1b9f2853946c3b2aee336ea650e2539d9d3a117581'],
    ['43c37a00', '9179cc05a6f20d69aa35ebc2c6ac8c6a5ba8360381c6a0d4917d66679f26fae8'],
  ]) {
    const sample = {
      exercises: [{ id: 1, name: 'Test', category: 'Dos' }],
      records: [
        { id: 1, exerciseId: 1, date: 1000, weight: Buffer.from(bits, 'hex').readFloatBE(), reps: 5 },
      ],
      goals: [],
    };
    assert.equal(fingerprint(sample, 1), hash, bits);
  }
});
