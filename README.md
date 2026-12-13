# Track

> [!WARNING]
> **Branche `gymtracker-depreciated` — ne pas merger.** Elle part du tag `v1.2` (code de la release 1.2) et
> contient uniquement la dernière mise à jour (v1.2.2) de l'ancienne application `com.example.gymtracker`.
> Aucune nouveauté de `main` n'y entre.
>
> Track est désormais publiée sous l'identifiant `app.track.android` (PR #86). Android la voit comme une autre
> application : la mise à jour intégrée ne peut pas remplacer l'ancienne.
>
> **Fonctionnement.** La v1.2.2 marche comme la 1.2. Elle lit à chaque lancement (et au retour au premier plan,
> au plus toutes les 5 min) l'interrupteur en ligne `config/gymtracker-migration.json` sur la branche `main`, par
> l'API GitHub (à jour en une minute au plus), ou par raw.githubusercontent.com en secours (cache de 5 min) :
>
> ```json
> { "migrationRequired": true, "downloadUrl": "https://github.com/vidgame/Track/releases/latest" }
> ```
>
> - fichier absent (404) : rien ne change, les mises à jour restent recherchées ;
> - `migrationRequired: true` : écran de migration à chaque lancement (sauvegarder, exporter, installer la
>   nouvelle application), bandeau permanent, logo grisé, et plus aucune recherche de mise à jour. L'état est
>   retenu sur le téléphone (hors ligne compris) ;
> - l'installation se fait depuis l'app : elle télécharge l'APK de la release Android la plus récente du dépôt
>   (plus récente que la 1.2.2), ou `apkUrl` s'il est donné, et ne l'installe que si c'est `app.track.android`
>   signée par `track-release.jks`. En cas d'échec, un lien ouvre `downloadUrl` (ou `releases/latest`) dans le
>   navigateur. `apkUrl` et `downloadUrl` sont facultatifs (https) ;
> - `migrationRequired: false` : annule un déclenchement par erreur ;
> - interrupteur illisible (pas de réseau, erreur serveur) : aucune recherche de mise à jour ce coup-ci ;
> - filet de sécurité : si une release `app.track.android` est quand même téléchargée, la migration se déclenche
>   au lieu d'une erreur de signature.
> - **échéance intégrée** : à partir du **1er janvier 2027** (date du téléphone), la migration est active pour de
>   bon, même sans interrupteur (fichier retiré, pas de réseau) ; `migrationRequired: false` ne l'annule plus.
>   Le fichier peut donc être supprimé de `main` après cette date sans bloquer les anciens téléphones.
>
> **Ordre de publication.**
> 1. Publier la v1.2.2 depuis cette branche, signée avec l'ancienne clé :
>    `$env:TRACK_RELEASE_PROPERTIES = "$env:USERPROFILE\.track\gymtracker-release.properties"` avant `tools/TrackPublisher.ps1`.
> 2. Laisser quelques jours aux téléphones pour passer en 1.2.2.
> 3. Quand la release de Track est prête, poser l'interrupteur sur `main` (`migrationRequired: true`). Les
>    téléphones le voient au lancement suivant, ou au retour dans l'app (5 min au plus).
> 4. Publier Track (`app.track.android`, v1.4 au moins) sur GitHub.
>
> Code concerné : `app/src/main/java/com/example/gymtracker/AppDeprecation.kt`.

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
4. **Script `security-tests/inspect-deployed-rules.cjs`** (lecture seule des règles publiées) : définir la variable d'environnement `FIREBASE_PROJECT_ID`.

## Build de release

`assembleRelease` vérifie la configuration (tâche `verifyReleaseConfiguration`) et échoue si `TRACK_WEBSITE_URL`, `GOOGLE_WEB_CLIENT_ID` ou la clé de signature manquent. La release active R8 (minification et réduction des ressources).

Clé de signature, conservée hors du dépôt (`*.jks`, `*.keystore` et `keystore.properties` sont ignorés par git) — soit un fichier `keystore.properties` à la racine :

```properties
storeFile=/chemin/vers/track.jks
storePassword=…
keyAlias=…
keyPassword=…
```

soit les variables d'environnement `TRACK_KEYSTORE_FILE`, `TRACK_KEYSTORE_PASSWORD`, `TRACK_KEY_ALIAS` et `TRACK_KEY_PASSWORD` (CI). Pour un essai local sans configuration : `./gradlew assembleRelease -Ptrack.allowUnconfiguredRelease=true` (APK non signé, connexion Google inutilisable).

Le `versionCode` est dérivé du nom de version (`1.2.3` → 10203) : mineur et correctif doivent rester inférieurs à 100.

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
- **Depuis le PC** : double-clic sur `Publier-Track.cmd` (ou `tools\TrackPublisher.ps1 -Build -Notes "…" -Publish`). L'outil prend la version d'`app_version.json`, refuse une version déjà publiée, lance les tests unitaires, compile la release avec la clé de Track (`keystore.properties`, sinon `%USERPROFILE%\.track\release.properties` ; mots de passe demandés s'ils n'y figurent pas) et vérifie que le certificat est bien celui de Track. Il crée ensuite la release `vX.Y` avec l'APK, la rend publique, contrôle ce que voient les apps, remplace l'annonce Firestore `app_config/update` (lue par les téléphones encore en 1.1, via le compte `firebase login` du PC) et supprime les anciennes releases. Prérequis : `gh auth login`, Android SDK, `firebase login` pour l'annonce Firestore. L'option « Test » prépare tout dans `dist\` sans rien publier.
- **Depuis GitHub** : *Releases → Draft a new release*, tag `v1.2.2`, joindre l'APK signé, puis *Publish release*. En ligne de commande : `gh release create v1.2.2 app-release.apk --title "Track 1.2.2" --notes "- Nouveautés"`.

Supprimer une release fait revenir à la précédente : les utilisateurs déjà à jour ne voient plus rien.

## Tests

- Android : `./gradlew testDebugUnitTest lintDebug`
- PC : `cd track-desktop && npm ci && npm test && npm run check`
- Règles Firestore, sur l'émulateur local (Java 21 et `firebase-tools` requis) : `cd security-tests && npm test`

La CI GitHub Actions (`.github/workflows/ci.yml`) lance ces trois suites sur chaque pull request et sur `main`.

## Données et confidentialité

- Les données sont stockées sur le téléphone (Room) et, si l'utilisateur se connecte, dans Firestore sous `users/{uid}`, accessible au seul propriétaire (`firestore.rules`). Les médias peuvent être sauvegardés dans le Google Drive de l'utilisateur (dossier « Track - Médias »).
- **Suppression du compte** : Profil → « Supprimer mon compte ». L'app efface les sauvegardes Firestore, les données locales du compte, ses médias locaux et le compte Firebase Auth. Le dossier Google Drive reste à la main de l'utilisateur.

## Documentation

- [`docs/estimation-1rm.md`](docs/estimation-1rm.md) : définition commune du 1RM estimé (Android et PC).
- [`docs/export-chatgpt.md`](docs/export-chatgpt.md) : export vers ChatGPT et retrait de l'ancien connecteur.
- [`security-tests/README.md`](security-tests/README.md) : tests des règles et rôle administrateur.
- [`track-desktop/README.md`](track-desktop/README.md) : application PC.
- [`CHANGELOG.md`](CHANGELOG.md) : notes de version.
- [`docs/archive/`](docs/archive) : anciens journaux de travail.
