# Audit de préparation à une publication publique

Date : 30 octobre 2026. Périmètre : application Android du dossier courant, version déclarée v1 (versionName 1, versionCode 10000), y compris les modifications locales. Les applications desktop et ChatGPT ne sont pas couvertes par ce verdict.

**Mise à jour après intégration du site et migration Android 16 :** la cible est maintenant API 36. Les trois pages publiques existantes (`TRACK_WEBSITE_URL` (accueil), `privacy.html`, `terms.html`) ont été lues et leurs liens sont intégrés au login ; la confidentialité est aussi accessible depuis l’écran Santé Connect. Les sources de l’application ont été modifiées lors de cette seconde intervention. Les observations ci-dessous décrivent l’audit initial et doivent se lire avec ces corrections. Les textes du site, datés du 25 octobre 2026, n’ont pas été modifiés. La politique prévoit déjà une demande de suppression par e-mail ; le parcours complet et son traitement restent à valider. Les compilations debug/release, les 117 tests JVM et Lint passent après migration ; Lint indique 0 erreur, 103 avertissements et 20 indications. Journaux : `output/android36-login-build.log` et `output/android36-login-ui-test-build.log`.

Validation Android 16 effectuée ensuite sur un nouvel émulateur isolé : **70 tests Android réussis, 0 échec, 4 ignorés** sur 74 tests découverts. Les quatre tests ignorés nécessitent un serveur Firestore dédié et ne sont pas comptés comme réussis. Les deux nouveaux tests vérifient l’accès aux liens et au mode invité sur un écran de 320 × 460 dp, et la conservation du choix des conditions après restauration d’état. Journal : `output/android36-instrumentation.log`. Les trois liens ont également été actionnés depuis le véritable écran de login et les URL transmises à Chrome vérifiées. Le démarrage en invité et les marges de l’accueil ont été inspectés ; aucune exception AndroidRuntime observée pendant ces vérifications. Captures : `output/android36-login.png` et `output/android36-home-ready.png`. La connexion Google réelle, les échanges Drive réels et les appareils physiques restent hors de cette validation.

**Verdict : publication publique déconseillée en l’état ; publication Google Play bloquée par plusieurs points identifiés.** Une compilation réussie ne valide pas les parcours réels, les réglages des consoles ni le respect de toutes les exigences de publication.

## Points à corriger avant Google Play

1. **SDK cible trop ancien.** `app/build.gradle.kts:47` définit `targetSdk = 34`. La documentation officielle exige API 36 pour les nouvelles applications et mises à jour téléphone/tablette depuis le 31 août 2026. Une éventuelle dérogation du compte n’a pas été vérifiée. Migrer puis tester les changements de comportement Android, particulièrement notifications, alarmes et affichage.
   Source : https://developer.android.com/google/play/requirements/target-sdk

2. **Mise à jour de l’application par APK.** `app/src/main/AndroidManifest.xml:11` demande `REQUEST_INSTALL_PACKAGES`. `GymAppAndUpdates.kt:412` télécharge une APK et `:498` ouvre son installation. Pour cette application de suivi sportif, ce parcours doit être remplacé dans la distribution Play par les mécanismes Google Play ; supprimer la permission de cette variante. Une variante de distribution directe peut conserver un parcours distinct.
   Source : https://support.google.com/googleplay/android-developer/answer/12085295

3. **Suppression du compte et des données absente du parcours trouvé.** `GymAppAndUpdates.kt:816` utilise Firebase Auth avec Google ; le profil propose la déconnexion, mais aucune action de suppression du compte n’a été trouvée dans les sources Android. Ajouter un parcours dans l’application et une ressource web permettant de demander la suppression. Prévoir les données Firebase Auth, toutes les sous-collections Firestore et sauvegardes, les délégations d’intégration, le stockage local et une politique explicite pour les archives Drive. Une suppression du seul document parent Firestore ne suffit pas à supprimer ses sous-collections.
   Source : https://support.google.com/googleplay/android-developer/answer/13327111

4. **Politique de confidentialité à compléter et rendre accessible.** Aucun lien ni politique complète n’a été trouvé dans les sources Android examinées. `HealthConnectPermissionsRationaleActivity.kt:64` affiche une courte justification des autorisations, sans décrire complètement collecte, partage, conservation, suppression et contact. Ajouter une politique publique et un accès dans l’application, avec le contenu attendu dans Santé Connect. Décrire les données de profil, entraînements, photos/vidéos, Firebase, Google Drive, Analytics et les intégrations activées selon leur fonctionnement effectif. La présence de Firebase Analytics dans les dépendances doit être prise en compte dans l’inventaire des données ; cet audit n’a pas mesuré son trafic ni déterminé les obligations de consentement applicables.
   Sources : https://support.google.com/googleplay/android-developer/answer/10144311 ; https://developer.android.com/health-and-fitness/health-connect/get-started

## Résultats exécutés pendant cet audit

- Tests JVM release : **117 tests, 0 échec, 0 erreur**, sur 22 suites. Rapports : `app/build/test-results/testReleaseUnitTest/`.
- Tests de règles Firestore : **11 réussis sur 11**, sur un émulateur local isolé `demo-track-audit`, sans modification des données de production. Vérification des accès propriétaire, autres utilisateurs, administrateurs et délégation ChatGPT. Journal : `output/public-readiness-firestore-tests.log`.
- Bundle release généré : `app/build/outputs/bundle/release/app-release.aab`. **Non signé**, confirmé par `jarsigner -verify` : `jar is unsigned`. Il faut le signer avant soumission. L’existence de la tâche Gradle `signReleaseBundle` ne constitue pas une preuve de signature.
- Compilation, tests et Lint release terminés avec `BUILD SUCCESSFUL`. Lint : **0 erreur, 103 avertissements, 20 indications**. Ces avertissements ne doivent pas être assimilés à 103 bugs bloquants ; ils demandent un tri avant publication. Le détail est dans `app/build/reports/lint-results-release.html`.
- Journal de compilation et Lint : `output/public-readiness-gradle.log`.

## Validations encore nécessaires

- Générer et vérifier l’artefact signé destiné à la distribution. Aucune configuration de signature release n’est définie dans le fichier Gradle examiné ; une signature manuelle reste possible. Conserver la clé et vérifier la continuité avec les versions déjà distribuées.
- Tester Google Sign-In et l’autorisation Drive avec le certificat de la version distribuée ; vérifier les empreintes et clients OAuth, ainsi que le statut de publication et les éventuelles restrictions aux comptes de test dans les consoles.
- Exécuter les tests Android sur une installation isolée. Un émulateur est disponible, mais aucun test instrumenté n’a été lancé pendant cet audit et aucune application existante n’a été remplacée.
- Valider sur deux installations : mise à jour sans perte de données, changement de compte, sauvegarde et restauration cloud, conflit de synchronisation, médias Drive, interruption réseau. Le guide `GUIDE_TESTS_AVANT_MISE_A_JOUR.md` fournit les scénarios ; ses cases non cochées ne constituent pas des résultats.
- Valider Santé Connect, notifications, minuteur et reprise après redémarrage sur téléphone réel, ainsi que la compatibilité avec le SDK cible final.
- Vérifier les déclarations Play Console : sécurité des données, application de santé, types de données Santé Connect, accès arrière-plan/historique réellement nécessaires, fiche de publication et accès pour les examinateurs. Ces réglages n’ont pas été consultés.
- Confirmer les règles Firestore actuellement déployées et la configuration de production. Les tests locaux ne prouvent pas que les mêmes règles sont actives sur le serveur.
- Finaliser les sources de la version : le dossier contient de nombreuses modifications locales et des fichiers non suivis ; tracer exactement le code et l’artefact validés avant diffusion.
- Décider de l’identifiant définitif avant première publication : `com.example.gymtracker` est encore utilisé. Ce nom n’est pas présenté comme un refus automatique de Google Play, mais son remplacement après distribution crée une autre application.

## Distribution directe d’une APK

Les exigences de soumission Google Play ne s’appliquent pas toutes à une distribution directe. Cela ne suffit pas à donner un feu vert public : signature stable, confidentialité, suppression des données et essais réels doivent être finalisés. La vérification de signature des mises à jour, l’obligation d’URL HTTPS et les migrations Room explicites sont déjà présentes dans le code.

Cet audit n’a modifié aucun fichier source de l’application et n’a effectué aucun déploiement.
