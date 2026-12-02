# Track

Application Android de suivi d'entraînement (séances, records, objectifs, podomètre, sauvegarde cloud Firebase) et son compagnon PC `track-desktop` (Electron).

## Configuration locale (non versionnée)

Aucune donnée propre à un déploiement n'est dans ce dépôt. Avant de compiler :

1. **Android — Firebase** : télécharger `google-services.json` depuis la console Firebase et le placer dans `app/`. Le modèle `app/google-services.example.json` montre la structure attendue.
2. **Android — paramètres** : ajouter dans `local.properties` (ou `~/.gradle/gradle.properties`) :
   ```properties
   TRACK_WEBSITE_URL=https://votre-site/
   GOOGLE_WEB_CLIENT_ID=xxxxxxxxxxxx-xxxxxxxx.apps.googleusercontent.com
   ```
   Optionnel : `UPDATE_GITHUB_REPO=owner/repo` pour changer le dépôt des mises à jour (par défaut `vidgame/Track`).
3. **PC** : copier `track-desktop/electron/firebase-config.example.json` en `firebase-config.json` et le remplir.
4. **Scripts `security-tests/`** : définir la variable d'environnement `FIREBASE_PROJECT_ID`.

La signature des APK de release utilise une clé conservée hors du dépôt (`*.jks`, `*.keystore` et `keystore.properties` sont ignorés par git).

## Mises à jour automatiques (releases GitHub)

Au démarrage, l'app lit la **dernière release publiée** de `UPDATE_GITHUB_REPO`, sans jeton. **Le dépôt doit donc être public.** Elle propose la mise à jour si :

- le tag de la release est une version supérieure à celle installée (`v1.2`, `1.2.3`…) ;
- la release contient un fichier `.apk`.

L'APK téléchargé n'est installé que s'il porte le même nom de paquet, la version du tag et **la même clé de signature** que l'app installée.

| Release GitHub | Dans l'app |
| --- | --- |
| Tag | Version cible |
| Titre | Titre de la fenêtre (« [obligatoire] » dans le titre rend la mise à jour bloquante) |
| Description | « Quoi de neuf ? » |
| Brouillon ou pré-release | Ignorée |

**Publier une version :**

- **Depuis l'app** (compte admin, Profil → « Configurer la prochaine maj ») : renseigner un jeton GitHub *fine-grained* limité au dépôt, avec la permission *Contents : Read and write*. « Envoyer » crée la release en brouillon et y joint l'APK ; « Publier » la rend visible. Le mode bloquant, le rappel et le message sont enregistrés dans un commentaire invisible de la description.
- **Depuis GitHub** : *Releases → Draft a new release*, tag `v1.3`, joindre l'APK signé, puis *Publish release*. En ligne de commande : `gh release create v1.3 app-release.apk --title "Track 1.3" --notes "- Nouveautés"`.

Supprimer une release fait revenir à la précédente : les utilisateurs déjà à jour ne voient plus rien.

## Tests

- Android : `./gradlew testDebugUnitTest`
- PC : `cd track-desktop && npm ci && npm test`
