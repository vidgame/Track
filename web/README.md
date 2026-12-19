# Track web (pré-alpha)

Version PWA de Track : exercices, séries (mode pro RIR / RPE compris), historique et graphiques, records, score de progression, objectifs, minuteur de repos, et **sauvegarde cloud synchronisée avec le téléphone** (lecture et écriture). Elle s’installe comme une app et marche hors ligne.

C’est une **pré-alpha** : l’app Android reste la référence. Le site ne fait que ce qui est listé ici.

## Ce qui marche, ce qui manque

| Fait | Pas sur le web (et pourquoi) |
| --- | --- |
| Accueil : logo et avatar, cartes « Progression 30 jours » par groupe musculaire, cartes d’exercice avec tendance, filtre par catégorie, recherche | Podomètre (et la page « pas » du Rewind), photos et vidéos des séries, Amis : capteurs du téléphone, Google Drive ou serveur |
| Fiche exercice : graphiques **Progression** (périodes 1 semaine → depuis toujours) et **Rep Max** (base PR ou plus récent), point sélectionnable au doigt ou au clavier, historique par jour avec médailles PR 🏆 / 🥈 / 🥉, actions d’une série | |
| **Analyse avec une IA** (`domain/analysis.ts`, portage d’`AnalysisExportBuilder.kt` et de ses tests) : bilan, stagnation, objectifs, semaine prochaine ou question libre, sur tous les exercices, une sélection ou l’exercice ouvert ; un fichier texte (résumé chiffré + séries en JSON) enregistré, la demande copiée et le chat de ChatGPT, Claude, Gemini ou Le Chat ouvert, ou la feuille de partage du système ; « Relancer ma dernière analyse » | Envoi direct du fichier dans l’app de l’IA : un site ne peut pas remettre un fichier à une autre app, il faut le joindre avec + |
| **Rewind mensuel** (`domain/rewind.ts`, portage de `MonthlyRewindData.kt` et de ses tests) : récit plein écran du mois écoulé (régularité, records, volume, répartition), proposé une fois au premier lancement du mois, défilement auto, pause, glisser ou flèches ; « Mes rewinds » dans le profil | |
| **Image de partage** d’une série (`ui/share.ts`, comme `LiftShare.kt`) : même carte 1080 × 810, date et badge PR facultatifs, poids du corps jamais montré ; Enregistrer (JPEG) ou Partager (feuille de partage du système, sinon l’image est enregistrée) | |
| Dialogues de l’app : nouvelle série (mode pro RIR / RPE), nouvel exercice (catalogue par muscle ou saisie libre), objectif (exercice lié, validation auto équivalente ou précise) | Anglais (le site est en français seulement) |
| Records : carte « Ta progression » et niveaux, objectifs (auto / manuel, précis / équivalent), records par groupe musculaire avec recherche | Sonnerie du minuteur onglet fermé : il faudrait un serveur Web Push |
| Minuteur « Pause » : ±10 s (double appui ±30 s), préréglages, son, vibration, notification si autorisée | Suppression du compte : depuis l’app Android |
| **Sauvegarde cloud** : connexion Google, synchronisation automatique, fusion des modifications des deux côtés, choix en cas de conflit (comme un deuxième téléphone) | |
| Profil (`#p`) : photo et nom du compte, état du cloud, poids du corps ; Paramètres (`#p/s`) : sauvegarde auto, synchronisation, export / import JSON (même fichier que le téléphone et l’app PC), copies avant import, installation | |

## Synchronisation cloud

Le site se comporte **exactement comme un deuxième téléphone** connecté au même compte Google : même emplacement Firestore (`users/{uid}`), mêmes règles de sécurité, mêmes décisions. Le code est un portage des fichiers Android :

| TypeScript | Kotlin |
| --- | --- |
| `domain/sync.ts` | `SyncDecision.kt` (téléverser, télécharger, à jour, conflit), `CloudBackupDelta.kt` (changements document par document), `CloudCompatibility.kt` (`min_app_version`), `CloudProfileBackup.kt` (favoris, poids du corps), préparations abandonnées |
| `domain/merge.ts` | `SnapshotMerge.kt` (fusion à trois voies, renumérotation des séries en collision) |
| `domain/snapshot.ts` | `WorkoutSnapshot.kt` (empreintes v1 à v5, dont v1 avec `Float.toString` de Java) |
| `cloud/firestore-store.ts` | `CloudBackupStore.kt` : publication en place (transaction, ≤ 400 changements) ou préparée (nouvelle sauvegarde écrite par lots puis activée par une transaction qui vérifie la révision), retrait des sauvegardes remplacées |
| `cloud/sync-engine.ts` | partie synchronisation de `GymViewModel.kt` : délais, statuts (« À jour », « Fusion en attente »…), cache d’une lecture, synchronisation automatique 3 s après une modification |
| `cloud/session.ts` | connexion Google (Firebase Authentication), mémoire par compte (base de fusion, cache), acceptation des conditions (`LegalAcceptanceController.kt`) |
| `domain/legal.ts` | `LegalTerms.kt` : versions publiées par le site (`legal-version.json`), version exigée, bandeau puis accord obligatoire à la date d’entrée en vigueur |

La connexion demande de cocher l’acceptation des conditions d’utilisation et de la politique de confidentialité, comme l’écran de connexion du téléphone ; elle est enregistrée dans `users/{uid}.legal_acceptance` avec l’heure du serveur (imposée par les règles). Si une nouvelle version importante entre en vigueur, le profil demande un nouvel accord. Le site lit `legal-version.json` sur `track-44dc4.web.app` ; tant que ce fichier n’est pas servi avec l’en-tête CORS `Access-Control-Allow-Origin`, le site utilise les versions intégrées (`BUNDLED_TERMS_VERSION`) et ne bloque jamais.

Points de sécurité :

- une publication n’écrase jamais une sauvegarde plus récente : la révision lue est revérifiée dans la transaction (sinon « le cloud a encore changé » et nouvel essai) ;
- un compte utilisé par une version plus récente de l’app (`min_app_version`) n’est jamais modifié ;
- les poids sont écrits en `float` 32 bits, comme Room sur le téléphone, pour que les empreintes restent identiques ;
- le SDK Firebase n’est téléchargé qu’au premier usage du cloud (le bundle principal reste à ~85 Ko).

## Choix d’architecture

- **Même pile que LETEC+ web** (Vite + TypeScript, sans framework, service worker en JS simple, CSP en `<meta>`, tests `node --test`, publication GitHub Pages).
- **La logique métier est un portage fichier par fichier du Kotlin**, dans `src/domain/`, avec les mêmes noms de fonctions et la source citée en tête de chaque fichier :

  | TypeScript | Kotlin |
  | --- | --- |
  | `domain/model.ts` | `WorkoutData.kt` (entités), `WorkoutLogic.kt` (`Goal`) |
  | `domain/workout.ts` | `WorkoutData.kt`, `WorkoutLogic.kt` (Epley, performance, objectifs, saisies) |
  | `domain/progression.ts` | `ProgressionScore.kt` (1RM estimé, score, niveaux, libellés de palier) |
  | `domain/effort.ts` | `SetEffort.kt` |
  | `domain/history.ts` | `WorkoutHistory.kt`, `ChartHistory.kt`, `DashboardExercises.kt`, progression 30 jours de `GymViewModel.kt` |
  | `domain/chart.ts` | `WorkoutChartCurve.kt` (graduations arrondies, courbe monotone), `getRelativeTime` |
  | `domain/catalog.ts` | `AppTheme.kt` (`CATEGORIES`), `ExerciseCatalog.kt` (liste copiée par `tools/sync-catalog.py`, vérifiée en CI) |
  | `domain/demo.ts` | `track-desktop/src/demo.rs` (données de démonstration, pour les tests et les captures) |
  | `store.ts` | opérations de `GymViewModel.kt` (ajout, modification, suppression, validation automatique des objectifs) |
  | `timer.ts` | `TimerManager.kt` |

- **Interface** : une vue par fichier dans `src/ui/` (`home.ts` ↔ `DashboardScreen.kt`, `exercise.ts` + `chart.ts` ↔ `ExerciseDetailScreen.kt` + `WorkoutChartUi.kt`, `records.ts` ↔ `PerformanceScreen.kt` + `RecordsUi.kt`, `timerView.ts` ↔ `TimerScreen.kt`, `profile.ts` ↔ `ProfileUi.kt` + `ProfileDialog.kt`, `dialogs.ts` ↔ `ExerciseDialogs.kt` + `GoalDialogs.kt` + `ExerciseSearchDialog.kt`), en chaînes HTML échappées par `esc()`, routage par `#`, événements délégués (aucun gestionnaire en ligne, à cause de la CSP). Couleurs, rayons et tailles viennent de `AppTheme.kt` et des composables.
- **Données dans le navigateur** : un seul objet (le `WorkoutSnapshot`) dans IndexedDB, écrit en une transaction avant d’être affiché. Trois copies sont gardées avant chaque import ou restauration, comme les `before_restore` du téléphone.

## Tests

| Commande | Ce qui est vérifié |
| --- | --- |
| `npm test` | portage des règles (cas de test repris des tests Android et PC : 1RM, empreintes, décision de synchro, fusion, delta, compatibilité, favoris, graphiques) et moteur de synchronisation contre un faux cloud |
| `npm run test:emulator` | `CloudBackupStore` contre l’émulateur Firestore **avec les vraies règles** `firestore.rules` : publication en place et préparée, révision périmée refusée, `min_app_version`, lecture d’une sauvegarde au format du téléphone, accès d’un autre compte refusé |
| `npm run test:e2e` | parcours complets dans Chromium (écran de téléphone) : création d’exercice, séries, modification, favoris, graphiques au clavier et au doigt, records, objectifs, minuteur, persistance après rechargement |
| `npm run test:e2e:cloud` | deux navigateurs du même compte contre les émulateurs Firestore et Authentication : une série passe de l’un à l’autre dans les deux sens, et des modifications faites des deux côtés sont fusionnées |

Les deux dernières commandes ont besoin de `firebase-tools` (Java 25 pour la version 16, ou `npm i -g firebase-tools@15` avec Java 21). Les données de démonstration s’exportent avec `node --experimental-strip-types scripts/demo-export.ts > demo.json` (à importer depuis le profil, dans un navigateur de test).

## Développer

Node 22.

```sh
cd web
npm install
npm run dev        # http://localhost:5173
npm test           # tests unitaires
npm run build      # site statique dans dist/
python3 tools/sync-catalog.py   # après une modification de ExerciseCatalog.kt
```

Pour développer la synchronisation sans toucher au vrai projet Firebase, construire contre les émulateurs :

```sh
firebase emulators:start --only firestore,auth --project demo-track-web --config ../firebase.json
VITE_TRACK_FIREBASE_CONFIG='{"apiKey":"demo-key","projectId":"demo-track-web"}' VITE_TRACK_FIREBASE_EMULATOR=127.0.0.1 npm run dev
```

Dans ce mode, « Se connecter avec Google » connecte un compte simulé (choisi par `localStorage["track.e2eUser"]`).

## Mettre en ligne

Le workflow `.github/workflows/web.yml` teste (unitaires, émulateurs, Playwright), construit et publie le site sur GitHub Pages à chaque push sur `main` qui touche `web/`.

1. **Settings → Pages → Source : GitHub Actions**. Le site sera à `https://vidgame.github.io/Track/`.
2. Pour la sauvegarde cloud :
   - **Console Firebase → Paramètres du projet → Vos applications → Ajouter une application Web**, puis copier sa configuration.
   - **Settings → Secrets and variables → Actions → Variables** : `TRACK_WEB_FIREBASE_CONFIG`, cette configuration en JSON (`{"apiKey": …, "authDomain": …, "projectId": …, "appId": …}` : valeurs clientes publiques, pas un secret).
   - **Console Firebase → Authentication → Settings → Authorized domains** : ajouter `vidgame.github.io`.
   - **Google Cloud → API et services → Identifiants** : si la clé API est restreinte, autoriser le référent `https://vidgame.github.io/*`.

   Les règles Firestore n’ont pas à changer : le site écrit comme le téléphone. Sans la variable, le site marche entièrement en local, sans bouton cloud.

Le build fonctionne aussi à la racine d’un domaine (Firebase Hosting, Cloudflare Pages : dossier `web`, `npm ci && npm run build`, sortie `dist`).
