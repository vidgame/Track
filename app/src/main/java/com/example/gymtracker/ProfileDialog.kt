package com.example.gymtracker

import android.app.Notification
import android.app.TimePickerDialog
import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import android.os.Build
import android.graphics.drawable.Icon
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.util.*

@Composable
internal fun ProfileDialog(
    userEmail: String?,
    isRealAccount: Boolean,
    isAutoSync: Boolean,
    lastBackup: String,
    syncStatus: SyncStatus,
    currentBodyweightKg: Float,
    onDismiss: () -> Unit,
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit,
    onToggleSync: (Boolean) -> Unit,
    onManualSync: () -> Unit,
    onRestore: () -> Unit,
    /** Copies gardées avant un remplacement (RestoreCopies.kt), et récupération de l'une d'elles. */
    loadRestoreCopies: suspend () -> List<RestoreCopy> = { emptyList() },
    onRestoreCopy: (Long) -> Unit = {},
    onUpdateBodyweight: (Float) -> Unit,
    onMediaClick: () -> Unit = {},
    onRewindClick: () -> Unit = {},
    onAnalysisClick: () -> Unit = {},
    onExportClick: () -> Unit,
    exportBusy: Boolean = false,
    /** Supprime le compte ; le rappel reçoit null en cas de succès, sinon le message d'erreur. */
    onDeleteAccount: (onDone: (String?) -> Unit) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.appPrefs() }
    val reminderSnackbarHostState = remember { SnackbarHostState() }
    val reminderSnackbarScope = rememberCoroutineScope()
    var localPseudo by remember { mutableStateOf(prefs.getString("local_pseudo", "") ?: "") }
    var localPfpPath by remember { mutableStateOf(prefs.getString("local_pfp_path", null)) }
    var localPfpUri by remember { mutableStateOf(prefs.getString("local_pfp_uri", null)?.let { android.net.Uri.parse(it) }) }
    var cropSourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cropSourceLabel by remember { mutableStateOf(tr("Photo")) }
    val profileImageScope = rememberCoroutineScope()
    var profileImageJob by remember { mutableStateOf<Job?>(null) }
    var profileImageRequest by remember { mutableIntStateOf(0) }
    var profileImageLoading by remember { mutableStateOf(false) }
    var profileImageError by remember { mutableStateOf<String?>(null) }

    val pfpLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            profileImageRequest += 1
            val request = profileImageRequest
            profileImageJob?.cancel()
            profileImageLoading = true
            profileImageError = null
            profileImageJob = profileImageScope.launch {
                try {
                    // No persistable permission: the photo is cropped and copied right away.
                    val pickedBitmap = decodeBitmapFromUri(context, uri)
                    if (pickedBitmap != null) {
                        cropSourceBitmap = pickedBitmap
                        cropSourceLabel = tr("Photo de profil")
                    } else profileImageError = tr("Impossible de lire cette photo. Essaie une autre image.")
                } finally {
                    if (request == profileImageRequest) profileImageLoading = false
                }
            }
        }
    }

    var currentState by rememberSaveable { mutableStateOf(ProfileRoute.Main) }
    var isAdmin by remember { mutableStateOf(false) }

    LaunchedEffect(currentState, isRealAccount, userEmail) {
        if (currentState == ProfileRoute.AdminModeration) {
            return@LaunchedEffect
        }
        if (currentState != ProfileRoute.Settings || !isRealAccount || userEmail.isNullOrBlank()) {
            isAdmin = false
            return@LaunchedEffect
        }
        isAdmin = runCatchingCancellable { AdminAccess.isAdminEmail(userEmail) }.getOrDefault(false)
    }
    val avatarBitmap by produceState<Bitmap?>(initialValue = null, localPfpPath, localPfpUri) {
        value = loadProfileBitmap(context, localPfpPath, localPfpUri)
    }
    
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Retour : on remonte d'une page dans la fiche profil avant de la fermer.
        BackHandler(enabled = currentState != ProfileRoute.Main) {
            currentState = if (currentState == ProfileRoute.Settings) ProfileRoute.Main else ProfileRoute.Settings
        }
        val displayPseudo = if (localPseudo.isNotBlank()) localPseudo else (userEmail ?: tr("Athlète"))
        var showBodyweightDialog by remember { mutableStateOf(false) }
        var showPseudoDialog by remember { mutableStateOf(false) }
        var showLogoutConfirmDialog by remember { mutableStateOf(false) }
        var showDeleteAccountDialog by remember { mutableStateOf(false) }
        var deleteAccountBusy by remember { mutableStateOf(false) }
        var deleteAccountError by remember { mutableStateOf<String?>(null) }
        var showRestoreConfirmDialog by remember { mutableStateOf(false) }
        var showRestoreCopies by remember { mutableStateOf(false) }
        var restoreCopies by remember { mutableStateOf(emptyList<RestoreCopy>()) }
        // Relue après chaque synchronisation : elle peut ajouter une copie.
        LaunchedEffect(currentState, syncStatus) {
            if (currentState == ProfileRoute.Settings) restoreCopies = runCatchingCancellable { loadRestoreCopies() }.getOrDefault(emptyList())
        }
        var bodyweightInput by remember(currentBodyweightKg) { mutableStateOf(if (currentBodyweightKg > 0f) formatWeightInput(currentBodyweightKg) else "") }
        var pseudoInput by remember { mutableStateOf(localPseudo) }

        val refreshedScreen = currentState == ProfileRoute.Main || currentState == ProfileRoute.Settings
        val dialogShape = RoundedCornerShape(if (refreshedScreen) 32.dp else 28.dp)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            shape = dialogShape,
            modifier = if (refreshedScreen) {
                Modifier.widthIn(max = 440.dp).fillMaxWidth(0.94f).padding(vertical = 16.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), dialogShape)
            } else {
                Modifier.fillMaxWidth(0.9f).padding(16.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.05f), dialogShape)
            }
        ) {
            Box(modifier = Modifier.fillMaxWidth().background(Brush.verticalGradient(colors = listOf(CardBg, DarkBg)))) {
                if (currentState == ProfileRoute.Main) {
                    ProfileOverview(
                        displayName = if (isRealAccount) displayPseudo else tr("Mode Invité"),
                        isRealAccount = isRealAccount,
                        avatar = avatarBitmap,
                        imageLoading = profileImageLoading,
                        isAutoSync = isAutoSync,
                        syncStatus = syncStatus,
                        bodyweightKg = currentBodyweightKg,
                        version = context.installedAppVersionCompat(),
                        onPhoto = { pfpLauncher.launch(arrayOf("image/*")) },
                        onEditName = { pseudoInput = localPseudo; showPseudoDialog = true },
                        onBodyweight = { showBodyweightDialog = true },
                        onAnalysis = onAnalysisClick,
                        onMedia = onMediaClick,
                        onRewind = onRewindClick,
                        onSettings = { currentState = ProfileRoute.Settings },
                        onLogout = { showLogoutConfirmDialog = true },
                        onLogin = onLoginClick,
                        onDismiss = onDismiss,
                        onDeleteAccount = { deleteAccountError = null; showDeleteAccountDialog = true }
                    )
                } else if (currentState == ProfileRoute.Settings) {
                    ProfileSettings(
                        isRealAccount = isRealAccount,
                        driveOwner = FirebaseAuth.getInstance().currentUser?.uid?.takeIf { isRealAccount },
                        isAutoSync = isAutoSync,
                        lastBackup = tr(lastBackup),
                        canExport = userEmail != null,
                        isAdmin = isAdmin,
                        onBack = { currentState = ProfileRoute.Main },
                        onNotifications = { currentState = ProfileRoute.Notifications },
                        onToggleSync = onToggleSync,
                        onBackup = onManualSync,
                        onRestore = { showRestoreConfirmDialog = true },
                        onRestoreCopies = { showRestoreCopies = true }.takeIf { restoreCopies.isNotEmpty() },
                        onExport = onExportClick,
                        onAdminModeration = { currentState = ProfileRoute.AdminModeration },
                        exportBusy = exportBusy
                    )
                } else if (currentState == ProfileRoute.Notifications) {
                    var savedSettings by remember { mutableStateOf(loadStepNotificationSettings(prefs)) }
                    var enabled by remember { mutableStateOf(savedSettings.enabled) }
                    var selectedHour by remember { mutableIntStateOf(savedSettings.hour) }
                    var selectedMinute by remember { mutableIntStateOf(savedSettings.minute) }
                    var thresholdEnabled by remember { mutableStateOf(savedSettings.thresholdEnabled) }
                    var thresholdInput by remember { mutableStateOf(savedSettings.threshold.toString()) }
                    var previewMessageIndex by remember { mutableIntStateOf(-1) }
                    var testFeedback by remember { mutableStateOf("") }
                    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                        if (!granted) testFeedback = tr("Notifications refusées : autorise-les dans les paramètres Android pour recevoir le rappel.")
                    }
                    val notificationsAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    val parsedThreshold = thresholdInput.toIntOrNull()?.takeIf { it > 0 }
                    val currentSettings = StepNotificationSettings(
                        enabled = enabled,
                        hour = selectedHour,
                        minute = selectedMinute,
                        thresholdEnabled = thresholdEnabled,
                        threshold = parsedThreshold ?: savedSettings.threshold
                    )
                    val canSave = currentSettings != savedSettings && (!thresholdEnabled || parsedThreshold != null)
                    val previewBody = if (previewMessageIndex < 0) {
                        tr("Bravo ! %s pas aujourd’hui, continue comme ça 💪", formatStepCount(8_432))
                    } else {
                        tr(dailyStepNotificationMessages[previewMessageIndex]).replace("{nombre_de_pas}", formatStepCount(8_432))
                    }
                    Column(modifier = Modifier.fillMaxWidth().padding(24.dp).verticalScroll(rememberScrollState())) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            IconButton(onClick = { currentState = ProfileRoute.Settings }, modifier = Modifier.size(40.dp).clip(CircleShape).background(CardBgElevated)) {
                                Icon(Icons.Default.ArrowBack, contentDescription = tr("Retour"), tint = TextWhite, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(tr("Pas quotidiens"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                                Text(tr("Ton récapitulatif à l’heure choisie"), color = TextGray, fontSize = 12.sp)
                            }
                        }
                        Spacer(modifier = Modifier.height(28.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBgElevated).padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(NeonBlue.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.DirectionsWalk, null, tint = NeonBlue)
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(tr("Rappel quotidien"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(if (enabled) tr("Activé") else tr("Désactivé"), color = TextGray, fontSize = 12.sp)
                                }
                            }
                            Switch(checked = enabled, onCheckedChange = { enabled = it }, colors = SwitchDefaults.colors(checkedThumbColor = NeonBlue, checkedTrackColor = NeonBlue.copy(alpha = 0.3f)))
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                        Column(modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f)) {
                            Text(tr("HEURE D’ENVOI"), color = TextDarkGray, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                enabled = enabled,
                                onClick = {
                                    TimePickerDialog(context, { _, hour, minute -> selectedHour = hour; selectedMinute = minute }, selectedHour, selectedMinute, true).show()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated, disabledContainerColor = CardBgElevated),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 78.dp),
                                shape = RoundedCornerShape(20.dp)
                            ) {
                                Icon(Icons.Rounded.Schedule, null, tint = NeonBlue, modifier = Modifier.size(24.dp))
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                                    Text(tr("Tous les jours"), color = TextGray, fontSize = 12.sp)
                                    Text("%02d:%02d".format(selectedHour, selectedMinute), color = TextWhite, fontWeight = FontWeight.ExtraBold, fontSize = 25.sp)
                                }
                                Icon(Icons.Rounded.ChevronRight, null, tint = TextGray)
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                        Column(modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f)) {
                            Text(tr("FILTRE OPTIONNEL"), color = TextDarkGray, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardBgElevated).padding(horizontal = 16.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tr("Limiter les rappels"), color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(tr("Envoyer uniquement à partir du seuil"), color = TextGray, fontSize = 12.sp)
                                }
                                Switch(
                                    checked = thresholdEnabled,
                                    enabled = enabled,
                                    onCheckedChange = { thresholdEnabled = it },
                                    colors = SwitchDefaults.colors(checkedThumbColor = NeonBlue, checkedTrackColor = NeonBlue.copy(alpha = 0.3f))
                                )
                            }
                            if (thresholdEnabled) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(tr("Envoyer à partir de"), color = TextGray, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    OutlinedTextField(
                                        value = thresholdInput,
                                        onValueChange = { thresholdInput = it.filter(Char::isDigit).take(6) },
                                        enabled = enabled,
                                        label = { Text(tr("Pas@@nombre de pas")) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.width(112.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = TextWhite,
                                            unfocusedTextColor = TextWhite,
                                            focusedBorderColor = NeonBlue,
                                            unfocusedBorderColor = TextDarkGray,
                                            disabledTextColor = TextGray,
                                            disabledBorderColor = TextDarkGray
                                        )
                                    )
                                }
                                if (thresholdEnabled && parsedThreshold == null) {
                                    Text(tr("Entre un nombre de pas supérieur à zéro."), color = NeonRed, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                } else {
                                    Text(tr("En dessous de ce seuil, le rappel sera ignoré."), color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                        Column(modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f)) {
                            Text(tr("APERÇU DE LA NOTIFICATION"), color = TextDarkGray, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF242329)).border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(20.dp)).padding(16.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_notification_steps),
                                        contentDescription = tr("Icône de notification"),
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(9.dp))
                                    Text("Track", color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(tr("  ·  maintenant"), color = TextGray, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = TextGray, modifier = Modifier.size(19.dp))
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(tr("Tes pas du jour"), color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(previewBody, color = Color(0xFFE1E0E6), fontSize = 13.sp, lineHeight = 19.sp)
                            }
                            TextButton(
                                enabled = enabled,
                                onClick = {
                                    val choices = dailyStepNotificationMessages.indices.filter { it != previewMessageIndex }
                                    previewMessageIndex = choices.random()
                                },
                                modifier = Modifier.align(Alignment.End).heightIn(min = 38.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Shuffle, null, tint = NeonBlue, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(tr("Autre exemple"), color = NeonBlue, fontSize = 12.sp)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        if (enabled) {
                            Text(tr("Le rappel arrive à l’heure choisie si les alarmes exactes sont autorisées pour le minuteur ; sinon Android peut le retarder jusqu’à une heure pour économiser la batterie."), color = TextGray, fontSize = 12.sp)
                            Spacer(modifier = Modifier.height(14.dp))
                        }
                        OutlinedButton(
                            onClick = {
                                testFeedback = if (postDailyStepNotification(context, PedometerManager.stepsToday.intValue)) tr("Notification de test envoyée.") else tr("Autorise les notifications de Track dans les paramètres Android, puis réessaie.")
                                if (!notificationsAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.5f))
                        ) { Icon(Icons.Rounded.Send, null, tint = NeonBlue); Spacer(modifier = Modifier.width(8.dp)); Text(tr("Tester la notification"), color = NeonBlue, fontWeight = FontWeight.Bold) }
                        if (testFeedback.isNotBlank()) Text(testFeedback, color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = {
                                val newSettings = currentSettings
                                prefs.edit {
                                    putBoolean(STEP_NOTIFICATION_ENABLED, newSettings.enabled)
                                    putInt(STEP_NOTIFICATION_HOUR, newSettings.hour)
                                    putInt(STEP_NOTIFICATION_MINUTE, newSettings.minute)
                                    putBoolean(STEP_NOTIFICATION_THRESHOLD_ENABLED, newSettings.thresholdEnabled)
                                    putInt(STEP_NOTIFICATION_THRESHOLD, newSettings.threshold)
                                }
                                savedSettings = newSettings
                                scheduleDailyStepNotification(context, newSettings.enabled)
                                if (newSettings.enabled) (context as? MainActivity)?.requestBackgroundStepReadPermission()
                                if (newSettings.enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                }
                                reminderSnackbarScope.launch {
                                    val confirmation = if (newSettings.enabled) {
                                        tr("Rappel enregistré à %02d:%02d", newSettings.hour, newSettings.minute)
                                    } else {
                                        tr("Le rappel a bien été désactivé")
                                    }
                                    reminderSnackbarHostState.showSnackbar(confirmation)
                                }
                            },
                            enabled = canSave,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonBlue,
                                disabledContainerColor = CardBgElevated,
                                disabledContentColor = TextDarkGray
                            ),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.Check, null, tint = if (canSave) Color.Black else TextDarkGray)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(tr("Enregistrer le rappel"), color = if (canSave) Color.Black else TextDarkGray, fontWeight = FontWeight.Bold)
                        }
                    }
                } else if (currentState == ProfileRoute.AdminModeration && !userEmail.isNullOrBlank() && isAdmin) {
                    AdminModerationScreen(onBack = { currentState = ProfileRoute.Settings })
                }
                SnackbarHost(
                    hostState = reminderSnackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 8.dp),
                    snackbar = { data -> Snackbar(snackbarData = data, containerColor = CardBgElevated, contentColor = TextWhite) }
                )
            }
        }

        if (showRestoreCopies) RestoreCopiesDialog(restoreCopies,
            onRestore = { at -> showRestoreCopies = false; onRestoreCopy(at) }, onDismiss = { showRestoreCopies = false })

        if (showRestoreConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showRestoreConfirmDialog = false },
                icon = { Icon(Icons.Rounded.CloudDownload, null, tint = NeonOrange) },
                title = { Text(tr("Récupérer du cloud ?"), color = TextWhite) },
                text = { Text(
                    tr("Les exercices, séries et objectifs de ce téléphone seront remplacés par la sauvegarde cloud. Les changements qui n’ont pas été sauvegardés dans le cloud ne seront plus affichés. Les favoris sont repris de la sauvegarde cloud.\n\nUne copie des données remplacées sera gardée sur ce téléphone : tu pourras la récupérer dans Profil > Paramètres."),
                    color = TextGray
                ) },
                containerColor = CardBg,
                confirmButton = {
                    Button(onClick = { showRestoreConfirmDialog = false; onRestore() },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonOrange, contentColor = DarkBg)) {
                        Text(tr("Récupérer"))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRestoreConfirmDialog = false }) { Text(tr("Annuler"), color = TextGray) }
                }
            )
        }

        if (showBodyweightDialog) {
            Dialog(onDismissRequest = { showBodyweightDialog = false }) {
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp)) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Text(tr("Poids du corps"), color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = bodyweightInput,
                            onValueChange = { bodyweightInput = it },
                            label = { Text(tr("Poids du corps (kg)")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = TextDarkGray)
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { showBodyweightDialog = false }) { Text(tr("Annuler"), color = TextGray) }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val bw = parseWeight(bodyweightInput)
                                    if (bw != null) { onUpdateBodyweight(bw); showBodyweightDialog = false }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonBlue),
                                shape = RoundedCornerShape(18.dp)
                            ) { Text(tr("Enregistrer"), color = Color.Black, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }

        if (showPseudoDialog) {
            Dialog(onDismissRequest = { showPseudoDialog = false }) {
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp)) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Text(tr("Modifier le pseudo"), color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = pseudoInput,
                            onValueChange = { if (it.length <= 18) pseudoInput = it },
                            label = { Text(tr("Pseudo (18 caractères max)")) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = TextDarkGray)
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { showPseudoDialog = false }) { Text(tr("Annuler"), color = TextGray) }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    localPseudo = pseudoInput.trim()
                                    prefs.edit().putString("local_pseudo", localPseudo).apply()
                                    showPseudoDialog = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonBlue),
                                shape = RoundedCornerShape(18.dp)
                            ) { Text(tr("Enregistrer"), color = Color.Black, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }

        if (showLogoutConfirmDialog) {
            Dialog(onDismissRequest = { showLogoutConfirmDialog = false }) {
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp), border = BorderStroke(1.dp, NeonRed.copy(alpha=0.3f))) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Text(tr("Se déconnecter"), color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(tr("Êtes-vous sûr de vouloir vous déconnecter ? Vous ne pourrez plus synchroniser vos données avec le cloud."), color = TextGray, fontSize = 14.sp)
                        Spacer(modifier = Modifier.height(24.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { showLogoutConfirmDialog = false }) { Text(tr("Annuler"), color = TextGray) }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    onLogoutClick()
                                    showLogoutConfirmDialog = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.2f)),
                                shape = RoundedCornerShape(18.dp)
                            ) { Text(tr("Déconnexion"), color = NeonRed, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }

        if (showDeleteAccountDialog) {
            AlertDialog(
                onDismissRequest = { if (!deleteAccountBusy) showDeleteAccountDialog = false },
                containerColor = CardBg,
                title = { Text(tr("Supprimer mon compte"), color = TextWhite, fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text(
                            tr("Cette action est définitive. Seront supprimés : tes sauvegardes cloud (exercices, séries, objectifs), les données de ce compte sur cet appareil, ses médias locaux, tes données Amis (profil, amis, records partagés, signalements envoyés) et ton compte de connexion Track. Les signalements qui visent ce compte et une éventuelle exclusion sont conservés pour la modération.\n\nLe dossier « Track - Médias » de ton Google Drive n'est pas modifié : supprime-le depuis Drive si tu le souhaites. Pense à exporter tes données avant si tu veux les garder.\n\nPour confirmer ton identité, Track te demandera le code de verrouillage de ton téléphone."),
                            color = TextGray, fontSize = 14.sp
                        )
                        deleteAccountError?.let {
                            Spacer(Modifier.height(12.dp))
                            Text(it, color = NeonRed, fontSize = 13.sp)
                        }
                        if (deleteAccountBusy) {
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = NeonRed)
                        }
                    }
                },
                confirmButton = {
                    TextButton(enabled = !deleteAccountBusy, onClick = {
                        deleteAccountBusy = true
                        deleteAccountError = null
                        onDeleteAccount { error ->
                            deleteAccountBusy = false
                            if (error == null) showDeleteAccountDialog = false else deleteAccountError = error
                        }
                    }) { Text(tr("Supprimer définitivement"), color = NeonRed, fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(enabled = !deleteAccountBusy, onClick = { showDeleteAccountDialog = false }) { Text(tr("Annuler"), color = TextGray) }
                }
            )
        }

        profileImageError?.let { message ->
            AlertDialog(
                onDismissRequest = { profileImageError = null },
                title = { Text(tr("Photo de profil")) },
                text = { Text(message) },
                confirmButton = { TextButton(onClick = { profileImageError = null }) { Text(tr("Fermer")) } }
            )
        }

        if (cropSourceBitmap != null) {
            ProfileImageCropDialog(
                sourceBitmap = cropSourceBitmap!!,
                title = cropSourceLabel,
                onDismiss = { cropSourceBitmap = null },
                onConfirm = { croppedBitmap ->
                    cropSourceBitmap = null
                    profileImageLoading = true
                    profileImageJob = profileImageScope.launch {
                        try {
                            val savedPath = saveProfileBitmap(context, croppedBitmap)
                            localPfpPath = savedPath
                            localPfpUri = null
                            prefs.edit().remove("local_pfp_uri").putString("local_pfp_path", savedPath).apply()
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            profileImageError = tr("Impossible d'enregistrer la photo. Vérifie l'espace disponible et réessaie.")
                        } finally { profileImageLoading = false }
                    }
                }
            )
        }
    }
}
