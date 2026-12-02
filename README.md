# Track

Application Android de suivi d'entraînement (séances, records, objectifs, podomètre, sauvegarde cloud Firebase) et son compagnon PC `track-desktop` (Electron).

## Configuration locale (non versionnée)

Aucune donnée propre à un déploiement n'est dans ce dépôt. Avant de compiler :

1. **Android — Firebase** : télécharger `google-services.json` depuis la console Firebase et le placer dans `app/`. Le modèle `app/google-services.example.json` montre la structure attendue.
2. **Android — paramètres** : ajouter dans `local.properties` (ou `~/.gradle/gradle.properties`) :
   ```properties
   TRACK_WEBSITE_URL=https://votre-site/
   GOOGLE_WEB_CLIENT_ID=xxxxxxxxxxxx-xxxxxxxx.apps.googleusercontent.com
   ```
3. **PC** : copier `track-desktop/electron/firebase-config.example.json` en `firebase-config.json` et le remplir.
4. **Scripts `security-tests/`** : définir la variable d'environnement `FIREBASE_PROJECT_ID`.

La signature des APK de release utilise une clé conservée hors du dépôt (`*.jks`, `*.keystore` et `keystore.properties` sont ignorés par git).

## Tests

- Android : `./gradlew testDebugUnitTest`
- PC : `cd track-desktop && npm ci && npm test`
