// Announces a GitHub release of Track in Firestore (app_config/update), the document read by Track ≤ 1.1.
// Uses the account of the Firebase CLI on this PC (« firebase login »): no admin screen, no service account.
//
//   node tools/track-announce.mjs --check                  authenticates and prints the current announcement
//   node tools/track-announce.mjs --file announce.json     replaces the announcement with the file's fields
//
// The file holds: targetVersion, downloadUrl, title, message, whatsNew, updateType, recommendedReminderDays, currentVersion.
import { execSync } from 'node:child_process';
import { createRequire } from 'node:module';
import { readFileSync } from 'node:fs';
import path from 'node:path';

const PROJECT = process.env.TRACK_FIREBASE_PROJECT || 'track-44dc4';
const DOC_URL = `https://firestore.googleapis.com/v1/projects/${PROJECT}/databases/(default)/documents/app_config/update`;
const SCOPES = ['email', 'openid', 'https://www.googleapis.com/auth/cloud-platform'];

function fail(message, hint = '') {
  console.error(`ERREUR : ${message}`);
  if (hint) console.error(`Que faire : ${hint}`);
  process.exit(1);
}

async function accessToken() {
  let root;
  try { root = execSync('npm root -g', { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim(); } catch { root = ''; }
  const require = createRequire(import.meta.url);
  let auth;
  try { auth = require(path.join(root, 'firebase-tools', 'lib', 'auth.js')); } catch {
    fail('Firebase CLI introuvable.', 'Installe-la avec « npm install -g firebase-tools », puis « firebase login ».');
  }
  const account = auth.getGlobalDefaultAccount();
  if (!account?.tokens?.refresh_token) fail('Firebase CLI n\'est connectée à aucun compte.', 'Lance « firebase login » dans un terminal.');
  try {
    const token = await auth.getAccessToken(account.tokens.refresh_token, SCOPES);
    return { token: token.access_token, email: account.user?.email || '' };
  } catch (error) {
    fail(`Connexion Firebase impossible : ${error.message}`, 'Lance « firebase login --reauth » dans un terminal.');
  }
}

const field = (value) => typeof value === 'number' ? { integerValue: String(value) } : { stringValue: String(value ?? '') };

const args = process.argv.slice(2);
const { token, email } = await accessToken();
const headers = { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json', 'x-goog-user-project': PROJECT };

if (args[0] === '--check') {
  const response = await fetch(DOC_URL, { headers });
  if (response.status === 404) { console.log(`Compte ${email} : aucune annonce Firestore.`); process.exit(0); }
  if (!response.ok) fail(`Lecture Firestore refusée (HTTP ${response.status}) : ${(await response.text()).slice(0, 300)}`,
    `Vérifie que ${email} est propriétaire ou éditeur du projet Firebase ${PROJECT}.`);
  const doc = await response.json();
  const f = doc.fields || {};
  console.log(`Compte ${email} : annonce actuelle ${f.targetVersion?.stringValue || '?'} (${f.updateType?.stringValue || 'soft'}) → ${f.downloadUrl?.stringValue || ''}`);
  process.exit(0);
}

if (args[0] !== '--file' || !args[1]) fail('Usage : node tools/track-announce.mjs --check | --file announce.json');
const data = JSON.parse(readFileSync(args[1], 'utf8').replace(/^﻿/, ''));
if (!/^v\d+(\.\d+)*$/.test(data.targetVersion || '')) fail(`Version invalide : ${data.targetVersion}`);
if (!/^https:\/\/github\.com\//.test(data.downloadUrl || '')) fail(`Lien de téléchargement invalide : ${data.downloadUrl}`);
const body = {
  fields: {
    targetVersion: field(data.targetVersion),
    currentVersion: field(data.currentVersion || ''),
    downloadUrl: field(data.downloadUrl),
    title: field(data.title || 'Mise à jour disponible'),
    message: field(data.message || 'Une nouvelle version est disponible.'),
    whatsNew: field(data.whatsNew || ''),
    updateType: field(data.updateType === 'mandatory' ? 'mandatory' : 'soft'),
    recommendedReminderDays: field(Math.max(1, Number(data.recommendedReminderDays) || 3)),
    updatedByEmail: field(email),
    updatedAt: { timestampValue: new Date().toISOString() },
  },
};
// PATCH without updateMask replaces the whole document, like the admin screen's set().
const response = await fetch(DOC_URL, { method: 'PATCH', headers, body: JSON.stringify(body) });
if (!response.ok) fail(`Écriture Firestore refusée (HTTP ${response.status}) : ${(await response.text()).slice(0, 300)}`,
  `Vérifie que ${email} est propriétaire ou éditeur du projet Firebase ${PROJECT}.`);
console.log(`Annonce Firestore mise à jour : ${data.targetVersion} (compte ${email}).`);
