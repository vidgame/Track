# Track Cloud Functions

## `reclaimRetiredBackups` (#13)

Deletes, on the server side, cloud backups that are no longer used:

- backups **replaced** by a full publication;
- **abandoned preparations** (app killed or network lost during an upload). The app spots them from the time contained in their ID and, after one hour, moves them from `pending_backups` to `retired_backups`.

The function is triggered on every write to `users/{uid}`. It deletes each backup listed in `retired_backups` together with its subcollections (`recursiveDelete`), then removes it from the list. The active backup is never touched.

As long as the function is not deployed, the app keeps cleaning up by itself, in a bounded way (at most 10 backups and 15 seconds after each upload). Both mechanisms can coexist.

## Friends feature (`social*`)

Callable functions used by the app (`social.js`): `socialSetup`, `socialRegenerateCode`, `socialSendRequest`, `socialRespond`, `socialRemove`, `socialPublish`, `socialReport`, `socialLeave`.

- **Only these functions write** to `social/{uid}`, `friend_codes/{code}`, `pr_shares/{uid}` and `social_reports/{id}` (see `firestore.rules`). A client can neither add itself to someone's friends nor publish unmoderated text.
- **Friend code**: 8 characters (alphabet without 0/O/1/I), shown as `TRK-XXXX-XXXX`. No search by e-mail or nickname. 10 code attempts per hour per account.
- **Shared data**: the nickname and, when sharing is on, the best record of each exercise (name, category, load, reps, date). No notes, media or body weight. `pr_shares/{uid}.readers` holds exactly the friends.
- **Moderation** (`moderation.js`): nicknames and exercise names are cleaned (allowed characters, 24 or 40 characters), then banned words, links and numbers of 7 digits or more are replaced with `@`. See `MODERATION.md`.
- **Reports**: reason picked from a closed list, copy of the published nickname and names in `social_reports/{reporter}_{reported}` (one per day per profile, at most 20 per day), optional block. Admins read reports in the Firebase console and can set `status` to `reviewed` or `actioned`.
- **Limits**: 50 friends, 50 incoming requests, 20 outgoing requests, 300 published records.
- **Leaving**: `socialLeave` deletes everything (profile, code, share, presence in friends' lists). The app calls it before deleting an account that has a social profile.

## Deployment

Cloud Functions require the Firebase project's **Blaze** plan.

```powershell
cd functions
npm ci
npm test
npx firebase deploy --only functions,firestore:rules
```

The region is `europe-west1` (change it in `index.js` if the Firestore database is elsewhere).

## Out of scope

The legacy collections `users/{uid}/{exercises,records,goals}`, still written by versions before 1.1, are not deleted: a minimum app version must be enforced first.
