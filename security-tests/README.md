# Firestore security tests

The rules (`../firestore.rules`) are tested against the **local emulator** only, with the demo project `demo-track-audit`: no production data is read or modified.

## Prerequisites

- Node.js 20 or later;
- [Firebase CLI](https://firebase.google.com/docs/cli) (`npm install -g firebase-tools`);
- Java 25 or later (required by firebase-tools 16 for the Firestore emulator; with Java 21, use `npm i -g firebase-tools@15`).

## Running the tests

```sh
cd security-tests
npm test
```

`npm test` starts the emulator on the port defined in `../firebase.json` (8088), runs the tests and then stops it. If an emulator is already running, `npm run test:running-emulator` reuses `FIRESTORE_EMULATOR_HOST` (default `127.0.0.1:8088`).

The instrumented Android tests that use Firestore (`CloudBackupStoreTest`, `CleanupDataLossTest`) connect to the same port through `10.0.2.2:8088` from the Android emulator.

They also connect to the Auth emulator (`10.0.2.2:9098`) so that requests go through the real rules. To run all instrumented tests (with an Android emulator running):

```sh
firebase emulators:exec --only firestore,auth --project demo-track-cloud --config firebase.json "gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.firestoreEmulator=true"
```

Warning: `connectedDebugAndroidTest` installs the debug build and then uninstalls it, which erases Track's data on the test device.

## Administrators

The administrator role relies on the `admin: true` custom claim. It is granted outside the app, with the Admin SDK and a service account, for example:

```js
await admin.auth().setCustomUserClaims(uid, { admin: true });
```

During the transition, the `app_config/admins` email list is still taken into account, but it can no longer be modified from a client: only the Firebase console (or the Admin SDK) can change it.

## Checking the deployed rules

`inspect-deployed-rules.cjs` reads, without changing anything, the rules currently published on the `FIREBASE_PROJECT_ID` project so they can be compared with `../firestore.rules`.
