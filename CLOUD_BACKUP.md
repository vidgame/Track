# Sauvegarde Firestore

Les sauvegardes automatiques regroupent les modifications rapprochées pendant trois secondes. La base locale reste enregistrée immédiatement.

## Écritures courantes

La synchronisation lit et vérifie la sauvegarde distante, puis compare les exercices, séries et objectifs par identifiant. Elle écrit uniquement les lignes ajoutées ou modifiées et supprime les lignes retirées. Le profil, les empreintes, les compteurs et la révision sont publiés dans la même transaction que ces changements. Par exemple, modifier une série parmi 1 000 entraîne une écriture de série et deux écritures de métadonnées, sans nouveau snapshot complet. Les lectures de synchronisation portent toujours sur le snapshot complet.

La transaction vérifie la révision distante : un second appareil ne peut pas écraser silencieusement une version devenue plus récente. La révision avance même si deux transactions arrivent dans la même milliseconde. Une lecture interrompue par un changement est rejetée par le contrôle d'empreinte ou de révision. Une panne réseau ne valide pas une sauvegarde côté interface et ne supprime pas les données locales.

## Première sauvegarde et gros changements

Une première sauvegarde, une divergence avec les collections historiques, ou plus de 400 lignes modifiées utilise une préparation séparée. Une estimation de charge supérieure à 4 Mio utilise également ce chemin. Ce seuil conserve une marge ; les limites réelles Firestore incluent les index et restent appliquées par le serveur.

Les lignes préparées sont écrites par lots de 400. Le pointeur actif change seulement après la réussite de tous les lots et le contrôle transactionnel de révision. La sauvegarde active précédente reste donc utilisable pendant la préparation.

Après remplacement normal d'une sauvegarde complète, son ancien identifiant rejoint une file `retired_backups`. Une tâche séparée, limitée à quinze secondes, supprime ses trois sous-collections par lots, puis son document. Chaque lot vérifie que la sauvegarde est toujours dans la file et n'est pas active. Une erreur laisse la file en place pour un prochain envoi et ne transforme pas une publication réussie en échec.

Les anciennes archives déjà présentes avant cette évolution, les sauvegardes divergentes historiques et les préparations abandonnées ne sont pas supprimées automatiquement. Leur suppression demanderait un inventaire distinct ; supprimer seulement un document parent ne libère pas ses sous-collections. Une sauvegarde active mise à jour sur place ne conserve pas une version de chaque modification.

## Compatibilité et validation

Les chemins `users/{uid}/backups/{id}/{exercises,records,goals}` et les empreintes historiques restent compatibles avec les lecteurs Android et PC. Aucune règle de production n'est changée. Le lecteur Track-ChatGPT n'est pas présent dans l'arbre de travail actuel et n'a pas pu être vérifié.

`CloudBackupDeltaTest` contrôle les écritures minimales, les suppressions, le profil, les seuils et la reconstitution par empreinte. `CloudBackupStoreTest` vérifie le cycle complet contre un émulateur Firestore local : publication, mise à jour, conflit, retrait du profil, remplacement massif, nettoyage récursif et sauvegarde vide. Il est ignoré par défaut et nécessite l'argument d'instrumentation `firestoreEmulator=true`, un émulateur Android et un émulateur Firestore sur `10.0.2.2:8093` pour le projet fictif `demo-track-cloud`. Les règles permissives de cet émulateur doivent rester locales ; elles ne sont pas les règles de production.

Documentation officielle vérifiée par Terra : [transactions](https://firebase.google.com/docs/firestore/manage-data/transactions), [limites](https://firebase.google.com/docs/firestore/quotas), [suppression des sous-collections](https://firebase.google.com/docs/firestore/manage-data/delete-data), [mode hors ligne](https://firebase.google.com/docs/firestore/manage-data/enable-offline).

Validation du 29 octobre 2026 : 97 tests JVM et 38 tests PC réussis ; compilation de l'APK et Lint réussis ; test Android d'intégration Firestore réussi sur l'AVD isolé, y compris rejet d'une empreinte corrompue, préservation d'une archive non retraitée et d'un identifiant actif présent par erreur dans la file, et deux publications concurrentes avec un seul succès. Journaux locaux dans `output/cloud-incremental-*.log`. Les volumes et règles Firestore de production n'ont pas été validés : l'inspection de la console par Terra s'est interrompue avant cette vérification. Aucune donnée ni règle de production n'a été modifiée.
