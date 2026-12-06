'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { backupsToDelete } = require('../cleanup');

test('efface les sauvegardes retirées, jamais la sauvegarde active', () => {
  assert.deepEqual(
    backupsToDelete({ active_backup: 'b', retired_backups: ['a', 'b', 'c', 'a'] }),
    ['a', 'c'],
  );
});

test('ignore les documents sans liste ou avec des valeurs invalides', () => {
  assert.deepEqual(backupsToDelete(undefined), []);
  assert.deepEqual(backupsToDelete({ retired_backups: 'a' }), []);
  assert.deepEqual(backupsToDelete({ retired_backups: [42, '', 'x/y', 'z'.repeat(65), 'ok'] }), ['ok']);
});
