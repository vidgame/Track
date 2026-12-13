# Set media — storage choices

The current version uses private local copies, a direct Google Drive button and an optional automatic backup. No media file, media library index, local path or encoded content is added to Firestore backups.

## Direct and automatic Google Drive

- In the media library, the three-dot menu offers "Back up" to start Google Drive sync. The first tap requests Google authorization for files created by Track (`drive.file`), on the Google account signed in to Track. The Drive card groups status and settings; it no longer contains a second sync button. "Export a file" keeps the ZIP export to a chosen folder, including in guest mode.
- The "Auto backup" switch requests the same authorization, then saves the choice for that account. It starts a first backup, then additions or changes to the media index schedule a new upload. Opening the app also resumes pending uploads.
- The Google Drive card is also reachable from the profile settings. Two options, saved per account and enabled by default, include videos and allow mobile data. They apply to manual and automatic Drive backups; export through the picker keeps its own media choice. Disabling videos does not delete any backup already on Drive.
- Android JobScheduler handles background uploads when a network connection is available, under the constraints imposed by Android. If mobile data is disabled, the backup waits for an unmetered network and refuses cellular connections and VPNs, which can hide the underlying network. Jobs persist across reboots. A network drop triggers a retry with increasing delay; Drive transfers are split into 1 MB chunks and can resume from their confirmed position.
- The personal "Track - Médias" folder contains one ZIP archive per media item, with the set's information and its favorite flag. These archives are compatible with the existing reimport. Photos and videos are not recompressed with quality loss. Successes are remembered to avoid re-sending the same files after each addition.
- On opening and during syncs, Track detects archives of media missing from the app, without downloading them. A dialog shows the number of media items and offers "Reimport" or "Later". Confirmation authorizes only the detected versions; it is kept for network retries. Existing local files and deliberate deletions are respected. "Later" postpones the prompt to the next launch.
- After "Later", the three-dot menu of "My media" can start "Reimport": Track searches for and retrieves missing media from Google Drive, even if the library is empty and automatic backup is disabled. This action does not change the automatic backup setting and uploads no media. "Reimport a file" keeps the manual choice of a ZIP archive.
- A manual backup also checks that the archives are present in Drive. A version already backed up is not sent again; a change to the media's information creates a separate archive, without overwriting previous versions. A reimport keeps the ID and the saved favorite flag as long as no explicit local choice replaces it, so that the same version is found on Drive. Deleting a local copy does not delete its Drive archive.
- Track stores no Google token. Google provides a new token at upload time, without user interaction if the authorization is still valid. If it is revoked, the button lets the user grant it again. Settings and upload sessions stay private on the phone and are excluded from Android backup.
- On sign-out or account switch, other accounts' jobs are cancelled; the account identity is also checked during transfers.

Administrator prerequisite, one time only: enable the **Google Drive API** in the app's Firebase/Google Cloud project ([console](https://console.cloud.google.com/apis/library/drive.googleapis.com)), if not already done. The existing Android OAuth client must match the package name and certificate of the APK used; the Google consent configuration must allow the users concerned. No server secret key or new Firebase service is needed.

Sources: [Google authorization on Android](https://developer.android.com/identity/authorization), [enabling Google APIs](https://developers.google.com/workspace/guides/enable-apis), [resumable Drive uploads](https://developers.google.com/workspace/drive/api/guides/manage-uploads).

Validation of the reimport hotfix on 10/30/2026: debug and release builds succeeded, debug Lint with no errors, 117 JVM tests and 19 Android media/recovery/preferences tests passed. The new test checks Drive reimport from an empty library and preservation of the manual ZIP choice. No transfer with a real Google Drive account was tested.

## Options considered

| Option | Consequence | Decision |
| --- | --- | --- |
| Firebase Storage | Requires the Blaze plan and a billing account; does not guarantee no costs for the administrator. | Rejected. |
| Third-party hosting with a shared free quota | Quota shared by all users, risk of saturation and extra configuration. | Rejected for this version. |
| Google Drive API and each user's personal storage | Extra Google authorization and enabling the API in the existing project. | Implemented: direct button and optional automatic backup. |
| Android file picker + personal Drive | The user chooses a provider or a local folder. | Kept as a fallback manual export in the menu. |

Official sources consulted: [Firebase Storage billing requirements](https://firebase.google.com/docs/storage/faqs-storage-changes-announced-sept-2024), [Android document picker](https://developer.android.com/training/data-storage/shared/documents-files).

## Usage

1. Open a set in the history or a personal record, then "Media".
2. Choose "Add a photo or video". An independent copy is saved in Track; deleting the original from the gallery afterwards does not break this copy.
3. Open the profile, then "My media" to browse the library. Each thumbnail comes with the exercise name, load, reps, date and notes of the set.
4. Use the All / Photos / Videos and Favorite sets filters. The heart toggles the set's favorite flag, shared by all its media and the history.
5. Choose "Back up": photos are included by default; uncheck "Photos only" to include videos. Then choose your personal Drive or a local folder to save the ZIP archive.
6. On another phone, first retrieve exercises and sets through the usual backup, then "My media" → "Reimport". Favorites included in newly imported media are reapplied to the recovered sets.

Export through the picker stays manual. Its success does not guarantee that the chosen provider has finished uploading. The direct Google Drive button, on the other hand, follows the API's upload confirmation. Cloud storage comes from the user's personal account, within its available quota. No hosting or extra subscription is added to Track.

## Retention and limits

- Copies and atomic index in `filesDir/set-media`, with a separate directory per account. Guest mode keeps its own library; it is not transferred automatically to the first signed-in account.
- Media are excluded from Android's automatic cloud backup. Uninstalling or clearing data deletes the local copies: the exported archive is needed to recover them.
- Original files and existing archives are not deleted when a media item is removed from Track.
- Deleting a set does not delete its media: they remain viewable with the stored information. Their heart is disabled while the set is missing.
- Linking checks the set ID, exercise and date to avoid associating an old media item with a new set that reuses its ID. Editing a set updates its media index, including when its date changes.
- Photos are kept in their original format. Preview decoding is size-limited and takes phone photo orientation into account. Videos play in the app and pause when it goes to the background.
- Limits: 512 MB per file, 2,000 media items per account, 4 GB maximum archive. Playback depends on the formats supported by Android. On Android 8.0, videos use an icon instead of a thumbnail.
- Reimport checks the whole archive in a temporary space before publishing. File names, duplicates, sizes and unreadable files are checked; no arbitrary path from the archive is extracted. Reimporting the same archive adds no duplicates.

## Verification of the initial local version

The trials use a separate temporary emulator, with no network and no user Google account. They do not validate the actual upload by the Google Drive app on a signed-in phone.

The tests cover the independent copy from the gallery, account isolation, persistence after reopening, photos-only or photos-and-videos exports, reimport without duplicates, information and favorites included in the archive, incomplete or malformed archives, unreadable photos, photo orientation, set favorites and media viewing.

Final validation: 47 JVM tests passed; 12 Android tests passed, including video playback and restoration of the Media screen after recreation. Both APKs assembled and Lint passed (0 errors; Android modernization and static analysis warnings remain). Screenshot of the media library inspected visually.

- APK: `app/build/outputs/apk/debug/app-debug.apk`.
- Android report: `app/build/reports/media-instrumentation.txt`.
- Screenshot: `app/build/reports/media-library.png`.
- Lint report: `app/build/reports/lint-results-debug.html`.

No installation on the user's emulator, no Firestore write and no change to cloud infrastructure was made during these checks.
