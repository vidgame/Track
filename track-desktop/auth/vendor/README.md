# SDK Firebase (Authentication) pour la page de connexion

Fichiers du paquet npm [`firebase@13.4.0`](https://www.npmjs.com/package/firebase/v/13.4.0), copiés à l’identique (licence Apache-2.0, © Google LLC) :

| Fichier | SHA-256 |
| --- | --- |
| `firebase-app-compat.js` | `d7e73ad203850588e0c95a2b4c026fa49aac4a9b357ca53e1d26d7badc8af816` |
| `firebase-auth-compat.js` | `08820a53b534d1427cbf08455103e249954deca2ae8a751a44246db2ee020f4f` |

Ils sont intégrés à l’exécutable et servis uniquement par le serveur de connexion local (127.0.0.1) : la page de connexion ne charge aucun script depuis un CDN. Seul `https://apis.google.com` reste autorisé, comme dans la version Electron, pour la fenêtre de connexion Google.

Mise à jour : `scripts/update-firebase-sdk.sh <version>` télécharge l’archive npm, vérifie son intégrité (`dist.integrity` du registre) et remplace ces fichiers.
