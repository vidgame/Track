# Track Analytics — PC application

Version 2.0 RC 1 (release candidate): feature-complete, in final testing. What changed: [release notes](CHANGELOG.md) (in French).

Native application written in Rust (its interface is in French), to explore Track data on a PC (Windows, Linux, macOS). Calculations and the imported history stay local. The app reads Firebase with the owner's Google account; it writes no workout data to the cloud.

It replaces the Electron version, with the same pages, analyses, exports and cloud reading rules.

## Building and running

Prerequisite: stable [Rust](https://rustup.rs) (1.95 or later). From this folder:

```powershell
cargo run --release
```

The resulting executable is `target/release/track-analytics.exe` (Windows) or `target/release/track-analytics`: a single file, with nothing to install and no runtime to ship. It is not signed. CI also publishes the Windows executable as an artifact (`track-analytics-windows`).

Checks:

```powershell
cargo test                          # engine, cloud, storage, pages, PDF
cargo clippy --all-targets -- -D warnings
cargo fmt --check
```

UI smoke test (development builds only, like `--smoke-test` in Electron): `cargo run -- --smoke-test --smoke-dir=<folder>`. It goes through the ten pages, imports a file, checks persistence, produces the four exports, erases the local copy, then saves a PNG screenshot of each page, `report.pdf` and `result.json`. The exit code is 1 on error. On Linux without a display: `xvfb-run -a cargo run -- --smoke-test --smoke-dir=…`.

On Linux, running the app requires `libxkbcommon-x11` and an OpenGL driver (Mesa); building requires no system library.

## Reading your data

### File import — available without cloud configuration

In Track on the phone, **Profile → Export data**, then transfer the JSON file to the PC. In the PC app, click **Importer Track** (Import Track), press Ctrl+O, or drag the file onto the window. Opening the file with the app ("Open with", or dropping it on the executable's icon) works too, even when the app is already open: the running window imports it. The JSON text exports from **Analyze with ChatGPT** are also accepted (100 MB maximum). A new import replaces the local copy, with no merging and no change on the phone.

### Google account — latest synced backup

Click **Connecter mon compte Google** (Connect my Google account). Sign-in opens in the PC's browser and uses Firebase Authentication. Choose the same account as on the phone, then return to the app. The ↻ button rereads the cloud backup. No automatic background refresh is enabled.

Sign-in needs Track's client Firebase configuration. The simplest is the Android app's `google-services.json` file, used as is:

- **At build time**: `app/google-services.json` (already present to build the Android app) is embedded automatically into the executable. A `firebase-config.json` placed in this folder (created from `firebase-config.example.json`) takes priority, and the `TRACK_FIREBASE_CONFIG` environment variable (the contents of one of these files) takes precedence over both. Windows CI fills it from the `TRACK_FIREBASE_CONFIG` GitHub secret if it exists.
- **Without an embedded configuration**: on the first click on **Continuer avec Google** (Continue with Google), the app asks you to choose the `google-services.json` (or a `firebase-config.json`). Only the API key and the project ID are kept, in `firebase-config.json` in the profile folder (`%APPDATA%\Track Analytics` on Windows), then sign-in continues. This profile file replaces the embedded configuration without rebuilding.

A file placed next to the executable is not read. The API key used is the Android app's public client configuration, not an admin key. No service account is used.

Sign-in uses `localhost`, already among the Firebase project's authorized domains (checked read-only on October 25, 2026). The Google provider must be enabled. If this configuration changes or if the API key becomes restricted to Android apps, a Firebase Web client configuration with the appropriate rights will be needed. Sign-in uses a short-lived server on a random port bound to 127.0.0.1, an address containing a unique nonce, `Host` and `Origin` header checks, a limited request body, a 3-minute expiry and verification of the token with Firebase. The Firebase SDK of the sign-in page is embedded in the executable (see `auth/vendor/README.md`). This app changes no Firestore rule.

The reader supports the legacy collections and `active_backup`. It checks that the metadata is present, the published counts when they exist and that the pointer is stable before and after reading. It recomputes the backup's fingerprint (`src/integrity.rs`, identical to the phone's) and rejects a copy that does not match the metadata. If the legacy collections differ from the active backup, the UI lets you examine both without merging them. The time zone used is the one published by the phone (`timezone` field of the root document, written by recent versions of the app). Otherwise, it is this PC's time zone, flagged in the UI. A local export uses the phone's time zone. Numbers and dates follow the system locale.

Steps, calories, favorites and current weight are not in the Android app's cloud backup; they require a local export. The historical bodyweight entered in sets remains available in both modes.

## Analyses

- Overview: active days, frequency, tonnage, reps, estimated records, weekly trend, breakdown and calendar.
- Exercises: daily estimated 1RM, max load, volume, sets and reps, linear trend, R², comparison of the last two 3-day blocks, records per rep count and PR timeline.
- Sessions: adjustable time grouping (60 to 240 minutes), set details, calendar and day/hour grid. Entry windows are not measured durations.
- Volume: tonnage and sets per week, muscle categories and rep ranges.
- Body and activity: daily median historical bodyweight, steps, calories and descriptive steps/sets correlation over shared days.
- Comparison: two periods of the same length, chosen dates, indicators and performance per exercise.
- Goals: progress based on actual sets, with minimum reps or exact match.
- Lab: interactive per-exercise scatter plots (gap between days, bodyweight, previous sets and same-day sets), descriptive correlations, strength relative to bodyweight, first/last set evolution at identical reps and a theoretical load table.
- Log: search in exercises and notes, sorting, favorites and pagination.
- Export: page as PDF, filtered sets as Excel-compatible CSV, Markdown summary and full source as JSON (RIR and RPE included, in the phone app's format, so the file can be imported back without changing any estimate).

Periods of 4 weeks, 12 weeks, 6 months, full history or custom dates. Group filter on the relevant views. Goals always use the full history. Comparisons have their own dates and keep the group filter.

## Methods and limitations

Epley: load × (1 + reps/30), only from 1 to 12 reps; a single rep keeps its actual load. Bodyweight: historical body mass + added load, negative assistance allowed, minimum zero. Without historical body mass, load calculations are excluded, with no substitution by the current weight. Tonnage does not measure muscle growth. A noted RIR or RPE adds the reps in reserve to the estimate (4 at most, 12 reps in total), with the same validation as the app: an invalid value, or both at once, is ignored. Secondary muscles, actual duration, pain, sleep and nutrition are not available; no medical conclusion or injury prediction is produced.

Sessions are estimates based on the filtered sets. The first historical performance of an exercise is a baseline, not a new PR. Records take into account performances prior to the selected period; the filter does not reset the baseline. Notes are displayed as plain text and never interpreted. Demo data is synthetic and flagged by a permanent banner.

## Storage and security

The profile lives in the user's configuration folder, under `Track Analytics` (the same folder as the Electron version: `%APPDATA%\Track Analytics` on Windows). It contains `snapshot.dat` (local copy of the history), `account.dat` (account tokens) `preferences.json` (the last page, period, filters and chart settings, restored at the next launch; custom date ranges are not kept) and `window.json` (window size and maximized state; on the very first launch, the window is maximized when the screen is smaller than its default size). Both are encrypted (ChaCha20-Poly1305) with a random key kept in the system keychain (Windows Credential Manager, macOS Keychain, Secret Service on Linux). Without a keychain, the history copy stays readable on disk with a checksum, and the sign-in is kept in memory only. Writes are atomic (temporary file, then rename).

On first launch, a plain-text Electron local copy (`snapshot.json`) is migrated automatically. Files encrypted by Electron (`snapshot.bin`, `account.bin`) cannot be read outside Electron: just import the file again or sign in again.

**Effacer la copie locale** (Erase local copy) deletes the history from the PC; **Déconnecter** (Sign out) erases the tokens and the local cloud copy. Nothing is deleted in the cloud. Signing out does not revoke sessions on other devices.

Only one window is open at a time: a second launch brings the first one to the front, passing on the file it was given (file lock and local signal authenticated by a random token). There is no web engine and no JavaScript in the app: data texts are drawn as plain text. The analysis engine is pure, independent of the UI and tested on its own. Firestore REST requests go over TLS (rustls, system certificates) and perform no writes.

## Performance and memory

- Single executable of about 17 MB (Linux release build), native GPU-drawn UI (egui, OpenGL), no Chromium or Node: a single process, about 41 MB of private memory once the window is open (measured on Linux with Mesa's software OpenGL rendering), and near-instant startup.
- The local copy is reread in the already-validated compact binary format (`postcard`), with no JSON parsing or full normalization. A copy written by an older version (format 1, reps in reserve only) is converted on reading: a whole reserve becomes a RIR, a half-point one an RPE.
- Sets are stored in compact structures (precomputed local day and time, shared notes and names); analyses are computed once per selection and kept in a small cache (6 entries), reused by exports.
- Pages are built only when the selection changes; the display only redraws on interaction. Import, cloud, sign-in and exports run on a worker thread: the UI never freezes.
- The PDF report is produced directly (A4 landscape, light theme, selectable text), with a subset of the system fonts: a report weighs a few tens of KB.
- Fonts: Inter if installed, otherwise the system font (Segoe UI on Windows); no font is added to the executable.

## Code layout

| File | Role |
| --- | --- |
| `src/raw.rs`, `src/data.rs` | Tolerant reading of exports and normalization (same rules as the phone) |
| `src/analysis.rs`, `src/format.rs`, `src/time.rs` | Analysis engine, French formats, time zones |
| `src/cloud.rs`, `src/integrity.rs`, `src/login.rs` | Firestore reading, backup fingerprint, Google sign-in |
| `src/storage.rs`, `src/instance.rs`, `src/backend.rs` | Encrypted profile, single instance, long-running actions |
| `src/page.rs` | Model of the ten pages (shared by the screen and the PDF) |
| `src/export.rs`, `src/pdf.rs` | CSV, Markdown and JSON exports and PDF report |
| `src/ui/` | egui UI, charts, dialogs, smoke test |
