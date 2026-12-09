package com.example.gymtracker

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val ADMIN_GITHUB_PREFS = "admin_github_prefs"
private const val KEY_GITHUB_OWNER = "github_owner"
private const val KEY_GITHUB_REPO = "github_repo"
private const val KEY_GITHUB_TOKEN = "github_token"

@Composable
fun AdminUpdateConfigScreen(
    adminEmail: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentAppVersion = remember(context) { context.installedAppVersionCompat() }
    val githubPrefs = remember(context) { context.adminGithubPrefs() }

    var targetVersion by remember { mutableStateOf(currentAppVersion) }
    var reminderDays by remember { mutableStateOf("3") }
    var title by remember { mutableStateOf(TextFieldValue("Mise à jour disponible")) }
    var message by remember { mutableStateOf(TextFieldValue("Une nouvelle version est disponible.")) }
    var whatsNew by remember { mutableStateOf(TextFieldValue("")) }
    var downloadUrl by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(AdminUpdateMode.Soft) }
    var hasExistingConfig by remember { mutableStateOf(false) }
    var existingLabel by remember { mutableStateOf(tr("Aucune")) }
    var existingTarget by remember { mutableStateOf(currentAppVersion) }
    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var isUploading by remember { mutableStateOf(false) }
    var isLoadingCloud by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCloudPicker by remember { mutableStateOf(false) }
    var cloudFiles by remember { mutableStateOf<List<AdminCloudFile>>(emptyList()) }
    var selectedCloudPath by remember { mutableStateOf("") }
    var selectedCloudName by remember { mutableStateOf("") }
    // Par défaut : le dépôt dont l'app installée lit les releases.
    val defaultRepo = remember { parseGitHubRepo(BuildConfig.UPDATE_GITHUB_REPO) }
    var githubOwner by remember { mutableStateOf(githubPrefs.getString(KEY_GITHUB_OWNER, "").orEmpty().ifBlank { defaultRepo?.first.orEmpty() }) }
    var githubRepo by remember { mutableStateOf(githubPrefs.getString(KEY_GITHUB_REPO, "").orEmpty().ifBlank { defaultRepo?.second.orEmpty() }) }
    val tokenStore = remember(context) { AdminTokenStore(context) }
    val initialToken = remember(tokenStore) { tokenStore.load() }
    var githubToken by remember { mutableStateOf(initialToken.token) }

    LaunchedEffect(initialToken.warning) {
        initialToken.warning?.let { statusMessage = it }
    }

    val githubConfig = remember(githubOwner, githubRepo, githubToken) {
        GitHubConfig(
            owner = githubOwner.trim(),
            repo = githubRepo.trim(),
            token = githubToken.trim()
        )
    }

    var configEdited by remember { mutableStateOf(false) }
    var tokenEdited by remember { mutableStateOf(false) }
    fun saveGithubConfig(tokenChanged: Boolean = false) {
        runCatchingCancellable {
        val encrypted = if (tokenChanged) tokenStore.encryptForStorage(githubToken.trim()) else null
        check(githubPrefs.edit().apply {
            putString(KEY_GITHUB_OWNER, githubOwner.trim())
            putString(KEY_GITHUB_REPO, githubRepo.trim())
            if (tokenChanged) {
                if (encrypted == null) remove(ENCRYPTED_ADMIN_TOKEN) else putString(ENCRYPTED_ADMIN_TOKEN, encrypted)
                remove(KEY_GITHUB_TOKEN)
            }
        }.commit()) { tr("Impossible d'enregistrer la configuration GitHub.") }
        }.onFailure { statusMessage = tr("Configuration non enregistrée : stockage sécurisé indisponible. Réessaie.") }
    }

    fun savePendingGithubConfig() {
        if (!configEdited && !tokenEdited) return
        saveGithubConfig(tokenChanged = tokenEdited)
        configEdited = false
        tokenEdited = false
    }

    // Fermeture de l'écran pendant une saisie : rien n'est perdu.
    DisposableEffect(Unit) { onDispose { savePendingGithubConfig() } }

    fun applyDraft(draft: AdminUpdateDraft) {
        targetVersion = draft.targetVersion
        reminderDays = draft.reminderDays
        title = TextFieldValue(draft.title)
        message = TextFieldValue(draft.message)
        whatsNew = TextFieldValue(draft.whatsNew)
        downloadUrl = draft.downloadUrl
        mode = draft.mode
    }

    fun currentReleaseTag(): String = normalizeAppVersionLabel(targetVersion)

    fun reloadCloudFiles() {
        scope.launch {
            isLoadingCloud = true
            runCatchingCancellable {
                if (githubConfig.owner.isBlank() || githubConfig.repo.isBlank() || githubConfig.token.isBlank()) {
                    emptyList<AdminCloudFile>()
                } else {
                    AdminUpdateManager.listCloudFiles(githubConfig)
                }
            }.onSuccess { files ->
                cloudFiles = files
            }.onFailure { error ->
                statusMessage = tr("Erreur GitHub: %s", error.localizedMessage ?: tr("inconnue"))
            }
            isLoadingCloud = false
        }
    }

    LaunchedEffect(adminEmail, currentAppVersion) {
        isLoading = true
        statusMessage = null
        runCatchingCancellable {
            AdminUpdateManager.loadConfig(currentAppVersion, githubConfig)
        }.onSuccess { config ->
            applyDraft(config.draft)
            hasExistingConfig = config.exists
            existingLabel = config.updateTypeLabel
            existingTarget = config.targetVersion
        }.onFailure {
            applyDraft(AdminUpdateManager.defaultDraft(currentAppVersion))
            hasExistingConfig = false
            existingLabel = tr("Aucune")
            existingTarget = currentAppVersion
        }
        reloadCloudFiles()
        isLoading = false
        initialToken.warning?.let { statusMessage = it }
    }

    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isUploading = true
            statusMessage = tr("Upload GitHub en cours...")
            if (githubConfig.owner.isBlank() || githubConfig.repo.isBlank() || githubConfig.token.isBlank()) {
                statusMessage = tr("Renseigne owner, repo et token GitHub.")
                isUploading = false
                return@launch
            }
            runCatchingCancellable {
                AdminUpdateManager.uploadApk(
                    context = context,
                    uri = uri,
                    config = githubConfig,
                    releaseTag = currentReleaseTag()
                )
            }.onSuccess { file ->
                downloadUrl = file.downloadUrl
                selectedCloudPath = file.path
                selectedCloudName = file.name
                statusMessage = tr("APK envoyée dans la release %s (brouillon tant qu'elle n'est pas publiée).", currentReleaseTag())
                reloadCloudFiles()
            }.onFailure { error ->
                statusMessage = tr("Erreur upload: %s", error.localizedMessage ?: tr("inconnue"))
            }
            isUploading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .background(CardBgElevated, RoundedCornerShape(999.dp))
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = tr("Retour"), tint = TextWhite)
                }
                Column {
                    Text(tr("Maj admin"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                    Text(currentAppVersion, color = TextGray, fontSize = 12.sp)
                }
            }
            if (hasExistingConfig) {
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    border = BorderStroke(1.dp, NeonRed.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = DarkBg)
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = NeonRed, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(tr("Supprimer"), color = NeonRed)
                }
            }
        }

        CompactInfoCard(
            title = if (hasExistingConfig) tr("Active@@publication") else tr("Aucune publiee"),
            value = if (hasExistingConfig) "$existingTarget - $existingLabel" else tr("La prochaine publication remplacera tout l'ancien"),
            accent = if (hasExistingConfig) NeonOrange else TextGray
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBgElevated),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ModeChip(
                        label = tr("Soft"),
                        active = mode == AdminUpdateMode.Soft,
                        activeColor = NeonBlue,
                        onClick = { mode = AdminUpdateMode.Soft }
                    )
                    ModeChip(
                        label = tr("Bloquante"),
                        active = mode == AdminUpdateMode.Mandatory,
                        activeColor = NeonOrange,
                        onClick = { mode = AdminUpdateMode.Mandatory }
                    )
                }

                CompactInfoCard(
                    title = tr("Version de sortie"),
                    value = tr("Détectée sur le téléphone admin : %s", currentAppVersion),
                    accent = NeonGreen
                )

                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkBg),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("Version cible"), color = TextGray, fontSize = 12.sp)
                        OutlinedTextField(
                            value = targetVersion,
                            onValueChange = { targetVersion = it },
                            singleLine = true,
                            placeholder = { Text("v4.1") },
                            colors = adminFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            tr("Format accepte: v4.1, v5.6, v0.9"),
                            color = TextGray,
                            fontSize = 11.sp
                        )
                    }
                }

                if (mode == AdminUpdateMode.Soft) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(tr("Rappel"), color = TextWhite, fontWeight = FontWeight.SemiBold)
                            Text(tr("%s jours", reminderDays), color = NeonBlue, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = reminderDays.toFloatOrNull()?.coerceIn(1f, 14f) ?: 3f,
                            onValueChange = { reminderDays = it.roundToInt().coerceIn(1, 14).toString() },
                            valueRange = 1f..14f,
                            steps = 12,
                            colors = androidx.compose.material3.SliderDefaults.colors(
                                thumbColor = NeonBlue,
                                activeTrackColor = NeonBlue,
                                inactiveTrackColor = TextDarkGray
                            )
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("1", "3", "7").forEach { day ->
                                OutlinedButton(
                                    onClick = { reminderDays = day },
                                    border = BorderStroke(1.dp, if (reminderDays == day) NeonBlue else TextDarkGray),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (reminderDays == day) NeonBlue.copy(alpha = 0.14f) else DarkBg
                                    )
                                ) {
                                    Text(tr("%s j", day), color = if (reminderDays == day) NeonBlue else TextGray)
                                }
                            }
                        }
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkBg),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("Titre"), color = TextGray, fontSize = 12.sp)
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Text),
                            colors = adminFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkBg),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("Message"), color = TextGray, fontSize = 12.sp)
                        OutlinedTextField(
                            value = message,
                            onValueChange = { message = it },
                            minLines = 3,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Text),
                            colors = adminFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkBg),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("Quoi de neuf ?"), color = TextGray, fontSize = 12.sp)
                        Text(
                            tr("Ce texte s'affichera automatiquement après l'installation de la mise à jour."),
                            color = TextGray,
                            fontSize = 11.sp
                        )
                        OutlinedTextField(
                            value = whatsNew,
                            onValueChange = { whatsNew = it },
                            minLines = 5,
                            placeholder = { Text(tr("- Nouveau design\n- Correction des bugs\n- Amelioration du chrono")) },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Text),
                            colors = adminFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBgElevated),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(tr("GitHub"), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            tr("L'APK est envoyée dans une release GitHub du dépôt. Une fois publiée, l'app la propose à tous les utilisateurs."),
                            color = TextGray,
                            fontSize = 12.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = githubOwner,
                                onValueChange = { githubOwner = it; configEdited = true },
                                label = { Text(tr("Owner")) },
                                singleLine = true,
                                colors = adminFieldColors(),
                                modifier = Modifier.weight(1f).onFocusChanged { if (!it.isFocused) savePendingGithubConfig() }
                            )
                            OutlinedTextField(
                                value = githubRepo,
                                onValueChange = { githubRepo = it; configEdited = true },
                                label = { Text(tr("Repo")) },
                                singleLine = true,
                                colors = adminFieldColors(),
                                modifier = Modifier.weight(1f).onFocusChanged { if (!it.isFocused) savePendingGithubConfig() }
                            )
                        }
                        OutlinedTextField(
                            value = githubToken,
                            // Enregistré quand le champ perd le focus ou avant l'envoi, pas à chaque
                            // caractère (un chiffrement Keystore et un commit() par frappe).
                            onValueChange = {
                                githubToken = it
                                tokenEdited = true
                            },
                            label = { Text(tr("Token GitHub")) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = adminFieldColors(),
                            modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused) savePendingGithubConfig() }
                        )
                        Text(
                            tr("Token « fine-grained » limité à ce dépôt, permission Contents : Read and write. Le dépôt doit être public pour que l'app lise les releases sans jeton."),
                            color = TextGray,
                            fontSize = 11.sp
                        )
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBgElevated),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { savePendingGithubConfig(); apkPicker.launch(arrayOf("*/*")) },
                                enabled = !isUploading,
                                colors = ButtonDefaults.buttonColors(containerColor = NeonBlue),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.FileUpload, contentDescription = null, tint = DarkBg)
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = if (isUploading) tr("Upload...") else tr("Envoyer"),
                                    color = DarkBg,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    showCloudPicker = true
                                    reloadCloudFiles()
                                },
                                border = BorderStroke(1.dp, NeonOrange.copy(alpha = 0.35f)),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = DarkBg),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null, tint = NeonOrange, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("GitHub", color = NeonOrange, maxLines = 1)
                            }
                        }

                        if (selectedCloudPath.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(16.dp))
                                Text(if (selectedCloudName.isNotBlank()) selectedCloudName else selectedCloudPath, color = TextGray, fontSize = 12.sp)
                            }
                        }

                        Text(
                            if (downloadUrl.isBlank()) tr("Aucun fichier sélectionné") else tr("Fichier GitHub pret a publier"),
                            color = if (downloadUrl.isBlank()) TextGray else NeonGreen,
                            fontSize = 12.sp
                        )
                    }
                }
            }

        if (statusMessage != null) {
            Text(statusMessage ?: "", color = if (statusMessage!!.startsWith(tr("Erreur"))) NeonRed else TextGray, fontSize = 12.sp)
        }

        Button(
            onClick = {
                isSaving = true
                statusMessage = tr("Publication...")
                scope.launch {
                    runCatchingCancellable {
                        AdminUpdateManager.saveDraft(
                            currentVersion = currentAppVersion,
                            config = githubConfig,
                            draft = AdminUpdateDraft(
                                targetVersion = targetVersion,
                                reminderDays = reminderDays,
                                title = title.text,
                                message = message.text,
                                whatsNew = whatsNew.text,
                                downloadUrl = downloadUrl,
                                mode = mode
                            )
                        )
                    }.onSuccess {
                        hasExistingConfig = true
                        existingTarget = normalizeAppVersionLabel(targetVersion)
                        existingLabel = if (mode == AdminUpdateMode.Mandatory) tr("Bloquante") else tr("Soft")
                        statusMessage = tr("Release %s publiée sur GitHub.", normalizeAppVersionLabel(targetVersion))
                    }.onFailure { error ->
                        statusMessage = tr("Erreur: %s", error.localizedMessage ?: tr("inconnue"))
                    }
                    isSaving = false
                }
            },
            enabled = !isLoading && !isSaving && downloadUrl.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = NeonOrange),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Icon(Icons.Default.Update, contentDescription = null, tint = DarkBg)
            Spacer(modifier = Modifier.size(8.dp))
            Text(if (hasExistingConfig) tr("Mettre a jour la publication") else tr("Publier la mise à jour"), color = DarkBg, fontWeight = FontWeight.Bold)
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = CardBg,
            title = { Text(tr("Supprimer la mise à jour ?"), color = TextWhite, fontWeight = FontWeight.Bold) },
            text = { Text(tr("La release %s et son APK seront supprimés de GitHub. La release publiée précédente redeviendra la référence.", existingTarget), color = TextGray) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        isSaving = true
                        statusMessage = tr("Suppression...")
                        scope.launch {
                            runCatchingCancellable {
                                AdminUpdateManager.deleteDraft(githubConfig, existingTarget)
                            }.onSuccess {
                                hasExistingConfig = false
                                existingLabel = tr("Aucune")
                                existingTarget = currentAppVersion
                                applyDraft(AdminUpdateManager.defaultDraft(currentAppVersion))
                                selectedCloudPath = ""
                                statusMessage = tr("Release supprimée.")
                            }.onFailure { error ->
                                statusMessage = tr("Erreur: %s", error.localizedMessage ?: tr("inconnue"))
                            }
                            isSaving = false
                        }
                    }
                ) {
                    Text(tr("Supprimer"), color = NeonRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(tr("Annuler"), color = TextGray)
                }
            }
        )
    }

    if (showCloudPicker) {
        AlertDialog(
            onDismissRequest = { showCloudPicker = false },
            containerColor = CardBg,
            title = { Text(tr("Choisir une APK GitHub"), color = TextWhite, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (githubConfig.owner.isBlank() || githubConfig.repo.isBlank() || githubConfig.token.isBlank()) {
                        Text(tr("Renseigne owner, repo et token GitHub dans la carte du dessus."), color = TextGray)
                    } else if (isLoadingCloud) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = NeonBlue)
                            Text(tr("Chargement..."), color = TextGray)
                        }
                    } else if (cloudFiles.isEmpty()) {
                        Text(tr("Aucun APK dans les releases publiées."), color = TextGray)
                    } else {
                        cloudFiles.take(12).forEach { file ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (selectedCloudPath == file.path) NeonBlue.copy(alpha = 0.12f) else DarkBg,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        downloadUrl = file.downloadUrl
                                        selectedCloudPath = file.path
                                        selectedCloudName = file.name
                                        showCloudPicker = false
                                    }
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(file.name, color = TextWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(file.path, color = TextGray, fontSize = 11.sp)
                                }
                                if (selectedCloudPath == file.path) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = NeonBlue, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCloudPicker = false }) {
                    Text(tr("Fermer"), color = NeonBlue)
                }
            }
        )
    }
}

}

@Composable
private fun CompactInfoCard(
    title: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBgElevated),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, color = TextWhite, fontWeight = FontWeight.SemiBold)
            Text(value, color = accent, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ModeChip(
    label: String,
    active: Boolean,
    activeColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, if (active) activeColor else TextDarkGray),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (active) activeColor.copy(alpha = 0.14f) else DarkBg
        )
    ) {
        Text(label, color = if (active) activeColor else TextGray, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun adminFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextWhite,
    unfocusedTextColor = TextWhite,
    focusedBorderColor = NeonBlue,
    unfocusedBorderColor = TextDarkGray,
    focusedLabelColor = NeonBlue,
    unfocusedLabelColor = TextGray
)

private fun Context.adminGithubPrefs(): SharedPreferences {
    return getSharedPreferences(ADMIN_GITHUB_PREFS, Context.MODE_PRIVATE)
}
