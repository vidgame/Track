# Moderation list (Friends feature)

`moderation/blocklist.json` is used by the server (`moderation.js`) and by the app
(`SocialModeration.kt`, which reads it from its assets: `app/build.gradle.kts` adds this folder
to the assets). Both implementations pass the same cases: `test/moderation-vectors.json`.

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

To change the list: edit `blocklist.json`, add a case to `test/moderation-vectors.json`,
then run `npm test` here and `gradlew :app:testDebugUnitTest --tests "*SocialModerationTest"`.
