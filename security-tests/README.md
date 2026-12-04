# Tests de sécurité Firestore

Les règles (`../firestore.rules`) sont testées contre l'**émulateur local** uniquement, avec le projet de démonstration `demo-track-audit` : aucune donnée de production n'est lue ni modifiée.

## Prérequis

- Node.js 20 ou plus récent ;
- [Firebase CLI](https://firebase.google.com/docs/cli) (`npm install -g firebase-tools`) ;
- Java 21 ou plus récent (requis par l'émulateur Firestore).

## Lancer les tests

```sh
cd security-tests
npm test
```

`npm test` démarre l'émulateur sur le port défini dans `../firebase.json` (8088), exécute les tests puis l'arrête. Si un émulateur tourne déjà, `npm run test:running-emulator` réutilise `FIRESTORE_EMULATOR_HOST` (par défaut `127.0.0.1:8088`).

Les tests Android instrumentés qui utilisent Firestore (`CloudBackupStoreTest`, `CleanupDataLossTest`) se connectent au même port via `10.0.2.2:8088` depuis l'émulateur Android.

Ils se connectent aussi à l'émulateur Auth (`10.0.2.2:9098`) pour passer par les vraies règles. Pour lancer tous les tests instrumentés (émulateur Android démarré) :

```sh
firebase emulators:exec --only firestore,auth --project demo-track-cloud --config firebase.json "gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.firestoreEmulator=true"
```

Attention : `connectedDebugAndroidTest` installe la version debug puis la désinstalle, ce qui efface les données de Track sur l'appareil de test.

## Administrateurs

Le rôle administrateur repose sur le custom claim `admin: true`. Il s'attribue hors de l'application, avec l'Admin SDK et un compte de service, par exemple :

```js
await admin.auth().setCustomUserClaims(uid, { admin: true });
```

Pendant la transition, la liste d'e-mails `app_config/admins` reste prise en compte, mais elle n'est plus modifiable depuis un client : seule la console Firebase (ou l'Admin SDK) peut la changer.

## Vérifier les règles déployées

`inspect-deployed-rules.cjs` lit, sans rien modifier, les règles actuellement publiées sur le projet `FIREBASE_PROJECT_ID` pour les comparer à `../firestore.rules`.
