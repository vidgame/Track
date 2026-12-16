# Track web (pré-alpha)

Version PWA de Track : exercices, séries (mode pro RIR / RPE compris), historique et graphique, records, score de progression, objectifs, minuteur de repos. Elle s’installe comme une app et marche hors ligne.

C’est une **pré-alpha** : l’app Android reste la référence. Le site ne fait que ce qui est listé ici.

## Ce qui marche, ce qui manque

| Fait | Pas encore (et pourquoi) |
| --- | --- |
| Accueil : progression 30 jours par groupe musculaire, exercices, recherche, filtres | Podomètre, photos et vidéos, Amis, Rewind, analyse IA : demandent des capteurs, Google Drive ou un serveur |
| Fiche exercice : meilleure série, graphique de performance, Rep Max, historique par jour, favoris | Graphique interactif complet de l’app (le site trace une courbe SVG simple) |
| Séries : poids du corps + lest, note, date, mode pro RIR / RPE | Anglais (le site est en français seulement) |
| Records : score et niveaux, objectifs (auto / manuel, précis / équivalent), meilleures séries | Conditions d’utilisation à accepter (données locales seulement, rien n’est envoyé) |
| Minuteur de repos (son, vibration, notification si autorisée) | Sonnerie app fermée : il faudrait un serveur Web Push |
| Export / import JSON (même fichier que le téléphone et l’app PC) | **Écriture dans le cloud** : voir ci-dessous |
| Lecture seule de la sauvegarde cloud du téléphone (compte Google), vérifiée par son empreinte | |

## Choix d’architecture

- **Même pile que LETEC+ web** (Vite + TypeScript, sans framework, service worker en JS simple, CSP en `<meta>`, tests `node --test`, publication GitHub Pages). Une seule façon de faire pour les deux sites ; `sw.js`, le plugin CSP, le rechargement unique après mise à jour et le workflow viennent de LETEC+.
- **La logique métier est un portage fichier par fichier du Kotlin**, dans `src/domain/`, avec les mêmes noms de fonctions et la source citée en tête de chaque fichier. Quand une règle change dans l’app, on sait quel fichier TypeScript suivre :

  | TypeScript | Kotlin |
  | --- | --- |
  | `domain/model.ts` | `WorkoutData.kt` (entités), `WorkoutLogic.kt` (`Goal`) |
  | `domain/workout.ts` | `WorkoutData.kt`, `WorkoutLogic.kt` (Epley, performance, objectifs, saisies) |
  | `domain/progression.ts` | `ProgressionScore.kt` (1RM estimé, score, niveaux) |
  | `domain/effort.ts` | `SetEffort.kt` |
  | `domain/history.ts` | `WorkoutHistory.kt`, `ChartHistory.kt`, `DashboardExercises.kt`, progression 30 jours de `GymViewModel.kt` |
  | `domain/catalog.ts` | `AppTheme.kt` (`CATEGORIES`), `ExerciseCatalog.kt` (liste copiée par `tools/sync-catalog.py`, vérifiée en CI) |
  | `domain/snapshot.ts` | `WorkoutSnapshot.kt`, `CloudProfileBackup.kt` (validation, export JSON, empreintes v2 à v5) |
  | `store.ts` | opérations de `GymViewModel.kt` (ajout, modification, suppression, validation automatique des objectifs) |
  | `cloud.ts` | `track-desktop/src/cloud.rs` et `CloudBackupStore.readWithRoot` |
  | `timer.ts` | `TimerManager.kt` |

- **Mêmes cas de test que l’app et le PC** : `docs/e1rm-cases.json` pour le 1RM estimé, et les empreintes de référence de `SnapshotIntegrityTest.kt` / `BodyweightBackupTest.kt`. Si un portage diverge, `npm test` échoue.
- **Données dans le navigateur** : un seul objet (le `WorkoutSnapshot`) dans IndexedDB, écrit en une transaction avant d’être affiché. Trois copies sont gardées avant chaque import, comme les `before_restore` du téléphone.
- **Cloud en lecture seule.** La synchronisation Android (sauvegardes versionnées, préparation puis activation, fusion, `min_app_version`) est le code le plus délicat de l’app. La réécrire pour une pré-alpha, c’était risquer d’abîmer la sauvegarde de vrais utilisateurs. Le site lit donc la sauvegarde exactement comme l’app PC : il vérifie l’empreinte, les compteurs et que le pointeur ne bouge pas pendant la lecture, puis il remplace les données locales (avec une copie). Rien n’est jamais écrit dans Firestore, et les règles n’ont pas changé. L’étape suivante naturelle : porter `SyncDecision.kt` et `CloudBackupStore.publish`.
- **Firebase Authentication** sert uniquement à la connexion Google. Le module n’est téléchargé qu’au clic sur « Récupérer ma sauvegarde ». Firestore passe par son API REST : pas de SDK Firestore, et le même code que le PC.
- **Interface** : une vue par fichier dans `src/ui/`, en chaînes HTML échappées par `esc()` (comme LETEC+), routage par `#`, événements délégués (aucun gestionnaire en ligne, à cause de la CSP). Les couleurs viennent de `AppTheme.kt`, les images des groupes musculaires et le logo des ressources Android.

## Développer

Node 22.

```sh
cd web
npm install
npm run dev        # http://localhost:5173
npm test           # tests du portage (node:test)
npm run build      # site statique dans dist/
python3 tools/sync-catalog.py   # après une modification de ExerciseCatalog.kt
```

## Mettre en ligne

Le workflow `.github/workflows/web.yml` teste, construit et publie le site sur GitHub Pages à chaque push sur `main` qui touche `web/`.

1. **Settings → Pages → Source : GitHub Actions**. Le site sera à `https://vidgame.github.io/Track/`.
2. Facultatif, pour la récupération de la sauvegarde cloud :
   - **Settings → Secrets and variables → Actions → Variables** : `TRACK_WEB_FIREBASE_CONFIG`, la configuration Web Firebase du projet (JSON `{"apiKey": …, "authDomain": …, "projectId": …, "appId": …}` : valeurs clientes publiques, pas un secret). Le `google-services.json` Android est aussi accepté, mais sa clé peut être limitée aux apps Android.
   - **Console Firebase → Authentication → Settings → Authorized domains** : ajouter `vidgame.github.io`.

   Sans cette variable, le site marche entièrement en local, sans bouton cloud.

Le build fonctionne aussi à la racine d’un domaine (Firebase Hosting, Cloudflare Pages : dossier `web`, `npm ci && npm run build`, sortie `dist`).
