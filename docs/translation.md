# Translating the Android app (beta)

The app is written in French; English is available in beta under
**Profile > Settings > Language**. The choice is stored on the device
(`app_language` preference) and the screen is recreated right away.

## How it works

- The French text is the key: the code says `tr("Enregistrer")`.
  In French, `tr` returns the text unchanged; in another language, it looks up
  the translation in that language's catalog (`TranslationsEn.kt` for English).
- Inserted values: `tr("%s séries", count)`. Formatting follows the chosen language.
- Simple plurals: `trPlural(n, "%s série", "%s séries")`. The rules
  (0 and 1 are singular in French, only 1 in English) are in `I18n.kt`.
- Same word, different meanings: add a context after `@@`, for example
  `tr("Pause@@bouton du minuteur")`. The context is never displayed.
- Stored or compared texts (categories, saved messages, state keys):
  they stay in French. Mark them with `trKey("…")` where they are created,
  and call `tr(value)` when displaying them.
- Android resource plurals are in `res/values/strings.xml`
  (French) and `res/values-en/strings.xml` (English).

## Adding or changing a text

1. Wrap the French text in `tr(...)`.
2. Add the line `"texte français" to "English text"` in the section for the
   relevant file in `TranslationsEn.kt`.
3. Run `./gradlew testDebugUnitTest`: `I18nCatalogTest` reports untranslated
   texts, unused translations, missing `%s` and `Text("…")` calls written
   without `tr`.

## Adding a language

1. Add an entry to `AppLanguage` in `I18n.kt` (code, name in the language itself, `beta = true`).
2. Create its catalog (`TranslationsXx.kt`) modeled on `TranslationsEn.kt`
   and wire it into `catalogFor()` (and into the `trPlural` rule).
3. Create `res/values-xx/strings.xml` for plurals.
4. Add the catalog to the `catalogs` list in `I18nCatalogTest`.

## Current limitations

- The PC application (`track-desktop`) is not translated yet.
- The website's legal pages and the GitHub release notes remain in French.
- Saved data (exercise names, notes) is not translated.
