# Traduction de l'app Android (bêta)

L'app est écrite en français ; l'anglais est disponible en bêta dans
**Profil > Paramètres > Langue**. Le choix est enregistré sur l'appareil
(préférence `app_language`) et l'écran est recréé aussitôt.

## Principe

- Le texte français sert de clé : on écrit `tr("Enregistrer")` dans le code.
  En français, `tr` rend le texte tel quel ; dans une autre langue, il cherche
  la traduction dans le catalogue de cette langue (`TranslationsEn.kt` pour l'anglais).
- Valeurs insérées : `tr("%s séries", count)`. Le formatage suit la langue choisie.
- Pluriels simples : `trPlural(n, "%s série", "%s séries")`. Les règles
  (0 et 1 au singulier en français, 1 seul en anglais) sont dans `I18n.kt`.
- Même mot, sens différents : on ajoute un contexte après `@@`, par exemple
  `tr("Pause@@bouton du minuteur")`. Le contexte n'est jamais affiché.
- Textes stockés ou comparés (catégories, messages enregistrés, clés d'état) :
  ils restent en français. On les marque avec `trKey("…")` là où ils sont créés,
  et on appelle `tr(valeur)` au moment de les afficher.
- Les pluriels des ressources Android sont dans `res/values/strings.xml`
  (français) et `res/values-en/strings.xml` (anglais).

## Ajouter ou modifier un texte

1. Entourer le texte français avec `tr(...)`.
2. Ajouter la ligne `"texte français" to "English text"` dans la section du
   fichier concerné de `TranslationsEn.kt`.
3. Lancer `./gradlew testDebugUnitTest` : `I18nCatalogTest` signale les textes
   non traduits, les traductions inutilisées, les `%s` manquants et les
   `Text("…")` écrits sans `tr`.

## Ajouter une langue

1. Ajouter une entrée à `AppLanguage` dans `I18n.kt` (code, nom dans la langue, `beta = true`).
2. Créer son catalogue (`TranslationsXx.kt`) sur le modèle de `TranslationsEn.kt`
   et le brancher dans `catalogFor()` (et dans la règle de `trPlural`).
3. Créer `res/values-xx/strings.xml` pour les pluriels.
4. Ajouter le catalogue à la liste `catalogs` de `I18nCatalogTest`.

## Limites actuelles

- L'application PC (`track-desktop`) n'est pas encore traduite.
- Les pages légales du site et les notes de version GitHub restent en français.
- Les données enregistrées (noms d'exercices, notes) ne sont pas traduites.
