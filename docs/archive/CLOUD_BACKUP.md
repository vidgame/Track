# Firestore backup

Automatic backups group changes made within three seconds of each other. The local database is still saved immediately.

## Routine writes

Sync reads and verifies the remote backup, then compares exercises, sets and goals by ID. It writes only added or modified rows and deletes removed rows. The profile, fingerprints, counters and revision are published in the same transaction as these changes. For example, editing one set out of 1,000 results in one set write and two metadata writes, with no new full snapshot. Sync reads always cover the full snapshot.

The transaction checks the remote revision: a second device cannot silently overwrite a version that has become newer. The revision advances even if two transactions arrive in the same millisecond. A read interrupted by a change is rejected by the fingerprint or revision check. A network failure does not mark a backup as successful in the UI and does not delete local data.

## First backup and large changes

A first backup, a divergence from the legacy collections, or more than 400 modified rows uses a separate preparation. A payload estimate above 4 MiB also takes this path. This threshold keeps a margin; Firestore's actual limits include indexes and are still enforced by the server.

Prepared rows are written in batches of 400. The active pointer changes only after all batches have succeeded and the transactional revision check has passed. The previous active backup therefore remains usable during preparation.

After a full backup is replaced normally, its old ID joins a `retired_backups` queue. A separate task, limited to fifteen seconds, deletes its three subcollections in batches, then its document. Each batch checks that the backup is still in the queue and is not active. An error leaves the queue in place for a later upload and does not turn a successful publication into a failure.

Old archives that existed before this change, historical divergent backups and abandoned preparations are not deleted automatically. Deleting them would require a separate inventory; deleting only a parent document does not free its subcollections. An active backup updated in place does not keep a version of every change.

## Compatibility and validation

The paths `users/{uid}/backups/{id}/{exercises,records,goals}` and the historical fingerprints remain compatible with the Android and PC readers. No production rule is changed. The Track-ChatGPT reader is not present in the current working tree and could not be checked.

`CloudBackupDeltaTest` checks minimal writes, deletions, the profile, thresholds and reconstruction by fingerprint. `CloudBackupStoreTest` checks the full cycle against a local Firestore emulator: publication, update, conflict, profile removal, bulk replacement, recursive cleanup and empty backup. It is skipped by default and requires the `firestoreEmulator=true` instrumentation argument, an Android emulator and a Firestore emulator on `10.0.2.2:8093` for the dummy project `demo-track-cloud`. That emulator's permissive rules must stay local; they are not the production rules.

Official documentation checked by Terra: [transactions](https://firebase.google.com/docs/firestore/manage-data/transactions), [limits](https://firebase.google.com/docs/firestore/quotas), [deleting subcollections](https://firebase.google.com/docs/firestore/manage-data/delete-data), [offline mode](https://firebase.google.com/docs/firestore/manage-data/enable-offline).

Validation of October 29, 2026: 97 JVM tests and 38 PC tests passed; APK build and Lint passed; Android Firestore integration test passed on the isolated AVD, including rejection of a corrupted fingerprint, preservation of an unprocessed archive and of an active ID present in the queue by mistake, and two concurrent publications with a single success. Local logs in `output/cloud-incremental-*.log`. Production Firestore volumes and rules were not validated: Terra's inspection of the console stopped before this check. No production data or rule was modified.
