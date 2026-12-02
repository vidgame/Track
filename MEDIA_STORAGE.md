# Médias des séries — choix de stockage

La version actuelle utilise des copies locales privées, un bouton direct Google Drive et une sauvegarde automatique facultative. Aucun fichier média, index de médiathèque, chemin local ou contenu encodé n’est ajouté aux sauvegardes Firestore.

## Google Drive direct et automatique

- Dans la médiathèque, le menu à trois points propose « Sauvegarder » pour lancer la synchronisation Google Drive. Le premier appui demande l’autorisation Google pour les fichiers créés par Track (`drive.file`), sur le compte Google connecté à Track. La carte Drive regroupe l’état et les réglages ; elle ne contient plus de second bouton de synchronisation. « Exporter un fichier » conserve l’export ZIP vers un dossier choisi, y compris en mode invité.
- L’interrupteur « Sauvegarde automatique » demande la même autorisation, puis enregistre le choix pour ce compte. Il lance une première sauvegarde, puis les ajouts ou modifications de l’index média planifient un nouvel envoi. L’ouverture de l’application relance aussi les envois en attente.
- La carte Google Drive est également accessible dans les paramètres du profil. Deux options, enregistrées par compte et activées par défaut, permettent d’inclure les vidéos et d’utiliser les données mobiles. Elles concernent les sauvegardes Drive manuelles et automatiques ; l’export par le sélecteur conserve son propre choix de médias. Désactiver les vidéos ne supprime aucune sauvegarde déjà présente sur Drive.
- Android JobScheduler assure les envois en arrière-plan avec une connexion réseau disponible, selon les contraintes imposées par Android. Si les données mobiles sont désactivées, la sauvegarde attend un réseau non facturé et refuse les connexions cellulaires et les VPN, qui peuvent masquer le réseau sous-jacent. Les tâches persistent après redémarrage. Une coupure réseau déclenche une nouvelle tentative avec délai croissant ; les transferts Drive sont découpés en blocs de 1 Mo et peuvent reprendre à leur position confirmée.
- Le dossier personnel « Track - Médias » contient une archive ZIP par média, avec les informations de la série et son favori. Ces archives sont compatibles avec le réimport existant. Les photos et vidéos ne sont pas recompressées avec perte de qualité. Les réussites sont mémorisées pour éviter de renvoyer les mêmes fichiers après chaque ajout.
- À l’ouverture et lors des synchronisations, Track détecte les archives de médias absents de l’app, sans les télécharger. Une fenêtre indique le nombre de médias et propose « Réimporter » ou « Plus tard ». La confirmation autorise uniquement les versions détectées ; elle est conservée pour les reprises réseau. Les fichiers locaux existants et les suppressions volontaires restent respectés. « Plus tard » reporte la proposition à la prochaine ouverture.
- Après « Plus tard », le menu à trois points de « Mes médias » permet de lancer « Réimporter » : Track recherche et récupère les médias manquants depuis Google Drive, même si la médiathèque est vide et la sauvegarde automatique désactivée. Cette action ne change pas le réglage de sauvegarde automatique et n’envoie aucun média. « Réimporter un fichier » conserve le choix manuel d’une archive ZIP.
- Une sauvegarde manuelle vérifie aussi la présence des archives dans Drive. Une version déjà sauvegardée n’est pas renvoyée ; une modification des informations du média crée une archive distincte, sans écraser les versions précédentes. Une réimportation conserve l’identifiant et le favori sauvegardé tant qu’aucun choix local explicite ne le remplace, pour retrouver la même version sur Drive. Supprimer une copie locale n’efface pas son archive Drive.
- Aucun jeton Google n’est conservé par Track. Google fournit un nouveau jeton au moment de l’envoi, sans intervention si l’autorisation est toujours valable. Si elle est révoquée, le bouton permet de l’accorder à nouveau. Les réglages et sessions d’envoi restent privés sur le téléphone et sont exclus de la sauvegarde Android.
- À la déconnexion ou au changement de compte, les tâches des autres comptes sont annulées ; l’identité du compte est aussi contrôlée pendant les transferts.

Prérequis administrateur, une seule fois : activer **Google Drive API** dans le projet Firebase/Google Cloud de l’app ([console](https://console.cloud.google.com/apis/library/drive.googleapis.com)), si ce n’est pas déjà fait. Le client OAuth Android existant doit correspondre au nom de package et au certificat de l’APK utilisé ; la configuration de consentement Google doit autoriser les utilisateurs concernés. Aucune clé secrète de serveur ni nouveau service Firebase n’est nécessaire.

Sources : [autorisation Google sur Android](https://developer.android.com/identity/authorization), [activation des API Google](https://developers.google.com/workspace/guides/enable-apis), [transferts Drive avec reprise](https://developers.google.com/workspace/drive/api/guides/manage-uploads).

Validation du hotfix de réimport du 30/10/2026 : compilations debug et release réussies, Lint debug sans erreur, 117 tests JVM et 19 tests Android médias/récupération/préférences réussis. Le nouveau test vérifie le réimport Drive depuis une médiathèque vide et la conservation du choix manuel ZIP. Aucun transfert avec un compte Google Drive réel n’a été testé.

## Solutions envisagées

| Solution | Conséquence | Choix |
| --- | --- | --- |
| Firebase Storage | Nécessite le forfait Blaze et un compte de facturation ; ne garantit pas l’absence de frais pour l’administrateur. | Écarté. |
| Hébergement tiers avec quota gratuit partagé | Quota commun à tous les utilisateurs, risque de saturation et configuration supplémentaire. | Écarté pour cette version. |
| API Google Drive et espace personnel de chaque utilisateur | Autorisation Google supplémentaire et activation de l’API dans le projet existant. | Implémenté : bouton direct et automatique facultatif. |
| Sélecteur de fichiers Android + Drive personnel | L’utilisateur choisit un fournisseur ou un dossier local. | Conservé comme export manuel de secours dans le menu. |

Sources officielles consultées : [exigences de facturation Firebase Storage](https://firebase.google.com/docs/storage/faqs-storage-changes-announced-sept-2024), [sélecteur de documents Android](https://developer.android.com/training/data-storage/shared/documents-files).

## Utilisation

1. Ouvrir une série dans l’historique ou un record personnel, puis « Média ».
2. Choisir « Ajouter une photo ou vidéo ». Une copie indépendante est enregistrée dans Track ; supprimer ensuite l’original de la galerie ne casse pas cette copie.
3. Ouvrir le profil, puis « Mes médias » pour parcourir la médiathèque. Chaque vignette accompagne le nom de l’exercice, la charge, les répétitions, la date et les notes de la série.
4. Utiliser les filtres Tous / Photos / Vidéos et Séries favorites. Le cœur modifie le favori de la série, commun à tous ses médias et à l’historique.
5. Choisir « Sauvegarder » : les photos sont incluses par défaut ; décocher « Photos uniquement » pour inclure les vidéos. Choisir ensuite son Drive personnel ou un dossier local pour enregistrer l’archive ZIP.
6. Sur un autre téléphone, récupérer d’abord les exercices et séries via la sauvegarde habituelle, puis « Mes médias » → « Réimporter ». Les favoris inclus dans les nouveaux médias importés sont réappliqués aux séries retrouvées.

L’export par le sélecteur reste manuel. Sa réussite ne garantit pas la fin de l’envoi réseau du fournisseur choisi. Le bouton Google Drive direct suit, lui, la confirmation d’envoi par l’API. L’espace cloud provient du compte personnel de l’utilisateur, selon son quota disponible. Aucun hébergement ni abonnement supplémentaire n’est ajouté à Track.

## Conservation et limites

- Copies et index atomique dans `filesDir/set-media`, avec un répertoire distinct par compte. Le mode invité conserve sa propre médiathèque ; elle n’est pas transférée automatiquement au premier compte connecté.
- Les médias sont exclus de la sauvegarde cloud automatique Android. Une désinstallation ou un effacement des données supprime les copies locales : l’archive exportée est nécessaire pour les retrouver.
- Les fichiers d’origine et les archives existantes ne sont pas effacés lorsqu’un média est retiré de Track.
- Une série supprimée ne supprime pas ses médias : ils restent consultables avec les informations mémorisées. Leur cœur est désactivé tant que la série est absente.
- La liaison vérifie l’identifiant de série, l’exercice et la date pour éviter d’associer un ancien média à une nouvelle série qui réutilise son identifiant. Une modification de série actualise son index média, y compris lors d’un changement de date.
- Les photos sont conservées dans leur format d’origine. Le décodage des aperçus est limité en taille, avec prise en compte de l’orientation des photos de téléphone. Les vidéos sont lues dans l’application et mises en pause quand celle-ci passe à l’arrière-plan.
- Limites : 512 Mo par fichier, 2 000 médias par compte, archive de 4 Go au maximum. La lecture dépend des formats supportés par Android. Sur Android 8.0, les vidéos utilisent une icône au lieu d’une vignette.
- Le réimport vérifie toute l’archive dans un espace temporaire avant publication. Les noms de fichiers, doublons, tailles et fichiers illisibles sont vérifiés ; aucun chemin arbitraire de l’archive n’est extrait. Réimporter une même archive n’ajoute pas de doublons.

## Vérification de la version locale initiale

Les essais utilisent un émulateur temporaire distinct, sans réseau et sans compte Google utilisateur. Ils ne valident pas l’envoi réel par l’application Google Drive sur un téléphone connecté.

Les tests couvrent la copie indépendante de la galerie, l’isolation des comptes, la persistance après réouverture, les exports photos seules ou photos et vidéos, le réimport sans doublons, les informations et favoris inclus dans l’archive, les archives incomplètes ou malformées, les photos illisibles, l’orientation des photos, les favoris de séries et la consultation des médias.

Validation finale : 47 tests JVM réussis ; 12 tests Android réussis, dont la lecture vidéo et la restauration de l’écran Média après recréation. Assemblage des deux APK et Lint réussis (0 erreur ; avertissements de modernisation Android et d’analyse statique restants). Capture de la médiathèque inspectée visuellement.

- APK : `app/build/outputs/apk/debug/app-debug.apk`.
- Rapport Android : `app/build/reports/media-instrumentation.txt`.
- Capture : `app/build/reports/media-library.png`.
- Rapport Lint : `app/build/reports/lint-results-debug.html`.

Aucune installation dans l’émulateur utilisateur, aucune écriture Firestore ni modification d’infrastructure cloud n’ont été effectuées pendant ces vérifications.
