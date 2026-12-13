// Règles de la fonction Amis : aucun client n'écrit, seuls les amis lisent les records partagés.
import test, { before } from 'node:test';
import assert from 'node:assert/strict';

import { OWNER, token, str, int, bool, list, map, doc, read, write, remove, base } from './helpers.mjs';

const alice = token('alice', { email: 'alice@example.invalid' });
const bob = token('bob', { email: 'bob@example.invalid' });
const carol = token('carol', { email: 'carol@example.invalid' });
const anonymousBob = token('bob', { provider: 'anonymous' });
const claimAdmin = token('claim-admin', { email: 'admin@example.invalid', claims: { admin: true } });

const profile = (friends) => doc({
  code: str('ABCDEFGH'), pseudo: str('Alice'), sharing: bool(true),
  friends: map(Object.fromEntries(friends.map((f) => [f, map({ pseudo: str(f), since: int(1) })]))),
});
const share = (readers) => doc({
  pseudo: str('Alice'), updatedAt: int(1), readers: list(readers.map(str)),
  records: list([map({ n: str('Squat'), c: str('Jambes'), b: bool(false), r: int(5), d: int(1700000000000) })]),
});
const report = () => doc({ reporter: str('bob'), reported: str('alice'), reason: str('insult'), status: str('open'), at: int(1) });

before(async () => {
  assert.equal(await write('social/alice', OWNER, profile(['bob'])), 200);
  assert.equal(await write('friend_codes/ABCDEFGH', OWNER, doc({ uid: str('alice') })), 200);
  assert.equal(await write('pr_shares/alice', OWNER, share(['bob'])), 200);
  assert.equal(await write('social_reports/bob_alice', OWNER, report()), 200);
});

test('profil social : lu par son propriétaire seulement, écrit par personne', async () => {
  assert.equal(await read('social/alice', alice), 200);
  assert.equal(await read('social/alice', bob), 403);
  assert.equal(await read('social/alice', null), 403);
  assert.equal(await write('social/alice', alice, profile(['bob', 'carol'])), 403);
  assert.equal(await write('social/carol', carol, profile(['alice'])), 403);
  assert.equal(await remove('social/alice', alice), 403);
});

test('on ne peut pas se rajouter dans la liste d\'amis de quelqu\'un', async () => {
  assert.equal(await write('social/alice', carol, profile(['bob', 'carol'])), 403);
  assert.equal(await write('pr_shares/alice', carol, share(['bob', 'carol'])), 403);
});

test('codes ami : ni lus ni écrits, pas d\'énumération', async () => {
  assert.equal(await read('friend_codes/ABCDEFGH', alice), 403);
  assert.equal(await read('friend_codes/ABCDEFGH', bob), 403);
  assert.equal(await write('friend_codes/ZZZZZZZZ', bob, doc({ uid: str('bob') })), 403);
  const listing = await fetch(`${base}friend_codes`, { headers: { Authorization: `Bearer ${bob}` } });
  assert.equal(listing.status, 403);
});

test('records partagés : propriétaire et amis seulement', async () => {
  assert.equal(await read('pr_shares/alice', alice), 200);
  assert.equal(await read('pr_shares/alice', bob), 200);
  assert.equal(await read('pr_shares/alice', carol), 403);
  assert.equal(await read('pr_shares/alice', anonymousBob), 403);
  assert.equal(await read('pr_shares/alice', null), 403);
  assert.equal(await read('pr_shares/nobody', bob), 403);
});

test('records partagés : aucune écriture client, même par le propriétaire (texte non modéré)', async () => {
  assert.equal(await write('pr_shares/alice', alice, share(['bob'])), 403);
  assert.equal(await write('pr_shares/bob', bob, share(['alice'])), 403);
  assert.equal(await remove('pr_shares/alice', bob), 403);
});

test('records partagés : pas de parcours de la collection', async () => {
  const listing = await fetch(`${base}pr_shares`, { headers: { Authorization: `Bearer ${bob}` } });
  assert.equal(listing.status, 403);
});

test('signalements : invisibles pour les utilisateurs, statut modifiable par un admin', async () => {
  assert.equal(await read('social_reports/bob_alice', bob), 403);
  assert.equal(await read('social_reports/bob_alice', alice), 403);
  assert.equal(await write('social_reports/carol_alice', carol, report()), 403);
  assert.equal(await read('social_reports/bob_alice', claimAdmin), 200);
  assert.equal(await write('social_reports/bob_alice', claimAdmin, doc({ ...report().fields, status: str('reviewed') })), 200);
  assert.equal(await write('social_reports/bob_alice', claimAdmin, doc({ ...report().fields, reason: str('spam') })), 403);
  assert.equal(await remove('social_reports/bob_alice', claimAdmin), 403);
});
