const http = require('node:http');
const fs = require('node:fs/promises');
const path = require('node:path');
const crypto = require('node:crypto');
const { fingerprint, verifySnapshot } = require('./snapshot-integrity.cjs');
const { shell } = require('electron');
// Configuration cliente Firebase, non versionnée : copier firebase-config.example.json en firebase-config.json.
const CONFIG = (() => {
  let c = {};
  try {
    c = require('./firebase-config.json');
  } catch {}
  return {
    apiKey: c.apiKey || '',
    projectId: c.projectId || '',
    authDomain: c.authDomain || (c.projectId ? `${c.projectId}.firebaseapp.com` : ''),
  };
})();
function requireConfig() {
  if (!CONFIG.apiKey || !CONFIG.projectId)
    throw Error(
      'Configuration Firebase manquante : crée electron/firebase-config.json à partir de firebase-config.example.json.',
    );
}
let loginCancel = null;
function cancelLogin() {
  loginCancel?.();
}
async function login() {
  requireConfig();
  cancelLogin();
  return new Promise((resolve, reject) => {
    const nonce = crypto.randomBytes(32).toString('hex');
    let settled = false;
    const finish = (error, value) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      server.close();
      server.closeAllConnections();
      loginCancel = null;
      error ? reject(error) : resolve(value);
    };
    const server = http.createServer(async (req, res) => {
      const origin = `http://localhost:${server.address().port}`;
      if (req.headers.host !== `localhost:${server.address().port}`) {
        res.writeHead(403).end();
        return;
      }
      res.setHeader('Cache-Control', 'no-store');
      res.setHeader('X-Content-Type-Options', 'nosniff');
      try {
        if (req.url === `/${nonce}` && req.method === 'GET') {
          const html = await fs.readFile(path.join(__dirname, '../auth/auth.html'), 'utf8');
          res.setHeader('Content-Type', 'text/html; charset=utf-8');
          res.setHeader(
            'Content-Security-Policy',
            `default-src 'none'; script-src 'self' https://apis.google.com; style-src 'unsafe-inline'; frame-src https://${CONFIG.authDomain} https://accounts.google.com; connect-src https://*.googleapis.com https://*.firebaseapp.com 'self'; img-src https: data:; form-action 'none'; base-uri 'none'`,
          );
          res.end(html.replace('__CONFIG__', JSON.stringify(CONFIG)).replace('__NONCE__', nonce));
        } else if (req.url === '/auth.bundle.js' && req.method === 'GET') {
          res.setHeader('Content-Type', 'text/javascript');
          res.end(await fs.readFile(path.join(__dirname, '../auth/auth.bundle.js')));
        } else if (
          req.url === `/complete/${nonce}` &&
          req.method === 'POST' &&
          req.headers.origin === origin
        ) {
          let body = '';
          for await (const chunk of req) {
            body += chunk;
            if (body.length > 30000) throw Error('Réponse trop volumineuse.');
          }
          const payload = JSON.parse(body);
          if (typeof payload.idToken !== 'string' || typeof payload.refreshToken !== 'string')
            throw Error('Réponse de connexion invalide.');
          const verify = await fetch(
            `https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=${CONFIG.apiKey}`,
            {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ idToken: payload.idToken }),
              signal: AbortSignal.timeout(20000),
            },
          );
          const user = (await verify.json()).users?.[0];
          if (!verify.ok || !user || !user.providerUserInfo?.some((p) => p.providerId === 'google.com'))
            throw Error('Compte Google Track non reconnu.');
          res.writeHead(200, { 'Content-Type': 'application/json' }).end('{}');
          finish(null, {
            idToken: payload.idToken,
            refreshToken: payload.refreshToken,
            uid: user.localId,
            email: user.email,
            expiresAt: Date.now() + 3500000,
          });
        } else res.writeHead(404).end();
      } catch (error) {
        res.writeHead(400).end('Connexion impossible.');
        finish(error);
      }
    });
    const timer = setTimeout(() => finish(Error('Connexion expirée après 3 minutes. Réessaie.')), 180000);
    loginCancel = () => finish(Error('Connexion annulée.'));
    server.on('error', (error) => finish(error));
    server.listen(0, '127.0.0.1', () =>
      shell
        .openExternal(`http://localhost:${server.address().port}/${nonce}`)
        .catch((error) => finish(error)),
    );
  });
}
async function refresh(auth) {
  requireConfig();
  if (auth.expiresAt > Date.now() + 60000) return auth;
  const r = await fetch(`https://securetoken.googleapis.com/v1/token?key=${CONFIG.apiKey}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'refresh_token', refresh_token: auth.refreshToken }),
    signal: AbortSignal.timeout(20000),
  });
  const j = await r.json();
  if (!r.ok) throw Error('La connexion a expiré. Reconnecte ton compte Google.');
  return {
    ...auth,
    idToken: j.id_token,
    refreshToken: j.refresh_token,
    expiresAt: Date.now() + Number(j.expires_in) * 1000,
  };
}
function decode(v) {
  if ('nullValue' in v) return null;
  if ('stringValue' in v) return v.stringValue;
  if ('booleanValue' in v) return v.booleanValue;
  if ('integerValue' in v) return Number(v.integerValue);
  if ('doubleValue' in v) return v.doubleValue;
  if ('timestampValue' in v) return v.timestampValue;
  if ('arrayValue' in v) return (v.arrayValue.values || []).map(decode);
  if ('mapValue' in v)
    return Object.fromEntries(Object.entries(v.mapValue.fields || {}).map(([k, v]) => [k, decode(v)]));
  return null;
}
function doc(d) {
  return Object.fromEntries(Object.entries(d.fields || {}).map(([k, v]) => [k, decode(v)]));
}
// previous : dernière lecture cloud de ce compte. Si la sauvegarde n'a pas changé (même pointeur
// et même date de synchro), on la réutilise : 1 lecture Firestore au lieu de toutes les séries (#3).
async function readCloud(auth, previous = null) {
  requireConfig();
  const base = `https://firestore.googleapis.com/v1/projects/${CONFIG.projectId}/databases/(default)/documents/users/${encodeURIComponent(auth.uid)}`;
  async function get(url, optional = false) {
    const r = await fetch(url, {
      headers: { Authorization: `Bearer ${auth.idToken}` },
      signal: AbortSignal.timeout(30000),
    });
    if (optional && r.status === 404) return {};
    if (!r.ok)
      throw Error(
        r.status === 403
          ? 'Accès refusé. Utilise le même compte Google que dans Track et vérifie les règles Firestore.'
          : `Lecture cloud impossible (${r.status}).`,
      );
    return r.json();
  }
  async function rows(parent, name) {
    let result = [],
      token;
    do {
      const q = new URLSearchParams({ pageSize: '1000' });
      if (token) q.set('pageToken', token);
      const j = await get(`${parent}/${name}?${q}`);
      result.push(
        ...(j.documents || []).map((d) => {
          const x = doc(d);
          if (x.id == null) {
            const id = d.name.split('/').at(-1);
            x.id = name === 'goals' ? id : Number(id);
          }
          return x;
        }),
      );
      token = j.nextPageToken;
      if (result.length > 500000) throw Error('Sauvegarde trop volumineuse.');
    } while (token);
    return result;
  }
  async function snapshot(parent) {
    const [exercises, records, goals] = await Promise.all(
      ['exercises', 'records', 'goals'].map((n) => rows(parent, n)),
    );
    return { exercises, records, goals };
  }
  const root = doc(await get(base, true)),
    active = root.active_backup;
  if (
    previous &&
    previous.uid === auth.uid &&
    root.last_sync != null &&
    previous.lastSync === root.last_sync &&
    previous.active === (active || null)
  )
    return { unchanged: true };
  const legacy = await snapshot(base);
  let data = legacy,
    alternative = null;
  if (active) {
    const parent = `${base}/backups/${encodeURIComponent(active)}`,
      metadata = doc(await get(parent));
    if (!metadata.fingerprint)
      throw Error('Sauvegarde cloud incomplète. Relance la synchronisation sur le téléphone.');
    data = await snapshot(parent);
    if (metadata.currentBodyweightKg != null) data.currentBodyweightKg = metadata.currentBodyweightKg;
    verifySnapshot(data, metadata);
    // Favoris publiés par l'app Android (hors des empreintes v2/v3 vérifiées ci-dessus).
    if (Array.isArray(metadata.favorite_record_ids)) {
      const ids = new Set(data.records.map((r) => r.id));
      data.favoriteRecordIds = metadata.favorite_record_ids.filter(
        (id) => Number.isSafeInteger(id) && ids.has(id),
      );
    }
    const counts = root.counts;
    if (counts && ['exercises', 'records', 'goals'].some((k) => Number(counts[k]) !== data[k].length))
      throw Error('La sauvegarde cloud est incomplète. Synchronise à nouveau sur le téléphone.');
    // Preserve both sources when historical clients have edited legacy collections.
    // The historical collections never contained profile metadata.
    const workoutsOnly = { ...data };
    delete workoutsOnly.currentBodyweightKg;
    delete workoutsOnly.favoriteRecordIds;
    if (fingerprint(workoutsOnly) !== fingerprint(legacy)) alternative = legacy;
  }
  const latest = doc(await get(base, true));
  if (latest.active_backup !== root.active_backup || latest.last_sync !== root.last_sync)
    throw Error('La sauvegarde a changé pendant la lecture. Actualise à nouveau.');
  return {
    data: {
      ...data,
      exportedAt: root.last_sync ? new Date(root.last_sync).toISOString() : null,
      ...(validZone(root.timezone) ? { timezone: root.timezone } : {}),
    },
    alternative,
    lastSync: root.last_sync || null,
    active: active || null,
  };
}
// Fuseau publié par l'app Android ; sinon le lecteur utilise celui du PC.
function validZone(zone) {
  if (typeof zone !== 'string' || !zone || zone.length > 64) return false;
  try {
    new Intl.DateTimeFormat('en', { timeZone: zone });
    return true;
  } catch {
    return false;
  }
}
module.exports = { login, cancelLogin, refresh, readCloud };
