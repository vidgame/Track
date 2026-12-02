package com.example.gymtracker

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.firestore
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import java.io.InputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

private const val ADMIN_EMAILS_DOC = "app_config/admins"
private const val UPDATE_CONFIG_DOC_PUBLIC = "app_config/update"
private const val ADMIN_GITHUB_PREFS = "admin_github_prefs"
private const val KEY_GITHUB_OWNER = "github_owner"
private const val KEY_GITHUB_REPO = "github_repo"
private const val KEY_GITHUB_TOKEN = "github_token"
private const val GITHUB_API_VERSION = "2022-11-28"
private const val GITHUB_UPDATES_DIR = "app-updates"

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

private data class GitHubReleaseAsset(
    val id: Long,
    val name: String,
    val browserDownloadUrl: String
)

private data class GitHubRepoInfo(
    val defaultBranch: String
)

object AdminUpdateManager {
    suspend fun isAdminEmail(email: String): Boolean {
        val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return false
        if (email.isBlank() || user.isAnonymous || !user.isEmailVerified || user.email != email) return false
        val snapshot = Firebase.firestore.document(ADMIN_EMAILS_DOC).get(Source.SERVER).awaitTask()
        val emails = (snapshot.get("emails") as? List<*>)?.filterIsInstance<String>().orEmpty()
        // Match the deployed rules exactly; never show an admin role the server rejects.
        return email in emails
    }

    suspend fun loadConfig(currentVersion: String): AdminUpdateConfig {
        val snapshot = Firebase.firestore.document(UPDATE_CONFIG_DOC_PUBLIC).get(Source.SERVER).awaitTask()
        if (!snapshot.exists()) {
            return AdminUpdateConfig(
                draft = defaultDraft(currentVersion),
                exists = false,
                updatedByEmail = "",
                targetVersion = currentVersion,
                updateTypeLabel = "Aucune"
            )
        }

        val targetVersionFromDoc = snapshot.getString("targetVersion")?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let(::normalizeAppVersionLabel)
            ?: snapshot.getLong("targetVersionCode")?.toString()?.let(::normalizeAppVersionLabel)
        val updateType = snapshot.getString("updateType") ?: "soft"
        val targetVersion = targetVersionFromDoc ?: currentVersion
        val mode = if (updateType == "mandatory") AdminUpdateMode.Mandatory else AdminUpdateMode.Soft

        return AdminUpdateConfig(
            draft = AdminUpdateDraft(
                targetVersion = targetVersion,
                reminderDays = ((snapshot.getLong("recommendedReminderDays")?.toInt() ?: 3).coerceAtLeast(1)).toString(),
                title = snapshot.getString("title") ?: "Mise a jour disponible",
                message = snapshot.getString("message") ?: "Une nouvelle version est disponible.",
                whatsNew = snapshot.getString("whatsNew") ?: "",
                downloadUrl = snapshot.getString("downloadUrl") ?: "",
                mode = mode
            ),
            exists = true,
            updatedByEmail = snapshot.getString("updatedByEmail") ?: "",
            targetVersion = targetVersion,
            updateTypeLabel = if (mode == AdminUpdateMode.Mandatory) "Bloquante" else "Soft"
        )
    }

    suspend fun saveDraft(
        currentVersion: String,
        adminEmail: String,
        draft: AdminUpdateDraft
    ) {
        val targetVersion = normalizeAppVersionLabel(draft.targetVersion)
        require(isSupportedAppVersion(targetVersion)) { "Version invalide. Utilise un format comme v4.1" }
        require(compareAppVersionLabels(targetVersion, currentVersion) >= 0) {
            "La version cible doit etre superieure ou egale a la version actuelle."
        }
        val reminderDays = draft.reminderDays.toIntOrNull()?.coerceAtLeast(1) ?: 3

        val updatePayload = mutableMapOf<String, Any>(
            "recommendedReminderDays" to reminderDays,
            "downloadUrl" to draft.downloadUrl.trim(),
            "title" to draft.title.ifBlank { "Mise a jour disponible" },
            "message" to draft.message.ifBlank { "Une nouvelle version est disponible." },
            "whatsNew" to draft.whatsNew.trim(),
            "updatedAt" to FieldValue.serverTimestamp(),
            "updatedByEmail" to adminEmail,
            "currentVersion" to currentVersion,
            "targetVersion" to targetVersion
        )

        when (draft.mode) {
            AdminUpdateMode.Soft -> {
                updatePayload["updateType"] = "soft"
            }

            AdminUpdateMode.Mandatory -> {
                updatePayload["updateType"] = "mandatory"
            }
        }

        Firebase.firestore.document(UPDATE_CONFIG_DOC_PUBLIC).set(updatePayload).awaitTask()
    }

    suspend fun deleteDraft() {
        Firebase.firestore.document(UPDATE_CONFIG_DOC_PUBLIC).delete().awaitTask()
    }

    suspend fun listCloudFiles(config: GitHubConfig): List<AdminCloudFile> = coroutineScope {
        runCatching {
            val url = "https://api.github.com/repos/${encodePath(config.owner)}/${encodePath(config.repo)}/contents/${encodePath(GITHUB_UPDATES_DIR)}"
            val response = githubArrayRequest("GET", url, config.token) ?: return@runCatching emptyList()
            buildList {
                for (index in 0 until response.length()) {
                    val item = response.optJSONObject(index) ?: continue
                    if (item.optString("type") != "file") continue
                    add(
                        AdminCloudFile(
                            name = item.optString("name"),
                            path = item.optString("path"),
                            downloadUrl = item.optString("download_url")
                        )
                    )
                }
            }.sortedByDescending { it.name.lowercase() }
        }.getOrElse { emptyList() }
    }

    suspend fun uploadApk(
        context: Context,
        uri: Uri,
        @Suppress("UNUSED_PARAMETER") adminEmail: String,
        config: GitHubConfig,
        releaseTag: String
    ): AdminCloudFile {
        require(config.owner.isNotBlank()) { "Renseigne le owner GitHub." }
        require(config.repo.isNotBlank()) { "Renseigne le repo GitHub." }
        require(config.token.isNotBlank()) { "Renseigne le token GitHub." }
        require(releaseTag.isNotBlank()) { "Version de release invalide." }

        val fileName = context.queryDisplayName(uri)
            ?.takeIf { it.isNotBlank() }
            ?.sanitizeForStorage()
            ?: "update_${System.currentTimeMillis()}.apk"
        val baseAssetName = if (fileName.endsWith(".apk", ignoreCase = true)) fileName else "$fileName.apk"
        val assetName = "${System.currentTimeMillis()}_$baseAssetName"
        val repoInfo = getRepoInfo(config)
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: error("Impossible de lire le fichier selectionne.")
        val uploadedFile = uploadRepositoryFile(
            config = config,
            branch = repoInfo.defaultBranch,
            assetName = assetName,
            commitMessage = "Upload APK $releaseTag",
            inputStream = inputStream,
            cacheDir = context.cacheDir
        )

        return AdminCloudFile(
            name = uploadedFile.name,
            path = "$GITHUB_UPDATES_DIR/${uploadedFile.name}",
            downloadUrl = uploadedFile.browserDownloadUrl
        )
    }

    private suspend fun getRepoInfo(config: GitHubConfig): GitHubRepoInfo {
        val url = "https://api.github.com/repos/${encodePath(config.owner)}/${encodePath(config.repo)}"
        val response = githubJsonRequest("GET", url, config.token)
            ?: error("Impossible de lire les informations du depot GitHub.")
        return GitHubRepoInfo(
            defaultBranch = response.optString("default_branch").ifBlank { "main" }
        )
    }

    private suspend fun uploadRepositoryFile(
        config: GitHubConfig,
        branch: String,
        assetName: String,
        commitMessage: String,
        inputStream: InputStream,
        cacheDir: File
    ): GitHubReleaseAsset = withContext(Dispatchers.IO) {
        inputStream.use { input ->
            val payload = File.createTempFile("apk-upload-", ".json", cacheDir)
            try {
                payload.outputStream().buffered().use { writeApkUploadPayload(input, it, commitMessage, branch) }
                val path = "$GITHUB_UPDATES_DIR/$assetName"
                val url = "https://api.github.com/repos/${encodePath(config.owner)}/${encodePath(config.repo)}/contents/${encodePath(path)}"
                val connection = openGitHubConnection(url, config.token).apply {
                    requestMethod = "PUT"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setFixedLengthStreamingMode(payload.length())
                }
                try {
                    connection.outputStream.use { output -> payload.inputStream().use { it.copyTo(output) } }
                    val code = connection.responseCode
                    val response = connection.readResponseBody()
                    check(code in 200..299) { parseGitHubError(response, code) }
                    val content = JSONObject(response).optJSONObject("content")
                        ?: error("GitHub n'a pas retourne le contenu du fichier.")
                    GitHubReleaseAsset(0L, content.optString("name"), content.optString("download_url"))
                } finally { connection.disconnect() }
            } finally { payload.delete() }
        }
    }

    private suspend fun githubArrayRequest(
        method: String,
        url: String,
        token: String
    ): JSONArray? = withContext(Dispatchers.IO) {
        val connection = openGitHubConnection(url, token).apply {
            requestMethod = method
        }
        try {
            val code = connection.responseCode
            val response = connection.readResponseBody()
            when {
                code == 404 -> null
                code in 200..299 -> response.takeIf { it.isNotBlank() }?.let { JSONArray(it) }
                else -> throw IllegalStateException(parseGitHubError(response, code))
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseReleaseAsset(json: JSONObject): GitHubReleaseAsset {
        return GitHubReleaseAsset(
            id = json.optLong("id", 0L),
            name = json.optString("name"),
            browserDownloadUrl = json.optString("download_url").ifBlank {
                json.optString("browser_download_url")
            }
        )
    }

    private suspend fun githubJsonRequest(
        method: String,
        url: String,
        token: String,
        body: JSONObject? = null
    ): JSONObject? = withContext(Dispatchers.IO) {
        val connection = openGitHubConnection(url, token).apply {
            requestMethod = method
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                connection.outputStream.use { output ->
                    output.write(body.toString().toByteArray(StandardCharsets.UTF_8))
                }
            }
            val code = connection.responseCode
            val response = connection.readResponseBody()
            if (code in 200..299) {
                response.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
            } else {
                throw IllegalStateException(parseGitHubError(response, code))
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun openGitHubConnection(url: String, token: String): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", GITHUB_API_VERSION)
        }
    }

    private fun HttpURLConnection.readResponseBody(): String {
        val stream = if (responseCode in 200..299) inputStream else errorStream
        return stream?.bufferedReader()?.use { it.readText() }.orEmpty()
    }

    private fun parseGitHubError(response: String, code: Int): String {
        val message = runCatching {
            if (response.isBlank()) null else JSONObject(response).optString("message").takeIf { it.isNotBlank() }
        }.getOrNull()
        return when {
            message != null -> "GitHub ($code): $message"
            response.isNotBlank() -> "GitHub ($code): $response"
            else -> "GitHub ($code): reponse vide"
        }
    }

    private fun encodePath(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    fun defaultDraft(currentVersion: String): AdminUpdateDraft {
        return AdminUpdateDraft(
            targetVersion = currentVersion,
            reminderDays = "3",
            title = "Mise a jour disponible",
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
    var title by remember { mutableStateOf(TextFieldValue("Mise a jour disponible")) }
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
    var githubOwner by remember { mutableStateOf(githubPrefs.getString(KEY_GITHUB_OWNER, "").orEmpty()) }
    var githubRepo by remember { mutableStateOf(githubPrefs.getString(KEY_GITHUB_REPO, "").orEmpty()) }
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

    fun saveGithubConfig(tokenChanged: Boolean = false) {
        runCatching {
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
            runCatching {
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
        runCatching {
            AdminUpdateManager.loadConfig(currentAppVersion)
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
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (githubConfig.owner.isBlank() || githubConfig.repo.isBlank() || githubConfig.token.isBlank()) {
                statusMessage = "Renseigne owner, repo et token GitHub."
                isUploading = false
                return@launch
            }
            runCatching {
                AdminUpdateManager.uploadApk(
                    context = context,
                    uri = uri,
                    adminEmail = adminEmail,
                    config = githubConfig,
                    releaseTag = currentReleaseTag()
                )
            }.onSuccess { file ->
                downloadUrl = file.downloadUrl
                selectedCloudPath = file.path
                selectedCloudName = file.name
                statusMessage = "APK envoyee sur GitHub et selectionnee."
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
                    value = "Detectee sur le telephone admin: $currentAppVersion",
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
                            "Ce texte s'affichera automatiquement apres l'installation de la mise a jour.",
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
                            "L'APK est envoyee sur GitHub, puis l'URL et la version cible sont enregistrees dans Firestore.",
                            color = TextGray,
                            fontSize = 12.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = githubOwner,
                                onValueChange = {
                                    githubOwner = it
                                    saveGithubConfig()
                                },
                                label = { Text("Owner") },
                                singleLine = true,
                                colors = adminFieldColors(),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = githubRepo,
                                onValueChange = {
                                    githubRepo = it
                                    saveGithubConfig()
                                },
                                label = { Text("Repo") },
                                singleLine = true,
                                colors = adminFieldColors(),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = githubToken,
                            onValueChange = {
                                githubToken = it
                                  saveGithubConfig(tokenChanged = true)
                            },
                            label = { Text("Token GitHub") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = adminFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Le token doit avoir la permission Contents: write. Utilise un repo public si les utilisateurs doivent telecharger l'APK sans authentification.",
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
                                onClick = { apkPicker.launch(arrayOf("*/*")) },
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
                            if (downloadUrl.isBlank()) "Aucun fichier selectionne" else "Fichier GitHub pret a publier",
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
                    runCatching {
                        AdminUpdateManager.saveDraft(
                            currentVersion = currentAppVersion,
                            adminEmail = adminEmail,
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
                        statusMessage = "Mise a jour publiee."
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
            Text(if (hasExistingConfig) "Mettre a jour la publication" else "Publier la mise a jour", color = DarkBg, fontWeight = FontWeight.Bold)
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = CardBg,
            title = { Text("Supprimer la mise a jour ?", color = TextWhite, fontWeight = FontWeight.Bold) },
            text = { Text("Cette action retire totalement la demande de mise a jour pour les utilisateurs.", color = TextGray) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        isSaving = true
                        statusMessage = "Suppression..."
                        scope.launch {
                            runCatching {
                                AdminUpdateManager.deleteDraft()
                            }.onSuccess {
                                hasExistingConfig = false
                                existingLabel = "Aucune"
                                existingTarget = currentAppVersion
                                applyDraft(AdminUpdateManager.defaultDraft(currentAppVersion))
                                selectedCloudPath = ""
                                statusMessage = "Mise a jour supprimee."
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
                        Text("Aucun asset trouve sur la release GitHub.", color = TextGray)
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

private fun String.sanitizeForStorage(): String {
    return replace(Regex("[^A-Za-z0-9._-]"), "_")
}

private fun Context.queryDisplayName(uri: Uri): String? {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && cursor.moveToFirst()) {
            return cursor.getString(index)
        }
    }
    return uri.lastPathSegment
}

private fun Context.adminGithubPrefs(): SharedPreferences {
    return getSharedPreferences(ADMIN_GITHUB_PREFS, Context.MODE_PRIVATE)
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result -> if (cont.isActive) cont.resume(result) }
    addOnFailureListener { error -> if (cont.isActive) cont.resumeWithException(error) }
    addOnCanceledListener { if (cont.isActive) cont.cancel() }
}
