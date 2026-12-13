# Track Cloud Functions

## `reclaimRetiredBackups` (#13)

Deletes, on the server side, cloud backups that are no longer used:

- backups **replaced** by a full publication;
- **abandoned preparations** (app killed or network lost during an upload). The app spots them from the time contained in their ID and, after one hour, moves them from `pending_backups` to `retired_backups`.

The function is triggered on every write to `users/{uid}`. It deletes each backup listed in `retired_backups` together with its subcollections (`recursiveDelete`), then removes it from the list. The active backup is never touched.

As long as the function is not deployed, the app keeps cleaning up by itself, in a bounded way (at most 10 backups and 15 seconds after each upload). Both mechanisms can coexist.

## Deployment

Cloud Functions require the Firebase project's **Blaze** plan.

```powershell
cd functions
npm ci
npm test
npx firebase deploy --only functions
```

The region is `europe-west1` (change it in `index.js` if the Firestore database is elsewhere).

## Out of scope

The legacy collections `users/{uid}/{exercises,records,goals}`, still written by versions before 1.1, are not deleted: a minimum app version must be enforced first.
