**Pre-update validation guide — GymTracker**

Use it to validate the APK you are actually going to distribute. Check a box only after running the test and verifying its result. This guide is not a validation that has already been carried out.

The last automated check run in this project counted **42 JVM tests and 16 Android tests passed**, with no blocking Lint errors. These results do not replace Google sign-in, real sync and Health Connect trials on a phone.

**1. Prepare an environment where mistakes are safe**

- [ ] **PRE-01 — Keep the previous version.** Keep its signed APK in a separate folder before building the new version. Note its version and signing key.
- [ ] **PRE-02 — Protect important data.** Check an existing backup before testing on your usual account. The source copies in `.local-backups` do not replace a verified backup of the app's data.
- [ ] **PRE-03 — Prepare two test accounts A and B.** Keep deletion, restore, conflict and empty-data trials to these accounts. Use recognizable names: `TEST-A-Pecs`, `TEST-B-Dos`, etc.
- [ ] **PRE-04 — Prepare two independent installations.** For example an emulator and a phone. Testing conflicts requires two separate local databases, not two windows of the same emulator.
- [ ] **PRE-05 — Test the right APK.** Run the final trials on a release APK signed with the key used for regular updates. A debug APK that works does not prove that Google Sign-In works with the release signature.

For physical features, use at least one real phone: screen off, vibration, sound, reboot, battery and Health Connect. For compatibility, aim for an Android 8/8.1 (API 26/27) device or emulator for basic features, Android 12 for exact alarms and Android 13 or later for the notification permission. On a system without Health Connect, the app must remain usable.

**Important for update tests:** the latest published release of the GitHub repository (`UPDATE_GITHUB_REPO`) is offered to all users as soon as it is published. Test mandatory updates and invalid links with a build pointing to a test repository (`UPDATE_GITHUB_REPO=your-account/track-test` in `local.properties`), or keep the release as a draft, before publishing anything on the real repository.

**2. Install the update without losing data — essential**

Prepare the old app with two exercises, several sets including one with a note, a favorite, a goal, a bodyweight and a photo. Note the number of exercises and sets, and take a few screenshots.

- [ ] **MIG-01 — In-place update.** Install the new APK over the old one, without uninstalling and without clearing storage. → Android accepts the update and the app starts.
- [ ] **MIG-02 — Database preserved.** Compare with the data prepared before installation. → Exercises, weights, reps, dates, notes, goals and favorites are preserved.
- [ ] **MIG-03 — Profile preserved.** Check bodyweight, nickname and photo. → They are still attached to the right account.
- [ ] **MIG-04 — Restart.** Close and reopen the app after this first launch. → The migration is not visibly repeated, the data is still there and no loading screen spins forever.
- [ ] **MIG-05 — First launch offline.** Replay the update on another test installation, without an Internet connection. → Local data is accessible; a cloud problem does not prevent local use.
- [ ] **MIG-06 — Fresh install.** Install on a clean test environment. → Sign-in or guest mode available, creating the first exercise possible. If Android automatically restores an old system backup, it is not a true fresh start: use a dedicated clean test environment for this scenario.

If Android reports an incompatible signature, **do not uninstall the app holding your real data to work around the problem**: rebuild with the right key. An old APK may also be unable to open the new version 5 database; going back to the old APK is not a guaranteed recovery strategy.

**3. Accounts, guest mode and data isolation — essential**

- [ ] **CPT-01 — Guest mode.** Create an exercise and a set, then reopen the app. → Guest data remains available without a Google account.
- [ ] **CPT-02 — First sign-in from guest mode.** Sign in with A after creating this guest data. → Guest data is carried over when A has no local space yet; it does not silently disappear.
- [ ] **CPT-03 — Data specific to A.** Once signed in as A, create `TEST-A-UNIQUEMENT`, a set and a favorite. Sign out, then sign in as B. → Data created only under A does not appear under B. Guest data may be carried over on a first sign-in: keep it distinct from data created under A.
- [ ] **CPT-04 — Back to A.** Create `TEST-B-UNIQUEMENT`, then switch back to A. → You find A's data, without B's. Also check goals, favorites, photo, nickname and bodyweight.
- [ ] **CPT-05 — Google with the release build.** Test a real sign-in with the signed release APK. → The displayed account and the synced account match the chosen account.
- [ ] **CPT-06 — Cancel sign-in.** Open the account picker, then cancel. → The app remains usable and does not stay stuck loading.

**4. Exercises and sets — essential**

- [ ] **EXO-01 — Normal creation.** Create `TEST-NOUVEAU` in a category. → Its page opens after saving; after closing the page, it is in the list.
- [ ] **EXO-02 — Different filter.** Enable the Back filter, then create a Chest exercise. → Creation succeeds, its page opens and the filter does not hide it after creation.
- [ ] **EXO-03 — Keyboard and small screen.** Create an exercise with the keyboard open and, if possible, a large font size. → The Create button remains reachable by scrolling the form.
- [ ] **EXO-04 — Empty name.** Try an empty name or one made of spaces. → No empty exercise is added.
- [ ] **EXO-05 — Editing.** Change the name, category and bodyweight mode of a test exercise. → The saved values are those displayed after reopening; the history remains attached to this exercise.
- [ ] **SER-01 — French decimals.** Add a set at `12,5` kg and 8 reps, then another at `12.5`. → Both record 12.5 kg, without being replaced by zero.
- [ ] **SER-02 — Editing a set.** Change weight, reps, date and note. → Only one set is modified; no copy is created and the values remain correct after restart.
- [ ] **SER-03 — Invalid input.** Try zero reps, a negative value and text pasted into the weight. → An invalid new set is not saved; the form explains the problem.
- [ ] **SER-04 — Bodyweight.** Enter a bodyweight, then add a set without added weight and one with `2,5` kg added. → Bodyweight and added weight are distinct and stored in each set.
- [ ] **SER-05 — Favorite.** Mark a set as favorite, reopen the app, then remove the favorite. → Its state persists correctly in both cases.
- [ ] **SER-06 — Deleting a set.** Delete a test set. → The right item disappears; the other sets are kept.
- [ ] **EXO-06 — Deleting an exercise.** Delete a test exercise that has sets and a linked goal. → Its sets disappear, the other exercises remain and the linked goal does not keep validating automatically on this deleted exercise.

**5. Calculations, records and goals**

- [ ] **CAL-01 — Simple 1RM.** Record 60 kg × 5 reps. → The estimated 1RM is about 70 kg. A set of 100 kg × 1 rep gives 100 kg.
- [ ] **CAL-02 — Rep Max.** With a 1RM of 100 kg as the base, look at the one-rep estimate. → It is 100 kg, not about 96.8 kg.
- [ ] **OBJ-01 — Precise goal.** Create a precise goal of 20 kg × 5. Add 20 kg × 4, then 20 kg × 5. → The first set is not enough; the second one validates the goal.
- [ ] **OBJ-02 — Bodyweight goal.** Create an equivalent goal of 10 reps without added weight. With 80 kg of bodyweight, add a one-rep set, then a ten-rep set. → One rep does not validate the goal; ten do.
- [ ] **OBJ-03 — Manual validation.** Create a manual goal and change its state. → A set must not validate it automatically; the chosen state persists after restart.
- [ ] **OBJ-04 — Editing and deleting.** Change the target of a test goal, then delete it. → The displayed target and the recomputed state are consistent; after deletion it does not reappear on restart.
- [ ] **CAL-03 — Charts.** View an exercise with no sets, with one set, then with several sets; change the period. Also check a history longer than 6 months: a suitable period must be selected on opening. Choose a period with no sets, then use "See full history". → No crash or unjustified empty chart; the details opened match the chosen point. Records and medals stay consistent with the recorded performances.

**6. Firestore and backup — essential**

The path to check for new backups is:

```text
users/{uid}/backups/{value_of_the_active_backup_field}/exercises
users/{uid}/backups/{value_of_the_active_backup_field}/records
users/{uid}/backups/{value_of_the_active_backup_field}/goals
```

`active_backup` is read from the `users/{uid}` document. Its value can change after each upload. The old `users/{uid}/exercises` collection cannot be used to check new additions. A document present in a non-active backup is not enough either: follow the active pointer.

- [ ] **SYN-01 — New exercise online.** Enable automatic backup, create an exercise with a unique name, then wait for the upload to finish. → It is present in `exercises` of the active backup and the `counts.exercises` counter is consistent.
- [ ] **SYN-02 — Set and goal.** Add a set with a note and a test goal. → The fields are correct in `records` and `goals` of the active backup, including weight, reps, date, note and link to the exercise.
- [ ] **SYN-03 — Editing and deleting.** Edit then delete a test set or exercise, and wait for the backup. → The active backup reflects the result. Old backups may keep the old version: this is expected.
- [ ] **SYN-04 — Recovery on another installation.** Sign in with the same account on an empty local installation. → The backed-up data is recovered with the right exercise/sets/goals associations.
- [ ] **SYN-05 — Offline mode.** Cut the network on the test installation, create an exercise and a set, then reopen the app while still offline. → Local data remains present and usable; a slow connection or a cloud failure does not close the app.
- [ ] **SYN-06 — Network back.** Restore the network and use Back up now. → The offline data reaches the active backup, without duplicates. This check must not depend on an immediate automatic upload as soon as the network returns.
- [ ] **SYN-07 — Automatic backup disabled.** Disable it, create an exercise and wait. → It stays local as long as you do not request a manual upload or re-enable the backup. Then start the manual upload. → It is backed up.
- [ ] **SYN-08 — Conflict between devices.** Sync two installations, take them offline and make a different change on each. Bring them back online, upload the first, then sync the second. → A choice is offered on the second; no differing version must be replaced silently. Test both choices with separate disposable datasets.
- [ ] **SYN-09 — Old version.** On a test account and a separate installation, have an old version write to the legacy collections while an `active_backup` exists. Then sync the new one. → The divergence is reported, with information about the old backup; it is not announced as "Up to date" while ignoring the changes.
- [ ] **SYN-10 — Restore from an empty cloud.** With only local test data and no old cloud content, request a recovery. → A missing legacy backup must not silently erase local data. Distinguish this case from a versioned backup deliberately emptied on another device.
- [ ] **SYN-11 — Imperfect old data.** If your test dataset already has sets with zero reps or with no associated exercise, sync it. → The old data is kept and does not block the whole backup with "Failed requirement". Do not create these inconsistencies in your real data to run this test.

**7. Storage errors and retries**

- [ ] **ERR-01 — Automated check.** Replay the Android tests for SQLite failures and retries. → Failed inserts, updates and deletes show a message with Retry; the app stays open.
- [ ] **ERR-02 — No duplicates.** Check the test where the set is inserted before a goal finalization failure. → After Retry, the goal is finalized and only one set exists.
- [ ] **ERR-03 — Observation on a phone.** Watch for any real error during the other scenarios. → No form must claim to have saved an exercise that does not exist; no error must be left without a way to understand it or retry.

These failures are already simulated by the tests. Do not fill up the storage of your personal phone to reproduce them. Any additional manual simulation must be done on a disposable emulator.

**8. Photo and profile**

- [ ] **IMG-01 — Normal photo.** Select a photo, crop it, zoom, confirm, then reopen the app. → The displayed photo matches the crop and persists.
- [ ] **IMG-02 — Large photo.** Select a 12 to 48 megapixel photo. → A loading indicator appears, the UI does not freeze for long and the app does not close; cropping becomes usable.
- [ ] **IMG-03 — Cancel.** Cancel the picker or the crop. → The old photo is kept.
- [ ] **IMG-04 — Inaccessible or unsupported file.** If you have an unreadable test image or a temporarily unavailable file provider, try to select it. → A message is shown and the old avatar remains available.
- [ ] **IMG-05 — Other account.** Choose different photos under A and B and switch back to A. → Each account finds its own photo.

**9. Timer — on a real phone too**

- [ ] **MIN-01 — Basic controls.** Start 60 seconds, pause, resume, add and remove time, then reset. → The display and the actual remaining time stay consistent; resetting cancels the scheduled end.
- [ ] **MIN-02 — Navigation and notification.** Switch screens in the app; use the bubble and the notification actions. → Pause, resume and stop act on the same timer. Tapping the notification opens the timer.
- [ ] **MIN-03 — Screen off.** Start a rest and turn the screen off. → An end alert arrives. With exact alarms allowed and under normal conditions, it matches the scheduled deadline.
- [ ] **MIN-04 — Silent mode.** Enable the no-sound mode, start a rest, then reopen the app. → The setting persists; no unexpected timer sound. Also check vibration on a device that supports it.
- [ ] **MIN-05 — Process recreation.** On a test device, put the app in the background during a timer, then simulate process death. → The state and the sound mode are recovered; no double end. Removing the app from recents does not always prove that the process is dead. Do not use "Force stop" for this scenario: it is not the same system situation.
- [ ] **MIN-06 — Exact alarms denied.** On the test device, test without this permission. → No crash; the system may delay the fallback alarm. Note the difference instead of expecting the precision of the allowed mode.

**10. Health Connect and step counter — on a phone with real data**

- [ ] **SAN-01 — Unavailable or denied.** Test without Health Connect available or by denying the permissions. → An understandable state is shown; workout features remain usable.
- [ ] **SAN-02 — Steps allowed.** Grant access to steps and compare the day with the same source in Health Connect. → The values are consistent, taking into account the source's update delay.
- [ ] **SAN-03 — Refresh.** Walk with the app open in the foreground and wait for a refresh after Health Connect has received the data. → The counter eventually reflects the change without restarting the app. The app reads every minute in the foreground.
- [ ] **SAN-04 — Partial history.** On a test installation that already has an old history, limit the history permission, then resync. → Old cached days do not disappear just because only a recent period was reread.
- [ ] **SAN-05 — Calories and weeks.** Check calories with and without permission, then navigate between weeks. → No crash, no availability wrongly announced and days placed correctly.

**11. Daily steps notification**

- [ ] **NOT-01 — Scheduled send.** Allow notifications, choose a time a few minutes later, then put the app in the background and turn the screen off. → A notification arrives with a step count consistent with the data accessible at that moment.
- [ ] **NOT-02 — Threshold.** Over two trials, choose a threshold above and then below the available step count. → No send when the threshold is not reached; send when it is reached. The threshold is inclusive: exactly the threshold must be enough.
- [ ] **NOT-03 — Disabling.** Disable the reminder before it is due. → It must no longer be sent at the previously chosen time.
- [ ] **NOT-04 — Permission denied.** Deny notifications and test the test notification button. → No crash and understandable feedback about the missing permission.
- [ ] **NOT-05 — Reboot.** With the reminder enabled, reboot the phone, then check the next deadline. → The reminder is rescheduled. Tapping its notification opens the step counter.

For repeated trials, the system's alarm and battery restrictions may introduce a delay. Also test Health Connect background read permissions when they are available: without access to a fresh read, the count used may be the cached one.

**12. Update and distribution flow — essential before release**

At the time this guide was written, `app/src/main/assets/app_version.json` contains `v0.6.1`. Choose a truly new version before building the final APK, for example `v0.6.2` if it has never been distributed. The project currently computes `versionCode = major × 10000 + minor × 100 + patch`: `v0.6.1` gives 601 and `v0.6.2` gives 602. Use three numbers and keep minor and patch between 0 and 99 with this calculation.

- [ ] **MAJ-01 — Version and signature.** Check versionName, versionCode and key of the APK intended for users. → VersionCode higher than the distributed version and same signing key.
- [ ] **MAJ-02 — Real download.** In the test environment, use the link and file that follow the same distribution path as the release. → A real Android APK is downloaded; not a GitHub HTML page or an inaccessible file.
- [ ] **MAJ-03 — Recommended update.** On an old test version, announce a higher version in recommended mode. → The dialog appears, the Update action works and Later leaves the app usable.
- [ ] **MAJ-04 — Recommended reminder.** Check that closing and immediately reopening the app does not show the reminder again during the configured interval. → A new target version can, however, trigger a new prompt.
- [ ] **MAJ-05 — Mandatory update.** Only on the test project, announce a higher version in mandatory mode. → The screen blocks access as intended and the download flow remains usable. Test the link before enabling this mode in production.
- [ ] **MAJ-06 — Installing from the app.** Update an old test version with the signed APK. → The Android installation completes and the data is kept. If Android asks to allow this installation source, follow the normal user flow.
- [ ] **MAJ-07 — What's new and target version.** After installation, check the displayed version and the what's-new text. → The text matches the installed version, is not repeated after acknowledgement and the same update is no longer offered.
- [ ] **MAJ-08 — Network or file error.** In the isolated environment, test a network cut and an invalid link. → An explicit failure appears with a way to retry; no false installation confirmation.
- [ ] **MAJ-09 — Administrator tools.** With an authorized account in the test environment, check APK selection and import. With a non-administrator account, check that the configuration tools are not accessible. → The rights match the account used.

**13. Final visual pass**

- [ ] **UI-01 — Full navigation.** Go through home, search, categories, goals, records, history, profile, step counter and timer. → No blocking and no button that closes a window without an understandable result.
- [ ] **UI-02 — Keyboard and back.** Open each form, enter values, use Back and cancel. → Buttons reachable, consistent closing and no data created by a simple cancel.
- [ ] **UI-03 — Rotation and resume.** Rotate the screen if the device allows it, go to the background, then come back. → Saved data kept, no duplicated sets and consistent timer. Note separately any unsaved fields lost during a rotation.
- [ ] **UI-04 — Readability.** Test a small screen and an enlarged font. → Important actions remain visible or reachable by scrolling.

**14. Rerun the automated checks on the final code**

From PowerShell at the project root:

```powershell
$env:JAVA_HOME='C:/Program Files/Android/Android Studio/jbr'
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --console=plain
```

To also check the release configuration before generating your signed APK:

```powershell
.\gradlew.bat --offline :app:testReleaseUnitTest :app:assembleRelease :app:lintRelease --console=plain
```

An `assembleRelease` task alone does not guarantee that the file is signed for distribution. Then check the APK produced by your signed APK generation flow in Android Studio.

If a command fails only because a dependency is missing from the cache, it is not yet proof of a bug: let Gradle fetch that dependency, then replay the test. Android tests must also be run on a test device. The connected Gradle run may require UTP components missing from the cache; in previous work, the test APKs were run directly with the Android runner.

- [ ] **AUTO-01 — Unit tests.** No errors or failing tests on the final code.
- [ ] **AUTO-02 — Android tests.** The migration, isolation, restore, creation, SQLite retry and image tests pass on the test device.
- [ ] **AUTO-03 — Build and Lint.** Debug and release build; no blocking Lint errors. Review the relevant warnings instead of mistaking them for a functional green light.
- [ ] **AUTO-04 — Traceability.** Note the exact version of the tested APK. If you change the code after testing, replay the scenarios concerned and rebuild the file intended for release.

**15. When can you release?**

**Block the release** if you observe data loss, mixing between accounts, a reproducible crash, an impossible migration, duplicates on retry, a backup announced as up to date with missing data, or a mandatory update whose file does not install.

Before releasing, the essential items are: in-place update, Google sign-in with the signed release, create/edit/delete, active backup check, recovery on another installation, conflict between devices and the real installation flow. If the timer, step counter or notifications are announced as features of the version, also validate these flows on a real phone.

A minor alignment defect can be documented. Data loss or account mix-ups must not be postponed to the next version.

**Form to fill in for each issue**

```text
Test:
APK version:
Device / Android version:
Test account A or B:
Network online / offline:
Exact steps:
Expected result:
Actual result:
Reproducible: always / sometimes / once
Screenshot or Logcat excerpt:
```

Keep useful screenshots and logs locally and remove sign-in tokens, secrets and personal data before sharing them.
