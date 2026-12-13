# Firebase SDK (Authentication) for the sign-in page

Files from the npm package [`firebase@13.4.0`](https://www.npmjs.com/package/firebase/v/13.4.0), copied unchanged (Apache-2.0 license, © Google LLC):

| File | SHA-256 |
| --- | --- |
| `firebase-app-compat.js` | `d7e73ad203850588e0c95a2b4c026fa49aac4a9b357ca53e1d26d7badc8af816` |
| `firebase-auth-compat.js` | `08820a53b534d1427cbf08455103e249954deca2ae8a751a44246db2ee020f4f` |

They are embedded in the executable and served only by the local sign-in server (127.0.0.1): the sign-in page loads no script from a CDN. Only `https://apis.google.com` remains allowed, as in the Electron version, for the Google sign-in window.

Updating: `scripts/update-firebase-sdk.sh <version>` downloads the npm archive, checks its integrity (the registry's `dist.integrity`) and replaces these files.
