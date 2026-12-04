# Track Analytics — application Windows

Application Electron en français pour explorer les données de Track sur PC. Les calculs et l’historique importé restent locaux. L’application lit Firebase avec le compte Google du propriétaire ; elle n’écrit aucune donnée d’entraînement dans le cloud.

## Ouvrir l’application

Après compilation : `release/Track-Analytics-1.0.0.exe` (application portable Windows, sans installation). Le dossier `release/win-unpacked/` contient également la version directement exécutable. L’exécutable n’est pas signé.

Pour développer, depuis ce dossier :

```powershell
npm install
npm start
```

Pour produire l’exécutable : `npm run dist`. Pour vérifier les calculs : `npm test`. Pour vérifier le JavaScript : `npm run check`.

## Lire ses données

### Import de fichier — disponible sans configuration cloud

Dans Track sur le téléphone, **Profil → Exporter les données**, puis transférer le fichier JSON sur le PC. Dans l’application PC, cliquer **Importer Track**. Les exports texte JSON de **Analyser avec ChatGPT** sont également acceptés. Un nouvel import remplace la copie locale, sans fusion ni modification du téléphone.

### Compte Google — dernière sauvegarde synchronisée

Cliquer **Connecter mon compte Google**. La connexion s’ouvre dans le navigateur du PC et utilise Firebase Authentication. Choisir le même compte que sur le téléphone, puis revenir à l’application. Le bouton ↻ relit la sauvegarde cloud. Aucune actualisation automatique en arrière-plan n’est activée.

La configuration Firebase se met dans `electron/firebase-config.json` (non versionné), à créer à partir de `electron/firebase-config.example.json`. La clé API utilisée est la configuration cliente publique de l’application Android, pas une clé d’administration. Aucun compte de service n’est utilisé.

La connexion utilise `localhost`, déjà présent dans les domaines autorisés du projet Firebase (vérifié en lecture seule le 25 octobre 2026). Le fournisseur Google doit être activé. Si cette configuration change ou si la clé API devient restreinte aux applications Android, une configuration cliente Web Firebase avec les droits appropriés sera nécessaire. La connexion utilise un port loopback aléatoire lié à 127.0.0.1, un nonce unique, un contrôle d’origine et une vérification du jeton auprès de Firebase. Aucune règle Firestore n’est modifiée par cette application.

Le lecteur prend en charge les collections historiques et `active_backup`. Il vérifie la présence des métadonnées, les comptes publiés lorsqu’ils existent et la stabilité du pointeur avant/après lecture. Il recalcule l’empreinte de la sauvegarde (`snapshot-integrity.cjs`) et refuse une copie qui ne correspond pas aux métadonnées. Si les collections historiques diffèrent de la sauvegarde active, l’interface permet d’examiner les deux sans les fusionner. Le fuseau utilisé est celui publié par le téléphone (champ `timezone` du document racine, écrit par les versions récentes de l’app). À défaut, c’est le fuseau de ce PC, signalé dans l’interface. Un export local utilise le fuseau du téléphone. Les nombres et dates suivent la locale du système.

Les pas, calories, favoris et le poids actuel ne figurent pas dans la sauvegarde cloud de l’application Android ; ils nécessitent un export local. Le poids historique renseigné dans les séries reste disponible dans les deux modes.

## Analyses

- Vue d’ensemble : jours actifs, fréquence, tonnage, répétitions, records estimés, évolution hebdomadaire, répartition et calendrier.
- Exercices : 1RM estimé quotidien, charge maximale, volume, séries et répétitions, tendance linéaire, R², comparaison des deux derniers blocs de 3 jours, records par répétition et chronologie des PR.
- Séances : regroupement horaire réglable (60 à 240 minutes), détail des séries, calendrier et grille jour/heure. Les fenêtres de saisie ne sont pas des durées mesurées.
- Volume : tonnage et séries par semaine, catégories musculaires et plages de répétitions.
- Corps et activité : poids historique médian quotidien, pas, calories et corrélation descriptive pas/séries sur les journées communes.
- Comparaison : deux périodes de durée identique, dates choisies, indicateurs et performances par exercice.
- Objectifs : progression fondée sur les séries réelles, avec répétitions minimales ou correspondance exacte.
- Laboratoire : nuages de points interactifs par exercice (écart entre jours, poids du corps, séries précédentes et séries du jour), corrélations descriptives, force relative au poids du corps, évolution première/dernière série à répétitions identiques et table de charges théoriques.
- Journal : recherche dans les exercices et notes, tri, favoris et pagination.
- Export : page en PDF, séries filtrées en CSV compatible Excel, synthèse Markdown et source complète en JSON.

Périodes de 4 semaines, 12 semaines, 6 mois, historique complet ou dates personnalisées. Filtre par groupe sur les vues concernées. Les objectifs utilisent toujours l’historique complet. Les comparaisons possèdent leurs propres dates et conservent le filtre de groupe.

## Méthodes et limites

Epley : charge × (1 + reps/30), uniquement de 1 à 12 reps ; une répétition garde sa charge réelle. Poids du corps : masse historique + charge ajoutée, assistance négative autorisée, minimum zéro. Sans masse historique, les calculs de charge sont exclus, sans remplacer par le poids actuel. Le tonnage ne mesure pas la croissance musculaire. RPE, RIR, muscles secondaires, durée réelle, douleur, sommeil et nutrition ne sont pas disponibles ; aucune conclusion médicale ou prédiction de blessure n’est produite.

Les séances sont des estimations à partir des séries filtrées. La première performance historique d’un exercice est une référence, pas un nouveau PR. Les records tiennent compte des performances antérieures à la période sélectionnée ; le filtre ne remet pas le compteur de référence à zéro. Les notes sont affichées comme texte et ne sont jamais exécutées. Les données de démonstration sont synthétiques et signalées par un bandeau permanent.

## Stockage et sécurité

Le profil Electron contient `snapshot.json` (copie locale en clair) et `account.bin` (jetons chiffrés par Electron safeStorage / Windows). Si le chiffrement n’est pas disponible, la connexion reste en mémoire uniquement. **Effacer la copie locale** supprime l’historique du PC ; **Déconnecter** efface les jetons et la copie cloud locale. Aucun effacement cloud n’est effectué. La déconnexion n’est pas une révocation des sessions sur les autres appareils.

Le moteur d’analyse est pur et partagé entre validation et interface. Le renderer Electron est isolé et sandboxé, sans accès Node ni réseau. Les seules capacités natives passent par des IPC limités et vérifiés. Le contenu est servi depuis un protocole local dédié. La connexion Google utilise un navigateur externe, et les requêtes Firestore REST n’exécutent aucune écriture.

Référence de sécurité utilisée : [documentation Electron](https://www.electronjs.org/docs/latest/tutorial/security).
