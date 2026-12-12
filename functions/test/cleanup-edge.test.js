'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { backupsToDelete } = require('../cleanup');

test('document vide, null ou sans champ : rien à effacer', () => {
  assert.deepEqual(backupsToDelete(null), []);
  assert.deepEqual(backupsToDelete({}), []);
  assert.deepEqual(backupsToDelete({ active_backup: 'a' }), []);
  assert.deepEqual(backupsToDelete({ retired_backups: [] }), []);
  assert.deepEqual(backupsToDelete({ retired_backups: null }), []);
  assert.deepEqual(backupsToDelete({ retired_backups: { 0: 'a', length: 1 } }), [], 'un objet semblable à un tableau est refusé');
});

test('longueur maximale : 64 caractères acceptés, 65 refusés', () => {
  const max = 'a'.repeat(64);
  assert.deepEqual(backupsToDelete({ retired_backups: [max, `${max}b`] }), [max]);
});

test('aucun chemin ni valeur non textuelle ne passe', () => {
  const values = ['../x', '/', 'a/b', null, undefined, 7, true, {}, ['a'], 'ok'];
  assert.deepEqual(backupsToDelete({ retired_backups: values }), ['ok']);
});

test('active_backup non textuelle : aucune sauvegarde protégée par erreur, aucune ignorée', () => {
  assert.deepEqual(backupsToDelete({ active_backup: 42, retired_backups: ['42', 'b'] }), ['42', 'b']);
  assert.deepEqual(backupsToDelete({ active_backup: null, retired_backups: ['a'] }), ['a']);
});

test('la sauvegarde active est protégée même répétée', () => {
  assert.deepEqual(backupsToDelete({ active_backup: 'x', retired_backups: ['x', 'x', 'x'] }), []);
});

test("l'ordre de première apparition est conservé et les doublons retirés", () => {
  assert.deepEqual(backupsToDelete({ retired_backups: ['c', 'a', 'c', 'b', 'a'] }), ['c', 'a', 'b']);
});

test("l'entrée n'est pas modifiée", () => {
  const root = Object.freeze({ active_backup: 'a', retired_backups: Object.freeze(['a', 'b']) });
  assert.deepEqual(backupsToDelete(root), ['b']);
});
