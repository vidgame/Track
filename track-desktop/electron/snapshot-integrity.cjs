const { createHash } = require('node:crypto');

// Float fields are stored by Android as IEEE-754 binary32, not JavaScript doubles.
function floatHex(value) {
  if (!Number.isFinite(value) || !Number.isFinite(Math.fround(value)))
    throw Error('Poids non fini dans la sauvegarde.');
  const b = Buffer.alloc(4);
  b.writeFloatBE(value);
  return b.toString('hex');
}
function javaFloat(value) {
  value = Math.fround(value);
  if (!Number.isFinite(value)) throw Error('Poids non fini dans la sauvegarde.');
  if (Object.is(value, -0)) return '-0.0';
  if (value === 0) return '0.0';
  const absoluteValue = Math.abs(value),
    buffer = Buffer.alloc(4);
  buffer.writeFloatBE(absoluteValue);
  const bits = buffer.readUInt32BE(),
    binaryExponent = (bits >>> 23) & 255;
  const binaryMantissa = BigInt((bits & 0x7fffff) + (binaryExponent ? 0x800000 : 0));
  const power = binaryExponent ? binaryExponent - 150 : -149;
  const numerator = power >= 0 ? binaryMantissa << BigInt(power) : binaryMantissa;
  const denominator = power < 0 ? 1n << BigInt(-power) : 1n;
  const decimalExponent = Math.floor(Math.log10(absoluteValue));
  let digits;
  for (let p = absoluteValue < 1e-3 || absoluteValue >= 1e7 ? 2 : 1; p <= 9; p++) {
    const scale = p - 1 - decimalExponent;
    const n = scale >= 0 ? numerator * 10n ** BigInt(scale) : numerator;
    const d = scale < 0 ? denominator * 10n ** BigInt(-scale) : denominator;
    let rounded = n / d;
    const remainder = n % d;
    // Java uses ties-to-even. JS toPrecision would round 390.953125 the other way.
    if (remainder * 2n > d || (remainder * 2n === d && rounded % 2n !== 0n)) rounded++;
    const candidate = Number((value < 0 ? '-' : '') + rounded.toString() + 'e' + String(-scale));
    if (Math.fround(candidate) === value) {
      digits = candidate;
      break;
    }
  }
  const n = Number(digits),
    absolute = Math.abs(n);
  if (absolute >= 1e-3 && absolute < 1e7) {
    const fixed = String(n);
    return fixed.includes('.') ? fixed : fixed + '.0';
  }
  const [mantissa, exponent] = n.toExponential().split('e');
  return (mantissa.includes('.') ? mantissa : mantissa + '.0') + 'E' + String(Number(exponent));
}
function fingerprint(data, version = 2) {
  if (
    data.currentBodyweightKg != null &&
    (typeof data.currentBodyweightKg !== 'number' ||
      !Number.isFinite(Math.fround(data.currentBodyweightKg)) ||
      data.currentBodyweightKg < 0)
  )
    throw Error('Poids du profil invalide.');
  const hash = createHash('sha256');
  function field(value, type) {
    if (value == null) {
      type = 'n';
      value = version === 1 ? '<null>' : '';
    } else if (type === 'f') value = version === 1 ? javaFloat(value) : floatHex(value);
    else value = String(value);
    const bytes = Buffer.from(value, 'utf8');
    hash.update((version === 1 ? '' : type) + bytes.length + ':');
    hash.update(bytes);
  }
  const integer = (x, name) => {
    if (!Number.isSafeInteger(x)) throw Error('Identifiant ou date invalide : ' + name);
    return x;
  };
  const rows = (name) =>
    [...data[name]].sort((a, b) =>
      name === 'goals'
        ? String(a.id) < String(b.id)
          ? -1
          : String(a.id) > String(b.id)
            ? 1
            : 0
        : a.id - b.id,
    );
  field('exercises', 's');
  for (const e of rows('exercises')) {
    field(integer(e.id, 'exercise'), 'i');
    field(e.name, 's');
    field(e.category, 's');
    field(e.isBodyweight ?? false, 'b');
    field(e.bodyweightKg ?? 0, 'f');
  }
  field('records', 's');
  for (const r of rows('records')) {
    field(integer(r.id, 'record'), 'i');
    field(integer(r.exerciseId, 'exerciseId'), 'i');
    field(integer(r.date, 'date'), 'i');
    field(r.weight, 'f');
    field(integer(r.reps, 'reps'), 'i');
    field(r.bodyweightKg ?? 0, 'f');
    field(r.note ?? null, 's');
  }
  field('goals', 's');
  for (const g of rows('goals')) {
    field(g.id, 's');
    field(g.name, 's');
    field(g.targetWeight ?? g.target, 'f');
    field(g.targetReps ?? 1, 'i');
    field(g.isCompleted ?? false, 'b');
    field(g.linkedExerciseId ?? null, 'i');
    field(g.autoValidate ?? true, 'b');
    field(g.exactMatch ?? false, 'b');
  }
  if (version === 2 && data.currentBodyweightKg != null) {
    if (typeof data.currentBodyweightKg !== 'number' || data.currentBodyweightKg < 0)
      throw Error('Poids du profil invalide.');
    field('currentBodyweightKg', 's');
    field(data.currentBodyweightKg, 'f');
  }
  return (version === 2 ? (data.currentBodyweightKg == null ? 'v2:' : 'v3:') : '') + hash.digest('hex');
}
function verifySnapshot(data, metadata) {
  const v3 = metadata.fingerprint_v3;
  if (v3 != null) {
    if (v3 !== fingerprint(data, 2))
      throw Error('Empreinte du profil invalide. Synchronise à nouveau sur le téléphone.');
    return;
  }
  if (data.currentBodyweightKg != null)
    throw Error('Empreinte du profil manquante. Synchronise à nouveau sur le téléphone.');
  const v2 = metadata.fingerprint_v2;
  if (v2 != null) {
    if (v2 !== fingerprint(data, 2))
      throw Error('Empreinte de sauvegarde invalide. Synchronise à nouveau sur le téléphone.');
  } else if (metadata.fingerprint !== fingerprint(data, 1))
    throw Error('Empreinte historique invalide. Synchronise à nouveau sur le téléphone.');
}
module.exports = { fingerprint, verifySnapshot };
