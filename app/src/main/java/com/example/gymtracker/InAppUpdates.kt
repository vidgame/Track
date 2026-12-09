package com.example.gymtracker

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.ActivityNotFoundException
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.content.edit
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.*

// --- Préférences des mises à jour (rappels, nouveautés) ---
private const val APP_PREFS_NAME = APP_PREFS
internal const val UPDATE_PREFS_KEY_LAST_VERSION = "update_reminder_last_version"
internal const val UPDATE_PREFS_KEY_LAST_SHOWN_AT = "update_reminder_last_shown_at"
internal const val UPDATE_PREFS_KEY_LAST_APP_VERSION = "update_last_app_version_seen"
internal const val UPDATE_PREFS_KEY_PENDING_WHATS_NEW_VERSION = "update_pending_whats_new_version"
internal const val UPDATE_PREFS_KEY_PENDING_WHATS_NEW_TEXT = "update_pending_whats_new_text"
internal const val UPDATE_PREFS_KEY_LAST_WHATS_NEW_VERSION = "update_last_whats_new_version"

internal enum class InAppUpdatePhase {
    Idle,
    Downloading,
    Installing,
    Failed
}

internal data class InAppUpdateDownloadState(
    val phase: InAppUpdatePhase = InAppUpdatePhase.Idle,
    val targetVersion: String = "",
    val progress: Float? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val message: String = ""
)

internal data class InstalledWhatsNew(
    val version: String,
    val content: String
)

private fun Context.updatePrefs(): SharedPreferences =
    getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE)

private fun Context.storePendingWhatsNew(info: AppUpdateInfo) {
    updatePrefs().edit {
        if (info.whatsNew.isBlank()) {
            remove(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_VERSION)
            remove(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_TEXT)
        } else {
            putString(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_VERSION, info.targetVersion)
            putString(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_TEXT, info.whatsNew.trim())
        }
    }
}

internal fun Context.readInstalledWhatsNew(): InstalledWhatsNew? {
    val prefs = updatePrefs()
    val pendingVersion = prefs.getString(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_VERSION, null)
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.let(::normalizeAppVersionLabel)
        .orEmpty()
    val pendingText = prefs.getString(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_TEXT, null)?.trim().orEmpty()
    if (pendingVersion.isBlank() || pendingText.isBlank()) return null

    val installedVersion = installedAppVersionCompat()
    val shownVersion = prefs.getString(UPDATE_PREFS_KEY_LAST_WHATS_NEW_VERSION, null)
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.let(::normalizeAppVersionLabel)
    if (shownVersion == pendingVersion) return null

    return when {
        compareAppVersionLabels(installedVersion, pendingVersion) >= 0 ->
            InstalledWhatsNew(version = pendingVersion, content = pendingText)
        else -> null
    }
}

internal fun Context.acknowledgeInstalledWhatsNew(version: String) {
    updatePrefs().edit {
        putString(UPDATE_PREFS_KEY_LAST_WHATS_NEW_VERSION, normalizeAppVersionLabel(version))
        remove(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_VERSION)
        remove(UPDATE_PREFS_KEY_PENDING_WHATS_NEW_TEXT)
    }
}

internal object InAppUpdateInstaller {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    var state by mutableStateOf(InAppUpdateDownloadState())
        private set

    private var downloadedApkFile: File? = null
    private var lastUpdateInfo: AppUpdateInfo? = null

    fun start(context: Context, info: AppUpdateInfo) {
        if (info.downloadUrl.isBlank()) {
            state = InAppUpdateDownloadState(
                phase = InAppUpdatePhase.Failed,
                targetVersion = info.targetVersion,
                message = tr("Lien de téléchargement manquant.")
            )
            return
        }
        if (state.phase == InAppUpdatePhase.Downloading) return

        lastUpdateInfo = info
        val appContext = context.applicationContext
        downloadedApkFile = null
        state = InAppUpdateDownloadState(
            phase = InAppUpdatePhase.Downloading,
            targetVersion = info.targetVersion,
            progress = 0f,
            message = tr("Téléchargement de %s…", info.targetVersion)
        )

        scope.launch {
            runCatchingCancellable {
                downloadApk(appContext, info).also { file ->
                    try {
                        validateUpdateApk(appContext, file, info.targetVersion)
                    } catch (error: Exception) {
                        file.delete()
                        throw error
                    }
                }
            }.onSuccess { file ->
                downloadedApkFile = file
                withContext(Dispatchers.Main) {
                    appContext.storePendingWhatsNew(info)
                    state = InAppUpdateDownloadState(
                        phase = InAppUpdatePhase.Installing,
                        targetVersion = info.targetVersion,
                        progress = 1f,
                        downloadedBytes = file.length(),
                        totalBytes = file.length(),
                        message = tr("Téléchargement terminé. Installation en attente.")
                    )
                    runCatchingCancellable { openInstaller(appContext, file) }
                        .onFailure { error ->
                            state = InAppUpdateDownloadState(
                                phase = InAppUpdatePhase.Failed,
                                targetVersion = info.targetVersion,
                                message = error.localizedMessage ?: tr("Impossible d'ouvrir l'installation.")
                            )
                        }
                }
            }.onFailure { error ->
                withContext(Dispatchers.Main) {
                    state = InAppUpdateDownloadState(
                        phase = InAppUpdatePhase.Failed,
                        targetVersion = info.targetVersion,
                        message = error.localizedMessage ?: tr("Échec du téléchargement.")
                    )
                }
            }
        }
    }

    fun retryInstall(context: Context) {
        val apkFile = downloadedApkFile
        if (apkFile == null || !apkFile.exists()) {
            lastUpdateInfo?.let { start(context, it) }
            return
        }
        runCatchingCancellable { openInstaller(context.applicationContext, apkFile) }
            .onSuccess { state = state.copy(phase = InAppUpdatePhase.Installing) }
            .onFailure { error ->
                state = state.copy(
                    phase = InAppUpdatePhase.Failed,
                    message = error.localizedMessage ?: tr("Impossible d'ouvrir l'installation.")
                )
            }
    }

    fun clear() {
        if (state.phase != InAppUpdatePhase.Downloading) {
            state = InAppUpdateDownloadState()
        }
    }

    private suspend fun downloadApk(context: Context, info: AppUpdateInfo): File {
        validateUpdateDownloadUrl(info.downloadUrl)
        val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetFile = File(updateDir, "track_${sanitizeVersionForFileName(info.targetVersion)}.apk")
        val tempFile = File(updateDir, "${targetFile.name}.part")

        val connection = (URL(info.downloadUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15000
            readTimeout = 30000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "Track-Update")
        }

        try {
            connection.connect()
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException(tr("Téléchargement GitHub impossible (%s).", connection.responseCode))
            }
            val totalBytes = connection.contentLengthLong
            validateUpdateDownloadSize(totalBytes)
            var downloadedBytes = 0L
            var lastProgressAt = android.os.SystemClock.elapsedRealtime()
            suspend fun updateProgress() = withContext(Dispatchers.Main) {
                state = state.copy(
                    phase = InAppUpdatePhase.Downloading,
                    targetVersion = info.targetVersion,
                    progress = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null,
                    downloadedBytes = downloadedBytes,
                    totalBytes = totalBytes,
                    message = tr("Téléchargement de %s…", info.targetVersion)
                )
            }
            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        validateUpdateDownloadSize(downloadedBytes + bytesRead)
                        output.write(buffer, 0, bytesRead)
                        downloadedBytes += bytesRead
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastProgressAt >= 150L) {
                            updateProgress()
                            lastProgressAt = now
                        }
                    }
                    output.flush()
                }
            }
            check(totalBytes < 0 || downloadedBytes == totalBytes) { tr("Téléchargement incomplet. Réessaie.") }
            updateProgress()
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        } finally {
            connection.disconnect()
        }

        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
            throw IllegalStateException(tr("Impossible de finaliser le fichier de mise à jour."))
        }
        return targetFile
    }

    private fun validateUpdateApk(context: Context, apkFile: File, targetVersion: String) {
        validateUpdateSignature(context, apkFile.absolutePath)
        @Suppress("DEPRECATION")
        val archive = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            ?: error(tr("Le fichier téléchargé n'est pas un APK valide."))
        check(archive.packageName == context.packageName) {
            tr("Le fichier téléchargé ne correspond pas à Track.")
        }
        val archiveVersion = archive.versionName.orEmpty()
        check(isSupportedAppVersion(archiveVersion) &&
            compareAppVersionLabels(archiveVersion, targetVersion) == 0) {
            tr("L'APK téléchargé contient la version %s au lieu de %s. Un APK compilé avec la bonne version doit être publié.", archiveVersion, targetVersion)
        }
        check(compareAppVersionLabels(archiveVersion, context.installedAppVersionCompat()) > 0) {
            tr("Cet APK ne contient pas une version plus récente de Track.")
        }
    }

    private fun openInstaller(context: Context, apkFile: File) {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(installIntent)
        } catch (error: ActivityNotFoundException) {
            throw IllegalStateException(tr("Aucun installateur Android n'a été trouvé."), error)
        }
    }

    private fun sanitizeVersionForFileName(version: String): String {
        return normalizeAppVersionLabel(version)
            .replace('.', '_')
            .replace(Regex("[^a-zA-Z0-9_]+"), "")
            .ifBlank { "update" }
    }
}
