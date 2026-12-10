# Track Analytics — application PC

Application native en français, écrite en Rust, pour explorer les données de Track sur PC (Windows, Linux, macOS). Les calculs et l’historique importé restent locaux. L’application lit Firebase avec le compte Google du propriétaire ; elle n’écrit aucune donnée d’entraînement dans le cloud.

Elle remplace la version Electron, avec les mêmes pages, analyses, exports et règles de lecture du cloud.

## Compiler et lancer

Prérequis : [Rust](https://rustup.rs) stable (1.95 ou plus récent). Depuis ce dossier :

```powershell
cargo run --release
```

L’exécutable produit est `target/release/track-analytics.exe` (Windows) ou `target/release/track-analytics` : un seul fichier, sans installation ni runtime à fournir. Il n’est pas signé. La CI publie aussi l’exécutable Windows en artefact (`track-analytics-windows`).

Vérifications :

```powershell
cargo test                          # moteur, cloud, stockage, pages, PDF
cargo clippy --all-targets -- -D warnings
cargo fmt --check
```

Test de fumée de l’interface (builds de développement uniquement, comme `--smoke-test` en Electron) : `cargo run -- --smoke-test --smoke-dir=<dossier>`. Il parcourt les dix pages, importe un fichier, vérifie la persistance, produit les quatre exports, efface la copie locale, puis enregistre une capture PNG de chaque page, `report.pdf` et `result.json`. Le code de sortie vaut 1 en cas d’erreur. Sous Linux sans écran : `xvfb-run -a cargo run -- --smoke-test --smoke-dir=…`.

Sous Linux, l’exécution demande `libxkbcommon-x11` et un pilote OpenGL (Mesa) ; la compilation ne demande aucune bibliothèque système.

## Lire ses données

### Import de fichier — disponible sans configuration cloud

Dans Track sur le téléphone, **Profil → Exporter les données**, puis transférer le fichier JSON sur le PC. Dans l’application PC, cliquer **Importer Track**. Les exports texte JSON de **Analyser avec ChatGPT** sont également acceptés (100 Mo au maximum). Un nouvel import remplace la copie locale, sans fusion ni modification du téléphone.

### Compte Google — dernière sauvegarde synchronisée

Cliquer **Connecter mon compte Google**. La connexion s’ouvre dans le navigateur du PC et utilise Firebase Authentication. Choisir le même compte que sur le téléphone, puis revenir à l’application. Le bouton ↻ relit la sauvegarde cloud. Aucune actualisation automatique en arrière-plan n’est activée.

La connexion a besoin de la configuration Firebase cliente de Track. Le plus simple est le fichier `google-services.json` de l’application Android, utilisé tel quel :

- **À la compilation** : `app/google-services.json` (déjà présent pour compiler l’app Android) est intégré automatiquement à l’exécutable. Un `firebase-config.json` placé dans ce dossier (à créer à partir de `firebase-config.example.json`) est prioritaire, et la variable d’environnement `TRACK_FIREBASE_CONFIG` (contenu de l’un de ces fichiers) passe avant les deux. La CI Windows l’alimente avec le secret GitHub `TRACK_FIREBASE_CONFIG` s’il existe.
- **Sans configuration intégrée** : au premier clic sur **Continuer avec Google**, l’application demande de choisir le `google-services.json` (ou un `firebase-config.json`). Seuls la clé API et l’identifiant du projet sont conservés, dans `firebase-config.json` du dossier de profil (`%APPDATA%\Track Analytics` sous Windows), puis la connexion continue. Ce fichier de profil remplace la configuration intégrée sans recompiler.

Un fichier posé à côté de l’exécutable n’est pas lu. La clé API utilisée est la configuration cliente publique de l’application Android, pas une clé d’administration. Aucun compte de service n’est utilisé.

La connexion utilise `localhost`, déjà présent dans les domaines autorisés du projet Firebase (vérifié en lecture seule le 25 octobre 2026). Le fournisseur Google doit être activé. Si cette configuration change ou si la clé API devient restreinte aux applications Android, une configuration cliente Web Firebase avec les droits appropriés sera nécessaire. La connexion utilise un serveur éphémère sur un port aléatoire lié à 127.0.0.1, une adresse contenant un nonce unique, un contrôle des en-têtes `Host` et `Origin`, un corps de requête limité, une expiration après 3 minutes et une vérification du jeton auprès de Firebase. Le SDK Firebase de la page de connexion est intégré à l’exécutable (voir `auth/vendor/README.md`). Aucune règle Firestore n’est modifiée par cette application.

Le lecteur prend en charge les collections historiques et `active_backup`. Il vérifie la présence des métadonnées, les comptes publiés lorsqu’ils existent et la stabilité du pointeur avant/après lecture. Il recalcule l’empreinte de la sauvegarde (`src/integrity.rs`, identique à celle du téléphone) et refuse une copie qui ne correspond pas aux métadonnées. Si les collections historiques diffèrent de la sauvegarde active, l’interface permet d’examiner les deux sans les fusionner. Le fuseau utilisé est celui publié par le téléphone (champ `timezone` du document racine, écrit par les versions récentes de l’app). À défaut, c’est le fuseau de ce PC, signalé dans l’interface. Un export local utilise le fuseau du téléphone. Les nombres et dates suivent la locale du système.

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

Les séances sont des estimations à partir des séries filtrées. La première performance historique d’un exercice est une référence, pas un nouveau PR. Les records tiennent compte des performances antérieures à la période sélectionnée ; le filtre ne remet pas le compteur de référence à zéro. Les notes sont affichées comme texte brut et ne sont jamais interprétées. Les données de démonstration sont synthétiques et signalées par un bandeau permanent.

## Stockage et sécurité

Le profil se trouve dans le dossier de configuration de l’utilisateur, sous `Track Analytics` (le même dossier que la version Electron : `%APPDATA%\Track Analytics` sous Windows). Il contient `snapshot.dat` (copie locale de l’historique) et `account.dat` (jetons du compte). Les deux sont chiffrés (ChaCha20-Poly1305) avec une clé aléatoire conservée dans le trousseau du système (Gestionnaire d’identification Windows, Trousseau macOS, Secret Service sous Linux). Sans trousseau, la copie de l’historique reste lisible sur le disque avec une somme de contrôle, et la connexion n’est gardée qu’en mémoire. Les écritures sont atomiques (fichier temporaire puis renommage).

Au premier lancement, une copie locale Electron en clair (`snapshot.json`) est reprise automatiquement. Les fichiers chiffrés par Electron (`snapshot.bin`, `account.bin`) ne sont pas lisibles hors d’Electron : il suffit alors de réimporter le fichier ou de se reconnecter.

**Effacer la copie locale** supprime l’historique du PC ; **Déconnecter** efface les jetons et la copie cloud locale. Aucun effacement cloud n’est effectué. La déconnexion n’est pas une révocation des sessions sur les autres appareils.

Une seule fenêtre est ouverte à la fois : un second lancement remet la première au premier plan (verrou de fichier et signal local authentifié par un jeton aléatoire). Il n’y a ni moteur web ni JavaScript dans l’application : les textes des données sont dessinés comme texte brut. Le moteur d’analyse est pur, indépendant de l’interface et testé seul. Les requêtes Firestore REST passent par TLS (rustls, certificats du système) et n’exécutent aucune écriture.

## Performances et mémoire

- Exécutable unique d’environ 17 Mo (build release Linux), interface native dessinée par le GPU (egui, OpenGL), sans Chromium ni Node : un seul processus, environ 41 Mo de mémoire privée une fois la fenêtre ouverte (mesuré sous Linux avec le rendu OpenGL logiciel de Mesa), et un démarrage quasi immédiat.
- La copie locale est relue au format binaire compact (`postcard`) déjà validé, sans analyse JSON ni normalisation complète.
- Les séries sont stockées en structures compactes (jour et heure locaux précalculés, notes et noms partagés) ; les analyses sont calculées une fois par sélection et gardées dans un petit cache (6 entrées), réutilisé par les exports.
- Les pages sont construites uniquement quand la sélection change ; l’affichage ne redessine que lors d’une interaction. Import, cloud, connexion et exports s’exécutent sur un fil de travail : l’interface ne se fige jamais.
- Le rapport PDF est produit directement (A4 paysage, thème clair, texte sélectionnable), avec un sous-ensemble des polices du système : un rapport pèse quelques dizaines de Ko.
- Polices : Inter si elle est installée, sinon la police du système (Segoe UI sous Windows) ; aucune police n’est ajoutée à l’exécutable.

## Organisation du code

| Fichier | Rôle |
| --- | --- |
| `src/raw.rs`, `src/data.rs` | Lecture tolérante des exports et normalisation (mêmes règles que le téléphone) |
| `src/analysis.rs`, `src/format.rs`, `src/time.rs` | Moteur d’analyse, formats français, fuseaux horaires |
| `src/cloud.rs`, `src/integrity.rs`, `src/login.rs` | Lecture Firestore, empreinte des sauvegardes, connexion Google |
| `src/storage.rs`, `src/instance.rs`, `src/backend.rs` | Profil chiffré, instance unique, actions longues |
| `src/page.rs` | Modèle des dix pages (partagé par l’écran et le PDF) |
| `src/export.rs`, `src/pdf.rs` | Exports CSV, Markdown, JSON et rapport PDF |
| `src/ui/` | Interface egui, graphiques, dialogues, test de fumée |
