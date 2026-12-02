package com.example.gymtracker

import kotlinx.coroutines.tasks.await

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.firestore
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import java.io.File

private const val ADMIN_EMAILS_DOC = "app_config/admins"
private const val ADMIN_GITHUB_PREFS = "admin_github_prefs"
private const val KEY_GITHUB_OWNER = "github_owner"
private const val KEY_GITHUB_REPO = "github_repo"
private const val KEY_GITHUB_TOKEN = "github_token"

enum class AdminUpdateMode {
    Soft,
    Mandatory
}

data class AdminUpdateDraft(
    val targetVersion: String,
    val reminderDays: String,
    val title: String,
    val message: String,
    val whatsNew: String,
    val downloadUrl: String,
    val mode: AdminUpdateMode
)

data class AdminUpdateConfig(
    val draft: AdminUpdateDraft,
    val exists: Boolean,
    val updatedByEmail: String,
    val targetVersion: String,
    val updateTypeLabel: String
)

data class AdminCloudFile(
    val name: String,
    val path: String,
    val downloadUrl: String
)

data class GitHubConfig(
    val owner: String,
    val repo: String,
    val token: String
)

private fun GitHubConfig.isComplete() = owner.isNotBlank() && repo.isNotBlank() && token.isNotBlank()

private fun GitHubConfig.client() = GitHubReleasesClient("${owner.trim()}/${repo.trim()}", token)

/**
 * Publication des mises à jour sous forme de releases GitHub : l'app installée lit la
 * dernière release publiée du dépôt (voir GitHubReleaseUpdates.kt).
 */
object AdminUpdateManager {
    suspend fun isAdminEmail(email: String): Boolean {
        val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return false
        if (email.isBlank() || user.isAnonymous || !user.isEmailVerified || user.email != email) return false
        val snapshot = Firebase.firestore.document(ADMIN_EMAILS_DOC).get(Source.SERVER).await()
        val emails = (snapshot.get("emails") as? List<*>)?.filterIsInstance<String>().orEmpty()
        // Match the deployed rules exactly; never show an admin role the server rejects.
        return email in emails
    }

    /** Release la plus récente (brouillon compris) pour préremplir le formulaire. */
    suspend fun loadConfig(currentVersion: String, config: GitHubConfig): AdminUpdateConfig = withContext(Dispatchers.IO) {
        val empty = AdminUpdateConfig(defaultDraft(currentVersion), false, "", currentVersion, "Aucune")
        if (!config.isComplete()) return@withContext empty
        val release = config.client().releases()
            .filter { !it.prerelease && isSupportedAppVersion(it.tag) }
            .maxWithOrNull { a, b -> compareAppVersionLabels(a.tag, b.tag) }
            ?: return@withContext empty
        val targetVersion = normalizeAppVersionLabel(release.tag)
        val mode = if (release.mandatory) AdminUpdateMode.Mandatory else AdminUpdateMode.Soft
        AdminUpdateConfig(
            draft = AdminUpdateDraft(
                targetVersion = targetVersion,
                reminderDays = release.settings.reminderDays.coerceAtLeast(1).toString(),
                title = release.title.ifBlank { DEFAULT_UPDATE_TITLE },
                message = release.settings.message.ifBlank { DEFAULT_UPDATE_MESSAGE },
                whatsNew = release.notes,
                downloadUrl = release.apkUrl,
                mode = mode
            ),
            exists = true,
            updatedByEmail = "",
            targetVersion = targetVersion,
            updateTypeLabel = when {
                release.draft -> "Brouillon"
                mode == AdminUpdateMode.Mandatory -> "Bloquante"
                else -> "Soft"
            }
        )
    }

    /** Crée ou met à jour la release du tag cible et la publie comme dernière version. */
    suspend fun saveDraft(currentVersion: String, draft: AdminUpdateDraft, config: GitHubConfig): Unit = withContext(Dispatchers.IO) {
        require(config.isComplete()) { "Renseigne owner, repo et token GitHub." }
        val tag = normalizeAppVersionLabel(draft.targetVersion)
        require(isSupportedAppVersion(tag)) { "Version invalide. Utilise un format comme v4.1" }
        require(compareAppVersionLabels(tag, currentVersion) >= 0) {
            "La version cible doit être supérieure ou égale à la version actuelle."
        }
        val client = config.client()
        val existing = client.releaseForTag(tag)
        val url = draft.downloadUrl.trim()
        // Un APK de cette release est retrouvé automatiquement ; seul un APK d'une autre release est mémorisé.
        val ownAsset = url.isBlank() || existing?.apks?.any { url.endsWith("/${it.name}") } == true
        require(url.isNotBlank() || existing?.apks?.isNotEmpty() == true) { "Ajoute l'APK avant de publier." }
        val settings = ReleaseUpdateSettings(
            mandatory = draft.mode == AdminUpdateMode.Mandatory,
            reminderDays = draft.reminderDays.toIntOrNull()?.coerceAtLeast(1) ?: DEFAULT_REMINDER_DAYS,
            message = draft.message.trim(),
            downloadUrl = if (ownAsset) "" else url
        )
        val title = draft.title.trim().ifBlank { DEFAULT_UPDATE_TITLE }
        val body = buildReleaseBody(draft.whatsNew, settings)
        if (existing == null) client.createRelease(tag, title, body, draft = false)
        else client.updateRelease(existing.id, title, body, publish = true)
        Unit
    }

    /** Supprime la release (et son tag) : la release publiée précédente redevient la référence. */
    suspend fun deleteDraft(config: GitHubConfig, targetVersion: String): Unit = withContext(Dispatchers.IO) {
        require(config.isComplete()) { "Renseigne owner, repo et token GitHub." }
        val client = config.client()
        client.releaseForTag(normalizeAppVersionLabel(targetVersion))?.let(client::deleteRelease)
        Unit
    }

    /** APK déjà attachés aux releases publiées. */
    suspend fun listCloudFiles(config: GitHubConfig): List<AdminCloudFile> = withContext(Dispatchers.IO) {
        if (!config.isComplete()) return@withContext emptyList()
        config.client().releases()
            .filter { !it.draft }
            .flatMap { release -> release.apks.map { AdminCloudFile(it.name, "${release.tag}/${it.name}", it.downloadUrl) } }
    }

    /** Envoie l'APK dans la release du tag (créée en brouillon si besoin). */
    suspend fun uploadApk(context: Context, uri: Uri, config: GitHubConfig, releaseTag: String): AdminCloudFile =
        withContext(Dispatchers.IO) {
            require(config.isComplete()) { "Renseigne owner, repo et token GitHub." }
            val tag = normalizeAppVersionLabel(releaseTag)
            require(isSupportedAppVersion(tag)) { "Version de release invalide." }
            val apk = File.createTempFile("release-", ".apk", context.cacheDir)
            try {
                val input = context.contentResolver.openInputStream(uri) ?: error("Impossible de lire le fichier sélectionné.")
                input.use { source -> apk.outputStream().use { source.copyTo(it) } }
                validateUpdateDownloadSize(apk.length())
                @Suppress("DEPRECATION")
                val archive = context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
                    ?: error("Le fichier choisi n'est pas un APK valide.")
                check(archive.packageName == context.packageName) { "Cet APK n'est pas une version de Track." }
                check(compareAppVersionLabels(archive.versionName.orEmpty(), tag) == 0) {
                    "L'APK contient la version ${archive.versionName} alors que la version cible est $tag."
                }
                val client = config.client()
                val release = client.releaseForTag(tag)
                    ?: client.createRelease(tag, DEFAULT_UPDATE_TITLE, buildReleaseBody("", ReleaseUpdateSettings()), draft = true)
                val uploaded = client.uploadApk(release, "Track-$tag.apk", apk)
                AdminCloudFile(uploaded.name, "$tag/${uploaded.name}", uploaded.downloadUrl)
            } finally {
                apk.delete()
            }
        }

    fun defaultDraft(currentVersion: String): AdminUpdateDraft {
        return AdminUpdateDraft(
            targetVersion = currentVersion,
            reminderDays = "3",
            title = "Mise à jour disponible",
            message = "Une nouvelle version est disponible.",
            whatsNew = "",
            downloadUrl = "",
            mode = AdminUpdateMode.Soft
        )
    }
}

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
    var existingLabel by remember { mutableStateOf("Aucune") }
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
        }.commit()) { "Impossible d'enregistrer la configuration GitHub." }
        }.onFailure { statusMessage = "Configuration non enregistrée : stockage sécurisé indisponible. Réessaie." }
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
                statusMessage = "Erreur GitHub: ${error.localizedMessage ?: "inconnue"}"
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
            existingLabel = "Aucune"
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
            statusMessage = "Upload GitHub en cours..."
            if (githubConfig.owner.isBlank() || githubConfig.repo.isBlank() || githubConfig.token.isBlank()) {
                statusMessage = "Renseigne owner, repo et token GitHub."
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
                statusMessage = "APK envoyée dans la release ${currentReleaseTag()} (brouillon tant qu'elle n'est pas publiée)."
                reloadCloudFiles()
            }.onFailure { error ->
                statusMessage = "Erreur upload: ${error.localizedMessage ?: "inconnue"}"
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
                    Icon(Icons.Default.ArrowBack, contentDescription = "Retour", tint = TextWhite)
                }
                Column {
                    Text("Maj admin", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 21.sp)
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
                    Text("Supprimer", color = NeonRed)
                }
            }
        }

        CompactInfoCard(
            title = if (hasExistingConfig) "Active" else "Aucune publiee",
            value = if (hasExistingConfig) "$existingTarget - $existingLabel" else "La prochaine publication remplacera tout l'ancien",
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
                        label = "Soft",
                        active = mode == AdminUpdateMode.Soft,
                        activeColor = NeonBlue,
                        onClick = { mode = AdminUpdateMode.Soft }
                    )
                    ModeChip(
                        label = "Bloquante",
                        active = mode == AdminUpdateMode.Mandatory,
                        activeColor = NeonOrange,
                        onClick = { mode = AdminUpdateMode.Mandatory }
                    )
                }

                CompactInfoCard(
                    title = "Version de sortie",
                    value = "Détectée sur le téléphone admin : $currentAppVersion",
                    accent = NeonGreen
                )

                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkBg),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Version cible", color = TextGray, fontSize = 12.sp)
                        OutlinedTextField(
                            value = targetVersion,
                            onValueChange = { targetVersion = it },
                            singleLine = true,
                            placeholder = { Text("v4.1") },
                            colors = adminFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Format accepte: v4.1, v5.6, v0.9",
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
                            Text("Rappel", color = TextWhite, fontWeight = FontWeight.SemiBold)
                            Text("${reminderDays} jours", color = NeonBlue, fontWeight = FontWeight.Bold)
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
                                    Text("$day j", color = if (reminderDays == day) NeonBlue else TextGray)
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
                        Text("Titre", color = TextGray, fontSize = 12.sp)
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
                        Text("Message", color = TextGray, fontSize = 12.sp)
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
                        Text("Quoi de neuf ?", color = TextGray, fontSize = 12.sp)
                        Text(
                            "Ce texte s'affichera automatiquement après l'installation de la mise à jour.",
                            color = TextGray,
                            fontSize = 11.sp
                        )
                        OutlinedTextField(
                            value = whatsNew,
                            onValueChange = { whatsNew = it },
                            minLines = 5,
                            placeholder = { Text("- Nouveau design\n- Correction des bugs\n- Amelioration du chrono") },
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
                        Text("GitHub", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            "L'APK est envoyée dans une release GitHub du dépôt. Une fois publiée, l'app la propose à tous les utilisateurs.",
                            color = TextGray,
                            fontSize = 12.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = githubOwner,
                                onValueChange = { githubOwner = it; configEdited = true },
                                label = { Text("Owner") },
                                singleLine = true,
                                colors = adminFieldColors(),
                                modifier = Modifier.weight(1f).onFocusChanged { if (!it.isFocused) savePendingGithubConfig() }
                            )
                            OutlinedTextField(
                                value = githubRepo,
                                onValueChange = { githubRepo = it; configEdited = true },
                                label = { Text("Repo") },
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
                            label = { Text("Token GitHub") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = adminFieldColors(),
                            modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused) savePendingGithubConfig() }
                        )
                        Text(
                            "Token « fine-grained » limité à ce dépôt, permission Contents : Read and write. Le dépôt doit être public pour que l'app lise les releases sans jeton.",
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
                                    text = if (isUploading) "Upload..." else "Envoyer",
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
                            if (downloadUrl.isBlank()) "Aucun fichier sélectionné" else "Fichier GitHub pret a publier",
                            color = if (downloadUrl.isBlank()) TextGray else NeonGreen,
                            fontSize = 12.sp
                        )
                    }
                }
            }

        if (statusMessage != null) {
            Text(statusMessage ?: "", color = if (statusMessage!!.startsWith("Erreur")) NeonRed else TextGray, fontSize = 12.sp)
        }

        Button(
            onClick = {
                isSaving = true
                statusMessage = "Publication..."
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
                        existingLabel = if (mode == AdminUpdateMode.Mandatory) "Bloquante" else "Soft"
                        statusMessage = "Release ${normalizeAppVersionLabel(targetVersion)} publiée sur GitHub."
                    }.onFailure { error ->
                        statusMessage = "Erreur: ${error.localizedMessage ?: "inconnue"}"
                    }
                    isSaving = false
                }
            },
            enabled = !isLoading && !isSaving && downloadUrl.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = NeonOrange),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Icon(Icons.Default.Update, contentDescription = null, tint = DarkBg)
            Spacer(modifier = Modifier.size(8.dp))
            Text(if (hasExistingConfig) "Mettre a jour la publication" else "Publier la mise à jour", color = DarkBg, fontWeight = FontWeight.Bold)
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = CardBg,
            title = { Text("Supprimer la mise à jour ?", color = TextWhite, fontWeight = FontWeight.Bold) },
            text = { Text("La release $existingTarget et son APK seront supprimés de GitHub. La release publiée précédente redeviendra la référence.", color = TextGray) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        isSaving = true
                        statusMessage = "Suppression..."
                        scope.launch {
                            runCatchingCancellable {
                                AdminUpdateManager.deleteDraft(githubConfig, existingTarget)
                            }.onSuccess {
                                hasExistingConfig = false
                                existingLabel = "Aucune"
                                existingTarget = currentAppVersion
                                applyDraft(AdminUpdateManager.defaultDraft(currentAppVersion))
                                selectedCloudPath = ""
                                statusMessage = "Release supprimée."
                            }.onFailure { error ->
                                statusMessage = "Erreur: ${error.localizedMessage ?: "inconnue"}"
                            }
                            isSaving = false
                        }
                    }
                ) {
                    Text("Supprimer", color = NeonRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Annuler", color = TextGray)
                }
            }
        )
    }

    if (showCloudPicker) {
        AlertDialog(
            onDismissRequest = { showCloudPicker = false },
            containerColor = CardBg,
            title = { Text("Choisir une APK GitHub", color = TextWhite, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (githubConfig.owner.isBlank() || githubConfig.repo.isBlank() || githubConfig.token.isBlank()) {
                        Text("Renseigne owner, repo et token GitHub dans la carte du dessus.", color = TextGray)
                    } else if (isLoadingCloud) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = NeonBlue)
                            Text("Chargement...", color = TextGray)
                        }
                    } else if (cloudFiles.isEmpty()) {
                        Text("Aucun APK dans les releases publiées.", color = TextGray)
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
                    Text("Fermer", color = NeonBlue)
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

