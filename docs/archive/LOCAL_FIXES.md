# Local fixes — October 24, 2026

## Changes

- Accounts: transactional archiving of each account's exercises and records; separate preferences, goals and favorites. Resumption of an interrupted account switch. Firebase and Google sign-out.
- Room database: additive migration from version 4 to version 5, without dropping existing tables. A restore keeps a local copy of the previous data and preferences in `account_state`.
- Cloud: reading of legacy backups, versioned full backups, atomic activation after all batches are uploaded, integrity checks, handling of deletions and conflict detection. Operations are serialized and network waits are bounded so that the app remains usable offline.
- Goals: bodyweight calculation using the weight of the compared set, without an artificially zero target.
- Favorites: reloaded when the account is opened.
- Input: comma and dot as decimal separators, rejection of non-finite or negative values and of zero reps, validation message.
- Timer: duration, deadline and silent mode persisted; restored after process recreation; idempotent finish and rounding with no lost second.
- Step counter: refreshed every minute in the foreground; reread periods merged with older history.
- Rep Max: one-rep estimate equal to the 1RM.
- APK import: processed in the background and stream-encoded into a temporary file, without loading the whole APK into memory. Temporary file deleted after the operation.

## Cloud compatibility

The fixed version reads the old `users/{uid}/exercises`, `records` and `goals` collections. New uploads create a backup under `users/{uid}/backups/{id}` and then activate the `active_backup` field. Old backups are kept.

Older app versions do not follow `active_backup` and keep writing to the legacy collections. The fixed version rereads these collections, compares their fingerprint with the one stored at publication time and includes `last_sync` and this fingerprint in the revision. A divergence triggers an explicit choice instead of showing "Up to date". For old backups without a marker, differing copies also require a choice. This check adds Firestore reads; using the recent version on devices sharing the account is still recommended. The current local rules already allow these paths for the owner. No rules deployment and no Firestore write was performed during this work. The kept versions take up space: no automatic purge was added.

## Local verification

```powershell
$env:JAVA_HOME='C:/Program Files/Android/Android Studio/jbr'
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --console=plain
```

- 42 JVM tests, including 41 new regression tests: calculations, numbers, history, timer, backup integrity, sync decisions, legacy data compatibility, chart periods and photo sizing.
- 16 Android tests run on the temporary emulator `emulator-5580`: migration with existing data, account isolation, rollback on SQL error, backup before a restore, preferences/favorites, JSON body of the APK import, preservation of old sets, exercise creation, write retry after error, charts and photo decoding.
- Lint: no blocking errors; Android modernization warnings remain.

Running the connected tests through Gradle requires UTP components missing from the offline cache. The test APKs were therefore installed on the temporary emulator and run directly with `am instrument`, without downloading anything.

Real Google sign-in, Firestore exchanges and a phone's Health Connect permissions/data were not exercised. The cloud backup tests cover data validation and conflict decisions; they do not replace a Firebase integration test.

## Files kept

- Original sources: `.local-backups/20261024-193258/`.
- Development APK: `app/build/outputs/apk/debug/app-debug.apk`.
- Lint report: `app/build/reports/lint-results-debug.html`.
- No pull, push, commit or GitHub call was made.

## Fix for the sync and exercise creation blockage

A read-only diagnosis of a copy of the user emulator's database identified a historical set with zero reps and two sets with no associated exercise. The backup validation added earlier rejected them with the generic message "Failed requirement".

Transport validation now keeps these historical values, while still checking IDs, duplicates and non-finite numbers. Strict rules still apply to new entries. No history is deleted or corrected automatically. The remaining validation errors identify the item concerned.

Exercise creation now waits for confirmation of the Room insert and retrieves its actual ID. On success, the filters are reset and its page opens. On failure, the form keeps the entered name and shows a message allowing a retry. The form scrolls when the keyboard reduces the available space.

UI tests added: creation under a different category filter; simulated SQL failure followed by a successful retry without re-entering data. A data test also replays the restore of historical sets with zero reps and a missing reference, then adds a new exercise and prepares a backup.

Corresponding Android report: `app/build/reports/exercise-sync-instrumentation.txt`. The tests run in a fresh, isolated AVD with the network disabled, without stopping or modifying the user's emulator. No write to their Firestore account is made during these checks.

## Fixes after the follow-up review

- Cloud compatibility: legacy collections are checked even when a versioned backup is active; a change of `last_sync` during reading and before publication is detected; explicit choice if old data diverges. The proposed legacy copy is kept intact, with no automatic merge. JVM tests check old writes, missing old markers, the choice limited to the examined revision and no repeated prompt after an accepted recovery.
- SQLite errors: `localWrite()` catches exceptions, keeps the action to retry and shows a dialog. Coroutine cancellations are still propagated. The owning account is checked again before each retry. If a set insert succeeded before a failure while finalizing goals, its ID is kept to avoid a duplicate on retry.
- Photos: reading and compression on `Dispatchers.IO`, limited to 2,048 pixels on the longest side before decoding, subsampling for the BitmapFactory/API 26–27 path and error handling without replacing the old avatar. The UI shows loading and prevents concurrent selections.

Additional Android tests: simulated SQL errors on insert, update and delete; finalization failure after an already validated insert, then retry without duplicate; URI and file decoding of an 8,000 × 6,000 pixel PNG image, generated without allocating a full bitmap in the test; unreadable image. Report: `app/build/reports/review-fixes-instrumentation.txt`.

## Charts with old history

When an exercise is opened, the period is chosen to include at least the most recent set (3 months, 6 months, 1 year or full history). A manual choice is respected. An empty period shows an explanation and the "See full history" button; an exercise with no sets shows "No sets recorded". No record is modified.

Six JVM tests and two UI tests cover old dates, manual choices and the absence of sets. Android report: `app/build/reports/chart-history-instrumentation.txt`. Validation: 42 JVM tests and 16 Android tests passed; Lint: 0 errors.


## Sharing lifts

- Buttons wired from personal records and history: dedicated preview, optional date, PR badge only for a set at the current best level, built-in Track logo with no option to remove it.
- Shared visual with the muscle group's color and illustration, compatible with custom names, and an abstract fallback background for an unknown category. Long names are limited to three lines.
- JPEG export 1,080 × 810, quality 92; preview, saving and sharing use the same bitmap. Saving through the Android destination picker, sharing through the system menu with a FileProvider URI and temporary read permission. No general storage access required.
- Bodyweight card: `PDC`, `PDC + 12,5 kg` for added weight, `PDC − 15 kg` for assistance (PDC = *poids du corps*, bodyweight). Personal weight, notes and 1RM are not part of the shared data.
- Media button: small "Coming soon" dialog.
- Verification: 45 JVM tests passed; 4 Android sharing tests passed on a temporary, isolated, offline AVD; APK assembly and Lint passed. Tests of the JPEG, URI reading, the invariant logo, privacy and the buttons/options. Nothing was actually sent to a recipient.
- Check previews: `app/build/reports/share-preview.jpg` and `app/build/reports/share-screen.png`. APK: `app/build/outputs/apk/debug/app-debug.apk`.
