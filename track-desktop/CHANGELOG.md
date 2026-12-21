# Notes de version — Track Analytics (PC)

## Version 2.0 RC 1 (version candidate)

L’app PC sort de la phase alpha : toutes les fonctions sont là, il reste la dernière série de vérifications avant la version 2.0.

**Nouveautés**

- Glisse ton export Track sur la fenêtre pour l’importer, ou ouvre-le avec Track Analytics (« Ouvrir avec », ou en le déposant sur l’icône de l’app). Si l’app est déjà ouverte, c’est elle qui l’importe.
- L’app retrouve au lancement la page, la période, les filtres et les réglages des graphiques que tu avais laissés.
- La taille de la fenêtre est retenue ; au premier lancement sur un petit écran, la fenêtre s’ouvre agrandie.
- La taille d’affichage (Ctrl + / Ctrl −, Ctrl 0 pour revenir à 100 %) est retenue d’un lancement à l’autre. Elle s’arrête à ce que la fenêtre peut afficher (150 % sur un écran Full HD) : au-delà, le menu, l’en-tête et les fenêtres de dialogue se chevauchaient. Agrandir la fenêtre rend le zoom choisi.
- La semaine en cours est tracée en pointillés dans les courbes hebdomadaires (et le rapport PDF) : elle ne ressemble plus à une chute du volume.
- La version s’affiche dans la fenêtre des raccourcis clavier (F1).
- Lecteurs d’écran (Narrateur, NVDA, Orca, VoiceOver) : chaque graphique est décrit (« Courbe, 13 semaines du 28 sept. au 21 déc. : de 6 320 à 25 184,7 kg… », jours d’entraînement du calendrier, créneau le plus fréquent de la grille des séances).

- Une période sans série (historique arrêté avant les 12 dernières semaines, par exemple) l’explique en tête de page (« Aucune série du … au …. Ta dernière série date du … ») avec un bouton « Afficher tout l’historique ». Le message figure aussi dans le rapport PDF.
- Un export sans aucune série le signale (« Cette sauvegarde ne contient aucune série… ») au lieu d’afficher des pages de zéros.
- Retour et Avancer comme dans un navigateur : Alt+← / Alt+→, les boutons latéraux de la souris, ou la flèche à gauche du titre. Un exercice ouvert depuis un tableau ne fait plus perdre la page d’où l’on venait.
- Ctrl+P ouvre le rapport PDF de la page, prêt à imprimer ou à partager.

**Corrections**

- Un nom d’exercice très long ou sans espace (« Développécouchéinclinéprisserrée… ») ne pousse plus les charges et répétitions hors des tableaux : il passe à la ligne. Dans les listes déroulantes, il est raccourci (en entier au survol et dans la liste).
- Fenêtre à sa taille minimale : les dates et le groupe musculaire passent sous les périodes au lieu de recouvrir « Tout ».
- Fenêtre étroite : un chiffre trop large pour sa carte (« 8 051,9 pas / jour ») n’est plus coupé en deux lignes ; il est écrit un peu plus petit et l’unité passe dessous.
- Une infobulle ouverte avant une fenêtre de dialogue (survol de l’icône du filtre, puis Ctrl+E) ne reste plus affichée par-dessus le dialogue.
- Courbe d’un seul jour : le point est au milieu sous une seule date, au lieu de « 21 déc. · 22 déc. · 22 déc. ».
- Fenêtre basse (700 px) : la liste des raccourcis clavier (F1) défile au lieu de sortir de l’écran.
- Tableaux dans une fenêtre étroite : « 78,2 kg » ou « 21 déc. » ne sont plus coupés sur deux lignes (les chiffres en semi-gras étaient mesurés dans la police normale, et 4 px de marge manquaient à chaque colonne). Même règle dans le rapport PDF.
