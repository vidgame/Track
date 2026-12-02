# Export Track vers ChatGPT

Dans **Profil → Analyser avec ChatGPT**, choisir **Partager le fichier** puis ChatGPT, ou **Enregistrer le fichier** puis le joindre avec le bouton + dans une conversation.

Le fichier texte UTF-8 contient du JSON structuré : exercices, séries avec notes et dates, objectifs, favoris, poids du corps et historique d'activité disponible sur le téléphone. Il exclut les médias et les identifiants du compte. Une entrée `records` est une série. Les poids sont en kg et les dates des séries en millisecondes Unix.

C'est un instantané local, à renouveler pour actualiser l'analyse. Aucun plugin ni compte développeur n'est nécessaire.

## Ancien connecteur

L'ancien connecteur ChatGPT (autorisation du plugin, retour Android, service de synchronisation) a été retiré de l'app. Dans `firestore.rules`, le connecteur n'a plus aucun accès aux données : la collection `chatgpt_grants` ne permet plus que la lecture et la suppression d'un ancien grant par son propriétaire, et `users/{uid}/integrations` est réservé au propriétaire.

Ces règles ne révoquent les accès qu'une fois **publiées** sur le projet Firebase. Les anciens documents `chatgpt_grants` restent en base jusqu'à leur suppression : `security-tests/inspect-deployed-rules.cjs` permet de comparer les règles publiées à celles du dépôt.
