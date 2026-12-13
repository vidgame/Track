# Exporting Track data to ChatGPT

In **Profile → Analyze with ChatGPT**, choose **Share file** then ChatGPT, or **Save file** and attach it with the + button in a conversation.

The UTF-8 text file contains structured JSON: exercises, sets with notes and dates, goals, favorites, bodyweight and the activity history available on the phone. It excludes media and account identifiers. A `records` entry is a set. Weights are in kg and set dates in Unix milliseconds.

It is a local snapshot, to be renewed to refresh the analysis. No plugin or developer account is needed.

## Former connector

The former ChatGPT connector (plugin authorization, Android callback, sync service) has been removed from the app. In `firestore.rules`, the connector no longer has any access to data: the `chatgpt_grants` collection only allows its owner to read and delete an old grant, and `users/{uid}/integrations` is reserved to its owner.

These rules only revoke access once they are **published** to the Firebase project. Old `chatgpt_grants` documents remain in the database until they are deleted: `security-tests/inspect-deployed-rules.cjs` compares the published rules with the ones in the repository.
