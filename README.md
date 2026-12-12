# Track

> [!WARNING]
> **Branche `gymtracker-depreciated` — ne pas merger.**
> Cette branche n'a **pas** pour but d'être fusionnée dans `main`. Elle contient uniquement la
> dernière mise à jour (v1.3) de l'ancienne application `com.example.gymtracker`.
>
> Track est désormais publiée sous l'identifiant `app.track.android` (PR #86). Android la voit comme
> une autre application : la mise à jour intégrée ne peut pas remplacer l'ancienne. Cette v1.3 :
>
> - explique à chaque lancement **pourquoi** il faut installer une nouvelle application (nouvel
>   identifiant, deux icônes Track le temps de la migration) ;
> - prévient que l'application **ne sera plus mise à jour** et que l'on **ne peut pas garantir
>   qu'elle continuera à fonctionner** (écran au lancement + bandeau permanent) ;
> - dit ce que deviennent les données : compte Google → récupérées depuis le cloud dans Track ;
>   mode invité → restent sur le téléphone, non transférables ;
> - guide la migration (sauvegarder, installer Track, se connecter avec le même compte, vérifier,
>   désinstaller) et ouvre Track si elle est installée, sinon sa page de téléchargement ;
> - coupe la recherche de mises à jour automatiques (les releases du dépôt sont désormais celles
>   de Track).
>
> **Ordre de publication :** publier cette v1.3 *avant* la première release de Track
> (`app.track.android`). Sinon les téléphones en v1.2 trouveraient la release de Track et leur
> mise à jour intégrée échouerait (APK d'un autre paquet).
>
> Code concerné : `app/src/main/java/com/example/gymtracker/AppDeprecation.kt`. La récupération
> des données repose sur le même projet Firebase (`track-44dc4`), où `app.track.android` est enregistrée.

<!-- Statut affiché automatiquement : badges shields.io. Ceux du tableau sont recalculés par le workflow
     « Statut README » (.github/workflows/statut.yml) à chaque release, séparément pour Android et PC. -->
<div align="center">

| | Dernière version | Publiée le | Téléchargements | |
| --- | :---: | :---: | :---: | --- |
| 📱 **Téléphone** (Android) | ![Version Android](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fandroid-version.json) | ![Date Android](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fandroid-date.json) | ![Téléchargements Android](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fandroid-downloads.json) | [Télécharger l'APK](https://github.com/vidgame/Track/releases/latest) |
| 💻 **PC** (Windows) | ![Version PC](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fpc-version.json) | ![Date PC](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fpc-date.json) | ![Téléchargements PC](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fvidgame%2FTrack%2Fstatut%2Fpc-downloads.json) | [Télécharger pour PC](https://github.com/vidgame/Track/releases?q=pc-v&expanded=true) |

[![Dernière mise à jour](https://img.shields.io/github/last-commit/vidgame/Track/main?label=derni%C3%A8re%20mise%20%C3%A0%20jour)](https://github.com/vidgame/Track/commits/main)
[![CI](https://img.shields.io/github/actions/workflow/status/vidgame/Track/ci.yml?branch=main&label=CI)](https://github.com/vidgame/Track/actions/workflows/ci.yml)
[![Licence](https://img.shields.io/github/license/vidgame/Track?label=licence)](LICENSE)

</div>

Application Android de suivi d'entraînement (séances, records, objectifs, podomètre, sauvegarde cloud Firebase) et son compagnon PC `track-desktop` (application native Rust).

## Configuration locale (non versionnée)

Aucune donnée propre à un déploiement n'est dans ce dépôt. Avant de compiler :

1. **Android — Firebase** : télécharger `google-services.json` depuis la console Firebase et le placer dans `app/`. Le modèle `app/google-services.example.json` montre la structure attendue.
2. **Android — paramètres** : ajouter dans `local.properties` (ou `~/.gradle/gradle.properties`) :
   ```properties
   TRACK_WEBSITE_URL=https://votre-site/
   GOOGLE_WEB_CLIENT_ID=xxxxxxxxxxxx-xxxxxxxx.apps.googleusercontent.com
   ```
   Optionnel : `UPDATE_GITHUB_REPO=owner/repo` pour changer le dépôt des mises à jour (par défaut `vidgame/Track`).
3. **PC** : copier `track-desktop/firebase-config.example.json` en `track-desktop/firebase-config.json` et le remplir.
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
- **Depuis le PC** : double-clic sur `Publier-Track.cmd` (ou `tools\TrackPublisher.ps1 -Build -Notes "…" -Publish`). L'outil prend la version d'`app_version.json`, refuse une version déjà publiée, lance les tests unitaires, compile la release avec la clé de Track (`keystore.properties`, sinon `%USERPROFILE%\.track\release.properties` ; mots de passe demandés s'ils n'y figurent pas) et vérifie que le certificat est bien celui de Track. Il crée ensuite la release `vX.Y` avec l'APK, la rend publique, contrôle ce que voient les apps, remplace l'annonce Firestore `app_config/update` (lue par les téléphones encore en 1.1, via le compte `firebase login` du PC). Les anciennes releases restent sur GitHub. Prérequis : `gh auth login`, Android SDK, `firebase login` pour l'annonce Firestore. L'option « Test » prépare tout dans `dist\` sans rien publier.
- **Depuis GitHub** : *Releases → Draft a new release*, tag `v1.3`, joindre l'APK signé, puis *Publish release*. En ligne de commande : `gh release create v1.3 app-release.apk --title "Track 1.3" --notes "- Nouveautés"`.

Supprimer une release fait revenir à la précédente : les utilisateurs déjà à jour ne voient plus rien.

**Releases de l'application PC.** Elles partagent le dépôt avec celles d'Android et se distinguent par leur tag, `pc-vX.Y.Z` (par exemple `pc-v2.0.0`). Publie-les **sans les marquer comme « Latest »** : `releases/latest` doit rester la release Android, que les téléphones et le lien « Télécharger l'APK » lisent.

```sh
gh release create pc-v2.0.0 track-analytics.exe --title "Track PC 2.0.0" --notes "- Nouveautés" --latest=false
```

Par sécurité, l'app Android et `TrackPublisher.ps1` ignorent quand même les tags `pc-…` : l'app cherche la dernière release Android si une release PC est marquée « Latest » par erreur.

**Badges du README.** Le workflow « Statut README » (`.github/workflows/statut.yml`) recalcule à chaque release, et chaque nuit pour les téléchargements, la version, la date et le nombre de téléchargements de chaque plateforme (`tools/readme-status.py`). Il les écrit sur la branche `statut`, lue par shields.io. Tant qu'aucune release `pc-…` n'existe, la ligne PC affiche « pas encore publiée ».

## Tests

- Android : `./gradlew testDebugUnitTest lintDebug`
- PC : `cd track-desktop && cargo test && cargo clippy --all-targets`
- Règles Firestore, sur l'émulateur local (Java 21 et `firebase-tools` requis) : `cd security-tests && npm test`

La CI GitHub Actions (`.github/workflows/ci.yml`) lance ces trois suites sur chaque pull request et sur `main`.

## Données et confidentialité

- Les données sont stockées sur le téléphone (Room) et, si l'utilisateur se connecte, dans Firestore sous `users/{uid}`, accessible au seul propriétaire (`firestore.rules`). Les médias peuvent être sauvegardés dans le Google Drive de l'utilisateur (dossier « Track - Médias »).
- **Suppression du compte** : Profil → « Supprimer mon compte ». L'app efface les sauvegardes Firestore, les données locales du compte, ses médias locaux et le compte Firebase Auth. Le dossier Google Drive reste à la main de l'utilisateur.

## Documentation

- [`docs/estimation-1rm.md`](docs/estimation-1rm.md) : définition commune du 1RM estimé (Android et PC).
- [`docs/traduction.md`](docs/traduction.md) : langue de l'app (anglais en bêta) et ajout de traductions.
- [`docs/export-chatgpt.md`](docs/export-chatgpt.md) : export vers ChatGPT et retrait de l'ancien connecteur.
- [`security-tests/README.md`](security-tests/README.md) : tests des règles et rôle administrateur.
- [`track-desktop/README.md`](track-desktop/README.md) : application PC.
- [`CHANGELOG.md`](CHANGELOG.md) : notes de version.
- [`docs/archive/`](docs/archive) : anciens journaux de travail.

## Licence

Copyright (C) 2026 Louis Zanoni.

Track est un logiciel libre distribué sous la [GNU General Public License v3.0](LICENSE) : vous pouvez l'utiliser, l'étudier, le modifier et le redistribuer, à condition que toute version distribuée (modifiée ou non) reste sous GPL-3.0 et fournisse son code source. Il est fourni sans aucune garantie. Les bibliothèques tierces restent soumises à leurs propres licences.
