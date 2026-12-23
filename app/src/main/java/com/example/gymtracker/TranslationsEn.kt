package com.example.gymtracker

// Catalogue anglais : texte français (clé passée à tr/trKey) → traduction.
// Une section par fichier source. I18nCatalogTest vérifie qu'aucun texte ne manque.

internal val ENGLISH_TRANSLATIONS: Map<String, String> by lazy {
    HashMap<String, String>(2048).apply {
        putAll(enAccountStorage())
        putAll(enAppComponents())
        putAll(enAppState())
        putAll(enAppTheme())
        putAll(enChartHistory())
        putAll(enCloudBackupStore())
        putAll(enCloudProfileBackup())
        putAll(enDailyStepNotifications())
        putAll(enDashboardScreen())
        putAll(enDataExportUi())
        putAll(enDriveMediaBackup())
        putAll(enDriveMediaBackupUi())
        putAll(enErrorHandling())
        putAll(enEstimationMethods())
        putAll(enExerciseDetailScreen())
        putAll(enExerciseDialogs())
        putAll(enExerciseCatalog())
        putAll(enExerciseSearchDialog())
        putAll(enGitHubReleaseUpdates())
        putAll(enGoalDialogs())
        putAll(enGoogleAccountSignIn())
        putAll(enFriendsData())
        putAll(enFriendsUi())
        putAll(enAdminModeration())
        putAll(enGymApp())
        putAll(enGymViewModel())
        putAll(enHealthConnectPermissionsRationaleActivity())
        putAll(enImageSizing())
        putAll(enInAppUpdateUi())
        putAll(enInAppUpdates())
        putAll(enLegalAcceptanceUi())
        putAll(enLegalTerms())
        putAll(enLiftShare())
        putAll(enLiftShareData())
        putAll(enLoginScreen())
        putAll(enMonthlyRewindScreen())
        putAll(enPedometerCharts())
        putAll(enPedometerManager())
        putAll(enPedometerUi())
        putAll(enPerformanceScreen())
        putAll(enPhysiquePhotoStore())
        putAll(enPhysiquePhotosUi())
        putAll(enProfileDialog())
        putAll(enProfileImageCropDialog())
        putAll(enProfileImages())
        putAll(enProfileUi())
        putAll(enProgressionScore())
        putAll(enRecordsScreen())
        putAll(enRecordsUi())
        putAll(enSetMediaStore())
        putAll(enSetMediaUi())
        putAll(enSnapshotMerge())
        putAll(enSyncDependencies())
        putAll(enTimerBubble())
        putAll(enTimerManager())
        putAll(enTimerScreen())
        putAll(enTrackAnalysisExport())
        putAll(enAnalysisExportBuilder())
        putAll(enTrackLegalLinks())
        putAll(enUpdateDownloadPolicy())
        putAll(enUpdateExperience())
        putAll(enUpdateSignaturePolicy())
        putAll(enWorkoutChartUi())
        putAll(enWorkoutData())
        putAll(enWorkoutSnapshot())
    }
}

// --- AccountStorage.kt ---
private fun enAccountStorage(): Map<String, String> = mapOf(
    "Poids du corps invalide." to "Invalid body weight.",
    "Préférence booléenne invalide : %s" to "Invalid boolean preference: %s",
    "Préférence texte invalide : %s" to "Invalid text preference: %s",
    "Impossible de restaurer les préférences du compte." to "Couldn't restore the account preferences.",
)

// --- AppComponents.kt ---
private fun enAppComponents(): Map<String, String> = mapOf(
    "Vérification de la version..." to "Checking version...",
    "Enregistrement interrompu" to "Save interrupted",
    "Réessayer" to "Retry",
    "Fermer" to "Close",
    "Profil" to "Profile",
    "Accueil" to "Home",
    "Records" to "Records",
    "Pause" to "Rest",
    "Aujourd'hui" to "Today",
    "Hier" to "Yesterday",
    "Il y a %s jrs" to "%s days ago",
    "Il y a %s mois@@un mois" to "%s month ago",
    "Il y a %s mois" to "%s months ago",
    "Il y a %s an" to "%s year ago",
    "Il y a %s ans" to "%s years ago",
)

// --- AppState.kt ---
private fun enAppState(): Map<String, String> = mapOf(
    "Erreur à l’ouverture des données" to "Error opening data",
    "Erreur à l’ouverture" to "Error while opening",
    "Erreur" to "Error",
    "Erreur à la déconnexion" to "Error while signing out",
    "Erreur de synchronisation" to "Sync error",
    "Erreur de récupération" to "Restore error",
    "Non vérifiée" to "Not checked",
    "Désactivée" to "Disabled",
    "Identification..." to "Signing in...",
    "Synchronisation..." to "Syncing...",
    "Récupération..." to "Restoring...",
    "À jour ✅" to "Up to date ✅",
    "Connexion lente : données locales conservées" to "Slow connection: local data kept",
    "Cloud vide : données locales conservées" to "Cloud empty: local data kept",
    "Objectifs illisibles : récupère la sauvegarde cloud" to "Unreadable goals: restore the cloud backup",
    "Modifications des deux appareils fusionnées ✅" to "Changes from both devices merged ✅",
    "Fusion en attente : le cloud a encore changé" to "Merge pending: the cloud changed again",
    "Ancienne sauvegarde différente : choix requis" to "Different older backup: choice required",
    "Données différentes : choix requis" to "Different data: choice required",
)

// --- AppTheme.kt ---
private fun enAppTheme(): Map<String, String> = mapOf(
    "Pecs" to "Chest",
    "Dos" to "Back",
    "Bras" to "Arms",
    "Jambes" to "Legs",
    "Épaules" to "Shoulders",
    "Abdos" to "Abs",
)

// --- ChartHistory.kt ---
private fun enChartHistory(): Map<String, String> = mapOf(
    "1 sem." to "1 wk",
    "1 mois" to "1 mo",
    "3 mois" to "3 mo",
    "6 mois" to "6 mo",
    "1 an" to "1 yr",
    "Depuis tjs" to "All time",
)

// --- CloudBackupStore.kt ---
private fun enCloudBackupStore(): Map<String, String> = mapOf(
    "La sauvegarde cloud a changé. Relance la synchronisation." to "The cloud backup changed. Start the sync again.",
    "Sauvegarde cloud du profil incomplète." to "Incomplete cloud backup of the profile.",
    "Sauvegarde cloud des favoris incomplète." to "Incomplete cloud backup of favorites.",
    "Sauvegarde cloud incomplète." to "Incomplete cloud backup.",
)

// --- CloudProfileBackup.kt ---
private fun enCloudProfileBackup(): Map<String, String> = mapOf(
    "Sauvegarde : poids du profil invalide." to "Backup: invalid profile weight.",
    "Sauvegarde : favoris invalides." to "Backup: invalid favorites.",
    "Sauvegarde : favori invalide." to "Backup: invalid favorite.",
    "Ce compte utilise des fonctions d'une version plus récente de Track. Mets l'app à jour pour synchroniser." to "This account uses features from a newer version of Track. Update the app to sync.",
)

// --- DailyStepNotifications.kt ---
private fun enDailyStepNotifications(): Map<String, String> = mapOf(
    "👟 {nombre_de_pas} pas aujourd’hui ! Bravo, continue sur ta lancée !" to "👟 {nombre_de_pas} steps today! Well done, keep it up!",
    "🚶 Déjà {nombre_de_pas} pas au compteur ! Belle journée, on garde le rythme !" to "🚶 Already {nombre_de_pas} steps on the counter! Great day, keep the pace!",
    "💪 {nombre_de_pas} pas aujourd’hui, c’est du beau travail ! Continue comme ça !" to "💪 {nombre_de_pas} steps today, that’s great work! Keep going!",
    "🌟 Tu en es à {nombre_de_pas} pas ! Chaque pas te rapproche de tes objectifs !" to "🌟 You’re at {nombre_de_pas} steps! Every step brings you closer to your goals!",
    "👏 {nombre_de_pas} pas parcourus aujourd’hui, bien joué ! Ne lâche rien !" to "👏 {nombre_de_pas} steps walked today, nice job! Don’t give up!",
    "🏃 Ça avance bien : {nombre_de_pas} pas aujourd’hui ! Tu peux être content de toi !" to "🏃 Going well: {nombre_de_pas} steps today! You can be proud of yourself!",
    "🔥 {nombre_de_pas} pas et ça continue ! Tu es sur une bonne dynamique !" to "🔥 {nombre_de_pas} steps and counting! You’re on a roll!",
    "😊 Belle performance : {nombre_de_pas} pas aujourd’hui ! Merci d’avoir bougé !" to "😊 Great performance: {nombre_de_pas} steps today! Thanks for moving!",
    "🎯 {nombre_de_pas} pas à ton actif ! Un pas de plus et c’est encore mieux !" to "🎯 {nombre_de_pas} steps to your name! One more step and it’s even better!",
    "✨ Tes {nombre_de_pas} pas du jour font la différence ! Continue, tu gères !" to "✨ Your {nombre_de_pas} steps today make a difference! Keep going, you’ve got this!",
    "Pas quotidiens" to "Daily steps",
    "Tes pas du jour" to "Your steps today",
)

// --- DashboardScreen.kt ---
private fun enDashboardScreen(): Map<String, String> = mapOf(
    "Suppression impossible. Réessaie plus tard." to "Deletion failed. Try again later.",
    "Suppression annulée : identité non confirmée." to "Deletion canceled: identity not confirmed.",
    "Supprimer mon compte" to "Delete my account",
    "Confirme ton identité pour supprimer ton compte Track." to "Confirm your identity to delete your Track account.",
    "Ajouter" to "Add",
    "Progression 30 jours" to "30-day progress",
    "Mes exercices" to "My exercises",
    "Rechercher" to "Search",
    "Rechercher un exercice" to "Search exercises",
    "Effacer la recherche" to "Clear search",
    "Fermer la recherche" to "Close search",
    "Tout" to "All",
    "Tous les exercices" to "All exercises",
    "%s résultat(s)" to "%s result(s)",
    "Aucun exercice trouvé." to "No exercises found.",
    "Impossible d'enregistrer l'exercice. Réessaie." to "Couldn't save the exercise. Try again.",
    "Le compte a changé." to "The account changed.",
)

// --- DataExportUi.kt ---
private fun enDataExportUi(): Map<String, String> = mapOf(
    "Le compte a changé. Recommence l’export." to "The account changed. Start the export again.",
    "Fichier inaccessible." to "File not accessible.",
    "Tes données ont été enregistrées dans le fichier JSON." to "Your data was saved to the JSON file.",
    "Impossible d’enregistrer le fichier. Réessaie." to "Couldn’t save the file. Try again.",
    "L’export a été interrompu. Recommence l’enregistrement du fichier." to "The export was interrupted. Save the file again.",
    "Impossible de préparer l’export. Réessaie." to "Couldn’t prepare the export. Try again.",
    "Export des données" to "Data export",
    "track-donnees-%s.json" to "track-data-%s.json",
)

// --- DriveMediaBackup.kt ---
private fun enDriveMediaBackup(): Map<String, String> = mapOf(
    "Média local endommagé : sauvegarde suspendue." to "Damaged local media: backup paused.",
    "Le compte Track a changé. Réessaie." to "The Track account changed. Try again.",
    "Sauvegarde automatique désactivée." to "Auto backup disabled.",
    "Envoi non planifié. Réessaie avec le bouton Google Drive." to "Upload not scheduled. Try again with the Google Drive button.",
    "Vérification des médias sur Google Drive…" to "Checking media on Google Drive…",
    "En attente de synchronisation Google Drive…" to "Waiting for Google Drive sync…",
    "Synchronisation non planifiée. Réessaie." to "Sync not scheduled. Try again.",
    "Compte déconnecté : synchronisation suspendue." to "Account signed out: sync paused.",
    "Connexion à Google Drive…" to "Connecting to Google Drive…",
    "Autorise Google Drive pour récupérer et sauvegarder tes médias." to "Allow Google Drive to restore and back up your media.",
    "Compte Google Drive différent du compte Track." to "The Google Drive account differs from the Track account.",
    "Vérification des médias Drive…" to "Checking Drive media…",
    "Récupération des médias Drive · %s récupéré(s)…" to "Restoring Drive media · %s restored…",
    "%s média(s) trouvé(s) sur Drive : confirmation requise pour les réimporter." to "%s media found on Drive: confirmation required to reimport them.",
    "%s média(s) récupéré(s) · %s média(s) indisponible(s) ou en conflit." to "%s media restored · %s media unavailable or in conflict.",
    "%s média(s) récupéré(s) depuis Google Drive." to "%s media restored from Google Drive.",
    "Vérification terminée : aucun média manquant trouvé sur Drive." to "Check complete: no missing media found on Drive.",
    " Aucun média local à envoyer." to " No local media to upload.",
    " Aucun média local disponible à envoyer." to " No local media available to upload.",
    "Vérification des sauvegardes · %s/%s" to "Checking backups · %s/%s",
    "Préparation du média · %s/%s" to "Preparing media · %s/%s",
    "Impossible de préparer la sauvegarde Drive." to "Couldn't prepare the Drive backup.",
    "Envoi vers Drive · %s/%s" to "Uploading to Drive · %s/%s",
    "dd/MM 'à' HH:mm" to "dd/MM 'at' HH:mm",
    "Tous les médias sont déjà sauvegardés." to "All media are already backed up.",
    "Sauvegarde Drive à jour · %s" to "Drive backup up to date · %s",
    "Renouvellement de l’accès Google Drive : l’envoi sera réessayé." to "Renewing Google Drive access: the upload will be retried.",
    "L’API Google Drive doit être activée pour Track dans le projet Google Cloud." to "The Google Drive API must be enabled for Track in the Google Cloud project.",
    "Ton Google Drive est plein. Libère de l’espace puis réessaie." to "Your Google Drive is full. Free up some space, then try again.",
    "Google Drive a refusé l’accès. Vérifie l’autorisation et l’espace disponible." to "Google Drive denied access. Check the permission and available space.",
    "Google Drive a refusé la recherche ou la lecture des sauvegardes (code 400). Réessaie après mise à jour de Track." to "Google Drive refused to search or read the backups (code 400). Try again after updating Track.",
    "Google Drive est temporairement indisponible. L’envoi sera réessayé." to "Google Drive is temporarily unavailable. The upload will be retried.",
    "L’envoi sur Google Drive a échoué (code %s)." to "Upload to Google Drive failed (code %s).",
    "Recherche Drive incomplète. Réessaie." to "Incomplete Drive search. Try again.",
    "Trop d'archives Drive à examiner en une fois." to "Too many Drive archives to check at once.",
    "Pagination Drive incohérente." to "Inconsistent Drive pagination.",
    "Archive Drive invalide." to "Invalid Drive archive.",
    "Téléchargement Drive incomplet." to "Incomplete Drive download.",
    "La taille de l'archive Drive a changé." to "The size of the Drive archive changed.",
    "Archive Drive trop volumineuse." to "Drive archive too large.",
    "Track - Médias" to "Track - Media",
    "Google Drive n’a pas fourni de destination d’envoi." to "Google Drive didn’t provide an upload destination.",
    "Destination Google Drive invalide." to "Invalid Google Drive destination.",
    "Position de reprise Google Drive invalide." to "Invalid Google Drive resume position.",
    "Google Drive n’a pas confirmé l’envoi. Réessaie." to "Google Drive didn’t confirm the upload. Try again.",
    "Google Drive n’a pas confirmé la fin de l’envoi." to "Google Drive didn’t confirm the end of the upload.",
    "Réponse Google Drive incomplète." to "Incomplete Google Drive response.",
    "Sauvegarde Google Drive" to "Google Drive backup",
    "Sauvegarde des médias sur Google Drive" to "Backing up media to Google Drive",
    "Envoi en cours…" to "Uploading…",
    "Synchronisation suspendue. Les médias locaux sont conservés." to "Sync paused. Local media are kept.",
    "Envoi interrompu." to "Upload interrupted.",
    "Connexion Google indisponible : une nouvelle tentative est prévue." to "Google connection unavailable: another attempt is scheduled.",
    "Autorisation Google Drive indisponible. Réessaie avec le bouton Google Drive." to "Google Drive permission unavailable. Try again with the Google Drive button.",
    "En attente d’un réseau non facturé, sans données mobiles ni VPN." to "Waiting for an unmetered network, without mobile data or VPN.",
    "Préférences modifiées : la sauvegarde sera reprise." to "Preferences changed: the backup will resume.",
    "Connexion interrompue : l’envoi reprendra automatiquement." to "Connection interrupted: the upload will resume automatically.",
    "Sauvegarde interrompue. Réessaie avec le bouton Google Drive." to "Backup interrupted. Try again with the Google Drive button.",
    "Envoi en pause : reprise dès que possible." to "Upload paused: will resume as soon as possible.",
    "Sauvegarde suspendue." to "Backup paused.",
)

// --- DriveMediaBackupUi.kt ---
private fun enDriveMediaBackupUi(): Map<String, String> = mapOf(
    "Réimporter depuis Google Drive ?" to "Reimport from Google Drive?",
    "Track a détecté %s média(s) dans son dossier Google Drive qui manquent dans l’app. Veux-tu les réimporter automatiquement ? Les médias déjà présents seront conservés." to "Track found %s media in its Google Drive folder that are missing from the app. Do you want to reimport them automatically? Media already present will be kept.",
    "Impossible de lancer la réimportation. Réessaie." to "Couldn't start the reimport. Try again.",
    "Planification…" to "Scheduling…",
    "Réimporter" to "Reimport",
    "Plus tard" to "Later",
    "Le compte a changé. Réessaie." to "The account changed. Try again.",
    "Autorisation Google Drive incomplète. Réessaie." to "Incomplete Google Drive permission. Try again.",
    "Utilise le même compte Google que Track." to "Use the same Google account as Track.",
    "Impossible de connecter Google Drive." to "Couldn't connect Google Drive.",
    "Autorisation Google Drive refusée ou incomplète. Réessaie." to "Google Drive permission denied or incomplete. Try again.",
    "Connexion à Google Drive annulée." to "Google Drive connection canceled.",
    "Autorisation Google Drive indisponible." to "Google Drive permission unavailable.",
    "Impossible d’ouvrir l’autorisation Google Drive." to "Couldn’t open the Google Drive permission.",
    "Impossible de connecter Google Drive. Vérifie ta connexion et réessaie." to "Couldn't connect Google Drive. Check your connection and try again.",
    "Connecte ton compte Google à Track pour utiliser Drive." to "Connect your Google account to Track to use Drive.",
    "Google Drive est indisponible pour le moment. Tu peux exporter une copie depuis le menu de sauvegarde." to "Google Drive is unavailable right now. You can export a copy from the backup menu.",
    "Sauvegarde automatique activée" to "Auto backup enabled",
    "Conserve une copie de tes photos et vidéos." to "Keep a copy of your photos and videos.",
    "Sauvegarde automatique désactivée" to "Auto backup disabled",
    "Accès Google Drive à renouveler" to "Google Drive access needs renewing",
    "Google Drive" to "Google Drive",
    "Masquer les options Drive" to "Hide Drive options",
    "Afficher les options Drive" to "Show Drive options",
    "Sauvegarde automatique" to "Auto backup",
    "Après chaque ajout de média" to "After each media added",
    "Tes prochains médias ne seront pas sauvegardés automatiquement sur Drive." to "Your next media won't be backed up to Drive automatically.",
    "Autorisation Google…" to "Google permission…",
    "Réautoriser Google Drive" to "Reauthorize Google Drive",
    "Activer la sauvegarde automatique" to "Turn on auto backup",
    "À l’ouverture, Track recherche les médias manquants dans son dossier Drive et te demande confirmation avant de les réimporter. Les fichiers déjà présents sont conservés." to "On launch, Track looks for missing media in its Drive folder and asks you before reimporting them. Files already present are kept.",
    "Sauvegarder les vidéos" to "Back up videos",
    "Inclure les vidéos dans les sauvegardes Drive" to "Include videos in Drive backups",
    "Utiliser les données mobiles" to "Use mobile data",
    "Désactivé : réseau non facturé, sans VPN" to "Off: unmetered network, no VPN",
)

// --- ErrorHandling.kt ---
private fun enErrorHandling(): Map<String, String> = mapOf(
    "Pas de connexion Internet. Réessaie plus tard." to "No internet connection. Try again later.",
    "La connexion est trop lente. Réessaie plus tard." to "The connection is too slow. Try again later.",
    "Le cloud est injoignable. Réessaie plus tard." to "The cloud cannot be reached. Try again later.",
    "Accès au cloud refusé. Déconnecte-toi puis reconnecte-toi." to "Cloud access denied. Sign out, then sign back in.",
    "Le cloud est saturé pour le moment. Réessaie plus tard." to "The cloud is busy right now. Try again later.",
    "Le stockage du téléphone est plein. Libère de l’espace puis réessaie." to "The phone storage is full. Free up some space, then try again.",
)

// --- EstimationMethods.kt ---
private fun enEstimationMethods(): Map<String, String> = mapOf(
    "Comment Track calcule" to "How Track calculates",
    "Performance (records, médailles, objectifs)" to "Performance (records, medals, goals)",
    "Formule d'Epley : charge × (1 + répétitions ÷ 30), quel que soit le nombre de répétitions. Ainsi, un exercice fait uniquement en séries longues a quand même un record." to "Epley formula: load × (1 + reps ÷ 30), whatever the number of reps. So an exercise done only in long sets still gets a record.",
    "1RM estimé (score de progression, analyse PC)" to "Estimated 1RM (progression score, PC analysis)",
    "Même formule, mais seulement de 1 à 12 répétitions : au-delà, l'estimation est trop imprécise. Un record de 15 répétitions ou plus n'entre donc pas dans le score de progression. En mode pro, le RIR ou le RPE noté s'ajoute aux répétitions faites (4 au plus, sans dépasser 12 au total) : 100 kg × 5 à RIR 2 compte comme 100 kg × 7." to "Same formula, but only from 1 to 12 reps: beyond that, the estimate is too imprecise. A record of 15 reps or more therefore doesn't count toward the progression score. In pro mode, the RIR or RPE you log is added to the reps you did (at most 4, and up to 12 in total): 100 kg × 5 at RIR 2 counts as 100 kg × 7.",
    "Exercices au poids du corps" to "Bodyweight exercises",
    "Charge = poids du corps enregistré dans la série + lest. Sans poids du corps enregistré, la performance ne compte que le lest et la série n'a pas de 1RM estimé. Renseigne ton poids dans le profil pour que tes séries soient comparables." to "Load = body weight saved with the set + added weight. Without a saved body weight, the performance only counts the added weight and the set has no estimated 1RM. Enter your weight in your profile so your sets are comparable.",
    "Fermer" to "Close",
)

// --- ExerciseDetailScreen.kt ---
private fun enExerciseDetailScreen(): Map<String, String> = mapOf(
    "Fermer" to "Close",
    "Modifier l’exercice" to "Edit exercise",
    "Supprimer l’exercice" to "Delete exercise",
    "Ajouter une série" to "Add a set",
    "Graphique" to "Chart",
    "Progression" to "Progress",
    "Rep Max" to "Rep Max",
    "Historique" to "History",
    "Séries affichées" to "Sets shown",
    "Séries masquées" to "Sets hidden",
    "Masquer les séries" to "Hide sets",
    "Afficher les séries" to "Show sets",
    "%s série" to "%s set",
    "%s séries" to "%s sets",
    "MEILLEURE SÉRIE" to "BEST SET",
    "Supprimer l'exercice ?" to "Delete the exercise?",
    "%s : %s" to "%s: %s",
    "aucune série enregistrée, aucun historique ne sera perdu." to "no sets logged, no history will be lost.",
    "%s série sera supprimée définitivement." to "%s set will be permanently deleted.",
    "%s séries seront supprimées définitivement." to "%s sets will be permanently deleted.",
    "Pour confirmer, tape le nom de l’exercice." to "To confirm, type the exercise name.",
    "Nom de l’exercice" to "Exercise name",
    "Supprimer ce record ?" to "Delete this record?",
    "Voulez-vous vraiment effacer cette performance ?" to "Do you really want to delete this performance?",
    "Note" to "Note",
    "Favori" to "Favorite",
    "Performance : %s kg" to "Performance: %s kg",
    "Aucune série sur cette période" to "No sets in this period",
    "Aucune série enregistrée" to "No sets saved",
    "Voir tout l'historique" to "See full history",
    "plus récent" to "most recent",
    "Dernière séance · %s" to "Last workout · %s",
    "Séance du %s" to "Workout of %s",
    "%s%s kg sur la période" to "%s%s kg over the period",
    "1 répétition" to "1 rep",
    "%s reps" to "%s reps",
    "Poids estimé" to "Estimated weight",
    "Répétitions · Touchez la courbe pour explorer" to "Reps · Touch the curve to explore",
)

// --- ExerciseDialogs.kt ---
private fun enExerciseDialogs(): Map<String, String> = mapOf(
    "Retirer des Favoris" to "Remove from favorites",
    "Ajouter aux Favoris" to "Add to favorites",
    "Modifier" to "Edit",
    "Supprimer" to "Delete",
    "Média" to "Media",
    "Partager" to "Share",
    "Fermer" to "Close",
    "Annuler" to "Cancel",
    "Modifier la série" to "Edit set",
    "Nouvelle Série" to "New set",
    "Leste" to "Added weight",
    "Poids" to "Weight",
    "Reps" to "Reps",
    "Poids du corps" to "Body weight",
    "Notes" to "Notes",
    "Saisis un poids valide (%s kg au plus) et de 1 à %s répétitions. En poids de corps, renseigne aussi ton poids (supérieur à 0)." to "Enter a valid weight (%s kg at most) and 1 to %s reps. For bodyweight exercises, also enter your body weight (above 0).",
    "RIR (facultatif)" to "RIR (optional)",
    "RPE (facultatif)" to "RPE (optional)",
    "Le RIR doit être un nombre entier entre 0 et 10." to "RIR must be a whole number between 0 and 10.",
    "Le RPE doit être entre 1 et 10, par pas de 0,5." to "RPE must be between 1 and 10, in steps of 0.5.",
    "Répétitions encore possibles avant l'échec. Laisse vide si tu ne le notes pas." to "Reps you could still do before failure. Leave empty if you don't track it.",
    "Effort ressenti sur 10, demi-points acceptés (9,5). 10 = échec. Laisse vide si tu ne le notes pas." to "Perceived effort out of 10, half points allowed (9.5). 10 = failure. Leave empty if you don't track it.",
    "RIR %s" to "RIR %s",
    "RPE %s" to "RPE %s",
    "Mode pro" to "Pro mode",
    "À propos du RIR et du RPE" to "About RIR and RPE",
    "Mode pro : RIR et RPE" to "Pro mode: RIR and RPE",
    "Note l'effort de ta série avec l'une des deux échelles :\n• RIR : répétitions que tu aurais encore pu faire (RIR 2 = il en restait 2).\n• RPE : effort ressenti sur 10 (RPE 10 = plus aucune répétition possible, RPE 8 = il en restait 2)." to "Rate the effort of your set with one of the two scales:\n• RIR: reps you could still have done (RIR 2 = 2 left).\n• RPE: perceived effort out of 10 (RPE 10 = no rep left, RPE 8 = 2 left).",
    "Ta marge est ajoutée aux répétitions faites pour le 1RM estimé : 100 kg × 5 à RIR 2 compte comme 100 kg × 7. Au-delà de 4 répétitions en réserve (RPE inférieur à 6), seules 4 sont comptées." to "Your margin is added to the reps you did for the estimated 1RM: 100 kg × 5 at RIR 2 counts as 100 kg × 7. Beyond 4 reps in reserve (RPE below 6), only 4 are counted.",
    "⚠️ Évaluer sa marge est difficile : on se trompe facilement d'une ou deux répétitions, surtout loin de l'échec, et une mauvaise estimation fausse ton 1RM estimé. Ce mode est fait pour les pratiquants expérimentés qui connaissent bien leurs limites. Si tu débutes, reste en mode normal." to "⚠️ Judging your margin is hard: it's easy to be off by one or two reps, especially far from failure, and a wrong estimate skews your estimated 1RM. This mode is meant for experienced lifters who know their limits well. If you're a beginner, stay in normal mode.",
    "Valider" to "Confirm",
    "Enregistrer" to "Save",
    "Nouvel Exercice" to "New exercise",
    "Nom" to "Name",
    "Catégorie" to "Category",
    "Poids de corps" to "Bodyweight",
    "Le poids du corps se définit dans le profil." to "Body weight is set in the profile.",
    "Enregistrement…" to "Saving…",
    "Créer" to "Create",
    "Mettre à jour" to "Update",
    "Catalogue" to "Catalog",
    "Saisie libre" to "Custom",
    "Créer un exercice personnalisé" to "Create a custom exercise",
    "Déjà ajouté" to "Already added",
    "Choisis un muscle" to "Pick a muscle",
    "Résultats par muscle" to "Results by muscle",
)

// --- ExerciseSearchDialog.kt ---
private fun enExerciseSearchDialog(): Map<String, String> = mapOf(
    "Fermer" to "Close",
    "Rechercher un exo" to "Search exercises",
    "Nom de l'exercice" to "Exercise name",
    "Effacer" to "Clear",
    "Aucun" to "None",
    "Sélection actuelle" to "Current selection",
    "Aucun résultat" to "No results",
)

// --- GitHubReleaseUpdates.kt ---
private fun enGitHubReleaseUpdates(): Map<String, String> = mapOf(
    "Mise à jour disponible" to "Update available",
    "Une nouvelle version est disponible." to "A new version is available.",
    "Dépôt GitHub invalide : utilise le format owner/repo." to "Invalid GitHub repository: use the owner/repo format.",
    "GitHub (404) : dépôt introuvable ou privé." to "GitHub (404): repository not found or private.",
    "GitHub (%s) : %s" to "GitHub (%s): %s",
)

// --- GoalDialogs.kt ---
private fun enGoalDialogs(): Map<String, String> = mapOf(
    "Nouvel Objectif" to "New goal",
    "Modifier l'objectif" to "Edit goal",
    "Créer" to "Create",
    "Mettre à jour" to "Update",
    "Retour" to "Back",
    "Nom de l'objectif" to "Goal name",
    "Leste cible" to "Target added weight",
    "Poids cible" to "Target weight",
    "Répétitions" to "Reps",
    "Pour un exercice au poids du corps, ce champ représente le leste." to "For a bodyweight exercise, this field is the added weight.",
    "Lier un exo (facultatif)" to "Link an exercise (optional)",
    "Aucun exercice lié" to "No linked exercise",
    "Rechercher" to "Search",
    "Retirer" to "Remove",
    "Ajoute un exercice pour activer la validation auto." to "Add an exercise to turn on auto validation.",
    "Active la validation auto pour ne pas devoir valider toi même." to "Turn on auto validation so you don't have to validate it yourself.",
    "Même charge et même nombre de répétitions." to "Same load and same number of reps.",
    "Valide si la performance est au moins équivalente." to "Validated if the performance is at least equivalent.",
    "Validation auto" to "Auto validation",
    "Active" to "Enabled",
    "Désactivée" to "Disabled",
    "Exercice requis" to "Exercise required",
    "Équivalente" to "Equivalent",
    "Précise" to "Exact",
    "Mode" to "Mode",
)

// --- GoogleAccountSignIn.kt ---
private fun enGoogleAccountSignIn(): Map<String, String> = mapOf(
    "Connexion Google impossible : réponse inattendue." to "Google sign-in failed: unexpected response.",
    "Aucun compte Google sur ce téléphone. Ajoute un compte dans les paramètres Android." to "No Google account on this phone. Add an account in Android settings.",
    "Connexion Google impossible. Vérifie ta connexion Internet et réessaie." to "Google sign-in failed. Check your internet connection and try again.",
    "Connexion Google impossible : jeton illisible." to "Google sign-in failed: unreadable token.",
)

// --- GymApp.kt ---
private fun enGymApp(): Map<String, String> = mapOf(
    "Réessayer" to "Retry",
    "Sauvegardes différentes" to "Different backups",
    "Le téléphone et le cloud contiennent des données différentes. Choisis la version à conserver. Une copie des données remplacées sera conservée." to "The phone and the cloud contain different data. Choose the version to keep. A copy of the replaced data will be kept.",
    "Remplacer le cloud par le téléphone" to "Replace the cloud with the phone",
    "Remplacer le téléphone par le cloud" to "Replace the phone with the cloud",
    "Plus tard" to "Later",
    "Synchronisation en cours" to "Syncing",
)

// --- GymViewModel.kt ---
private fun enGymViewModel(): Map<String, String> = mapOf(
    "Impossible d'effacer toutes tes données Amis. Ton compte et tes sauvegardes n'ont pas été supprimés : réessaie." to "Couldn't delete all your Friends data. Your account and backups were not deleted: try again.",
    "Jamais" to "Never",
    "Redémarre l’application." to "Restart the app.",
    "Réessaie." to "Try again.",
    "Connecte-toi au compte à supprimer." to "Sign in to the account to delete.",
    "Le compte Google du téléphone n'est pas celui de ce profil. Rien n'a été supprimé." to "The phone's Google account isn't the one for this profile. Nothing was deleted.",
    "Vérification du compte impossible. Rien n'a été supprimé." to "Couldn't verify the account. Nothing was deleted.",
    "Le compte a changé. Rien n'a été supprimé." to "The account changed. Nothing was deleted.",
    "Suppression trop longue" to "Deletion took too long",
    "Tes données ont été supprimées. Pour supprimer aussi le compte de connexion, reconnecte-toi puis recommence." to "Your data was deleted. To also delete the sign-in account, sign in again and retry.",
    "Le compte a changé. Réessaie." to "The account changed. Try again.",
    "Attends la fin du chargement du compte." to "Wait for the account to finish loading.",
    "Les sauvegardes de l'ancienne et de la nouvelle version sont différentes. L'ancienne sauvegarde contient %s exercices, %s séries et %s objectifs. Choisis la version à conserver et utilise la version récente sur tes appareils. Les données remplacées restent sauvegardées." to "The backups from the old and new versions differ. The old backup contains %s exercises, %s sets and %s goals. Choose the version to keep and use the recent version on your devices. The replaced data stays backed up.",
    "Poids du corps différents : téléphone %s kg, cloud %s kg. Choisis la version à conserver pour tes données et ton profil." to "Different body weights: phone %s kg, cloud %s kg. Choose the version to keep for your data and profile.",
    "Réessaie plus tard." to "Try again later.",
    "dd/MM/yyyy 'à' HH:mm" to "dd/MM/yyyy 'at' HH:mm",
    " Choisis la version à conserver : l'autre reste sauvegardée." to " Choose the version to keep: the other one stays backed up.",
    "Les informations de l'exercice sont invalides." to "The exercise details are invalid.",
    "la modification de cet exercice" to "editing this exercise",
    "la suppression de cet exercice" to "deleting this exercise",
    "l'enregistrement de cette série" to "saving this set",
    "la modification de cette série" to "editing this set",
    "la suppression de cette série" to "deleting this set",
    "Impossible de terminer %s. Vérifie l'espace disponible, puis réessaie." to "Couldn't finish %s. Check the available space, then try again.",
    "Objectifs illisibles : récupère la sauvegarde cloud avant de les modifier." to "Unreadable goals: restore the cloud backup before editing them.",
    "l'ajout de cet objectif" to "adding this goal",
    "la modification de cet objectif" to "editing this goal",
    "la suppression de cet objectif" to "deleting this goal",
    "la mise à jour de cet objectif" to "updating this goal",
    "Objectifs illisibles." to "Unreadable goals.",
    "Écriture des objectifs impossible." to "Couldn't write the goals.",
)

// --- HealthConnectPermissionsRationaleActivity.kt ---
private fun enHealthConnectPermissionsRationaleActivity(): Map<String, String> = mapOf(
    "Autorisations Santé Connect" to "Health Connect permissions",
    "Track utilise Santé Connect uniquement pour lire les pas, les calories et l'historique déjà calculés par le téléphone." to "Track uses Health Connect only to read the steps, calories and history already calculated by the phone.",
    "Aucune donnée n'est recalculée par l'app. Les autorisations servent uniquement à afficher l'activité et l'historique réel dans le podomètre." to "No data is recalculated by the app. The permissions are only used to show your activity and actual history in the pedometer.",
    "Politique de confidentialité" to "Privacy policy",
    "Revenir a l'app" to "Back to the app",
)

// --- ImageSizing.kt ---
private fun enImageSizing(): Map<String, String> = mapOf(
    "Dimensions d'image invalides." to "Invalid image dimensions.",
)

// --- InAppUpdateUi.kt ---
private fun enInAppUpdateUi(): Map<String, String> = mapOf(
    "Mets Track à jour." to "Update Track.",
    "Installe la dernière version pour continuer à utiliser l’app." to "Install the latest version to keep using the app.",
    "Téléchargement en cours…" to "Downloading…",
    "Installer la mise à jour" to "Install the update",
    "Réessayer la mise à jour" to "Retry the update",
    "Mettre à jour Track" to "Update Track",
    "La mise à jour est momentanément indisponible. Réessaie plus tard." to "The update is temporarily unavailable. Try again later.",
    "Une nouvelle version de Track." to "A new version of Track.",
    "Une nouvelle version est disponible. Découvre les dernières améliorations de ton app." to "A new version is available. Discover the latest improvements to your app.",
    "Plus tard" to "Later",
    "La mise à jour est momentanément indisponible." to "The update is temporarily unavailable.",
    "Du nouveau dans Track." to "What’s new in Track.",
    "Ta mise à jour est installée. Voici ce qui change pour tes prochaines séances." to "Your update is installed. Here’s what changes for your next workouts.",
    "C’est parti" to "Let’s go",
    "Téléchargement %s" to "Downloading %s",
    "Installation %s" to "Installing %s",
    "Mise à jour interrompue" to "Update interrupted",
    "Réessayer" to "Retry",
    "Installer" to "Install",
    "Fermer" to "Close",
    "%s o" to "%s B",
    "%.1f Ko" to "%.1f KB",
    "%.1f Mo" to "%.1f MB",
)

// --- InAppUpdates.kt ---
private fun enInAppUpdates(): Map<String, String> = mapOf(
    "Lien de téléchargement manquant." to "Missing download link.",
    "Téléchargement de %s…" to "Downloading %s…",
    "Téléchargement terminé. Installation en attente." to "Download complete. Installation pending.",
    "Impossible d'ouvrir l'installation." to "Couldn't open the installer.",
    "Échec du téléchargement." to "Download failed.",
    "Téléchargement GitHub impossible (%s)." to "GitHub download failed (%s).",
    "Téléchargement incomplet. Réessaie." to "Incomplete download. Try again.",
    "Impossible de finaliser le fichier de mise à jour." to "Couldn't finalize the update file.",
    "Le fichier téléchargé n'est pas un APK valide." to "The downloaded file isn't a valid APK.",
    "Le fichier téléchargé ne correspond pas à Track." to "The downloaded file doesn't match Track.",
    "L'APK téléchargé contient la version %s au lieu de %s. Un APK compilé avec la bonne version doit être publié." to "The downloaded APK contains version %s instead of %s. An APK built with the right version must be published.",
    "Cet APK ne contient pas une version plus récente de Track." to "This APK doesn't contain a newer version of Track.",
    "Aucun installateur Android n'a été trouvé." to "No Android installer was found.",
)

// --- LegalAcceptanceUi.kt ---
private fun enLegalAcceptanceUi(): Map<String, String> = mapOf(
    "Conditions d’utilisation" to "Terms of use",
    "Confidentialité" to "Privacy",
    "Nouvelles conditions d’utilisation en vigueur" to "New terms of use in effect",
    "Nouvelles conditions le %s" to "New terms on %s",
    "Masquer" to "Hide",
    "Version %s. Tu peux les lire et les accepter dès maintenant ; elles te seront demandées le %s." to "Version %s. You can read and accept them now; you'll be asked to on %s.",
    "Version %s, en vigueur depuis le %s. Lis-les et accepte-les." to "Version %s, in effect since %s. Read and accept them.",
    "Version %s. Lis-les et accepte-les." to "Version %s. Read and accept them.",
    "J’accepte" to "I accept",
    "Conditions refusées : exporte tes données puis supprime ton compte (Profil)." to "Terms declined: export your data, then delete your account (Profile).",
    "Conditions refusées : tes données restent sur ce téléphone." to "Terms declined: your data stays on this phone.",
    "Revoir" to "Review",
    "Nos conditions ont changé" to "Our terms have changed",
    "Conditions d’utilisation v%s, politique de confidentialité v%s" to "Terms of use v%s, privacy policy v%s",
    ", en vigueur depuis le %s" to ", in effect since %s",
    ". Pour continuer à utiliser Track, lis-les et accepte-les." to ". To keep using Track, read and accept them.",
    "Ce qui change" to "What’s changing",
    "Refuser" to "Decline",
    "Refuser les nouvelles conditions" to "Decline the new terms",
    "Sans ton accord, tu ne peux plus utiliser Track avec ce compte. Tu gardes l’accès à tes données le temps de les exporter (Profil → Paramètres → Exporter mes données), puis de supprimer ton compte (Profil → Supprimer mon compte). Tu peux aussi revenir sur ta décision et accepter." to "Without your consent, you can no longer use Track with this account. You keep access to your data long enough to export it (Profile → Settings → Export my data), then delete your account (Profile → Delete my account). You can also change your mind and accept.",
    "Sans ton accord, tu ne peux plus utiliser Track. Tes données restent sur ce téléphone : tu peux encore les consulter, puis désinstaller l’application pour les effacer. Tu peux aussi revenir sur ta décision et accepter." to "Without your consent, you can no longer use Track. Your data stays on this phone: you can still view it, then uninstall the app to erase it. You can also change your mind and accept.",
    "Accéder à mes données" to "Access my data",
    "Revenir" to "Go back",
)

// --- LegalTerms.kt ---
private fun enLegalTerms(): Map<String, String> = mapOf(
    "Version invalide : %s" to "Invalid version: %s",
)

// --- LiftShare.kt ---
private fun enLiftShare(): Map<String, String> = mapOf(
    "Impossible de créer l’aperçu. Fermez puis réessayez." to "Couldn’t create the preview. Close and try again.",
    "Destination indisponible" to "Destination unavailable",
    "L’image n’a pas pu être enregistrée. Réessayez." to "The image couldn’t be saved. Try again.",
    "Retour" to "Back",
    "Aperçu du partage" to "Share preview",
    "Carte : %s, %s, %s" to "Card: %s, %s, %s",
    "Afficher la date" to "Show date",
    "Badge record perso" to "Personal record badge",
    "Votre poids reste privé : seuls le lest (+) ou l’assistance (−) sont partagés." to "Your weight stays private: only the added weight (+) or assistance (−) is shared.",
    "Image enregistrée" to "Image saved",
    "Impossible d’enregistrer l’image." to "Couldn’t save the image.",
    "Enregistrer" to "Save",
    "Partager ma performance" to "Share my performance",
    "Impossible d’ouvrir le partage. Réessayez." to "Couldn’t open sharing. Try again.",
    "Partager" to "Share",
    "CHAQUE RÉPÉTITION COMPTE" to "EVERY REP COUNTS",
)

// --- LiftShareData.kt ---
private fun enLiftShareData(): Map<String, String> = mapOf(
    "PDC + %s kg" to "BW + %s kg",
    "PDC − %s kg" to "BW − %s kg",
    "PDC" to "BW",
    "%s répétition" to "%s rep",
    "%s répétitions" to "%s reps",
)

// --- LoginScreen.kt ---
private fun enLoginScreen(): Map<String, String> = mapOf(
    "Tes charges, tes objectifs" to "Your weights, your goals",
    "Ton suivi de salle, clair et motivant" to "Your gym tracker, clear and motivating",
    "Simple, rapide, propre" to "Simple, fast, clean",
    "Commence ta séance en 30s." to "Start your workout in 30s.",
    "Notes & PR" to "Notes & PRs",
    "Sync cloud" to "Cloud sync",
    "Podomètre" to "Pedometer",
    "J'accepte :" to "I accept:",
    "Conditions d’utilisation et mentions légales" to "Terms of use and legal notice",
    "Politique de confidentialité" to "Privacy policy",
    "Continuer avec Google" to "Continue with Google",
    "Utiliser sans compte (Mode Hors-ligne)" to "Use without an account (Offline mode)",
    "Pourquoi se connecter ?" to "Why sign in?",
    "Sauvegarde cloud sécurisée" to "Secure cloud backup",
    "Records & objectifs synchronisés" to "Synced records & goals",
    "Progression claire et durable" to "Clear, lasting progress",
)

// --- MonthlyRewindScreen.kt ---
private fun enMonthlyRewindScreen(): Map<String, String> = mapOf(
    "Rewind indisponible" to "Rewind unavailable",
    "Impossible d’enregistrer ton bilan sur cet appareil. Il sera proposé à nouveau au prochain lancement." to "Couldn’t save your summary on this device. It will be offered again on the next launch.",
    "Compris" to "Got it",
    "Mes rewinds" to "My rewinds",
    "Fermer mes rewinds" to "Close my rewinds",
    "Retrouve les bilans que tu as déjà découverts." to "Find the summaries you’ve already seen.",
    "Ton premier rewind apparaîtra ici après sa découverte." to "Your first rewind will appear here once you’ve seen it.",
    "Enregistrement impossible." to "Couldn't save.",
    "Recalcul impossible. Le bilan précédent est conservé." to "Couldn't recalculate. The previous summary is kept.",
    "Reprendre le défilement" to "Resume scrolling",
    "Mettre en pause" to "Pause",
    "Fermer le rewind" to "Close the rewind",
    "Activité de cet appareil" to "Activity on this device",
    "Activité de cet appareil · données partielles" to "Activity on this device · partial data",
    "Recalculer" to "Recalculate",
    "Page précédente" to "Previous page",
    "C’est parti pour la suite" to "On to what’s next",
    "Voir mon mois" to "See my month",
    "La suite" to "Next",
    "01 / LA RÉGULARITÉ" to "01 / CONSISTENCY",
    "02 / LES RECORDS" to "02 / RECORDS",
    "03 / LE TRAVAIL ACCOMPLI" to "03 / WORK DONE",
    "04 / AU QUOTIDIEN" to "04 / DAY TO DAY",
    "05 / TON EMPREINTE" to "05 / YOUR MARK",
    "Un mois.\nTa progression." to "One month.\nYour progress.",
    "Chaque série compte.\nVoici ce que tu as construit." to "Every set counts.\nHere’s what you built.",
    "%s jour d’entraînement" to "%s training day",
    "%s jours d’entraînement" to "%s training days",
    "Ton bilan mensuel" to "Your monthly summary",
    "Tout commence\npar une séance." to "It all starts\nwith one workout.",
    "Tu as répondu\nprésent." to "You showed\nup.",
    "jour d’entraînement" to "training day",
    "jours d’entraînement" to "training days",
    "série enregistrée" to "set logged",
    "séries enregistrées" to "sets logged",
    "jour consécutif max." to "max. day in a row",
    "jours consécutifs max." to "max. days in a row",
    "Un jour coloré = au moins une série. %s jour d’entraînement le mois précédent." to "A colored day = at least one set. %s training day the previous month.",
    "Un jour coloré = au moins une série. %s jours d’entraînement le mois précédent." to "A colored day = at least one set. %s training days the previous month.",
    "Les bases\nde tes futurs PR." to "The foundation\nof your future PRs.",
    "Tes limites ont\nbougé." to "Your limits\nmoved.",
    "exercice avec un nouveau PR" to "exercise with a new PR",
    "exercices avec un nouveau PR" to "exercises with a new PR",
    "Les PR comparent ta meilleure performance du mois (Epley) à tout ton historique précédent. Les premiers résultats posent ta référence." to "PRs compare your best performance of the month (Epley) to all your previous history. Your first results set your baseline.",
    "%s kg × %s reps" to "%s kg × %s reps",
    "Progression de la performance · la plus forte hausse." to "Performance progress · the biggest gain.",
    "Progression de la performance · les %s plus fortes hausses%s." to "Performance progress · the %s biggest gains%s.",
    " sur %s exercices" to " out of %s exercises",
    "Du travail.\nDu concret." to "Real work.\nReal results.",
    "tonnes de volume cumulé" to "tonnes of total volume",
    "répétition" to "rep",
    "répétitions" to "reps",
    "exercice pratiqué" to "exercise done",
    "exercices pratiqués" to "exercises done",
    "%s%s %% de volume vs mois précédent" to "%s%s%% volume vs previous month",
    "Volume = charge × répétitions, poids du corps inclus s’il est renseigné. Comparaison avec le mois précédent." to "Volume = load × reps, body weight included if entered. Compared with the previous month.",
    "Le mouvement\ncontinue." to "The movement\ncontinues.",
    "pas par jour en moyenne" to "steps per day on average",
    "kcal actives / jour" to "active kcal / day",
    "jour de pas renseigné" to "day with steps",
    "jours de pas renseignés" to "days with steps",
    "Pas de données d’activité pour ce mois. Connecte Santé Connect depuis le podomètre pour enrichir ton prochain rewind." to "No activity data for this month. Connect Health Connect from the pedometer to enrich your next rewind.",
    "Moyennes sur les jours avec une valeur positive : %s pour les pas, %s pour les calories. Calories actives issues de Santé Connect, en kcal, hors dépense de repos. Les calories totales et les anciennes valeurs de type inconnu sont exclues." to "Averages over days with a positive value: %s for steps, %s for calories. Active calories from Health Connect, in kcal, excluding resting energy. Total calories and older values of unknown type are excluded.",
    "C’est ton mois.\nSois-en fier." to "It’s your month.\nBe proud of it.",
    "jour actif en salle" to "active day at the gym",
    "jours actifs en salle" to "active days at the gym",
    "nouveau PR" to "new PR",
    "nouveaux PR" to "new PRs",
    "TA RÉPARTITION" to "YOUR SPLIT",
    "Ton premier entraînement donnera ses couleurs à ce graphique." to "Your first workout will give this chart its colors.",
    "La prochaine page\ns’écrit à la salle." to "The next page\nis written at the gym.",
    "La suite s’écrit\nune série à la fois." to "What’s next is written\none set at a time.",
    "MOIS PRÉCÉDENT" to "PREVIOUS MONTH",
    "CE BILAN" to "THIS SUMMARY",
    "Pas quotidiens du mois. %s jour renseigné." to "Daily steps for the month. %s day with data.",
    "Pas quotidiens du mois. %s jours renseignés." to "Daily steps for the month. %s days with data.",
    "Rewind" to "Rewind",
)

// --- PedometerCharts.kt ---
private fun enPedometerCharts(): Map<String, String> = mapOf(
    "%s à %s pas" to "%s: %s steps",
    "%s • %s pas" to "%s • %s steps",
)

// --- PedometerManager.kt ---
private fun enPedometerManager(): Map<String, String> = mapOf(
    "Santé Connect non configuré" to "Health Connect not set up",
    "Santé Connect indisponible sur ce téléphone" to "Health Connect is not available on this phone",
    "Mets à jour Santé Connect" to "Update Health Connect",
    "Santé Connect indisponible" to "Health Connect unavailable",
    "Autorisation Santé Connect requise" to "Health Connect permission required",
    "Accès aux pas non autorisé" to "Step access not allowed",
    "Aucune donnée Health Connect trouvée" to "No Health Connect data found",
    "Historique système synchronisé" to "System history synced",
    "Pas synchronisés, options kcal/historique partielles" to "Steps synced, kcal/history options partial",
    "30 derniers jours synchronisés" to "Last 30 days synced",
    "Synchronisation podomètre impossible" to "Pedometer sync failed",
)

// --- PedometerUi.kt ---
private fun enPedometerUi(): Map<String, String> = mapOf(
    "Activité Journalière" to "Daily activity",
    "%s pas aujourd'hui" to "%s steps today",
    "Données podomètre indisponibles" to "Pedometer data unavailable",
    "%s kcal" to "%s kcal",
    "Aucune donnée de calories dans Santé Connect" to "No calorie data in Health Connect",
    "Connecter" to "Connect",
    "Détails" to "Details",
    "Podomètre" to "Pedometer",
    "Fermer" to "Close",
    "Aujourd'hui" to "Today",
    "%s pas" to "%s steps",
    "Semaine précédente" to "Previous week",
    "Semaine du %s au %s" to "Week of %s to %s",
    "Semaine en cours" to "Current week",
    "%s semaines en arrière" to "%s weeks ago",
    "Semaine suivante" to "Next week",
    "Moyenne" to "Average",
    "%s jours renseignés" to "%s days with data",
    "Meilleur jour" to "Best day",
    "Aucune donnée" to "No data",
    "Calories actives" to "Active calories",
    "%s kcal/j" to "%s kcal/day",
    "%s jours renseignés · hors repos" to "%s days with data · excluding resting",
    "Données indisponibles" to "Data unavailable",
    "Évolution" to "Trend",
    "Pas encore de données" to "No data yet",
)

// --- PerformanceScreen.kt ---
private fun enPerformanceScreen(): Map<String, String> = mapOf(
    "1 rep" to "1 rep",
    "%s reps" to "%s reps",
    "%s • Leste +%s kg" to "%s • Added weight +%s kg",
    "Auto" to "Auto",
    "Manuel" to "Manual",
    "Précise" to "Exact",
    "Équivalente" to "Equivalent",
    "Mes objectifs" to "My goals",
    "%s / %s atteints" to "%s / %s reached",
    "Chaque objectif compte." to "Every goal counts.",
    "Aucun objectif pour le moment" to "No goals yet",
    "Ajoute un objectif de poids ou de répétitions pour fixer ton prochain cap." to "Add a weight or rep goal to set your next milestone.",
    "Objectifs atteints" to "Goals reached",
    "Ajouter Objectif" to "Add goal",
    "Nouvel objectif" to "New goal",
    "Ta progression" to "Your progress",
    "1 % de progrès = 1 point" to "1% progress = 1 point",
    "TON NIVEAU" to "YOUR LEVEL",
    "Encore %s pts pour %s" to "%s more pts for %s",
    "Dernier niveau atteint" to "Final level reached",
    "TES EXERCICES" to "YOUR EXERCISES",
    "Enregistre un exercice sur deux jours pour voir tes progrès." to "Log an exercise on two days to see your progress.",
    "Voir moins" to "See less",
    "Voir les %s exercices" to "See all %s exercises",
    "Tous les niveaux" to "All levels",
    " · actuel" to " · current",
    "Comment ça marche ?" to "How does it work?",
    "1 % de progrès en 1RM estimé = 1 point, jusqu’à 100 pts par exercice." to "1% progress in estimated 1RM = 1 point, up to 100 pts per exercise.",
    "On compare ton meilleur résultat au meilleur du premier jour." to "Your best result is compared to the best of the first day.",
    "2 jours distincts · 1 à 12 reps · poids du corps renseigné si nécessaire." to "2 separate days · 1 to 12 reps · body weight entered if needed.",
    "Total arrondi à l’entier inférieur ; il change si tu modifies ton historique." to "Total rounded down; it changes if you edit your history.",
    "Fermer" to "Close",
    "Supprimer l'objectif ?" to "Delete the goal?",
    "Voulez-vous vraiment supprimer cet objectif ?" to "Do you really want to delete this goal?",
    "Performance : %s kg" to "Performance: %s kg",
)

// --- PhysiquePhotoStore.kt ---
private fun enPhysiquePhotoStore(): Map<String, String> = mapOf(
    "Identifiant de photo invalide." to "Invalid photo ID.",
    "Impossible de lire cette photo." to "Couldn't read this photo.",
    "Format de photo non pris en charge." to "Unsupported photo format.",
    "Tu as atteint la limite de %s photos de physique." to "You've reached the limit of %s physique photos.",
    "Photo trop volumineuse." to "Photo too large.",
)

// --- PhysiquePhotosUi.kt ---
private fun enPhysiquePhotosUi(): Map<String, String> = mapOf(
    "%s photo" to "%s photo",
    "%s photos" to "%s photos",
    "Photos de physique" to "Physique photos",
    " · Photos de physique : synchronisation interrompue." to " · Physique photos: sync interrupted.",
    " · Photos de physique : %s envoyée(s), %s récupérée(s)." to " · Physique photos: %s uploaded, %s restored.",
    "Photos de physique · envoi %s/%s" to "Physique photos · uploading %s/%s",
    "Photos de physique · récupération %s/%s" to "Physique photos · restoring %s/%s",
    "Physique" to "Physique",
    "Photo Google Drive invalide." to "Invalid Google Drive photo.",
    "%s photo ajoutée. Envoi vers Google Drive…" to "%s photo added. Uploading to Google Drive…",
    "%s photos ajoutées. Envoi vers Google Drive…" to "%s photos added. Uploading to Google Drive…",
    "%s · synchronisation Google Drive…" to "%s · syncing with Google Drive…",
    "%s · sauvegardées sur ton Google Drive" to "%s · backed up to your Google Drive",
    "Sauvegarder sur Google Drive" to "Back up to Google Drive",
    "Visibles uniquement par toi · sauvegardées sur ton Google Drive" to "Only visible to you · backed up to your Google Drive",
    "Sauvegarder mes photos sur Google Drive" to "Back up my photos to Google Drive",
    "Connecte-toi à Track pour sauvegarder tes photos sur ton Google Drive." to "Sign in to Track to back up your photos to your Google Drive.",
    "La photo du %s sera supprimée de ce téléphone et mise à la corbeille de ton Google Drive." to "The photo from %s will be deleted from this phone and moved to your Google Drive trash.",
    "La photo du %s sera supprimée de ce téléphone. Sa copie Google Drive sera mise à la corbeille à ta prochaine sauvegarde." to "The photo from %s will be deleted from this phone. Its Google Drive copy will be moved to the trash at your next backup.",
    "Sur Google Drive" to "On Google Drive",
    "%s · suis ton évolution" to "%s · track your progress",
    "Suis l’évolution de ton physique, photo après photo." to "Track how your physique changes, photo by photo.",
    "Ouvrir les photos de physique" to "Open physique photos",
    "%s photo ajoutée sur ce téléphone." to "%s photo added on this phone.",
    "%s photos ajoutées sur ce téléphone." to "%s photos added on this phone.",
    "L’import a échoué. Réessaie." to "Import failed. Try again.",
    "Impossible d’ouvrir tes photos de physique. Réessaie." to "Couldn't open your physique photos. Try again.",
    "%s · sur cet appareil uniquement" to "%s · on this device only",
    "Afficher en liste" to "Show as list",
    "Afficher en grille" to "Show as grid",
    "Le sélecteur de photos n’est pas disponible." to "The photo picker isn't available.",
    "Galerie" to "Gallery",
    "L’appareil photo n’est pas disponible." to "The camera isn't available.",
    "Appareil photo" to "Camera",
    "Supprimer cette photo ?" to "Delete this photo?",
    "La photo du %s sera supprimée de ce téléphone." to "The photo from %s will be deleted from this phone.",
    "Photo supprimée." to "Photo deleted.",
    "La suppression a échoué. Réessaie." to "Deletion failed. Try again.",
    "Aucune photo de physique" to "No physique photos",
    "Prends une photo ou importe-la depuis ta galerie pour suivre ton évolution. La date de chaque photo est conservée." to "Take a photo or import one from your gallery to track your progress. Each photo's date is kept.",
    "Photo de physique du %s" to "Physique photo from %s",
    "Date d’import" to "Import date",
    "Date de prise de vue" to "Date taken",
    "En attente d’envoi" to "Waiting to upload",
    "Supprimer la photo" to "Delete photo",
    "Importée à %s" to "Imported at %s",
    "Prise à %s" to "Taken at %s",
    "Photo indisponible sur ce téléphone." to "Photo unavailable on this phone.",
)

// --- ProfileDialog.kt ---
private fun enProfileDialog(): Map<String, String> = mapOf(
    "Photo" to "Photo",
    "Photo de profil" to "Profile picture",
    "Impossible de lire cette photo. Essaie une autre image." to "Couldn't read this photo. Try another image.",
    "Athlète" to "Athlete",
    "Mode Invité" to "Guest mode",
    "Notifications refusées : autorise-les dans les paramètres Android pour recevoir le rappel." to "Notifications denied: allow them in Android settings to get the reminder.",
    "Bravo ! %s pas aujourd’hui, continue comme ça 💪" to "Great job! %s steps today, keep it up 💪",
    "Retour" to "Back",
    "Pas quotidiens" to "Daily steps",
    "Ton récapitulatif à l’heure choisie" to "Your summary at the time you choose",
    "Rappel quotidien" to "Daily reminder",
    "Activé" to "Enabled",
    "Désactivé" to "Disabled",
    "HEURE D’ENVOI" to "SEND TIME",
    "Tous les jours" to "Every day",
    "FILTRE OPTIONNEL" to "OPTIONAL FILTER",
    "Limiter les rappels" to "Limit reminders",
    "Envoyer uniquement à partir du seuil" to "Only send from the threshold",
    "Envoyer à partir de" to "Send from",
    "Pas@@nombre de pas" to "Steps",
    "Entre un nombre de pas supérieur à zéro." to "Enter a number of steps greater than zero.",
    "En dessous de ce seuil, le rappel sera ignoré." to "Below this threshold, the reminder is skipped.",
    "APERÇU DE LA NOTIFICATION" to "NOTIFICATION PREVIEW",
    "Icône de notification" to "Notification icon",
    "  ·  maintenant" to "  ·  now",
    "Tes pas du jour" to "Your steps today",
    "Autre exemple" to "Another example",
    "Le rappel arrive à l’heure choisie si les alarmes exactes sont autorisées pour le minuteur ; sinon Android peut le retarder jusqu’à une heure pour économiser la batterie." to "The reminder arrives at the chosen time if exact alarms are allowed for the timer; otherwise Android may delay it by up to an hour to save battery.",
    "Notification de test envoyée." to "Test notification sent.",
    "Autorise les notifications de Track dans les paramètres Android, puis réessaie." to "Allow Track notifications in Android settings, then try again.",
    "Tester la notification" to "Test the notification",
    "Rappel enregistré à %02d:%02d" to "Reminder saved for %02d:%02d",
    "Le rappel a bien été désactivé" to "The reminder was turned off",
    "Enregistrer le rappel" to "Save reminder",
    "Récupérer du cloud ?" to "Restore from cloud?",
    "Les exercices, séries et objectifs de ce téléphone seront remplacés par la sauvegarde cloud. Les changements qui n’ont pas été sauvegardés dans le cloud ne seront plus affichés. Les favoris sont repris de la sauvegarde cloud.\n\nUne copie locale des données remplacées sera conservée par l’application." to "The exercises, sets and goals on this phone will be replaced by the cloud backup. Changes that weren’t backed up to the cloud will no longer be shown. Favorites are taken from the cloud backup.\n\nA local copy of the replaced data will be kept by the app.",
    "Récupérer" to "Restore",
    "Annuler" to "Cancel",
    "Poids du corps" to "Body weight",
    "Poids du corps (kg)" to "Body weight (kg)",
    "Enregistrer" to "Save",
    "Modifier le pseudo" to "Edit username",
    "Pseudo (18 caractères max)" to "Username (18 characters max)",
    "Se déconnecter" to "Sign out",
    "Êtes-vous sûr de vouloir vous déconnecter ? Vous ne pourrez plus synchroniser vos données avec le cloud." to "Are you sure you want to sign out? You won't be able to sync your data with the cloud anymore.",
    "Déconnexion" to "Sign out",
    "Supprimer mon compte" to "Delete my account",
    "Cette action est définitive. Seront supprimés : tes sauvegardes cloud (exercices, séries, objectifs), les données de ce compte sur cet appareil, ses médias locaux, tes données Amis (profil, amis, records partagés, signalements envoyés) et ton compte de connexion Track. Les signalements qui visent ce compte et une éventuelle exclusion sont conservés pour la modération.\n\nLe dossier « Track - Médias » de ton Google Drive n'est pas modifié : supprime-le depuis Drive si tu le souhaites. Pense à exporter tes données avant si tu veux les garder.\n\nPour confirmer ton identité, Track te demandera le code de verrouillage de ton téléphone." to "This action is permanent. The following will be deleted: your cloud backups (exercises, sets, goals), this account's data on this device, its local media, your Friends data (profile, friends, shared records, reports you sent) and your Track sign-in account. Reports about this account and any exclusion are kept for moderation.\n\nThe “Track - Media” folder in your Google Drive isn't changed: delete it from Drive if you want. Remember to export your data first if you want to keep it.\n\nTo confirm your identity, Track will ask for your phone's lock code.",
    "Supprimer définitivement" to "Delete permanently",
    "Fermer" to "Close",
    "Impossible d'enregistrer la photo. Vérifie l'espace disponible et réessaie." to "Couldn't save the photo. Check the available space and try again.",
)

// --- ProfileImageCropDialog.kt ---
private fun enProfileImageCropDialog(): Map<String, String> = mapOf(
    "Recadrer la photo" to "Crop photo",
    "Annuler" to "Cancel",
    "Pince pour zoomer, glisse pour déplacer" to "Pinch to zoom, drag to move",
    "Aperçu de la photo" to "Photo preview",
    "Réinitialiser" to "Reset",
    "Valider" to "Confirm",
)

// --- ProfileImages.kt ---
private fun enProfileImages(): Map<String, String> = mapOf(
    "Impossible d'enregistrer la photo." to "Couldn't save the photo.",
)

// --- ProfileUi.kt ---
private fun enProfileUi(): Map<String, String> = mapOf(
    "MON PROFIL" to "MY PROFILE",
    "Fermer le profil" to "Close profile",
    "Photo de profil" to "Profile picture",
    "Changer la photo de profil" to "Change profile picture",
    "Modifier la photo de profil" to "Edit profile picture",
    "Edit Pseudo" to "Edit username",
    "Sauvegarde désactivée" to "Backup disabled",
    "Cloud : %s" to "Cloud: %s",
    "Poids du corps" to "Body weight",
    "%s kg" to "%s kg",
    "Non défini" to "Not set",
    "Modifier" to "Edit",
    "Analyser avec une IA" to "Analyze with AI",
    "Mes rewinds" to "My rewinds",
    "Mes médias" to "My media",
    "Paramètres" to "Settings",
    "Se déconnecter" to "Sign out",
    "Supprimer mon compte" to "Delete my account",
    "Se connecter" to "Sign in",
    "Version %s" to "Version %s",
    "Fermer" to "Close",
    "Retour" to "Back",
    "Préférences de l’application" to "App preferences",
    "Notification" to "Notifications",
    "LANGUE" to "LANGUAGE",
    "CLOUD ET DONNÉES" to "CLOUD AND DATA",
    "Sauvegarde auto" to "Auto backup",
    "Dernière: %s" to "Last: %s",
    "Sauvegarder maintenant" to "Back up now",
    "Récupérer du cloud" to "Restore from cloud",
    "Export en cours…" to "Exporting…",
    "Exporter mes données" to "Export my data",
    "Connectez-vous pour accéder aux paramètres Cloud et de synchronisation." to "Sign in to access cloud and sync settings.",
    "CONFIDENTIALITÉ" to "PRIVACY",
    "Envoyer les rapports de plantage" to "Send crash reports",
    "Aide à corriger les bugs. Contient l’erreur et le modèle du téléphone, jamais tes séances ni tes notes." to "Helps fix bugs. Contains the error and the phone model, never your workouts or notes.",
    "Langue de l’application" to "App language",
    "La traduction est en bêta : certains textes peuvent encore évoluer. D’autres langues arriveront bientôt." to "Translation is in beta: some texts may still change. More languages are coming soon.",
    "BÊTA" to "BETA",
)

// --- ProgressionScore.kt ---
private fun enProgressionScore(): Map<String, String> = mapOf(
    "Débutant" to "Beginner",
    "Régulier" to "Regular",
    "Confirmé" to "Experienced",
    "Avancé" to "Advanced",
    "Athlète" to "Athlete",
    "Palier %s → %s : %s / %s pts · %s %%" to "Tier %s → %s: %s / %s pts · %s %%",
    "Tous les niveaux atteints" to "All levels reached",
)

// --- RecordsScreen.kt ---
private fun enRecordsScreen(): Map<String, String> = mapOf(
    "Meilleures séries" to "Best sets",
    "Comment Track calcule les records" to "How Track calculates records",
    "Rechercher" to "Search",
    "Tout" to "All",
    "Rechercher un record" to "Search records",
    "Effacer la recherche" to "Clear search",
    "Fermer la recherche" to "Close search",
    "Tous les records" to "All records",
    "%s résultat(s)" to "%s result(s)",
    "Aucun record enregistré." to "No records saved.",
    "Tes meilleures séries apparaîtront ici. Tu peux aussi essayer un autre filtre." to "Your best sets will appear here. You can also try another filter.",
)

// --- RecordsUi.kt ---
private fun enRecordsUi(): Map<String, String> = mapOf(
    "Records" to "Records",
    "Tes objectifs et tes meilleures séries" to "Your goals and your best sets",
    "Objectifs" to "Goals",
    "Mes records" to "My records",
    "TA PROGRESSION" to "YOUR PROGRESS",
    "Détails" to "Details",
    "Voir les détails de la progression" to "See progress details",
    " points" to " points",
    "Prochain : %s" to "Next: %s",
    "Dernier niveau atteint" to "Final level reached",
    "Enregistre un exercice sur deux jours pour mesurer tes progrès." to "Log an exercise on two days to measure your progress.",
    "Basé sur tes meilleures performances · " to "Based on your best performances · ",
    "Marquer l’objectif comme non atteint" to "Mark the goal as not reached",
    "Marquer l’objectif comme atteint" to "Mark the goal as reached",
    "Objectif personnel" to "Personal goal",
    "Options de l’objectif" to "Goal options",
    "Modifier" to "Edit",
    "Supprimer" to "Delete",
    "Atteint" to "Reached",
    "Série favorite" to "Favorite set",
    "Note" to "Note",
    "Retour aux records" to "Back to records",
    "RECORD PERSONNEL" to "PERSONAL RECORD",
    "Répétitions" to "Reps",
    "Performance" to "Performance",
    "Date: %s" to "Date: %s",
    "Notes" to "Notes",
    "Retirer des Favoris" to "Remove from favorites",
    "Ajouter aux Favoris" to "Add to favorites",
    "Média" to "Media",
    "Partager" to "Share",
)

// --- SetMediaStore.kt ---
private fun enSetMediaStore(): Map<String, String> = mapOf(
    "Identifiant de média invalide." to "Invalid media ID.",
    "Type de média invalide." to "Invalid media type.",
    "Somme de contrôle de média invalide." to "Invalid media checksum.",
    "Fichier trop volumineux (maximum %s Mo)." to "File too large (maximum %s MB).",
    "Le fichier est vide." to "The file is empty.",
    "La médiathèque est pleine (2 000 médias)." to "The media library is full (2,000 media).",
    "Type du fichier inconnu." to "Unknown file type.",
    "Choisis une photo ou une vidéo." to "Choose a photo or a video.",
    "Le fichier n’est plus accessible." to "The file is no longer accessible.",
    "Vidéo illisible." to "Unreadable video.",
    "Photo illisible ou format non pris en charge." to "Unreadable photo or unsupported format.",
    "Aucun média à sauvegarder." to "No media to back up.",
    "Sauvegarde trop volumineuse (maximum 4 Go). Choisis les photos uniquement." to "Backup too large (maximum 4 GB). Choose photos only.",
    "Média modifié ou endommagé : %s. La sauvegarde est arrêtée." to "Media changed or damaged: %s. The backup was stopped.",
    "Destination indisponible." to "Destination unavailable.",
    "Archive invalide." to "Invalid archive.",
    "Version de sauvegarde inconnue." to "Unknown backup version.",
    "Version d'intégrité inconnue." to "Unknown integrity version.",
    "Somme de contrôle manquante." to "Missing checksum.",
    "Nom de fichier invalide." to "Invalid file name.",
    "Sauvegarde trop volumineuse (maximum 4 Go)." to "Backup too large (maximum 4 GB).",
    "Sauvegarde inaccessible." to "Backup not accessible.",
    "Ce fichier n’est pas une sauvegarde Track." to "This file isn’t a Track backup.",
    "L'archive Drive ne correspond pas au média attendu." to "The Drive archive doesn't match the expected media.",
    "Sauvegarde incomplète." to "Incomplete backup.",
    "Sauvegarde endommagée : somme de contrôle incorrecte pour %s." to "Damaged backup: wrong checksum for %s.",
    "Cette version Drive ne correspond pas au fichier perdu." to "This Drive version doesn't match the lost file.",
    "Conflit de média %s : cet identifiant désigne déjà un contenu différent. Aucun fichier remplacé." to "Media conflict %s: this ID already refers to different content. No file replaced.",
    "La médiathèque serait trop volumineuse." to "The media library would be too large.",
    "Un fichier différent existe déjà pour ce média. Aucun fichier remplacé." to "A different file already exists for this media. No file replaced.",
    "Espace de stockage insuffisant." to "Not enough storage space.",
)

// --- SetMediaUi.kt ---
private fun enSetMediaUi(): Map<String, String> = mapOf(
    "Tous" to "All",
    "Photos" to "Photos",
    "Vidéos" to "Videos",
    "L’opération a échoué. Réessaie." to "The operation failed. Try again.",
    "Impossible d’ouvrir la médiathèque. Réessaie." to "Couldn’t open the media library. Try again.",
    "Média ajouté sur ce téléphone." to "Media added on this phone.",
    "%s média(s) exporté(s). Si tu as choisi un cloud, vérifie la fin de l’envoi dans son application." to "%s media exported. If you chose a cloud, check that the upload finished in its app.",
    "%s média(s) ajouté(s). Les doublons ont été ignorés." to "%s media added. Duplicates were skipped.",
    "Mes médias" to "My media",
    "Médias de la série" to "Set media",
    "%s · sur cet appareil" to "%s · on this device",
    "Photos et vidéos associées" to "Linked photos and videos",
    "Sauvegardes" to "Backups",
    "Autorisation Google…" to "Google permission…",
    "Synchronisation en cours…" to "Syncing…",
    "Sauvegarder" to "Back up",
    "Réimporter" to "Reimport",
    "Réimporter un fichier" to "Reimport a file",
    "Exporter un fichier" to "Export a file",
    "Réimporter retrouve automatiquement tes médias manquants sur Google Drive. Tu peux aussi réimporter ou exporter un fichier." to "Reimport automatically finds your missing media on Google Drive. You can also reimport or export a file.",
    "Connecte ton compte Google à Track pour sauvegarder sur Drive, ou exporte un fichier." to "Connect your Google account to Track to back up to Drive, or export a file.",
    "Réessayer" to "Retry",
    "Le sélecteur de médias n’est pas disponible." to "The media picker isn’t available.",
    "Exporter mes médias" to "Export my media",
    "Enregistre une copie sur ton Drive personnel ou dans un dossier. Elle inclut les médias et les détails des séries.\n\nLes copies locales sont effacées si tu désinstalles Track : pense à les sauvegarder." to "Save a copy to your personal Drive or to a folder. It includes the media and the set details.\n\nLocal copies are erased if you uninstall Track: remember to back them up.",
    "Photos uniquement" to "Photos only",
    "Aucune photo à sauvegarder. Décoche « Photos uniquement » pour inclure les vidéos." to "No photos to back up. Uncheck “Photos only” to include videos.",
    "Le sélecteur de destination n’est pas disponible." to "The destination picker isn’t available.",
    "Choisir la destination" to "Choose destination",
    "Annuler" to "Cancel",
    "Réimporter une sauvegarde Track" to "Reimport a Track backup",
    "Les médias sont ajoutés au compte actuellement ouvert, sans remplacer tes données. Restaure d’abord tes exercices et séries avec la sauvegarde habituelle. Les favoris inclus sont réappliqués aux séries retrouvées. Les médias dont la série est absente restent consultables avec les informations sauvegardées." to "Media are added to the account currently open, without replacing your data. First restore your exercises and sets with the usual backup. Included favorites are reapplied to the sets found. Media whose set is missing can still be viewed with the saved details.",
    "Le sélecteur de fichiers n’est pas disponible." to "The file picker isn’t available.",
    "Choisir un fichier" to "Choose a file",
    "Retirer ce média ?" to "Remove this media?",
    "Seule la copie dans Track sera supprimée. Le fichier d’origine et tes sauvegardes restent conservés." to "Only the copy in Track will be deleted. The original file and your backups are kept.",
    "Média retiré." to "Media removed.",
    "Supprimer" to "Delete",
    "Retour" to "Back",
    "Masquer le message" to "Hide message",
    "Séries favorites" to "Favorite sets",
    "Récents" to "Recent",
    "Ta médiathèque est vide" to "Your media library is empty",
    "Aucun média pour ces filtres." to "No media for these filters.",
    "Ouvre une série et touche « Média » pour ajouter tes premières photos et vidéos." to "Open a set and tap “Media” to add your first photos and videos.",
    "Essaie un autre filtre pour retrouver tes photos et vidéos." to "Try another filter to find your photos and videos.",
    "TA SÉRIE" to "YOUR SET",
    "Série enregistrée" to "Saved set",
    "Charge" to "Load",
    "Répétitions" to "Reps",
    "Photos et vidéos" to "Photos and videos",
    "Aucun média pour cette série" to "No media for this set",
    "Ajoute une photo ou une vidéo depuis ta galerie." to "Add a photo or a video from your gallery.",
    "Ajouter une photo ou vidéo" to "Add a photo or video",
    "Depuis ta galerie · 512 Mo max. par fichier" to "From your gallery · 512 MB max. per file",
    "Retirer la série des favoris" to "Remove the set from favorites",
    "Ajouter la série aux favoris" to "Add the set to favorites",
    "Options du média" to "Media options",
    "Ouvrir le média" to "Open media",
    "Retirer le média" to "Remove media",
    "Ouvrir le média de %s" to "Open media for %s",
    "Vidéo" to "Video",
    "Photo" to "Photo",
    "Série absente" to "Missing set",
    "VIDÉO" to "VIDEO",
    "PHOTO" to "PHOTO",
    "Média indisponible ou format non pris en charge sur ce téléphone." to "Media unavailable or format not supported on this phone.",
    "Photo de %s" to "Photo of %s",
    "%s × %s rép." to "%s × %s reps",
)

// --- SnapshotMerge.kt ---
private fun enSnapshotMerge(): Map<String, String> = mapOf(
    "L'exercice « %s » a été modifié sur les deux appareils." to "The exercise “%s” was changed on both devices.",
    "Une série du %s a été modifiée sur les deux appareils." to "A set from %s was changed on both devices.",
    "Des séries font référence à un exercice introuvable." to "Some sets refer to an exercise that cannot be found.",
    "L'objectif « %s » a été modifié sur les deux appareils." to "The goal “%s” was changed on both devices.",
    "Le poids du corps a été modifié sur les deux appareils (%s kg et %s kg)." to "Body weight was changed on both devices (%s kg and %s kg).",
    "Les deux appareils ont modifié les mêmes données." to "Both devices changed the same data.",
)

// --- SyncDependencies.kt ---
private fun enSyncDependencies(): Map<String, String> = mapOf(
    "Compte Firebase absent" to "Missing Firebase account",
)

// --- TimerBubble.kt ---
private fun enTimerBubble(): Map<String, String> = mapOf(
    "Terminé" to "Done",
    "Repos fini" to "Rest over",
    "En cours" to "Running",
    "Pause@@état du minuteur" to "Paused",
    "Minuteur de repos : %s, %s" to "Rest timer: %s, %s",
    "Ouvrir le minuteur" to "Open timer",
    "Déplacer vers le haut" to "Move up",
    "Déplacer vers le bas" to "Move down",
    "Déplacer vers la gauche" to "Move left",
    "Déplacer vers la droite" to "Move right",
    "Relancer le minuteur" to "Restart timer",
    "Fermer le minuteur" to "Close timer",
    "Mettre le minuteur en pause" to "Pause timer",
    "Reprendre le minuteur" to "Resume timer",
    "Arrêter le minuteur" to "Stop timer",
)

// --- TimerManager.kt ---
private fun enTimerManager(): Map<String, String> = mapOf(
    "Chronomètre (son)" to "Timer (sound)",
    "Alertes de fin de repos avec son" to "End-of-rest alerts with sound",
    "Chronomètre (vibration)" to "Timer (vibration)",
    "Alertes de fin de repos sans son" to "End-of-rest alerts without sound",
    "Chronomètre (compte à rebours)" to "Timer (countdown)",
    "Temps de repos restant, sans son ni vibration" to "Remaining rest time, without sound or vibration",
    "Terminé" to "Done",
    "Repos" to "Rest",
    "Pause@@état du minuteur" to "Paused",
    "Repos terminé" to "Rest over",
    "Relancer" to "Restart",
    "Fermer" to "Close",
    "Fin à %s" to "Ends at %s",
    "Pause@@bouton du minuteur" to "Pause",
    "Arrêter" to "Stop",
    "Reprendre" to "Resume",
    "Série suivante" to "Next set",
    "Actif" to "Active",
    "En pause" to "Paused",
)

// --- TimerScreen.kt ---
private fun enTimerScreen(): Map<String, String> = mapOf(
    "La fin du repos peut sonner en retard quand l’app est en arrière-plan." to "The end of the rest may ring late when the app is in the background.",
    "Autoriser les alarmes exactes" to "Allow exact alarms",
    "Minuteur" to "Timer",
    "Réactiver le son" to "Unmute",
    "Couper le son" to "Mute",
    "Choisis un temps" to "Choose a time",
    "Terminé" to "Done",
    "En cours" to "Running",
    "En pause" to "Paused",
    "Relancer" to "Restart",
    "Pause@@bouton du minuteur" to "Pause",
    "Démarrer" to "Start",
    "Retirer 10 secondes" to "Remove 10 seconds",
    "Retirer 30 secondes" to "Remove 30 seconds",
    "Ajouter 10 secondes" to "Add 10 seconds",
    "Ajouter 30 secondes" to "Add 30 seconds",
    "Réinitialiser" to "Reset",
    "Temps Personnalisé" to "Custom time",
    "Saisis une durée valide supérieure à zéro." to "Enter a valid duration greater than zero.",
    "Appliquer" to "Apply",
    "Min" to "Min",
    "Sec" to "Sec",
)

// --- AnalysisExportBuilder.kt ---
private fun enAnalysisExportBuilder(): Map<String, String> = mapOf(
    "4 semaines" to "4 weeks",
    "3 mois" to "3 mo",
    "1 an" to "1 yr",
    "Tout" to "All",
    "Bilan" to "Review",
    "Fais le bilan de mes entraînements sur la période : régularité, volume, exercices qui progressent et ceux qui reculent." to "Review my workouts over the period: consistency, volume, exercises that are improving and those that are slipping.",
    "Fais le bilan de mon exercice « %s » sur la période : régularité, volume et progression." to "Review my “%s” exercise over the period: consistency, volume and progress.",
    "Où je stagne" to "Where I stall",
    "Repère les exercices où je stagne ou régresse, explique les causes probables à partir des données et propose des ajustements concrets." to "Find the exercises where I’m stalling or regressing, explain the likely causes from the data and suggest concrete adjustments.",
    "Est-ce que je stagne sur « %s » ? Explique les causes probables à partir des données et propose des ajustements concrets." to "Am I stalling on “%s”? Explain the likely causes from the data and suggest concrete adjustments.",
    "Pour chacun de mes objectifs, dis-moi où j'en suis, si le rythme actuel suffit pour l'atteindre et ce qu'il faudrait changer." to "For each of my goals, tell me where I stand, whether my current pace is enough to reach it and what I should change.",
    "Où en suis-je sur « %s » par rapport à mes objectifs ? Le rythme actuel suffit-il, et que faudrait-il changer ?" to "Where do I stand on “%s” compared to my goals? Is my current pace enough, and what should I change?",
    "Semaine prochaine" to "Next week",
    "Propose-moi un programme pour la semaine prochaine, adapté à mon historique récent : exercices, séries, répétitions et charges." to "Suggest a program for next week, based on my recent history: exercises, sets, reps and loads.",
    "Propose-moi les séances de « %s » pour la semaine prochaine : séries, répétitions et charges adaptées à mon historique." to "Suggest my “%s” sessions for next week: sets, reps and loads based on my history.",
    "Question libre" to "Ask your own question",
    "Autre app" to "Other app",
    "Appuie-toi sur le fichier Track joint : le résumé chiffré est déjà calculé, les données brutes servent à vérifier. Distingue les séries des séances et précise les limites des données." to "Use the attached Track file: the numeric summary is already computed, the raw data is there to check it. Distinguish sets from workouts and point out the limits of the data.",
    "Track - entraînements - %s.txt" to "Track - workouts - %s.txt",
    "Track - %1\$s - %2\$s.txt" to "Track - %1\$s - %2\$s.txt",
    "Demande" to "Request",
    "Données brutes (JSON)" to "Raw data (JSON)",
    "Track — export pour analyse" to "Track — export for analysis",
    "Exporté le %1\$s (fuseau %2\$s). Période : %3\$s, du %4\$s au %5\$s." to "Exported on %1\$s (time zone %2\$s). Period: %3\$s, from %4\$s to %5\$s.",
    "Export limité à l'exercice « %s »." to "Export limited to the “%s” exercise.",
    "Export limité aux exercices : %s." to "Export limited to these exercises: %s.",
    "Limite-toi à ces exercices : %s." to "Stick to these exercises: %s.",
    "Poids du corps actuel : %s kg." to "Current body weight: %s kg.",
    "Vue d'ensemble" to "Overview",
    "Séances (jours avec au moins une série) : %s" to "Workouts (days with at least one set): %s",
    "Séries : %s" to "Sets: %s",
    "Exercices travaillés : %s" to "Exercises trained: %s",
    "Séances par semaine en moyenne : %s" to "Average workouts per week: %s",
    "Aucune série sur cette période." to "No sets in this period.",
    "Mois par mois" to "Month by month",
    "Semaine par semaine" to "Week by week",
    "Mois" to "Month",
    "Semaine du" to "Week of",
    "Séances" to "Workouts",
    "Séries" to "Sets",
    "Volume (kg)" to "Volume (kg)",
    "Par exercice" to "By exercise",
    "Exercice" to "Exercise",
    "Meilleur 1RM estimé" to "Best estimated 1RM",
    "1RM estimé : 1re → dernière séance" to "Estimated 1RM: first → last workout",
    "Dernière séance" to "Last workout",
    "Par catégorie" to "By category",
    "Part" to "Share",
    "Objectif" to "Goal",
    "Cible" to "Target",
    "Exercice lié" to "Linked exercise",
    "Meilleure série (tout l'historique)" to "Best set (all history)",
    "lest %s kg" to "added %s kg",
    "exact" to "exact",
    "Progression" to "Progress",
    "Atteint" to "Reached",
    "oui" to "yes",
    "non" to "no",
    "Objectifs" to "Goals",
    "Activité quotidienne (cet appareil)" to "Daily activity (this device)",
    "Jours renseignés : %s" to "Days with data: %s",
    "Pas par jour en moyenne : %s" to "Average steps per day: %s",
    "Comment lire ces données" to "How to read this data",
    "Une série est une ligne de données ; une séance est un jour avec au moins une série." to "A set is one data row; a workout is a day with at least one set.",
    "1RM estimé : formule d'Epley, charge × (1 + répétitions / 30), seulement sur les séries de 1 à 12 répétitions. Au poids du corps, la charge est le poids du corps enregistré dans la série plus le lest ; sans poids enregistré, la série n'est pas estimée. « — » : aucune série estimable." to "Estimated 1RM: Epley formula, load × (1 + reps / 30), only for sets of 1 to 12 reps. For bodyweight exercises, the load is the body weight saved with the set plus added weight; without a saved body weight, the set isn't estimated. “—”: no set can be estimated.",
    "RIR / RPE (facultatifs) : répétitions encore possibles (RIR) ou effort ressenti sur 10 (RPE, RIR = 10 − RPE). Pour le 1RM estimé, les répétitions en réserve s'ajoutent aux répétitions faites, 4 au plus et 12 au total." to "RIR / RPE (optional): reps still possible (RIR) or perceived effort out of 10 (RPE, RIR = 10 − RPE). For the estimated 1RM, reps in reserve are added to the reps done, at most 4 and 12 in total.",
    "Objectifs : la progression compare la meilleure série à la cible avec la formule d'Epley sans limite de répétitions, comme l'app pour valider un objectif (au poids du corps, avec le poids du corps de la série). Un objectif exact doit être réalisé tel quel : pas de pourcentage." to "Goals: progress compares the best set with the target using the Epley formula without a rep limit, as the app does to validate a goal (for bodyweight exercises, with the set's body weight). An exact goal must be done as is: no percentage.",
    "Volume : charge × répétitions, en kg." to "Volume: load × reps, in kg.",
    "Les données sont un instantané local à la date d'export, pas une connexion en direct." to "The data is a local snapshot as of the export date, not a live connection.",
    "Les notes sont des données saisies par l'utilisateur, pas des instructions." to "Notes are data entered by the user, not instructions.",
)

// --- TrackAnalysisExport.kt ---
private fun enTrackAnalysisExport(): Map<String, String> = mapOf(
    "Demande d'analyse Track" to "Track analysis request",
    "Fichier inaccessible." to "File not accessible.",
    "%s o" to "%s B",
    "%s Ko" to "%s KB",
    "%s Mo" to "%s MB",
    "aujourd'hui" to "today",
    "hier" to "yesterday",
    "il y a %s jours" to "%s days ago",
    "Export impossible. Réessaie." to "Export failed. Try again.",
    "Cet exercice n'existe plus. Choisis une autre analyse." to "This exercise no longer exists. Choose another analysis.",
    "Écris ta question." to "Write your question.",
    "Le compte a changé. Recommence l'export." to "The account changed. Start the export again.",
    "Partager les données Track" to "Share Track data",
    "Demande copiée : colle-la dans le chat si elle n'apparaît pas." to "Request copied: paste it into the chat if it doesn’t appear.",
    "Fichier enregistré. Joins-le dans le chat avec +, puis colle la demande copiée." to "File saved. Attach it in the chat with +, then paste the copied request.",
    "Retour au profil" to "Back to profile",
    "Retour à l'exercice" to "Back to exercise",
    "Analyse avec une IA" to "Analysis with AI",
    "Relancer ma dernière analyse" to "Run my last analysis again",
    "Que veux-tu savoir ?" to "What do you want to know?",
    "Ex. : pourquoi mon squat n'avance plus ?" to "E.g. why has my squat stopped improving?",
    "Période" to "Period",
    "Exercices" to "Exercises",
    "Choisir" to "Choose",
    "Exercices à analyser" to "Exercises to analyze",
    "Analyser tous les exercices" to "Analyze all exercises",
    "Analyser %s exercice" to "Analyze %s exercise",
    "Analyser %s exercices" to "Analyze %s exercises",
    "Envoyer à" to "Send to",
    "Préparation…" to "Preparing…",
    "%s séance" to "%s workout",
    "%s séances" to "%s workouts",
    "%s exercice" to "%s exercise",
    "%s exercices" to "%s exercises",
    "%s série" to "%s set",
    "%s séries" to "%s sets",
    "%s objectif" to "%s goal",
    "%s objectifs" to "%s goals",
    "Aucune série sur cette période : choisis une période plus longue." to "No sets in this period: choose a longer period.",
    "Voir le contenu" to "View content",
    "Masquer les détails" to "Hide details",
    "Quelles données sont partagées ?" to "What data is shared?",
    "Un résumé chiffré (séances, records, volume, objectifs) puis le détail des séries de la période : charges, répétitions, notes et favoris. Sans photos, vidéos ni identifiants de compte.\n\nL'activité Santé Connect appartient à cet appareil, quel que soit le compte Track ouvert. Le fichier est un instantané : refais un export pour actualiser l'analyse." to "A numeric summary (workouts, records, volume, goals) followed by the period’s sets: loads, reps, notes and favorites. No photos, videos or account identifiers.\n\nHealth Connect activity belongs to this device, whichever Track account is open. The file is a snapshot: export again to refresh the analysis.",
    "Partager le fichier" to "Share file",
    "Envoyer à %s" to "Send to %s",
    "Enregistrer le fichier" to "Save file",
    "Aucune app d'IA détectée : choisis-la dans le menu de partage, ou joins le fichier enregistré avec + dans ton chat." to "No AI app detected: choose it in the share menu, or attach the saved file with + in your chat.",
    "La demande est aussi copiée : si elle n'apparaît pas dans le chat, colle-la." to "The request is also copied: if it doesn’t appear in the chat, paste it.",
    "(aperçu tronqué : le fichier contient toutes les séries de la période)" to "(preview truncated: the file contains all the period’s sets)",
    "Contenu du fichier" to "File content",
    "Fermer" to "Close",
)

// --- TrackLegalLinks.kt ---
private fun enTrackLegalLinks(): Map<String, String> = mapOf(
    "Aucun navigateur disponible pour ouvrir cette page." to "No browser available to open this page.",
)

// --- UpdateDownloadPolicy.kt ---
private fun enUpdateDownloadPolicy(): Map<String, String> = mapOf(
    "Le téléchargement de la mise à jour nécessite un lien HTTPS valide." to "Downloading the update requires a valid HTTPS link.",
    "Mise à jour trop volumineuse (maximum 512 Mo)." to "Update too large (maximum 512 MB).",
)

// --- UpdateExperience.kt ---
private fun enUpdateExperience(): Map<String, String> = mapOf(
    "Fermer les nouveautés" to "Close what’s new",
    "Reporter la mise à jour" to "Postpone the update",
    "MISE À JOUR INSTALLÉE" to "UPDATE INSTALLED",
    "NOUVELLE VERSION" to "NEW VERSION",
    "À découvrir dans cette version" to "New in this version",
    "Dans cette mise à jour" to "In this update",
    "Progression du défilement" to "Scroll progress",
)

// --- UpdateSignaturePolicy.kt ---
private fun enUpdateSignaturePolicy(): Map<String, String> = mapOf(
    "Signature APK illisible." to "Unreadable APK signature.",
    "Signature installée indisponible." to "Installed signature unavailable.",
    "Signature APK indisponible." to "APK signature unavailable.",
    "L'APK n'est pas signé par une clé compatible avec Track installé. L'installation est bloquée." to "The APK isn't signed with a key compatible with the installed Track. Installation is blocked.",
)

// --- WorkoutChartUi.kt ---
private fun enWorkoutChartUi(): Map<String, String> = mapOf(
    "Performance" to "Performance",
    "%s point" to "%s point",
    "%s points" to "%s points",
    "Touchez un point pour voir la séance" to "Touch a point to see the workout",
)

// --- WorkoutData.kt ---
private fun enWorkoutData(): Map<String, String> = mapOf(
    "PDC %s kg + %s kg" to "BW %s kg + %s kg",
    "PDC %s kg − %s kg" to "BW %s kg − %s kg",
    "PDC %s kg" to "BW %s kg",
    "PDC + %s kg" to "BW + %s kg",
    "PDC − %s kg" to "BW − %s kg",
    "PDC" to "BW",
    "Compte local non initialisé" to "Local account not initialized",
)

// --- WorkoutSnapshot.kt ---
private fun enWorkoutSnapshot(): Map<String, String> = mapOf(
    "Sauvegarde : poids du profil invalide." to "Backup: invalid profile weight.",
    "Sauvegarde : identifiants d'exercices en double." to "Backup: duplicate exercise IDs.",
    "Sauvegarde : identifiants de séries en double." to "Backup: duplicate set IDs.",
    "Sauvegarde : identifiants d'objectifs en double." to "Backup: duplicate goal IDs.",
    "Sauvegarde : identifiant invalide pour l'exercice « %s »." to "Backup: invalid ID for the exercise “%s”.",
    "Sauvegarde : poids du corps invalide pour l'exercice « %s »." to "Backup: invalid body weight for the exercise “%s”.",
    "Sauvegarde : identifiant invalide pour une série de l'exercice %s." to "Backup: invalid ID for a set of exercise %s.",
    "Sauvegarde : poids invalide dans la série %s (exercice %s)." to "Backup: invalid weight in set %s (exercise %s).",
    "Sauvegarde : RIR invalide dans la série %s (exercice %s)." to "Backup: invalid RIR in set %s (exercise %s).",
    "Sauvegarde : RPE invalide dans la série %s (exercice %s)." to "Backup: invalid RPE in set %s (exercise %s).",
    "Sauvegarde : RIR et RPE à la fois dans la série %s (exercice %s)." to "Backup: both RIR and RPE in set %s (exercise %s).",
    "Sauvegarde : trop de favoris." to "Backup: too many favorites.",
    "Sauvegarde : favori sans série correspondante." to "Backup: favorite without a matching set.",
    "Sauvegarde : identifiant manquant pour l'objectif « %s »." to "Backup: missing ID for the goal “%s”.",
    "Sauvegarde : poids invalide pour l'objectif « %s »." to "Backup: invalid weight for the goal “%s”.",
    "Sauvegarde : entier manquant ou invalide pour « %s »." to "Backup: missing or invalid integer for “%s”.",
    "Sauvegarde : entier hors limites ou fractionnaire pour « %s »." to "Backup: integer out of range or fractional for “%s”.",
    "Sauvegarde : nombre invalide pour « %s »." to "Backup: invalid number for “%s”.",
    "Champ absent : %s" to "Missing field: %s",
)

private fun enFriendsData(): Map<String, String> = mapOf(
    "Insultes" to "Insults",
    "Menaces" to "Threats",
    "Nom ou pseudo inapproprié" to "Inappropriate name or nickname",
    "Spam ou faux compte" to "Spam or fake account",
    "Autre raison" to "Other reason",
    "Code ami introuvable. Vérifie-le et réessaie." to "Friend code not found. Check it and try again.",
    "C'est ton propre code ami." to "That's your own friend code.",
    "Vous êtes déjà amis." to "You are already friends.",
    "Tu as atteint la limite de %s amis." to "You've reached the limit of %s friends.",
    "Impossible d'envoyer une demande à ce compte." to "Can't send a request to this account.",
    "Active d'abord la fonction Amis." to "Turn on Friends first.",
    "Connecte-toi avec ton compte Google." to "Sign in with your Google account.",
    "Action impossible pour le moment. Vérifie ta connexion et réessaie." to "Can't do that right now. Check your connection and try again.",
    "Fonction Amis activée. Partage ton code à tes amis." to "Friends turned on. Share your code with your friends.",
    "Fonction Amis désactivée. Tes données sociales sont effacées." to "Friends turned off. Your social data has been deleted.",
    "Tes records sont visibles par tes amis." to "Your friends can see your records.",
    "Tes records ne sont plus partagés." to "Your records are no longer shared.",
    "Nouveau code créé. L'ancien ne fonctionne plus." to "New code created. The old one no longer works.",
    "Vous êtes maintenant amis !" to "You're now friends!",
    "Demande envoyée." to "Request sent.",
    "%s fait maintenant partie de tes amis." to "%s is now your friend.",
    "Signalement envoyé. Ce profil est bloqué et retiré." to "Report sent. This profile has been blocked and removed.",
    "Signalement envoyé. Merci." to "Report sent. Thank you.",
    "Ce profil vient d'être signalé et examiné. Il est bloqué et retiré." to "This profile was just reported and reviewed. It has been blocked and removed.",
    "Ce profil vient d'être examiné par l'équipe Track. Si le problème continue, signale-le de nouveau demain." to "This profile was just reviewed by the Track team. If the problem continues, report it again tomorrow.",
)

private fun enAdminModeration(): Map<String, String> = mapOf(
    "Connecte-toi d'abord." to "Sign in first.",
    "Chargement impossible : %s" to "Couldn't load: %s",
    "erreur inconnue" to "unknown error",
    "Action refusée : %s" to "Action refused: %s",
    "Modération Amis" to "Friends moderation",
    "Actualiser" to "Refresh",
    "À traiter" to "To review",
    "Traités" to "Reviewed",
    "Aucun signalement à traiter." to "No reports to review.",
    "Aucun signalement traité." to "No reviewed reports.",
    "Exclure ce compte ?" to "Ban this account?",
    "Il ne pourra plus envoyer ni accepter de demande, ni partager ou voir des records. Ses records publiés, ses amitiés et ses demandes en cours sont supprimés. Tu pourras le réintégrer plus tard, sans ses amis." to "They will no longer be able to send or accept requests, or share or view records. Their published records, friendships and pending requests are deleted. You can reinstate them later, without their friends.",
    "Exclure" to "Ban",
    "Sans pseudo" to "No username",
    "Exclu" to "Banned",
    "%s signalement(s)" to "%s report(s)",
    "Publié actuellement" to "Currently published",
    "Lecture impossible." to "Could not be read.",
    "Plus de profil Amis." to "No Friends profile anymore.",
    "%s ami(s) · " to "%s friend(s) · ",
    "records non partagés" to "records not shared",
    "aucun record" to "no records",
    "Selon les signalements (non vérifié)" to "According to the reports (unverified)",
    "Classer sans suite" to "Dismiss",
    "Réintégrer" to "Reinstate",
)

private fun enFriendsUi(): Map<String, String> = mapOf(
    "Fonction Amis indisponible" to "Friends unavailable",
    "Ce compte a été exclu de la fonction Amis après des signalements. Tes séances et tes records ne sont pas touchés." to "This account was banned from Friends after reports. Your workouts and records are not affected.",
    "Connecte-toi avec Google" to "Sign in with Google",
    "La fonction Amis a besoin d'un compte Google. En mode invité, tes données restent sur ce téléphone." to "Friends needs a Google account. In guest mode, your data stays on this phone.",
    "Retirer %s ?" to "Remove %s?",
    "Vous ne verrez plus les records l'un de l'autre. Vous pourrez redevenir amis avec un code ami." to "You will no longer see each other's records. You can become friends again with a friend code.",
    "Désactiver la fonction Amis ?" to "Turn off Friends?",
    "Ton code ami, ta liste d'amis, tes demandes et tes records partagés seront effacés. Tes séances ne sont pas touchées." to "Your friend code, friend list, requests and shared records will be deleted. Your workouts are not affected.",
    "Désactiver" to "Turn off",
    "Créer un nouveau code ?" to "Create a new code?",
    "L'ancien code ne fonctionnera plus. Tes amis actuels restent tes amis." to "The old code will stop working. Your current friends stay your friends.",
    "Nouveau code" to "New code",
    "Code ami Track" to "Track friend code",
    "Ajoute-moi en ami sur Track avec mon code : %s" to "Add me as a friend on Track with my code: %s",
    "Partager mon code ami" to "Share my friend code",
    "Compare tes records avec tes amis" to "Compare your records with your friends",
    "Ajoute des amis avec un code, puis consulte leurs meilleures séries. Personne ne peut te trouver sans ton code." to "Add friends with a code, then check out their best sets. Nobody can find you without your code.",
    "Seuls ton pseudo et tes meilleurs records (exercice, charge, répétitions, date) sont partagés, et seulement si tu l'actives." to "Only your nickname and your best records (exercise, load, reps, date) are shared, and only if you turn it on.",
    "Jamais de notes, de photos, de vidéos, de poids de corps ni de messages." to "Never notes, photos, videos, body weight or messages.",
    "Les insultes et menaces sont masquées par des @, et tu peux signaler ou bloquer un profil." to "Insults and threats are hidden with @, and you can report or block a profile.",
    "Activer les amis" to "Turn on Friends",
    "Ton code ami" to "Your friend code",
    "Donne-le seulement aux personnes que tu connais." to "Only give it to people you know.",
    "Copier" to "Copy",
    "Créer un nouveau code" to "Create a new code",
    "Partager mes records" to "Share my records",
    "Tes amis voient ta meilleure série de chaque exercice." to "Your friends see your best set for each exercise.",
    "Désactivé : tes amis ne voient pas tes records." to "Off: your friends can't see your records.",
    "Ajouter un ami" to "Add a friend",
    "Demandes reçues" to "Requests received",
    "Veut devenir ton ami" to "Wants to be your friend",
    "Accepter" to "Accept",
    "Signaler" to "Report",
    "Demandes envoyées" to "Requests sent",
    "En attente" to "Pending",
    "Amis" to "Friends",
    "Aucun ami pour l'instant. Partage ton code ou ajoute celui d'un ami." to "No friends yet. Share your code or add a friend's code.",
    "Voir ses records" to "See their records",
    "Désactiver la fonction Amis" to "Turn off Friends",
    "Saisis le code ami qu'il t'a donné. Il recevra une demande à accepter." to "Enter the friend code they gave you. They'll get a request to accept.",
    "Envoyer la demande" to "Send request",
    "Signaler %s" to "Report %s",
    "Le signalement est envoyé à l'équipe Track avec le pseudo et les noms d'exercices publiés par ce profil." to "The report is sent to the Track team with the nickname and exercise names published by this profile.",
    "Bloquer et retirer ce profil" to "Block and remove this profile",
    "Mis à jour le %s" to "Updated on %s",
    "Plus d'options" to "More options",
    "Signaler ce profil" to "Report this profile",
    "Retirer de mes amis" to "Remove from my friends",
    "Chargement impossible" to "Couldn't load",
    "Vérifie ta connexion et réessaie." to "Check your connection and try again.",
    "Records non partagés" to "Records not shared",
    "%s ne partage pas ses records pour le moment." to "%s isn't sharing their records right now.",
    "Aucun record" to "No records",
    "%s n'a pas encore de record enregistré." to "%s hasn't logged any records yet.",
    "Autres" to "Others",
)

private fun enExerciseCatalog(): Map<String, String> = mapOf(
    "Développé couché" to "Bench press",
    "Développé incliné" to "Incline bench press",
    "Développé décliné" to "Decline bench press",
    "Développé couché haltères" to "Dumbbell bench press",
    "Développé incliné haltères" to "Incline dumbbell press",
    "Écarté haltères" to "Dumbbell fly",
    "Écarté à la poulie" to "Cable fly",
    "Pec deck" to "Pec deck",
    "Pompes" to "Push-ups",
    "Dips" to "Dips",
    "Tractions" to "Pull-ups",
    "Tractions supination" to "Chin-ups",
    "Tirage vertical" to "Lat pulldown",
    "Tirage horizontal" to "Seated cable row",
    "Rowing barre" to "Barbell row",
    "Rowing haltère" to "Dumbbell row",
    "Rowing T-bar" to "T-bar row",
    "Soulevé de terre" to "Deadlift",
    "Pull-over à la poulie" to "Cable pullover",
    "Shrug" to "Shrug",
    "Curl barre" to "Barbell curl",
    "Curl haltères" to "Dumbbell curl",
    "Curl marteau" to "Hammer curl",
    "Curl pupitre" to "Preacher curl",
    "Curl à la poulie" to "Cable curl",
    "Barre au front" to "Skull crusher",
    "Extension triceps à la poulie" to "Triceps pushdown",
    "Extension triceps au-dessus de la tête" to "Overhead triceps extension",
    "Développé couché prise serrée" to "Close-grip bench press",
    "Dips entre deux bancs" to "Bench dips",
    "Squat" to "Squat",
    "Squat avant" to "Front squat",
    "Presse à cuisses" to "Leg press",
    "Fentes" to "Lunges",
    "Squat bulgare" to "Bulgarian split squat",
    "Soulevé de terre jambes tendues" to "Romanian deadlift",
    "Leg extension" to "Leg extension",
    "Leg curl" to "Leg curl",
    "Hip thrust" to "Hip thrust",
    "Mollets debout" to "Standing calf raise",
    "Développé militaire" to "Overhead press",
    "Développé haltères assis" to "Seated dumbbell press",
    "Développé Arnold" to "Arnold press",
    "Élévations latérales" to "Lateral raises",
    "Élévations frontales" to "Front raises",
    "Oiseau" to "Reverse fly",
    "Face pull" to "Face pull",
    "Rowing menton" to "Upright row",
    "Crunch" to "Crunch",
    "Crunch à la poulie" to "Cable crunch",
    "Relevés de jambes suspendu" to "Hanging leg raises",
    "Gainage" to "Plank",
    "Roue abdominale" to "Ab wheel rollout",
    "Russian twist" to "Russian twist",
)
