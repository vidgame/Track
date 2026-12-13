# Moderation list (Friends feature)

`assets/blocklist.json` is read by the app (`SocialModeration.kt`): `app/build.gradle.kts` adds
`moderation/assets` to the app's assets. `test-vectors.json` holds the cases checked by
`SocialModerationTest`.

Without Cloud Functions, moderation runs in the app, twice:

- **before publishing**: the nickname and exercise names are cleaned (allowed characters,
  24 or 40 characters) and censored;
- **when displaying** a friend's nickname, requests and records: the text is cleaned and
  censored again. Every viewer uses the Track app, so a text written by a modified client
  is still shown censored. The Firestore rules also cap the length and the allowed
  characters of every published text.

## Origin and license

The list is derived from **List of Dirty, Naughty, Obscene, and Otherwise Bad Words**
(`fr` and `en` lists): <https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words>,
© Shutterstock, Inc. and contributors, licensed under
[Creative Commons Attribution 4.0](https://creativecommons.org/licenses/by/4.0/).

Changes made:

- **removed** terms that censored exercise names or common words
  (`butt`, `hardcore`, `nipple`, `bander`, `baiser`, `folle`, `meuf`, etc.);
- **added** French and English insults and threats missing from the original list
  (`abruti`, `je vais te tuer`, `kill yourself`, `i know where you live`…);
- **roots** (`roots`) detected inside words (`fuck`, `encul`, `connard`…).

## How it works

Each word is lowercased, stripped of accents, with common substitutions
(`0→o`, `1→i`, `3→e`, `4→a`, `5→s`, `7→t`, `@→a`, `$→s`) and repeated letters reduced
(`fuuuck`). Multi-word phrases, spaced letters (`f u c k`), links and numbers of 7 digits or
more are hidden too. Each hidden character becomes `@`.

To change the list: edit `assets/blocklist.json`, add a case to `test-vectors.json`, then run
`gradlew :app:testDebugUnitTest --tests "*SocialModerationTest"`.
