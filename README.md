# Track

<!-- Status shown automatically: shields.io badges. The ones in the table are recomputed by the
     "Statut README" workflow (.github/workflows/statut.yml) on every release, separately for Android and PC.
     The web row needs no workflow: version of web/package.json and last change to web/ on main. -->
<div align="center">

| | Latest version | Released | Downloads | |
| --- | :---: | :---: | :---: | --- |
| 📱 **Phone** (Android) | ![Android version](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fandroid-version.json) | ![Android date](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fandroid-date.json) | ![Android downloads](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fandroid-downloads.json) | [Download the APK](https://github.com/vidgame/Track/releases/latest) |
| 💻 **PC** (Windows) | ![PC version](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fpc-version.json) | ![PC date](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fpc-date.json) | ![PC downloads](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fpc-downloads.json) | [Download for PC](https://github.com/vidgame/Track/releases?q=pc-v&expanded=true) |
| 🌐 **Web** (PWA, 1.0 RC) | ![Web version](https://img.shields.io/github/package-json/v/vidgame/Track/main?filename=web%2Fpackage.json&label=&color=2ea44f) | ![Last web change](https://img.shields.io/github/last-commit/vidgame/Track/main?path=web&label=&color=2ea44f) | ![No downloads](https://img.shields.io/badge/%E2%80%94-lightgrey) | [Open the web app](https://vidgame.github.io/Track/) |

[![Last update](https://img.shields.io/github/last-commit/vidgame/Track/main?label=last%20update)](https://github.com/vidgame/Track/commits/main)
[![CI](https://img.shields.io/github/actions/workflow/status/vidgame/Track/ci.yml?branch=main&label=CI)](https://github.com/vidgame/Track/actions/workflows/ci.yml)
[![License](https://img.shields.io/github/license/vidgame/Track?label=license)](LICENSE)

</div>

Android workout tracker (sessions, records, goals, step counter, Firebase cloud backup) and its PC companion `track-desktop` (native Rust application).

A web version (PWA, 1.0 release candidate) is in [`web/`](web/README.md): workouts, records, goals and rest timer in the browser, JSON import/export, and two-way sync with the phone's cloud backup (same account, same Firestore data and security rules).

The Android app is written in French; English is available in beta (see [`docs/translation.md`](docs/translation.md)).

## Local configuration (not versioned)

No deployment-specific data lives in this repository. Before building:

1. **Android — Firebase**: download `google-services.json` from the Firebase console and put it in `app/`. The template `app/google-services.example.json` shows the expected structure.
2. **Android — settings**: add to `local.properties` (or `~/.gradle/gradle.properties`):
   ```properties
   TRACK_WEBSITE_URL=https://your-site/
   GOOGLE_WEB_CLIENT_ID=xxxxxxxxxxxx-xxxxxxxx.apps.googleusercontent.com
   ```
   Optional: `UPDATE_GITHUB_REPO=owner/repo` to change the repository used for updates (default `vidgame/Track`).
3. **PC**: copy `track-desktop/firebase-config.example.json` to `track-desktop/firebase-config.json` and fill it in.
4. **`security-tests/inspect-deployed-rules.cjs` script** (read-only view of the published rules): set the `FIREBASE_PROJECT_ID` environment variable.

## Release build

`assembleRelease` checks the configuration (`verifyReleaseConfiguration` task) and fails if `TRACK_WEBSITE_URL`, `GOOGLE_WEB_CLIENT_ID` or the signing key is missing. The release build enables R8 (minification and resource shrinking).

Signing key: Track's dedicated key, `%USERPROFILE%\.track\track-release.jks` (PKCS12, alias `track`), kept outside the repository (`*.jks`, `*.keystore` and `keystore.properties` are ignored by git). Gradle reads `%USERPROFILE%\.track\release.properties` (or the file named by `TRACK_RELEASE_PROPERTIES`):

```properties
storeFile=C:/Users/me/.track/track-release.jks
storePassword=…
keyAlias=track
keyPassword=…
```

Write `storeFile` with `/`, even on Windows (`\` is an escape character in this format). A `keystore.properties` file at the project root takes the place of this setting, and the environment variables `TRACK_KEYSTORE_FILE`, `TRACK_KEYSTORE_PASSWORD`, `TRACK_KEY_ALIAS` and `TRACK_KEY_PASSWORD` (CI) take precedence over both.

To create a key of this kind again (Android Studio's `keytool` is in its `jbr\bin` folder):

```sh
keytool -genkeypair -keystore ~/.track/track-release.jks -storetype PKCS12 -alias track \
  -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Track, O=Track"
```

**Former `com.example.gymtracker` app** (installed up to 1.2, signed with the old key `Documents\TrackApkKey.jks`, alias `key0`): its last update is built separately with `./gradlew :app:assembleRelease -Ptrack.gymtrackerLegacy=true`, which keeps that application ID and reads only `%USERPROFILE%\.track\gymtracker-release.properties` (or `TRACK_GYMTRACKER_RELEASE_PROPERTIES`). `TrackPublisher.ps1` rejects any APK that is not signed with the new key.

Its certificate (SHA-256 `67:BC:E6:E9:…:47:CF`) is checked by `tools/TrackPublisher.ps1`; its SHA-1 and SHA-256 fingerprints must be registered in Firebase (app `app.track.android`) for Google sign-in. **Back up the `.track` folder and its passwords**: without the key, no update can ever be installed over the app again. For a local trial without configuration: `./gradlew assembleRelease -Ptrack.allowUnconfiguredRelease=true` (unsigned APK, Google sign-in unusable).

The `versionCode` is derived from the version name (`1.2.3` → 10203): minor and patch must stay below 100.

## Automatic updates (GitHub releases)

On startup, the app reads the **latest published release** of `UPDATE_GITHUB_REPO`, without a token. **The repository must therefore be public.** It offers the update if:

- the release tag is a version higher than the installed one (`v1.2`, `1.2.3`…);
- the release contains an `.apk` file.

The downloaded APK is installed only if it has the same package name, the tag's version and **the same signing key** as the installed app.

| GitHub release | In the app |
| --- | --- |
| Tag | Target version |
| Title | Dialog title ("[obligatoire]" in the title makes the update mandatory) |
| Description | "What's new?" |
| Draft or pre-release | Ignored |

**Publishing a version** (the app itself only reads releases: it has no publishing screen and stores no GitHub token):

- **From the PC**: double-click `Publier-Track.cmd` (or `tools\TrackPublisher.ps1 -Build -Notes "…" -Publish`). The tool takes the version from `app_version.json`, refuses a version that is already published, runs the unit tests, builds the release with Track's key (`keystore.properties`, otherwise `%USERPROFILE%\.track\release.properties`; passwords are prompted for if they are not there) and checks that the certificate is Track's. It then creates the `vX.Y` release with the APK, makes it public, checks what the apps see, and replaces the Firestore announcement `app_config/update` (read by phones still on 1.1, through the PC's `firebase login` account). Older releases stay on GitHub. Prerequisites: `gh auth login`, Android SDK, `firebase login` for the Firestore announcement. The "Test" option prepares everything in `dist\` without publishing anything.
- **From GitHub**: *Releases → Draft a new release*, tag `v1.3`, attach the signed APK, then *Publish release*. From the command line: `gh release create v1.3 app-release.apk --title "Track 1.3" --notes "- What's new"`.

Deleting a release falls back to the previous one: users who are already up to date no longer see anything.

**PC application releases.** They share the repository with the Android ones and are told apart by their tag, `pc-vX.Y.Z` (for example `pc-v2.0.0`). Publish them **without marking them as "Latest"**: `releases/latest` must remain the Android release, which the phones and the "Download the APK" link read.

```sh
gh release create pc-v2.0.0 track-analytics.exe --title "Track PC 2.0.0" --notes "- What's new" --latest=false
```

As a safeguard, the Android app and `TrackPublisher.ps1` ignore `pc-…` tags anyway: the app looks for the latest Android release if a PC release is marked "Latest" by mistake.

**README badges.** The "Statut README" workflow (`.github/workflows/statut.yml`) recomputes, on every release and every night for downloads, the version, date and download count of each platform (`tools/readme-status.py`). It writes them to the `statut` branch, which shields.io reads. As long as no `pc-…` release exists, the PC row shows "not released yet".

## Tests

- Android: `./gradlew testDebugUnitTest lintDebug`
- PC: `cd track-desktop && cargo test && cargo clippy --all-targets`
- Web (PWA): `cd web && npm ci && npm test && npm run build`
- Firestore rules, on the local emulator (Java 25 and `firebase-tools` required): `cd security-tests && npm test`

GitHub Actions CI (`.github/workflows/ci.yml`) runs the Android, PC and rules suites on every pull request and on `main`; the web version has its own workflow (`.github/workflows/web.yml`: tests, end-to-end tests, cloud tests on the emulators and GitHub Pages deployment).

## Data and privacy

- Data is stored on the phone (Room) and, if the user signs in, in Firestore under `users/{uid}`, accessible only to its owner (`firestore.rules`). Media can be backed up to the user's Google Drive ("Track - Médias" folder).
- **Account deletion**: Profile → "Delete my account". The app erases the Firestore backups, the account's local data, its local media and the Firebase Auth account. The Google Drive folder stays under the user's control.

## Documentation

- [`docs/estimation-1rm.md`](docs/estimation-1rm.md): shared definition of the estimated 1RM (Android and PC).
- [`docs/translation.md`](docs/translation.md): app language (English in beta) and adding translations.
- [`docs/export-chatgpt.md`](docs/export-chatgpt.md): export to ChatGPT and other AI assistants, and removal of the former connector.
- [`security-tests/README.md`](security-tests/README.md): rules tests and administrator role.
- [`track-desktop/README.md`](track-desktop/README.md): PC application.
- [`web/README.md`](web/README.md): web version (PWA, 1.0 release candidate) and its architecture.
- [`CHANGELOG.md`](CHANGELOG.md): release notes (in French, as shown to users in the app).
- [`docs/archive/`](docs/archive): former work logs.

## License

Copyright (C) 2026 Louis Zanoni.

Track is free software distributed under the [GNU General Public License v3.0](LICENSE): you may use, study, modify and redistribute it, provided that any distributed version (modified or not) remains under GPL-3.0 and provides its source code. It comes with no warranty. Third-party libraries remain subject to their own licenses.
