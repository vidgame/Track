# Notes de version — Track web

## Version 1.0 RC 1 (version candidate)

Track web sort de la phase alpha : toutes les fonctions sont là, il reste la dernière série de vérifications avant la version 1.0. La pastille « Bêta » le rappelle en haut de l’accueil.

**Nouveautés**

- Rewind des fêtes : du 25 décembre au 30 janvier, ton année en calendrier de l’avent, avec un vrai bilan et quelques calculs dont personne n’avait besoin. Il s’ouvre une fois tout seul, puis reste en tête de « Mes rewinds » dans le profil.
- Conditions à accepter au premier lancement, même sans compte, comme sur le téléphone. Ton accord reste dans ce navigateur, et tu peux exporter tes données sans accepter.
- Conditions d’utilisation, politique de confidentialité et site de Track accessibles en un appui depuis l’accueil et le profil (barre latérale sur ordinateur).
- Glisse l’export JSON du téléphone sur n’importe quelle page pour l’importer (Track te demande toujours avant de remplacer tes données). Installé sur ordinateur, Track peut aussi ouvrir directement les fichiers .json.
- Quand une nouvelle version du site sort pendant que Track reste ouvert, un bandeau propose de recharger. Rien n’est forcé : tu peux finir ta série.
- Appui long sur l’icône de l’app installée : raccourcis vers le minuteur et les records.
- Icône adaptée aux formes d’icônes d’Android : le mot TRACK n’est plus rogné.
- Minuteur de repos partagé entre onglets (et avec l’app installée ouverte à côté) : lancé, mis en pause ou modifié dans l’un, il l’est partout, et sa fin ne sonne qu’une fois.
- Séries assistées au poids du corps (élastique, machine) : un lest négatif comme « −15 » est accepté, comme sur le téléphone, et s’affiche « PDC 80 kg − 15 kg ». Elles comptent dans le Rewind.
- Supprimer un exercice : Track indique combien de séries seront perdues et, au-delà de 30, demande de taper le nom de l’exercice.

**Corrections**

- Données différentes entre ce navigateur et le cloud : Track compare les deux versions (exercices, séries, objectifs, dernière série) et demande de confirmer avant de remplacer l’une par l’autre. La sauvegarde cloud remplacée est gardée dans ce navigateur et se récupère depuis les paramètres.
- Un favori retiré ne revient plus après une synchronisation quand une série a un RIR ou un RPE.
- Mode pro : la performance tient compte du RIR ou du RPE, comme le 1RM estimé. 70 kg × 6 à RPE 8 et 70 kg × 8 à RPE 10 affichent la même performance (records, médailles, courbe et objectifs).
- La performance s’affiche au dixième dans l’historique et la fiche d’un record, comme sur la courbe et sur le téléphone (88,7 kg au lieu de 88 kg).
- Un appui sur la courbe d’un exercice pendant qu’elle se redessine (juste après l’ouverture de l’écran, surtout sur un téléphone lent) était perdu : il ouvre maintenant la séance touchée.
- « Synchroniser maintenant » affiche « Synchronisation… » dès l’appui, même quand la synchronisation attend celle d’un autre onglet ; l’état restait un instant sur « À jour », comme si rien ne s’était passé.
- Une série assistée notée sur le téléphone ne pouvait pas être modifiée sur le site (« Série refusée »).
- Poids et répétitions ont les mêmes limites que sur le téléphone (9 999 kg, 1 000 répétitions) : une faute de frappe comme « 15000 » ne fausse plus records et graphiques, et la série reste lisible par l’app PC.
- Plusieurs onglets ouverts (ou l’app installée à côté d’un onglet) : une série notée dans l’un n’est plus effacée par une modification faite dans l’autre.
- « Effacer les données de ce navigateur » dans un onglet : les autres onglets ouverts affichent aussitôt des données vides, au lieu de garder les anciennes et de pouvoir les réécrire plus tard.
- Minuteur ouvert dans plusieurs onglets : la fin sonne dans l’onglet où tu as touché l’écran, plutôt que dans un onglet en arrière-plan qui n’a pas le droit de jouer un son.
- Hors ligne dès la première visite : sans réseau, Track s’ouvrait seulement si le site avait déjà été visité deux fois.
- Synchronisation : quand un autre appareil sauvegarde au même moment, Track fusionne au lieu d’afficher « La sauvegarde cloud a changé. Relance la synchronisation. ».
- Sur iPhone, l’app installée qui revient de l’arrière-plan pouvait perdre l’accès à ses données jusqu’au rechargement : Track rouvre la connexion et enregistre quand même.
- Le bouton Retour du navigateur (ou le geste retour de Firefox sur Android, le balayage de Safari) laissait une fenêtre de saisie ouverte par-dessus l’écran précédent, prête à enregistrer une série pour un exercice qui n’était plus affiché : elle se ferme maintenant avec son écran, sans rien enregistrer.
- Un double appui sur « Enregistrer » (ou Entrée pressée deux fois) pendant l’enregistrement créait la série en double ; même chose pour un objectif. Un seul enregistrement désormais.
- Un nom d’exercice ou d’objectif très long sans espace élargissait l’accueil et la liste des records bien au-delà de l’écran du téléphone (la page entière pouvait se dézoomer). Il passe à la ligne et s’arrête à deux lignes.
- Stockage du navigateur plein : un message clair remplace l’erreur technique du navigateur.
- Clavier : après l’enregistrement ou la suppression d’une série, la fermeture d’une boîte de dialogue ou la modification d’un objectif, le focus reste où tu étais au lieu de repartir en haut de la page.
- Accessibilité : contrastes renforcés (dont la catégorie choisie d’un exercice), liens soulignés, minuteur correctement annoncé par les lecteurs d’écran, interrupteur « Validation auto » d’un objectif utilisable au clavier sans contrôle imbriqué, exercices de la recherche d’un objectif annoncés comme des boutons, titre principal sur l’accueil. Le réglage « Réduire les animations » du système est respecté partout (pages du Rewind, trophées, barres, interrupteurs). Les thèmes à contraste élevé de Windows sont pris en charge : fenêtres opaques, onglet, filtre ou catégorie choisis surlignés, boutons du minuteur bordés.
