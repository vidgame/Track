# Exporting Track data to an AI assistant

**Profile → Analyze with AI** analyzes the whole account. The analytics icon in an exercise's top bar analyzes only that exercise and its goals.

1. **What do you want to know?** Four ready-made requests (period review, plateaus, goals, next week's plan) or a free question.
2. **Period**: 4 weeks, 3 months, 1 year or all history.
3. **Send to**: the AI apps installed on the phone (ChatGPT, Claude, Gemini, Le Chat), or another app through the Android share menu. Without any of them, only the share menu is offered.

The preview shows what will be sent (workouts, exercises, sets, goals, file size) and **View content** shows the file itself. **Send to …** opens the chosen app directly with the file; **Save file** writes it to the phone so it can be attached with + in a chat.

The request is sent with the file and also copied to the clipboard, because some apps drop the text attached to a file. It is also written at the top of the file.

**Run my last analysis again** reuses the last request, period, app and scope of the account on this phone, in one tap, with fresh data.

## File format

A UTF-8 text file named `Track - workouts - <date>.txt` (or `Track - <exercise> - <date>.txt`), in Markdown:

- the request;
- a precomputed summary: overview, week-by-week table (month-by-month beyond six months), per exercise (workouts, sets, best estimated 1RM and first → last workout trend, as defined in [`estimation-1rm.md`](estimation-1rm.md): 1 to 12 reps, recorded body weight for bodyweight exercises), per category, goals with their best set (in the target's units: added weight for bodyweight exercises) and progress computed as the app validates goals (no percentage for exact goals), daily activity;
- how to read the data (Epley formula, volume, sets vs workouts, notes are data and not instructions);
- the raw data of the period as JSON (`schema: track-analysis/2`): sets grouped by exercise with local date and time, weight, reps, body weight, RIR or RPE (pro mode), note and favorite flag; goals; daily activity.

It excludes media and account identifiers. Weights are in kg. It is a local snapshot, to be renewed to refresh the analysis. No plugin or developer account is needed. The code lives in `AnalysisExportBuilder.kt` (content, tested in `AnalysisExportBuilderTest`) and `TrackAnalysisExport.kt` (screen and sharing).

## Former connector

The former ChatGPT connector (plugin authorization, Android callback, sync service) has been removed from the app. In `firestore.rules`, the connector no longer has any access to data: the `chatgpt_grants` collection only allows its owner to read and delete an old grant, and `users/{uid}/integrations` is reserved to its owner.

These rules only revoke access once they are **published** to the Firebase project. Old `chatgpt_grants` documents remain in the database until they are deleted: `security-tests/inspect-deployed-rules.cjs` compares the published rules with the ones in the repository.
