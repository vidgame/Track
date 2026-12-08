#!/usr/bin/env bash
# Met à jour le SDK Firebase « compat » servi par la page de connexion locale.
# Usage : scripts/update-firebase-sdk.sh 13.4.0
set -euo pipefail
version="${1:?version de firebase attendue, par exemple 13.4.0}"
here="$(cd "$(dirname "$0")/.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
meta="$(curl -fsSL "https://registry.npmjs.org/firebase/$version")"
url="$(printf '%s' "$meta" | python3 -c 'import json,sys; print(json.load(sys.stdin)["dist"]["tarball"])')"
integrity="$(printf '%s' "$meta" | python3 -c 'import json,sys; print(json.load(sys.stdin)["dist"]["integrity"])')"
curl -fsSL -o "$work/firebase.tgz" "$url"
actual="sha512-$(openssl dgst -sha512 -binary "$work/firebase.tgz" | base64 | tr -d '\n')"
if [ "$actual" != "$integrity" ]; then
  echo "Intégrité npm invalide : $actual" >&2
  exit 1
fi
tar -xzf "$work/firebase.tgz" -C "$work"
for f in firebase-app-compat.js firebase-auth-compat.js; do
  cp "$work/package/$f" "$here/auth/vendor/$f"
done
sha256sum "$here"/auth/vendor/*.js
echo "Mettre à jour la version et les empreintes dans auth/vendor/README.md."
