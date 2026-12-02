# Corrections locales — 24 octobre 2026

## Modifications

- Comptes : archivage transactionnel des exercices et records de chaque compte ; préférences, objectifs et favoris séparés. Reprise d'un changement de compte interrompu. Déconnexion Firebase et Google.
- Base Room : migration additive de la version 4 vers la version 5, sans suppression des tables existantes. Une restauration conserve une copie locale des données et préférences précédentes dans `account_state`.
- Cloud : lecture des sauvegardes historiques, sauvegardes complètes versionnées, activation atomique après l'envoi de tous les lots, vérification d'intégrité, gestion des suppressions et détection des conflits. Les opérations sont sérialisées et les attentes réseau sont limitées pour laisser l'application utilisable hors ligne.
- Objectifs : calcul au poids du corps avec le poids de la série comparée, sans cible artificiellement nulle.
- Favoris : rechargement à l'ouverture du compte.
- Saisie : virgule et point décimal, rejet des valeurs non finies ou négatives et des répétitions nulles, message de validation.
- Minuteur : durée, échéance et mode silencieux persistés ; restauration après recréation du processus ; fin idempotente et arrondi sans seconde perdue.
- Podomètre : rafraîchissement chaque minute au premier plan ; fusion des périodes relues avec l'historique plus ancien.
- Rep Max : estimation à une répétition égale au 1RM.
- Import d'APK : traitement en arrière-plan et encodage par flux dans un fichier temporaire, sans charger tout l'APK en mémoire. Fichier temporaire supprimé après l'opération.

## Compatibilité du cloud

La version corrigée lit les anciennes collections `users/{uid}/exercises`, `records` et `goals`. Les nouveaux envois créent une sauvegarde sous `users/{uid}/backups/{id}` puis activent le champ `active_backup`. Les anciennes sauvegardes restent conservées.

Les anciennes versions de l'application ne suivent pas `active_backup` et continuent d'écrire dans les collections historiques. La version corrigée relit ces collections, compare leur empreinte avec celle mémorisée lors de la publication et intègre `last_sync` et cette empreinte à la révision. Une divergence déclenche un choix explicite au lieu d'afficher « À jour ». Pour les sauvegardes anciennes dépourvues de marqueur, des copies différentes demandent aussi un choix. Ce contrôle ajoute des lectures Firestore ; utiliser la version récente sur les appareils partageant le compte reste recommandé. Les règles locales actuelles autorisent déjà ces chemins au propriétaire. Aucun déploiement de règles ni aucune écriture sur Firestore n'a été effectué pendant ce travail. Les versions conservées occupent de l'espace : aucune purge automatique n'a été ajoutée.

## Vérification locale

```powershell
$env:JAVA_HOME='C:/Program Files/Android/Android Studio/jbr'
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --console=plain
```

- 42 tests JVM, dont 41 tests de régression ajoutés : calculs, nombres, historique, minuteur, intégrité des sauvegardes, décisions de synchronisation, compatibilité des données historiques, périodes des graphiques et dimensionnement des photos.
- 16 tests Android exécutés sur l'émulateur temporaire `emulator-5580` : migration avec données existantes, isolation des comptes, rollback sur erreur SQL, sauvegarde préalable à une restauration, préférences/favoris, corps JSON de l'import d'APK, conservation des anciennes séries, création d'exercice, reprise des écritures après erreur, graphiques et décodage de photos.
- Lint : aucune erreur bloquante ; des avertissements de modernisation Android subsistent.

L'exécution Gradle des tests connectés demande des composants UTP absents du cache hors ligne. Les APK de tests ont donc été installés sur l'émulateur temporaire et exécutés directement avec `am instrument`, sans téléchargement.

La connexion Google réelle, les échanges Firestore et les autorisations/données Santé Connect d'un téléphone n'ont pas été exercés. Les tests de sauvegarde cloud portent sur la validation des données et les décisions de conflit ; ils ne remplacent pas un test d'intégration Firebase.

## Fichiers conservés

- Sources d'origine : `.local-backups/20261024-193258/`.
- APK de développement : `app/build/outputs/apk/debug/app-debug.apk`.
- Rapport Lint : `app/build/reports/lint-results-debug.html`.
- Aucun pull, push, commit ou appel GitHub n'a été effectué.

## Correctif du blocage de synchronisation et de création d'exercice

Le diagnostic en lecture seule d'une copie de la base de l'émulateur utilisateur a identifié une série historique avec zéro répétition et deux séries sans exercice associé. La validation de sauvegarde ajoutée précédemment les refusait avec le message générique « Failed requirement ».

La validation de transport conserve désormais ces valeurs historiques, tout en vérifiant les identifiants, les doublons et les nombres non finis. Les règles strictes restent appliquées aux nouvelles saisies. Aucun historique n'est supprimé ou corrigé automatiquement. Les erreurs de validation restantes identifient l'élément concerné.

La création d'exercice attend désormais la confirmation de l'insertion Room et récupère son identifiant réel. Après succès, les filtres sont réinitialisés et sa fiche s'ouvre. En cas d'échec, le formulaire conserve le nom saisi et affiche un message permettant de réessayer. Le formulaire est défilable quand le clavier réduit la place disponible.

Tests d'interface ajoutés : création sous un filtre de catégorie différent ; échec SQL simulé puis nouvelle tentative réussie sans ressaisie. Un test de données rejoue aussi la restauration de séries historiques avec zéro répétition et référence manquante, puis l'ajout d'un nouvel exercice et la préparation de sauvegarde.

Rapport Android correspondant : `app/build/reports/exercise-sync-instrumentation.txt`. Les tests sont exécutés dans un AVD neuf et isolé, réseau désactivé, sans arrêter ni modifier l'émulateur utilisateur. Aucune écriture sur son compte Firestore n'est effectuée pendant ces vérifications.

## Correctifs après la revue complémentaire

- Compatibilité cloud : contrôle des collections historiques même lorsqu'une sauvegarde versionnée est active ; détection d'une modification de `last_sync` pendant la lecture et avant publication ; choix explicite si les anciennes données divergent. La copie historique proposée est conservée intacte, sans fusion automatique. Les tests JVM vérifient les anciennes écritures, les anciens marqueurs absents, le choix limité à la révision examinée et l'absence de demande répétée après récupération acceptée.
- Erreurs SQLite : `localWrite()` intercepte les exceptions, conserve l'action à réessayer et affiche un dialogue. Les annulations de coroutine restent propagées. Le compte propriétaire est revérifié avant chaque nouvelle tentative. Si l'insertion d'une série a réussi avant un échec de finalisation des objectifs, son identifiant est conservé pour éviter un doublon à la nouvelle tentative.
- Photos : lecture et compression sur `Dispatchers.IO`, limitation à 2 048 pixels sur le plus grand côté avant décodage, sous-échantillonnage pour le chemin BitmapFactory/API 26–27 et traitement des erreurs sans remplacer l'ancien avatar. L'interface indique le chargement et empêche les sélections concurrentes.

Tests Android supplémentaires : erreurs SQL simulées sur insertion, modification et suppression ; échec de finalisation après insertion déjà validée puis nouvelle tentative sans doublon ; décodage par URI et fichier d'une image PNG de 8 000 × 6 000 pixels, générée sans allouer un bitmap complet dans le test ; image illisible. Rapport : `app/build/reports/review-fixes-instrumentation.txt`.

## Graphiques avec historique ancien

À l'ouverture d'un exercice, la période est choisie pour inclure au moins la série la plus récente (3 mois, 6 mois, 1 an ou tout l'historique). Un choix manuel reste respecté. Une période vide affiche une explication et le bouton « Voir tout l'historique » ; un exercice sans série affiche « Aucune série enregistrée ». Aucun enregistrement n'est modifié.

Six tests JVM et deux tests d'interface couvrent les dates anciennes, les choix manuels et l'absence de séries. Rapport Android : `app/build/reports/chart-history-instrumentation.txt`. Validation : 42 tests JVM et 16 tests Android réussis ; Lint : 0 erreur.


## Partage des lifts

- Boutons branchés depuis les records personnels et l’historique : aperçu dédié, date facultative, badge PR uniquement pour une série au meilleur niveau actuel, logo Track intégré sans option de retrait.
- Visuel commun avec couleur et illustration du groupe musculaire, compatible avec les noms personnalisés et fond abstrait de repli pour une catégorie inconnue. Les noms longs sont limités à trois lignes.
- Export JPEG 1 080 × 810, qualité 92 ; aperçu, enregistrement et partage utilisent le même bitmap. Enregistrement via le sélecteur de destination Android, partage via le menu système avec URI FileProvider et autorisation de lecture temporaire. Aucun accès général au stockage requis.
- Carte PDC : `PDC`, `PDC + 12,5 kg` pour le lest, `PDC − 15 kg` pour l’assistance. Le poids personnel, les notes et le 1RM ne font pas partie des données de partage.
- Bouton Média : petit dialogue « Fonctionnalité à venir ».
- Vérification : 45 tests JVM réussis ; 4 tests Android de partage réussis sur un AVD temporaire isolé et hors ligne ; assemblage des APK et Lint réussis. Tests du JPEG, de la lecture par URI, du logo invariant, de la confidentialité et des boutons/options. Aucun envoi réel vers un destinataire.
- Aperçus de contrôle : `app/build/reports/share-preview.jpg` et `app/build/reports/share-screen.png`. APK : `app/build/outputs/apk/debug/app-debug.apk`.
