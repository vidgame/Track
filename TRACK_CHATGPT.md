# Export Track vers ChatGPT

Dans **Profil → Analyser avec ChatGPT**, choisir **Partager le fichier** puis ChatGPT, ou **Enregistrer le fichier** puis le joindre avec le bouton + dans un chat.

Le fichier texte UTF-8 contient du JSON structuré : exercices, séries avec notes et dates, objectifs, favoris, poids du corps et historique d'activité disponible sur le téléphone. Il exclut les médias et les identifiants du compte. Une entrée records est une série. Les poids sont en kg et les dates des séries en millisecondes Unix.

Il s'agit d'un instantané local, à renouveler pour actualiser l'analyse. Aucun plugin privé ou compte développeur n'est nécessaire pour ce parcours. La disponibilité des pièces jointes dépend du compte ChatGPT.

L'autorisation du plugin, le retour Android et le service de synchronisation dédié ont été retirés de l'app. Les règles locales Firestore n'accordent plus d'accès au connecteur. Ces règles ne sont pas publiées par cette modification : les autorisations déjà présentes en production ne sont donc pas révoquées par le seul changement du code. Les sources de l'ancien serveur et les fichiers de déploiement ont été archivés dans .local-backups/retired-chatgpt-plugin-20261025.zip puis retirés du projet actif. Les métadonnées du dépôt indépendant et du déploiement restent dans track-chatgpt/ pour permettre la gestion du service encore en ligne.

Documentation : https://learn.chatgpt.com/docs/use-chatgpt
