'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { censor, cleanName } = require('../moderation');
const vectors = require('./moderation-vectors.json');
const blocklist = require('../moderation/blocklist.json');

test('cas partagés avec l\'application : censure', () => {
  for (const [input, expected] of vectors.censor) assert.equal(censor(input), expected, input);
});

test('cas partagés avec l\'application : nettoyage des noms', () => {
  for (const [input, max, expected] of vectors.clean) assert.equal(cleanName(input, max), expected, input);
});

test('la censure garde la longueur et les espaces, et est stable', () => {
  for (const [input] of vectors.censor) {
    const once = censor(input);
    assert.equal(once.length, input.normalize('NFC').length);
    assert.equal(censor(once), once);
  }
});

test('chaque terme de la liste est censuré seul', () => {
  for (const term of blocklist.terms) {
    assert.doesNotMatch(censor(term), /[\p{L}\p{N}]/u, term);
  }
});

test('la liste garde son attribution (CC BY 4.0)', () => {
  assert.match(blocklist.license, /CC BY 4\.0/);
  assert.match(blocklist.source, /LDNOOBW/);
});

test('entrées invalides', () => {
  assert.equal(censor(undefined), '');
  assert.equal(cleanName(42, 40), '');
  assert.equal(cleanName('🔥🔥', 40), '');
});
