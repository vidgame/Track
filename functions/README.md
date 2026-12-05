# Cloud Functions de Track

## `reclaimRetiredBackups` (#13)

Efface côté serveur les sauvegardes cloud qui ne servent plus :

- les sauvegardes **remplacées** par une publication complète ;
- les **préparations abandonnées** (application tuée ou réseau coupé pendant un envoi). L'application les repère grâce à l'heure contenue dans leur identifiant et, au-delà d'une heure, les déplace de `pending_backups` vers `retired_backups`.

La fonction se déclenche à chaque écriture de `users/{uid}`. Elle supprime chaque sauvegarde listée dans `retired_backups` avec ses sous-collections (`recursiveDelete`), puis la retire de la liste. La sauvegarde active n'est jamais touchée.

Tant que la fonction n'est pas déployée, l'application continue de nettoyer elle-même, de façon bornée (10 sauvegardes et 15 secondes au plus après chaque envoi). Les deux mécanismes peuvent coexister.

## Déploiement

Les Cloud Functions exigent la formule **Blaze** du projet Firebase.

```powershell
cd functions
npm ci
npm test
npx firebase deploy --only functions
```

La région est `europe-west1` (à changer dans `index.js` si la base Firestore est ailleurs).

## Hors périmètre

Les collections historiques `users/{uid}/{exercises,records,goals}`, encore écrites par les versions antérieures à la 1.1, ne sont pas effacées : il faudra d'abord imposer une version minimale de l'application.
