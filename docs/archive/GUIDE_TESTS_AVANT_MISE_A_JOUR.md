**Guide de validation avant mise à jour — GymTracker**

À utiliser pour valider l'APK que tu vas réellement distribuer. Coche une case seulement après avoir effectué le test et vérifié son résultat. Ce guide ne constitue pas une validation déjà exécutée.

La dernière vérification automatique réalisée dans ce projet comptait **42 tests JVM et 16 tests Android réussis**, avec aucune erreur Lint bloquante. Ces résultats ne remplacent pas les essais de connexion Google, de synchronisation réelle et de Santé Connect sur téléphone.

**1. Préparer un environnement où tu peux te tromper**

- [ ] **PRE-01 — Conserver la version précédente.** Garde son APK signé dans un dossier séparé avant de construire la nouvelle version. Note sa version et sa clé de signature.
- [ ] **PRE-02 — Préserver les données importantes.** Vérifie une sauvegarde existante avant de tester sur ton compte habituel. Les copies de sources dans `.local-backups` ne remplacent pas une sauvegarde vérifiée des données de l'application.
- [ ] **PRE-03 — Préparer deux comptes de test A et B.** Réserve les essais de suppression, restauration, conflit et données vides à ces comptes. Utilise des noms reconnaissables : `TEST-A-Pecs`, `TEST-B-Dos`, etc.
- [ ] **PRE-04 — Préparer deux installations indépendantes.** Par exemple un émulateur et un téléphone. Il faut deux bases locales distinctes pour tester les conflits, pas deux fenêtres du même émulateur.
- [ ] **PRE-05 — Tester le bon APK.** Fais les derniers essais sur une APK release signée avec la clé utilisée pour les mises à jour habituelles. Une APK debug qui fonctionne ne prouve pas que Google Sign-In fonctionne avec la signature release.

Pour les fonctions physiques, utilise au moins un vrai téléphone : écran éteint, vibrations, son, redémarrage, batterie et Santé Connect. Pour la compatibilité, vise un appareil ou émulateur Android 8/8.1 (API 26/27) pour les fonctions de base, Android 12 pour les alarmes exactes et Android 13 ou plus pour l'autorisation de notifications. Sur un système sans Santé Connect disponible, l'application doit rester utilisable.

**Important pour les tests de mise à jour :** la dernière release publiée du dépôt GitHub (`UPDATE_GITHUB_REPO`) est proposée à tous les utilisateurs dès sa publication. Teste les mises à jour bloquantes et les liens invalides avec une construction pointant vers un dépôt de test (`UPDATE_GITHUB_REPO=ton-compte/track-test` dans `local.properties`), ou garde la release en brouillon, avant toute publication sur le vrai dépôt.

**2. Installer la mise à jour sans perdre les données — indispensable**

Prépare l'ancienne application avec deux exercices, plusieurs séries dont une note, un favori, un objectif, un poids du corps et une photo. Note les nombres d'exercices et de séries, et prends quelques captures.

- [ ] **MIG-01 — Mise à jour sur place.** Installe la nouvelle APK par-dessus l'ancienne, sans désinstallation et sans effacement du stockage. → Android accepte la mise à jour et l'application démarre.
- [ ] **MIG-02 — Conservation de la base.** Compare les données préparées avant installation. → Exercices, poids, répétitions, dates, notes, objectifs et favoris sont conservés.
- [ ] **MIG-03 — Conservation du profil.** Vérifie poids du corps, pseudo et photo. → Ils sont toujours rattachés au bon compte.
- [ ] **MIG-04 — Nouveau démarrage.** Ferme et rouvre l'application après cette première ouverture. → La migration n'est pas répétée de façon visible, les données restent présentes et aucun écran de chargement ne tourne indéfiniment.
- [ ] **MIG-05 — Première ouverture hors ligne.** Rejoue la mise à jour sur une autre installation de test, sans connexion Internet. → Les données locales sont accessibles ; un problème cloud n'empêche pas l'utilisation locale.
- [ ] **MIG-06 — Installation neuve.** Installe sur un environnement de test vierge. → Connexion ou mode invité disponibles, création du premier exercice possible. Si Android restaure automatiquement une ancienne sauvegarde système, ce n'est pas un vrai départ à zéro : utilise un environnement de test dédié vierge pour ce scénario.

Si Android signale une signature incompatible, **ne désinstalle pas l'application contenant tes vraies données pour contourner le problème** : reconstruis avec la bonne clé. Une ancienne APK peut aussi être incapable d'ouvrir la nouvelle base version 5 ; un retour à l'ancienne APK n'est pas une stratégie de récupération garantie.

**3. Comptes, invité et isolation des données — indispensable**

- [ ] **CPT-01 — Mode invité.** Crée un exercice et une série, puis rouvre l'application. → Les données invité restent disponibles sans compte Google.
- [ ] **CPT-02 — Première connexion depuis le mode invité.** Connecte A après avoir créé ces données invité. → Les données invité sont reprises lorsque A n'a pas encore d'espace local ; elles ne disparaissent pas silencieusement.
- [ ] **CPT-03 — Données propres à A.** Une fois connecté à A, crée `TEST-A-UNIQUEMENT`, une série et un favori. Déconnecte-toi, puis connecte B. → Les données créées uniquement sous A n'apparaissent pas sous B. Les données invité peuvent être reprises lors d'une première connexion : distingue-les bien de celles créées sous A.
- [ ] **CPT-04 — Retour à A.** Crée `TEST-B-UNIQUEMENT`, puis reviens sur A. → Tu retrouves les données de A, sans celles propres à B. Vérifie aussi objectifs, favoris, photo, pseudo et poids du corps.
- [ ] **CPT-05 — Google release.** Teste une vraie connexion avec l'APK release signée. → Le compte affiché et le compte synchronisé correspondent au compte choisi.
- [ ] **CPT-06 — Annuler la connexion.** Ouvre la sélection de compte puis annule. → L'application reste utilisable et ne conserve pas un chargement infini.

**4. Exercices et séries — indispensable**

- [ ] **EXO-01 — Création normale.** Crée `TEST-NOUVEAU` dans une catégorie. → Sa fiche s'ouvre après l'enregistrement ; après fermeture de la fiche, il est présent dans la liste.
- [ ] **EXO-02 — Filtre différent.** Active le filtre Dos, puis crée un exercice Pecs. → La création réussit, sa fiche s'ouvre et le filtre ne le masque pas après création.
- [ ] **EXO-03 — Clavier et petit écran.** Crée un exercice avec le clavier ouvert et, si possible, une grande taille de police. → Le bouton Créer reste atteignable en faisant défiler le formulaire.
- [ ] **EXO-04 — Nom vide.** Essaie un nom vide ou composé d'espaces. → Aucun exercice vide n'est ajouté.
- [ ] **EXO-05 — Modification.** Change le nom, la catégorie et le mode poids du corps d'un exercice de test. → Les valeurs enregistrées sont celles affichées après réouverture ; l'historique reste associé à cet exercice.
- [ ] **SER-01 — Décimales françaises.** Ajoute une série à `12,5` kg et 8 répétitions, puis une autre à `12.5`. → Les deux enregistrent 12,5 kg, sans remplacement par zéro.
- [ ] **SER-02 — Modification d'une série.** Change poids, répétitions, date et note. → Une seule série est modifiée ; aucune copie n'est créée et les valeurs restent correctes après redémarrage.
- [ ] **SER-03 — Saisie invalide.** Essaie zéro répétition, une valeur négative et du texte collé dans le poids. → Une nouvelle série invalide n'est pas enregistrée ; le formulaire explique le problème.
- [ ] **SER-04 — Poids du corps.** Renseigne un poids du corps, puis ajoute une série sans lest et une avec `2,5` kg de lest. → Le poids du corps et le lest sont distincts et conservés dans chaque série.
- [ ] **SER-05 — Favori.** Marque une série favorite, rouvre l'application puis retire le favori. → Son état persiste correctement dans les deux cas.
- [ ] **SER-06 — Suppression de série.** Supprime une série de test. → Le bon élément disparaît ; les autres séries sont conservées.
- [ ] **EXO-06 — Suppression d'exercice.** Supprime un exercice de test qui possède des séries et un objectif lié. → Ses séries disparaissent, les autres exercices restent présents et l'objectif lié ne continue pas à se valider automatiquement sur cet exercice supprimé.

**5. Calculs, records et objectifs**

- [ ] **CAL-01 — 1RM simple.** Enregistre 60 kg × 5 répétitions. → Le 1RM estimé est d'environ 70 kg. Une série à 100 kg × 1 répétition donne 100 kg.
- [ ] **CAL-02 — Rep Max.** Avec un 1RM de 100 kg comme base, regarde l'estimation à une répétition. → Elle vaut 100 kg, pas environ 96,8 kg.
- [ ] **OBJ-01 — Objectif précis.** Crée un objectif précis à 20 kg × 5. Ajoute 20 kg × 4, puis 20 kg × 5. → La première série ne suffit pas ; la seconde valide l'objectif.
- [ ] **OBJ-02 — Objectif au poids du corps.** Crée un objectif équivalent de 10 répétitions sans lest. Avec 80 kg de poids du corps, ajoute une série d'une répétition, puis une de dix. → Une répétition ne valide pas l'objectif ; dix le valident.
- [ ] **OBJ-03 — Validation manuelle.** Crée un objectif manuel et modifie son état. → Une série ne doit pas le valider automatiquement ; l'état choisi persiste après redémarrage.
- [ ] **OBJ-04 — Modification et suppression.** Change la cible d'un objectif de test puis supprime-le. → La cible affichée et l'état recalculé sont cohérents ; après suppression il ne réapparaît pas au redémarrage.
- [ ] **CAL-03 — Graphiques.** Consulte un exercice sans série, avec une série, puis plusieurs séries ; change de période. Vérifie aussi un historique de plus de 6 mois : une période adaptée doit être sélectionnée à l'ouverture. Choisis une période sans série, puis utilise « Voir tout l'historique ». → Aucun crash ni graphique vide injustifié ; les détails ouverts correspondent au point choisi. Les records et médailles restent cohérents avec les performances enregistrées.

**6. Firestore et sauvegarde — indispensable**

Le chemin à contrôler pour les nouvelles sauvegardes est :

```text
users/{uid}/backups/{valeur_du_champ_active_backup}/exercises
users/{uid}/backups/{valeur_du_champ_active_backup}/records
users/{uid}/backups/{valeur_du_champ_active_backup}/goals
```

`active_backup` se lit sur le document `users/{uid}`. Sa valeur peut changer après chaque envoi. L'ancienne collection `users/{uid}/exercises` ne permet pas de vérifier les nouveaux ajouts. La présence d'un document dans une sauvegarde non active ne suffit pas non plus : il faut suivre le pointeur actif.

- [ ] **SYN-01 — Nouvel exercice en ligne.** Active la sauvegarde automatique, crée un exercice au nom unique, puis attends la fin de l'envoi. → Il est présent dans `exercises` de la sauvegarde active et le compteur `counts.exercises` est cohérent.
- [ ] **SYN-02 — Série et objectif.** Ajoute une série avec note et un objectif de test. → Les champs sont corrects dans `records` et `goals` de la sauvegarde active, notamment poids, répétitions, date, note et lien vers l'exercice.
- [ ] **SYN-03 — Modification et suppression.** Modifie puis supprime une série ou un exercice de test, et attends la sauvegarde. → La sauvegarde active reflète le résultat. Les anciennes sauvegardes peuvent conserver l'ancienne version : c'est attendu.
- [ ] **SYN-04 — Récupération sur une autre installation.** Connecte le même compte sur une installation locale vide. → Les données sauvegardées sont récupérées avec les bonnes associations exercice/séries/objectifs.
- [ ] **SYN-05 — Mode hors ligne.** Coupe le réseau sur l'installation de test, crée un exercice et une série, puis rouvre l'application encore hors ligne. → Les données locales restent présentes et utilisables ; la connexion lente ou l'échec cloud ne ferme pas l'application.
- [ ] **SYN-06 — Retour du réseau.** Rétablis le réseau et utilise Sauvegarder maintenant. → Les données hors ligne arrivent dans la sauvegarde active, sans doublon. Cette vérification ne doit pas dépendre d'un envoi automatique immédiat au simple retour du réseau.
- [ ] **SYN-07 — Sauvegarde automatique désactivée.** Désactive-la, crée un exercice et attends. → Il reste local tant que tu ne demandes pas d'envoi manuel ou ne réactives pas la sauvegarde. Puis lance l'envoi manuel. → Il est sauvegardé.
- [ ] **SYN-08 — Conflit entre appareils.** Synchronise deux installations, mets-les hors ligne et fais une modification différente sur chacune. Remets-les en ligne, envoie la première puis synchronise la seconde. → Un choix est proposé sur la seconde ; aucune version différente ne doit être remplacée silencieusement. Teste les deux choix avec des jeux de données jetables distincts.
- [ ] **SYN-09 — Ancienne version.** Sur un compte de test et une installation séparée, fais écrire une ancienne version dans les collections historiques alors qu'un `active_backup` existe. Puis synchronise la nouvelle. → La divergence est signalée, avec les informations sur l'ancienne sauvegarde ; elle n'est pas annoncée « À jour » en ignorant les modifications.
- [ ] **SYN-10 — Restauration depuis un cloud vide.** Avec uniquement des données locales de test et aucun ancien contenu cloud, demande une récupération. → Une sauvegarde historique absente ne doit pas effacer silencieusement les données locales. Distingue ce cas d'une sauvegarde versionnée volontairement vidée sur un autre appareil.
- [ ] **SYN-11 — Anciennes données imparfaites.** Si ton jeu de test possède déjà des séries à zéro répétition ou sans exercice associé, synchronise-le. → Les anciennes données sont conservées et ne bloquent pas toute la sauvegarde avec « Failed requirement ». Ne crée pas ces incohérences dans tes vraies données pour effectuer ce test.

**7. Erreurs de stockage et nouvelles tentatives**

- [ ] **ERR-01 — Vérification automatique.** Rejoue les tests Android de panne SQLite et de nouvelle tentative. → Les insertions, modifications et suppressions en échec affichent un message avec Réessayer ; l'application reste ouverte.
- [ ] **ERR-02 — Absence de doublon.** Vérifie le test où la série est insérée avant l'échec de finalisation d'un objectif. → Après Réessayer, l'objectif est finalisé et une seule série existe.
- [ ] **ERR-03 — Observation sur téléphone.** Surveille toute erreur réelle pendant les autres scénarios. → Aucun formulaire ne doit prétendre avoir enregistré un exercice qui n'existe pas ; aucune erreur ne doit rester sans possibilité de compréhension ou de nouvelle tentative.

Ces pannes sont déjà simulées par les tests. Ne remplis pas le stockage de ton téléphone personnel pour les reproduire. Une simulation manuelle supplémentaire doit se faire sur un émulateur jetable.

**8. Photo et profil**

- [ ] **IMG-01 — Photo normale.** Sélectionne une photo, recadre-la, zoome, valide puis rouvre l'application. → La photo affichée correspond au recadrage et persiste.
- [ ] **IMG-02 — Grande photo.** Sélectionne une photo de 12 à 48 mégapixels. → Un chargement apparaît, l'interface ne se fige pas longtemps et l'application ne se ferme pas ; le recadrage devient utilisable.
- [ ] **IMG-03 — Annulation.** Annule le sélecteur ou le recadrage. → L'ancienne photo est conservée.
- [ ] **IMG-04 — Fichier inaccessible ou non pris en charge.** Si tu disposes d'une image de test illisible ou d'un fournisseur de fichiers temporairement indisponible, essaie de la sélectionner. → Un message est affiché et l'ancien avatar reste disponible.
- [ ] **IMG-05 — Autre compte.** Choisis des photos différentes sous A et B et reviens sur A. → Chaque compte retrouve sa photo.

**9. Minuteur — sur vrai téléphone également**

- [ ] **MIN-01 — Commandes de base.** Démarre 60 secondes, mets en pause, reprends, ajoute et retire du temps puis réinitialise. → L'affichage et le temps réellement restant restent cohérents ; la remise à zéro annule la fin prévue.
- [ ] **MIN-02 — Navigation et notification.** Change d'écran dans l'application ; utilise la bulle et les actions de la notification. → Pause, reprise et arrêt modifient le même minuteur. Toucher la notification ouvre le minuteur.
- [ ] **MIN-03 — Écran éteint.** Lance un repos et éteins l'écran. → Une alerte de fin arrive. Avec les alarmes exactes autorisées et dans des conditions normales, elle correspond à l'échéance prévue.
- [ ] **MIN-04 — Mode silencieux.** Active le mode sans son, lance un repos puis rouvre l'application. → Le réglage persiste ; pas de son de minuteur inattendu. Vérifie aussi la vibration sur un appareil qui la permet.
- [ ] **MIN-05 — Recréation du processus.** Sur un appareil de test, mets l'application en arrière-plan pendant un minuteur puis simule une destruction du processus. → L'état et le mode sonore sont retrouvés ; pas de double fin. Retirer l'application des récents ne prouve pas toujours que le processus est mort. N'utilise pas « Forcer l'arrêt » pour ce scénario : ce n'est pas la même situation système.
- [ ] **MIN-06 — Alarmes exactes refusées.** Sur l'appareil de test, teste sans cette autorisation. → Aucun crash ; le système peut différer l'alarme de secours. Note la différence au lieu d'exiger la précision du mode autorisé.

**10. Santé Connect et podomètre — sur téléphone avec de vraies données**

- [ ] **SAN-01 — Indisponibilité ou refus.** Teste sans Santé Connect disponible ou en refusant les autorisations. → Un état compréhensible est affiché ; les fonctions d'entraînement restent utilisables.
- [ ] **SAN-02 — Pas autorisés.** Accorde l'accès aux pas et compare la journée avec la même source dans Santé Connect. → Les valeurs sont cohérentes, en tenant compte du délai de mise à jour de la source.
- [ ] **SAN-03 — Actualisation.** Marche avec l'application ouverte au premier plan et attends une actualisation après que Santé Connect a reçu les données. → Le compteur finit par refléter le changement sans redémarrer l'application. La lecture de l'application est prévue chaque minute au premier plan.
- [ ] **SAN-04 — Historique partiel.** Sur une installation de test ayant déjà un historique ancien, limite l'autorisation d'historique puis resynchronise. → Les anciennes journées en cache ne disparaissent pas simplement parce que seule une période récente a été relue.
- [ ] **SAN-05 — Calories et semaines.** Vérifie les calories avec et sans autorisation, puis navigue entre les semaines. → Pas de crash, pas de disponibilité annoncée à tort et journées correctement placées.

**11. Notification quotidienne des pas**

- [ ] **NOT-01 — Envoi programmé.** Autorise les notifications, choisis une heure quelques minutes plus tard, puis mets l'application en arrière-plan et éteins l'écran. → Une notification arrive avec un nombre de pas cohérent avec les données accessibles à ce moment-là.
- [ ] **NOT-02 — Seuil.** Sur deux essais, choisis un seuil supérieur puis inférieur au nombre de pas disponible. → Pas d'envoi lorsque le seuil n'est pas atteint ; envoi lorsqu'il est atteint. Le seuil est inclusif : exactement le seuil doit suffire.
- [ ] **NOT-03 — Désactivation.** Désactive le rappel avant son échéance. → Il ne doit plus être envoyé à l'heure précédemment choisie.
- [ ] **NOT-04 — Autorisation refusée.** Refuse les notifications et teste le bouton de notification de test. → Aucun crash et un retour compréhensible sur l'autorisation manquante.
- [ ] **NOT-05 — Redémarrage.** Avec le rappel activé, redémarre le téléphone puis vérifie l'échéance suivante. → Le rappel est reprogrammé. Toucher sa notification ouvre le podomètre.

Pour les essais répétés, les restrictions d'alarmes et de batterie du système peuvent introduire un délai. Teste aussi les autorisations de lecture en arrière-plan de Santé Connect quand elles sont disponibles : sans accès à une lecture fraîche, le nombre utilisé peut être celui du cache.

**12. Parcours de mise à jour et distribution — indispensable avant publication**

À la rédaction de ce guide, `app/src/main/assets/app_version.json` contient `v0.6.1`. Choisis une version réellement nouvelle avant de construire l'APK finale, par exemple `v0.6.2` si elle n'a jamais été distribuée. Le projet calcule actuellement `versionCode = major × 10000 + minor × 100 + patch` : `v0.6.1` donne 601 et `v0.6.2` donne 602. Utilise trois nombres et garde minor et patch entre 0 et 99 avec ce calcul.

- [ ] **MAJ-01 — Version et signature.** Vérifie versionName, versionCode et clé de l'APK destinée aux utilisateurs. → VersionCode supérieur à la version distribuée et même clé de signature.
- [ ] **MAJ-02 — Téléchargement réel.** Dans l'environnement de test, utilise le lien et le fichier qui suivent le même parcours de distribution que la publication. → Un véritable APK Android est téléchargé ; pas une page HTML GitHub ni un fichier inaccessible.
- [ ] **MAJ-03 — Mise à jour recommandée.** Sur une ancienne version de test, annonce une version supérieure en mode recommandé. → Le dialogue apparaît, l'action Mettre à jour fonctionne et Plus tard laisse l'application utilisable.
- [ ] **MAJ-04 — Rappel recommandé.** Vérifie que fermer et rouvrir immédiatement l'application ne réaffiche pas le rappel pendant l'intervalle configuré. → Une nouvelle version cible peut en revanche déclencher une nouvelle proposition.
- [ ] **MAJ-05 — Mise à jour bloquante.** Uniquement sur le projet de test, annonce une version supérieure en mode obligatoire. → L'écran bloque l'accès comme prévu et le parcours de téléchargement reste utilisable. Teste le lien avant d'activer ce mode en production.
- [ ] **MAJ-06 — Installation depuis l'application.** Mets à jour une ancienne version de test avec l'APK signée. → L'installation Android aboutit et les données sont conservées. Si Android demande d'autoriser cette source d'installation, effectue le parcours utilisateur normal.
- [ ] **MAJ-07 — Nouveautés et version cible.** Après installation, vérifie la version affichée et le texte des nouveautés. → Le texte correspond à la version installée, ne se répète pas après acquittement et la même mise à jour n'est plus proposée.
- [ ] **MAJ-08 — Erreur réseau ou fichier.** Dans l'environnement isolé, teste une coupure de réseau et un lien invalide. → Un échec explicite apparaît avec une possibilité de nouvelle tentative ; aucune fausse confirmation d'installation.
- [ ] **MAJ-09 — Outils administrateur.** Avec un compte autorisé dans l'environnement de test, vérifie sélection et import d'APK. Avec un compte non administrateur, vérifie l'absence d'accès aux outils de configuration. → Les droits correspondent au compte utilisé.

**13. Dernier passage visuel**

- [ ] **UI-01 — Navigation complète.** Parcours accueil, recherche, catégories, objectifs, records, historique, profil, podomètre et minuteur. → Pas de blocage ni de bouton qui ferme une fenêtre sans résultat compréhensible.
- [ ] **UI-02 — Clavier et retour.** Ouvre chaque formulaire, saisis des valeurs, utilise Retour et annule. → Boutons accessibles, fermeture cohérente et aucune donnée créée par une simple annulation.
- [ ] **UI-03 — Rotation et reprise.** Tourne l'écran si l'appareil le permet, passe en arrière-plan puis reviens. → Données enregistrées conservées, pas de séries dupliquées et minuteur cohérent. Note séparément les champs non enregistrés éventuellement perdus pendant une rotation.
- [ ] **UI-04 — Lisibilité.** Teste un petit écran et une police agrandie. → Les actions importantes restent visibles ou accessibles par défilement.

**14. Relancer les vérifications automatiques sur le code final**

Depuis PowerShell à la racine du projet :

```powershell
$env:JAVA_HOME='C:/Program Files/Android/Android Studio/jbr'
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --console=plain
```

Pour vérifier aussi la configuration release avant de générer ton APK signée :

```powershell
.\gradlew.bat --offline :app:testReleaseUnitTest :app:assembleRelease :app:lintRelease --console=plain
```

Une tâche `assembleRelease` ne garantit pas à elle seule que le fichier est signé pour la distribution. Vérifie ensuite l'APK produite par ton parcours de génération d'APK signée dans Android Studio.

Si une commande échoue uniquement parce qu'une dépendance manque dans le cache, ce n'est pas encore une preuve de bug : il faut laisser Gradle récupérer cette dépendance, puis rejouer le test. Les tests Android doivent aussi être exécutés sur un appareil de test. Le lancement Gradle connecté peut demander des composants UTP absents du cache ; lors du travail précédent, les APK de tests ont été exécutés directement avec le runner Android.

- [ ] **AUTO-01 — Tests unitaires.** Aucune erreur ni test en échec sur le code final.
- [ ] **AUTO-02 — Tests Android.** Les tests de migration, isolation, restauration, création, reprise SQLite et images passent sur l'appareil de test.
- [ ] **AUTO-03 — Compilation et Lint.** Debug et release compilent ; aucune erreur Lint bloquante. Examine les avertissements pertinents au lieu de les confondre avec un feu vert fonctionnel.
- [ ] **AUTO-04 — Traçabilité.** Note la version exacte de l'APK testée. Si tu modifies le code après les tests, rejoue les scénarios concernés et reconstruis le fichier destiné à la publication.

**15. Quand est-ce que tu peux publier ?**

**Bloque la publication** si tu observes une perte de données, un mélange entre comptes, un crash reproductible, une migration impossible, des doublons à la nouvelle tentative, une sauvegarde annoncée à jour avec des données manquantes ou une mise à jour obligatoire dont le fichier ne s'installe pas.

Avant de publier, les éléments indispensables sont : mise à jour sur place, connexion Google avec la release signée, création/modification/suppression, vérification de la sauvegarde active, récupération sur une autre installation, conflit entre appareils et parcours réel d'installation. Si le minuteur, le podomètre ou les notifications sont annoncés comme fonctions de la version, valide aussi ces parcours sur un vrai téléphone.

Un défaut d'alignement mineur peut être documenté. Une perte de données ou une confusion de comptes ne doit pas être reportée à la version suivante.

**Fiche à remplir pour chaque problème**

```text
Test :
Version de l'APK :
Appareil / version Android :
Compte de test A ou B :
Réseau en ligne / hors ligne :
Étapes exactes :
Résultat attendu :
Résultat obtenu :
Reproductible : toujours / parfois / une fois
Capture ou extrait de Logcat :
```

Garde les captures et journaux utiles en local et retire les jetons de connexion, secrets et données personnelles avant de les partager.
