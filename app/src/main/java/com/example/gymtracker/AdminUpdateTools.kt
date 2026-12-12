package com.example.gymtracker

import kotlinx.coroutines.tasks.await
import android.content.Context
import android.net.Uri
import com.google.firebase.Firebase
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val ADMIN_EMAILS_DOC = "app_config/admins"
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
        val empty = AdminUpdateConfig(defaultDraft(currentVersion), false, "", currentVersion, tr("Aucune"))
        if (!config.isComplete()) return@withContext empty
        val release = config.client().releases()
            .filter { !it.prerelease && !isDesktopReleaseTag(it.tag) && isSupportedAppVersion(it.tag) }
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
                release.draft -> tr("Brouillon")
                mode == AdminUpdateMode.Mandatory -> tr("Bloquante")
                else -> tr("Soft")
            }
        )
    }

    /** Crée ou met à jour la release du tag cible et la publie comme dernière version. */
    suspend fun saveDraft(currentVersion: String, draft: AdminUpdateDraft, config: GitHubConfig): Unit = withContext(Dispatchers.IO) {
        require(config.isComplete()) { tr("Renseigne owner, repo et token GitHub.") }
        val tag = normalizeAppVersionLabel(draft.targetVersion)
        require(isSupportedAppVersion(tag)) { tr("Version invalide. Utilise un format comme v4.1") }
        require(compareAppVersionLabels(tag, currentVersion) >= 0) {
            tr("La version cible doit être supérieure ou égale à la version actuelle.")
        }
        val client = config.client()
        val existing = client.releaseForTag(tag)
        val url = draft.downloadUrl.trim()
        // Un APK de cette release est retrouvé automatiquement ; seul un APK d'une autre release est mémorisé.
        val ownAsset = url.isBlank() || existing?.apks?.any { url.endsWith("/${it.name}") } == true
        require(url.isNotBlank() || existing?.apks?.isNotEmpty() == true) { tr("Ajoute l'APK avant de publier.") }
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
        require(config.isComplete()) { tr("Renseigne owner, repo et token GitHub.") }
        val client = config.client()
        client.releaseForTag(normalizeAppVersionLabel(targetVersion))?.let(client::deleteRelease)
        Unit
    }

    /** APK déjà attachés aux releases publiées. */
    suspend fun listCloudFiles(config: GitHubConfig): List<AdminCloudFile> = withContext(Dispatchers.IO) {
        if (!config.isComplete()) return@withContext emptyList()
        config.client().releases()
            .filter { !it.draft && !isDesktopReleaseTag(it.tag) }
            .flatMap { release -> release.apks.map { AdminCloudFile(it.name, "${release.tag}/${it.name}", it.downloadUrl) } }
    }

    /** Envoie l'APK dans la release du tag (créée en brouillon si besoin). */
    suspend fun uploadApk(context: Context, uri: Uri, config: GitHubConfig, releaseTag: String): AdminCloudFile =
        withContext(Dispatchers.IO) {
            require(config.isComplete()) { tr("Renseigne owner, repo et token GitHub.") }
            val tag = normalizeAppVersionLabel(releaseTag)
            require(isSupportedAppVersion(tag)) { tr("Version de release invalide.") }
            val apk = File.createTempFile("release-", ".apk", context.cacheDir)
            try {
                val input = context.contentResolver.openInputStream(uri) ?: error(tr("Impossible de lire le fichier sélectionné."))
                input.use { source -> apk.outputStream().use { source.copyTo(it) } }
                validateUpdateDownloadSize(apk.length())
                @Suppress("DEPRECATION")
                val archive = context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
                    ?: error(tr("Le fichier choisi n'est pas un APK valide."))
                check(archive.packageName == context.packageName) { tr("Cet APK n'est pas une version de Track.") }
                check(isTrackReleaseSigner(apkSignerSha256(context, apk.absolutePath))) {
                    tr("Cet APK n'est pas signé avec la clé de release de Track (track-release.jks). Envoi bloqué.")
                }
                check(compareAppVersionLabels(archive.versionName.orEmpty(), tag) == 0) {
                    tr("L'APK contient la version %s alors que la version cible est %s.", archive.versionName, tag)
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
