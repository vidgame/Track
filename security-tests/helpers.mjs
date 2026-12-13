// Outils communs aux tests des règles : jetons de l'émulateur, valeurs Firestore REST, requêtes.
export const project = process.env.GCLOUD_PROJECT || 'demo-track-audit';
const host = process.env.FIRESTORE_EMULATOR_HOST || '127.0.0.1:8088';
export const base = `http://${host}/v1/projects/${project}/databases/(default)/documents/`;

export function token(uid, { email, verified = true, provider = 'google.com', claims = {} } = {}) {
  const now = Math.floor(Date.now() / 1000);
  const enc = (x) => Buffer.from(JSON.stringify(x)).toString('base64url');
  const payload = {
    aud: project, iss: `https://securetoken.google.com/${project}`, sub: uid, user_id: uid,
    iat: now, exp: now + 3600, auth_time: now, email, email_verified: verified,
    firebase: { identities: {}, sign_in_provider: provider }, ...claims,
  };
  return `${enc({ alg: 'none', typ: 'JWT' })}.${enc(payload)}.`;
}

// « owner » est le jeton spécial de l'émulateur qui contourne les règles (préparation des données).
export const OWNER = 'owner';

export const str = (v) => ({ stringValue: v });
export const int = (v) => ({ integerValue: String(v) });
export const dbl = (v) => ({ doubleValue: v });
export const bool = (v) => ({ booleanValue: v });
export const nul = () => ({ nullValue: null });
export const list = (values) => ({ arrayValue: { values } });
export const map = (fields) => ({ mapValue: { fields } });
export const doc = (fields) => ({ fields });

export async function request(path, auth, body, method) {
  const response = await fetch(base + path, {
    method: method || (body ? 'PATCH' : 'GET'),
    headers: { ...(auth ? { Authorization: `Bearer ${auth}` } : {}), 'Content-Type': 'application/json' },
    ...(body ? { body: JSON.stringify(body) } : {}),
  });
  await response.text();
  return response.status;
}
export const read = (path, auth) => request(path, auth);
export const write = (path, auth, body) => request(path, auth, body);
export const remove = (path, auth) => request(path, auth, undefined, 'DELETE');

export const exercise = (id, extra = {}) => doc({ id: int(id), name: str('Développé couché'), category: str('Pectoraux'), isBodyweight: bool(false), bodyweightKg: dbl(0), ...extra });
export const record = (id, extra = {}) => doc({ id: int(id), exerciseId: int(1), date: int(1700000000000), weight: dbl(80), reps: int(8), bodyweightKg: dbl(0), note: nul(), ...extra });
export const goal = (id, extra = {}) => doc({ id: str(id), name: str('100 kg'), targetWeight: dbl(100), targetReps: int(1), isCompleted: bool(false), linkedExerciseId: int(1), autoValidate: bool(true), exactMatch: bool(false), ...extra });
