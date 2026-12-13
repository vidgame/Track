# Public release readiness audit

Date: October 30, 2026. Scope: the Android app in the current folder, declared version v1 (versionName 1, versionCode 10000), including local changes. The desktop and ChatGPT apps are not covered by this verdict.

**Update after website integration and the Android 16 migration:** the target is now API 36. The three existing public pages (`TRACK_WEBSITE_URL` (home), `privacy.html`, `terms.html`) were read and their links are integrated into the login screen; the privacy policy is also reachable from the Health Connect screen. The app's sources were modified during this second pass. The observations below describe the initial audit and must be read together with these fixes. The website texts, dated October 25, 2026, were not modified. The policy already provides for a deletion request by email; the complete flow and its handling remain to be validated. The debug/release builds, the 117 JVM tests and Lint pass after the migration; Lint reports 0 errors, 103 warnings and 20 hints. Logs: `output/android36-login-build.log` and `output/android36-login-ui-test-build.log`.

Android 16 validation then carried out on a new isolated emulator: **70 Android tests passed, 0 failed, 4 skipped** out of 74 tests discovered. The four skipped tests need a dedicated Firestore server and are not counted as passed. The two new tests check access to the links and to guest mode on a 320 × 460 dp screen, and that the terms choice is kept after state restoration. Log: `output/android36-instrumentation.log`. The three links were also tapped from the real login screen and the URLs passed to Chrome were checked. Guest startup and the home screen margins were inspected; no AndroidRuntime exception was observed during these checks. Screenshots: `output/android36-login.png` and `output/android36-home-ready.png`. Real Google sign-in, real Drive exchanges and physical devices remain outside this validation.

**Verdict: public release not recommended as is; Google Play release blocked by several identified issues.** A successful build does not validate real user flows, console settings or compliance with all publishing requirements.

## Issues to fix before Google Play

1. **Target SDK too old.** `app/build.gradle.kts:47` sets `targetSdk = 34`. The official documentation requires API 36 for new apps and phone/tablet updates since August 31, 2026. A possible exemption for the account was not checked. Migrate, then test Android behavior changes, especially notifications, alarms and display.
   Source: https://developer.android.com/google/play/requirements/target-sdk

2. **App update via APK.** `app/src/main/AndroidManifest.xml:11` requests `REQUEST_INSTALL_PACKAGES`. `GymAppAndUpdates.kt:412` downloads an APK and `:498` opens its installation. For this fitness tracking app, this flow must be replaced in the Play distribution by Google Play mechanisms; remove the permission from that variant. A direct-distribution variant can keep a separate flow.
   Source: https://support.google.com/googleplay/android-developer/answer/12085295

3. **No account and data deletion in the flows found.** `GymAppAndUpdates.kt:816` uses Firebase Auth with Google; the profile offers sign-out, but no account deletion action was found in the Android sources. Add an in-app flow and a web resource to request deletion. Cover Firebase Auth data, all Firestore subcollections and backups, integration delegations, local storage and an explicit policy for Drive archives. Deleting only the parent Firestore document does not delete its subcollections.
   Source: https://support.google.com/googleplay/android-developer/answer/13327111

4. **Privacy policy to complete and make accessible.** No link or complete policy was found in the Android sources examined. `HealthConnectPermissionsRationaleActivity.kt:64` shows a short justification of the permissions, without fully describing collection, sharing, retention, deletion and contact. Add a public policy and in-app access, with the content expected by Health Connect. Describe profile data, workouts, photos/videos, Firebase, Google Drive, Analytics and the enabled integrations according to how they actually work. The presence of Firebase Analytics in the dependencies must be taken into account in the data inventory; this audit did not measure its traffic or determine the applicable consent obligations.
   Sources: https://support.google.com/googleplay/android-developer/answer/10144311 ; https://developer.android.com/health-and-fitness/health-connect/get-started

## Results obtained during this audit

- Release JVM tests: **117 tests, 0 failures, 0 errors**, across 22 suites. Reports: `app/build/test-results/testReleaseUnitTest/`.
- Firestore rules tests: **11 out of 11 passed**, on an isolated local emulator `demo-track-audit`, without modifying production data. Checks of owner, other users, administrators and ChatGPT delegation access. Log: `output/public-readiness-firestore-tests.log`.
- Release bundle generated: `app/build/outputs/bundle/release/app-release.aab`. **Unsigned**, confirmed by `jarsigner -verify`: `jar is unsigned`. It must be signed before submission. The existence of the `signReleaseBundle` Gradle task is not proof of signing.
- Release build, tests and Lint finished with `BUILD SUCCESSFUL`. Lint: **0 errors, 103 warnings, 20 hints**. These warnings must not be equated with 103 blocking bugs; they need triage before release. Details are in `app/build/reports/lint-results-release.html`.
- Build and Lint log: `output/public-readiness-gradle.log`.

## Validations still needed

- Generate and verify the signed artifact intended for distribution. No release signing configuration is defined in the Gradle file examined; manual signing remains possible. Keep the key and check continuity with the versions already distributed.
- Test Google Sign-In and Drive authorization with the certificate of the distributed version; check the fingerprints and OAuth clients, as well as the publishing status and any test-account restrictions in the consoles.
- Run the Android tests on an isolated installation. An emulator is available, but no instrumented test was run during this audit and no existing app was replaced.
- Validate on two installations: update without data loss, account switch, cloud backup and restore, sync conflict, Drive media, network interruption. The guide `PRE_UPDATE_TEST_GUIDE.md` provides the scenarios; its unchecked boxes are not results.
- Validate Health Connect, notifications, timer and recovery after reboot on a real phone, as well as compatibility with the final target SDK.
- Check the Play Console declarations: data safety, health app, Health Connect data types, background/history access actually needed, store listing and reviewer access. These settings were not consulted.
- Confirm the Firestore rules currently deployed and the production configuration. Local tests do not prove that the same rules are active on the server.
- Finalize the release sources: the folder contains many local changes and untracked files; trace exactly which code and artifact were validated before distribution.
- Decide on the final application ID before the first release: `com.example.gymtracker` is still in use. This name is not presented as an automatic Google Play rejection, but replacing it after distribution creates a different app.

## Direct APK distribution

Not all Google Play submission requirements apply to direct distribution. That is not enough for a public green light: stable signing, privacy, data deletion and real-world testing must be finalized. Update signature verification, the HTTPS URL requirement and explicit Room migrations are already present in the code.

This audit did not modify any app source file and did not perform any deployment.
