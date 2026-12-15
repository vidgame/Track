package com.example.gymtracker

import kotlinx.coroutines.tasks.await

import android.accounts.Account
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PersistableBundle
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class DriveMediaState(
    val connected: Boolean, val automatic: Boolean, val message: String, val running: Boolean,
    val includeVideos: Boolean, val allowMobileData: Boolean,
    val pendingRecovery: List<DriveMediaArchive> = emptyList()
)

internal fun driveMediaEligible(isVideo: Boolean, includeVideos: Boolean) = !isVideo || includeVideos
internal fun driveNetworkEligible(isMetered: Boolean, isCellular: Boolean, isVpn: Boolean) =
    !isMetered && !isCellular && !isVpn

internal fun driveMediaFingerprint(item: SetMedia): String =
    MessageDigest.getInstance("SHA-256").digest(item.json().toString().toByteArray()).joinToString("") { "%02x".format(it) }

/**
 * SHA-256 of a media file, re-read only when its size or modification date changes.
 * Without a cache, every automatic pass re-read every media file (up to gigabytes).
 */
internal fun cachedMediaSha256(file: File, cacheKey: String, cache: SharedPreferences?): String {
    val signature = "${file.length()}:${file.lastModified()}"
    cache?.getString(cacheKey, null)?.let { saved ->
        if (saved.substringBeforeLast(':') == signature) return saved.substringAfterLast(':')
    }
    return mediaSha256(file).also { digest -> cache?.edit()?.putString(cacheKey, "$signature:$digest")?.apply() }
}

internal fun prepareDriveMediaBackup(
    store: SetMediaStore, owner: String, item: SetMedia, gymPrefs: SharedPreferences, hashCache: SharedPreferences? = null
): SetMedia {
    val digest = cachedMediaSha256(store.file(owner, item), "hash:$owner:${item.id}", hashCache)
    check(item.sha256 == null || item.sha256 == digest) { tr("Média local endommagé : sauvegarde suspendue.") }
    // An imported favorite may not have a local preference yet (for example if
    // its workout has not been restored). Absence is not an explicit unfavorite.
    return item.copy(favoriteAtBackup = gymPrefs.getBoolean("fav_${item.record.id}", item.favoriteAtBackup), sha256 = digest)
}

internal const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

internal object DriveMediaBackup {
    private val operationMutex = Mutex()
    val states = MutableStateFlow<Map<String, DriveMediaState>>(emptyMap())
    private fun prefs(context: Context) = context.getSharedPreferences("drive_media_backup", Context.MODE_PRIVATE)
    private fun key(owner: String, field: String) = "$owner:$field"
    private fun jobId(owner: String) = 1_070_000 + Math.floorMod(owner.hashCode(), 1_000_000)
    private fun scheduler(context: Context) = context.getSystemService(JobScheduler::class.java)

    fun state(context: Context, owner: String): DriveMediaState {
        val prefs = prefs(context)
        return DriveMediaState(prefs.getBoolean(key(owner, "connected"), false),
            prefs.getBoolean(key(owner, "automatic"), false), prefs.getString(key(owner, "message"), "") ?: "",
            states.value[owner]?.running == true, prefs.getBoolean(key(owner, "includeVideos"), true),
            prefs.getBoolean(key(owner, "allowMobileData"), true), recoveryArchives(context, owner, "pendingRecovery"))
    }

    private fun recoveryArchives(context: Context, owner: String, field: String): List<DriveMediaArchive> = runCatchingCancellable {
        val array = org.json.JSONArray(prefs(context).getString(key(owner, field), "[]"))
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            DriveMediaArchive(item.getString("fileId"), item.getString("mediaId"), item.getLong("modifiedAt"), item.getLong("size"))
        }.filter(::validDriveMediaArchive)
    }.getOrDefault(emptyList())

    private fun saveRecoveryArchives(context: Context, owner: String, field: String, archives: List<DriveMediaArchive>) {
        val array = org.json.JSONArray(archives.map { item ->
            JSONObject().put("fileId", item.fileId).put("mediaId", item.mediaId)
                .put("modifiedAt", item.modifiedAt).put("size", item.size)
        })
        check(prefs(context).edit().putString(key(owner, field), array.toString()).commit())
    }

    /** Consent is limited to the exact archive versions shown by the detection. */
    @Synchronized
    fun approveRecovery(context: Context, owner: String, displayed: List<DriveMediaArchive>) {
        if (FirebaseAuth.getInstance().currentUser?.uid != owner || owner == GUEST_ACCOUNT) return
        val pending = recoveryArchives(context, owner, "pendingRecovery")
        val selected = pending.filter { it in displayed }
        if (selected.isEmpty()) return
        saveRecoveryArchives(context, owner, "approvedRecovery",
            (recoveryArchives(context, owner, "approvedRecovery") + selected).distinct())
        saveRecoveryArchives(context, owner, "pendingRecovery", pending - selected.toSet())
        schedule(context, owner, manual = false, recoveryOnly = true)
    }

    fun request(email: String): AuthorizationRequest = AuthorizationRequest.builder()
        .setAccount(Account(email, "com.google"))
        .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE))).build()

    fun connect(context: Context, owner: String, automatic: Boolean, manual: Boolean = true) {
        check(FirebaseAuth.getInstance().currentUser?.uid == owner) { tr("Le compte Track a changé. Réessaie.") }
        prefs(context).edit().putBoolean(key(owner, "connected"), true)
            .putBoolean(key(owner, "automatic"), automatic).apply()
        schedule(context, owner, manual = manual)
    }

    fun requestRecovery(context: Context, owner: String) {
        check(owner != GUEST_ACCOUNT && FirebaseAuth.getInstance().currentUser?.uid == owner) { tr("Le compte Track a changé. Réessaie.") }
        prefs(context).edit().putBoolean(key(owner, "connected"), true).apply()
        schedule(context, owner, manual = false, recoveryOnly = true, restoreMissing = true)
    }

    fun disableAutomatic(context: Context, owner: String) {
        prefs(context).edit().putBoolean(key(owner, "automatic"), false).apply()
        val pending = scheduler(context).getPendingJob(jobId(owner))
        if (pending != null && !pending.extras.getBoolean("manual")) scheduler(context).cancel(jobId(owner))
        status(context, owner, tr("Sauvegarde automatique désactivée."))
    }

    fun setIncludeVideos(context: Context, owner: String, enabled: Boolean) =
        updatePreference(context, owner, "includeVideos", enabled)

    fun setAllowMobileData(context: Context, owner: String, enabled: Boolean) =
        updatePreference(context, owner, "allowMobileData", enabled)

    private fun updatePreference(context: Context, owner: String, field: String, enabled: Boolean) {
        prefs(context).edit().putBoolean(key(owner, field), enabled).apply()
        synchronized(this) { states.value = states.value + (owner to state(context, owner)) }
        // Replacing a scheduled job also stops an active one and applies the new constraints.
        val pending = scheduler(context).getPendingJob(jobId(owner))
        val recovery = scheduler(context).getPendingJob(jobId(owner) + 1_000_000)
        if (pending != null) schedule(context, owner, manual = pending.extras.getBoolean("manual"))
        else if (recovery != null) {
            schedule(context, owner, manual = false, recoveryOnly = true, restoreMissing = recovery.extras.getBoolean("restoreMissing"))
        }
        else scheduleIfEnabled(context, owner)
    }

    fun status(context: Context, owner: String, message: String, running: Boolean = false, reconnect: Boolean = false) {
        val editor = prefs(context).edit().putString(key(owner, "message"), message)
        if (reconnect) editor.putBoolean(key(owner, "connected"), false)
        editor.apply()
        synchronized(this) { states.value = states.value + (owner to state(context, owner).copy(message = message, running = running)) }
    }

    fun scheduleIfEnabled(context: Context, owner: String) {
        // Scheduling must never make a successfully saved local attachment fail.
        runCatchingCancellable {
            val settings = state(context, owner)
            if (settings.connected && settings.automatic && FirebaseAuth.getInstance().currentUser?.uid == owner) {
                schedule(context, owner, manual = false)
            }
        }.onFailure { runCatchingCancellable { status(context, owner, tr("Envoi non planifié. Réessaie avec le bouton Google Drive.")) } }
    }

    fun scheduleRecovery(context: Context, owner: String) {
        if (FirebaseAuth.getInstance().currentUser?.uid != owner || owner == GUEST_ACCOUNT) return
        val jobs = scheduler(context)
        if (jobs.getPendingJob(jobId(owner)) != null || jobs.getPendingJob(jobId(owner) + 1_000_000) != null) return
        schedule(context, owner, manual = false, recoveryOnly = true)
    }

    private fun schedule(context: Context, owner: String, manual: Boolean, recoveryOnly: Boolean = false, restoreMissing: Boolean = false) {
        val user = FirebaseAuth.getInstance().currentUser
        if (user?.uid != owner || user.email.isNullOrBlank()) return
        val extras = PersistableBundle().apply {
            putString("owner", owner); putString("email", user.email); putBoolean("manual", manual); putBoolean("recoveryOnly", recoveryOnly)
            putBoolean("restoreMissing", restoreMissing)
        }
        fun build(userInitiated: Boolean) = JobInfo.Builder(jobId(owner) + if (recoveryOnly) 1_000_000 else 0, ComponentName(context, DriveMediaBackupJobService::class.java))
            .setExtras(extras).setRequiredNetworkType(if (state(context, owner).allowMobileData) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED).setPersisted(true)
            .setBackoffCriteria(60_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .apply { if (userInitiated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) setUserInitiated(true) }
            .build()
        // Android 14+ : un envoi lancé par l'utilisateur devient un « user-initiated data
        // transfer job », que le système n'interrompt pas au bout de 10 minutes. Il n'est
        // accepté que si l'app est visible : sinon, on retombe sur un job classique.
        val result = if (manual && !recoveryOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try { scheduler(context).schedule(build(userInitiated = true)) }
            catch (_: RuntimeException) { scheduler(context).schedule(build(userInitiated = false)) }
        } else scheduler(context).schedule(build(userInitiated = false))
        status(context, owner, if (result == JobScheduler.RESULT_SUCCESS) {
            if (recoveryOnly) tr("Vérification des médias sur Google Drive…") else tr("En attente de synchronisation Google Drive…")
        } else tr("Synchronisation non planifiée. Réessaie."))
    }

    /** Account deletion: stop its jobs and forget its Drive settings on this device. */
    fun forgetAccount(context: Context, owner: String) {
        scheduler(context).allPendingJobs.filter { it.service.className == DriveMediaBackupJobService::class.java.name && it.extras.getString("owner") == owner }
            .forEach { scheduler(context).cancel(it.id) }
        val prefs = prefs(context)
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith("$owner:") || it.startsWith("hash:$owner:") }.forEach(editor::remove)
        editor.apply()
        synchronized(this) { states.value = states.value - owner }
    }

    fun cancelOtherAccounts(context: Context, activeOwner: String?) {
        scheduler(context).allPendingJobs.filter { it.service.className == DriveMediaBackupJobService::class.java.name && it.extras.getString("owner") != activeOwner }
            .forEach { scheduler(context).cancel(it.id) }
    }

    suspend fun upload(context: Context, owner: String, email: String, manual: Boolean, recoveryOnly: Boolean = false, restoreMissing: Boolean = false) = operationMutex.withLock {
        fun checkAccount() {
            val current = FirebaseAuth.getInstance().currentUser
            if (current?.uid != owner || current.email?.equals(email, ignoreCase = true) != true) throw CancellationException(tr("Compte déconnecté : synchronisation suspendue."))
            if (!manual && !recoveryOnly && !state(context, owner).automatic) throw CancellationException("Automatique désactivé")
        }
        fun checkNetwork() {
            if (!state(context, owner).allowMobileData) {
                val manager = context.getSystemService(ConnectivityManager::class.java)
                val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
                // A VPN may hide a cellular connection, so wait until it is disconnected.
                if (capabilities == null || !driveNetworkEligible(manager.isActiveNetworkMetered,
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN))) throw DriveNetworkRestricted()
            }
        }
        checkAccount()
        checkNetwork()
        status(context, owner, tr("Connexion à Google Drive…"), running = true)
        val authorization = Identity.getAuthorizationClient(context).authorize(request(email)).await()
        if (authorization.hasResolution() || authorization.accessToken.isNullOrBlank()) {
            status(context, owner, tr("Autorise Google Drive pour récupérer et sauvegarder tes médias."), reconnect = true)
            return@withLock
        }
        check(authorization.toGoogleSignInAccount()?.email?.equals(email, ignoreCase = true) != false) { tr("Compte Google Drive différent du compte Track.") }
        checkAccount()
        prefs(context).edit().putBoolean(key(owner, "connected"), true).apply()
        val api = DriveMediaApi(authorization.accessToken!!) { checkAccount(); checkNetwork() }
        val store = SetMediaStore.get(context)
        val candidates = missingDriveMediaArchives(owner, api.archives(owner), store)
        checkAccount()
        val approved = synchronized(this) {
            // Only the explicit menu action authorizes newly detected archives for this job.
            // Startup detection and ordinary backups still require the existing prompt.
            val approved = if (recoveryOnly && restoreMissing) candidates
                else recoveryArchives(context, owner, "approvedRecovery").filter { it in candidates }
            if (recoveryOnly && restoreMissing) saveRecoveryArchives(context, owner, "approvedRecovery", approved)
            saveRecoveryArchives(context, owner, "pendingRecovery", candidates - approved.toSet())
            approved
        }
        status(context, owner, tr("Vérification des médias Drive…"), running = true)
        val recovery = recoverDriveMedia(context, owner, api, store, ::checkAccount, approved) { count ->
            status(context, owner, tr("Récupération des médias Drive · %s récupéré(s)…", count), running = true)
        }
        checkAccount()
        synchronized(this) {
            saveRecoveryArchives(context, owner, "approvedRecovery",
                recoveryArchives(context, owner, "approvedRecovery") - approved.toSet())
        }
        // Photos de physique : envoi, mise à la corbeille et récupération dans « Track - Médias/Photos de physique ».
        // Synchronisées en dernier, une fois les médias des séries traités : un problème sur ces photos ne
        // retarde ni ne bloque la sauvegarde des autres médias. Une erreur réseau passagère est renvoyée pour
        // que le job soit relancé (les médias déjà envoyés ne le sont pas une seconde fois) ; une erreur
        // définitive est seulement signalée. Les écritures sur Drive ne se font que si l'utilisateur les a
        // permises (envoi manuel ou automatique).
        suspend fun done(message: String) {
            val physique = try {
                syncPhysique(context, owner, api, ::checkAccount, writes = manual || state(context, owner).automatic)
            } catch (e: CancellationException) { throw e }
            catch (e: DriveHttpError) {
                if (e.retry) throw e
                CrashReporting.recordNonFatal(context, "Photos de physique (Drive)", e)
                null
            }
            catch (e: IOException) { throw e }
            catch (e: Exception) {
                CrashReporting.recordNonFatal(context, "Photos de physique (Drive)", e)
                null
            }
            val physiqueNote = when {
                physique == null -> tr(" · Photos de physique : synchronisation interrompue.")
                physique.uploaded > 0 || physique.downloaded > 0 ->
                    tr(" · Photos de physique : %s envoyée(s), %s récupérée(s).", physique.uploaded, physique.downloaded)
                else -> ""
            }
            checkAccount()
            status(context, owner, message + physiqueNote)
        }
        val recoveryMessage = when {
            state(context, owner).pendingRecovery.isNotEmpty() ->
                tr("%s média(s) trouvé(s) sur Drive : confirmation requise pour les réimporter.", state(context, owner).pendingRecovery.map { it.mediaId }.distinct().size)
            recovery.missing > 0 -> tr("%s média(s) récupéré(s) · %s média(s) indisponible(s) ou en conflit.", recovery.restored, recovery.missing)
            recovery.restored > 0 -> tr("%s média(s) récupéré(s) depuis Google Drive.", recovery.restored)
            else -> tr("Vérification terminée : aucun média manquant trouvé sur Drive.")
        }
        if (recoveryOnly) { done(recoveryMessage); return@withLock }
        val settings = prefs(context)
        val gymPrefs = context.appPrefs()
        val allItems = store.snapshot(owner)
        val items = allItems.filter { store.file(owner, it).exists() && driveMediaEligible(it.isVideo, state(context, owner).includeVideos) }
            .map { item -> prepareDriveMediaBackup(store, owner, item, gymPrefs, settings) }
        if (items.isEmpty()) {
            done(recoveryMessage + if (allItems.isEmpty()) tr(" Aucun média local à envoyer.") else tr(" Aucun média local disponible à envoyer."))
            return@withLock
        }
        val folder = api.folder(owner)
        // Un seul listage du dossier remplace une requête Drive par média. Il n'est fait
        // que si au moins un média doit être vérifié.
        val driveVersions by lazy { api.mediaVersions(folder) }
        var sent = 0
        items.forEachIndexed { index, item ->
            currentCoroutineContext().ensureActive()
            checkAccount()
            if (item.isVideo && !state(context, owner).includeVideos) return@forEachIndexed
            val fingerprint = driveMediaFingerprint(item)
            val savedKey = key(owner, "saved:${item.id}")
            if (!manual && settings.getString(savedKey, null) == fingerprint) return@forEachIndexed
            status(context, owner, tr("Vérification des sauvegardes · %s/%s", index + 1, items.size), running = true)
            // Each distinct version gets its own file. Existing Drive copies are never overwritten.
            val existing = driveVersions[item.id to fingerprint]
            if (existing?.optJSONObject("appProperties")?.optString("trackVersion") != fingerprint) {
                status(context, owner, tr("Préparation du média · %s/%s", index + 1, items.size), running = true)
                val ownerTag = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }
                val cache = File(context.cacheDir, "drive-media/$ownerTag").apply { check(mkdirs() || isDirectory) }
                val archive = File(cache, "${item.id}-$fingerprint.zip")
                val sessionKey = key(owner, "session:${item.id}:$fingerprint")
                if (!archive.exists()) {
                    // A server session can only resume against the exact same archive bytes.
                    settings.edit().remove(sessionKey).commit()
                    cache.listFiles()?.filter { it.name.startsWith("${item.id}-") }?.forEach { it.delete() }
                    val partial = File.createTempFile("preparing-", ".zip", cache)
                    try {
                        store.export(owner, Uri.fromFile(partial), false, onlyIds = setOf(item.id)) { item }
                        check(partial.renameTo(archive)) { tr("Impossible de préparer la sauvegarde Drive.") }
                    } finally { partial.delete() }
                }
                val date = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(item.record.date))
                val metadata = JSONObject().put("name", "${item.exercise.name.take(60)} - $date - ${item.id.take(8)}.zip")
                    .put("mimeType", "application/zip")
                    .put("appProperties", JSONObject().put("trackMedia", item.id).put("trackVersion", fingerprint))
                if (existing == null) metadata.put("parents", org.json.JSONArray(listOf(folder)))
                status(context, owner, tr("Envoi vers Drive · %s/%s", index + 1, items.size), running = true)
                api.upload(archive, metadata, existing?.getString("id"), {
                    checkAccount()
                    checkNetwork()
                    if (item.isVideo && !state(context, owner).includeVideos) throw DrivePreferencesChanged()
                },
                    settings.getString(sessionKey, null)) { session -> settings.edit().putString(sessionKey, session).commit() }
                settings.edit().remove(sessionKey).commit()
                archive.delete()
                sent++
            }
            // Persist each success so a later attempt sends only pending or changed media.
            settings.edit().putString(savedKey, fingerprint).commit()
        }
        checkAccount()
        val date = SimpleDateFormat(tr("dd/MM 'à' HH:mm"), uiLocale()).format(Date())
        done(if (recovery.restored > 0 || recovery.missing > 0) recoveryMessage
            else if (sent == 0) tr("Tous les médias sont déjà sauvegardés.") else tr("Sauvegarde Drive à jour · %s", date))
    }
}


internal data class PhysiqueDriveResult(val uploaded: Int, val downloaded: Int, val removed: Int)

/**
 * Synchronise les photos de physique avec le Google Drive de l'utilisateur. Sans [writes], rien
 * n'est envoyé ni mis à la corbeille : seules les photos de Drive manquantes sont récupérées.
 */
private suspend fun syncPhysique(
    context: Context, owner: String, api: DriveMediaApi, checkAccount: () -> Unit, writes: Boolean
): PhysiqueDriveResult {
    val store = PhysiquePhotoStore.get(context)
    checkAccount()
    val plan = planPhysiqueDriveSync(store.snapshot(owner), api.physiqueFiles(owner))
    store.markUploaded(owner, plan.markUploaded)
    store.removeLocal(owner, plan.removeLocal)
    var uploaded = 0
    var downloaded = 0
    if (writes) {
        for ((photoId, fileIds) in plan.trash) {
            currentCoroutineContext().ensureActive()
            checkAccount()
            fileIds.forEach { api.trash(it) }
            store.forgetDeleted(owner, setOf(photoId))
        }
        if (plan.upload.isNotEmpty()) {
            val folder = api.physiqueFolder(owner)
            val sessions = context.getSharedPreferences("drive_media_backup", Context.MODE_PRIVATE)
            plan.upload.forEachIndexed { index, photo ->
                currentCoroutineContext().ensureActive()
                checkAccount()
                val file = store.file(owner, photo)
                // Supprimée pendant la synchronisation : elle sera traitée la prochaine fois.
                if (!file.isFile || store.snapshot(owner).none { it.id == photo.id && !it.pendingDeletion }) return@forEachIndexed
                DriveMediaBackup.status(context, owner, tr("Photos de physique · envoi %s/%s", index + 1, plan.upload.size), running = true)
                val date = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ROOT).format(Date(photo.takenAt))
                val metadata = JSONObject().put("name", "${tr("Physique")} - $date - ${photo.id.take(8)}.jpg")
                    .put("mimeType", "image/jpeg")
                    .put("parents", org.json.JSONArray(listOf(folder)))
                    .put("appProperties", JSONObject().put("trackPhysique", photo.id)
                        .put("trackPhysiqueOwner", driveOwnerTag(owner))
                        .put("trackTakenAt", photo.takenAt.toString())
                        .put("trackFromImport", if (photo.takenAtFromImport) "1" else "0"))
                val sessionKey = "$owner:physique-session:${photo.id}"
                api.upload(file, metadata, null, checkAccount, sessions.getString(sessionKey, null), contentType = "image/jpeg") { session ->
                    sessions.edit().putString(sessionKey, session).commit()
                }
                sessions.edit().remove(sessionKey).commit()
                store.markUploaded(owner, setOf(photo.id))
                uploaded++
            }
        }
    }
    if (plan.download.isNotEmpty()) {
        val directory = File(context.cacheDir, "drive-physique").apply { check(mkdirs() || isDirectory) }
        plan.download.forEachIndexed { index, remote ->
            currentCoroutineContext().ensureActive()
            checkAccount()
            DriveMediaBackup.status(context, owner, tr("Photos de physique · récupération %s/%s", index + 1, plan.download.size), running = true)
            val partial = File.createTempFile("physique-", ".jpg", directory)
            try {
                try { api.download(DriveMediaArchive(remote.fileId, remote.photoId, 0L, remote.size), partial, checkAccount) }
                catch (e: DriveHttpError) { if (e.status == 404) return@forEachIndexed else throw e }
                val added = try { store.importFromDrive(owner, remote, partial) }
                    catch (e: CancellationException) { throw e }
                    catch (e: IOException) { throw e }
                    catch (_: Exception) { false } // Fichier Drive qui n'est pas une image valide : ignoré.
                if (added) downloaded++
            } finally { partial.delete() }
        }
    }
    return PhysiqueDriveResult(uploaded, downloaded, plan.removeLocal.size)
}

internal fun driveOwnerTag(owner: String): String =
    MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }

internal class DriveHttpError(val status: Int, val retry: Boolean, message: String) : IOException(message)
private class DriveNetworkRestricted : IOException()
private class DrivePreferencesChanged : IOException()

internal class DriveMediaApi(private val token: String,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val checkNetwork: () -> Unit
) : DriveRecoverySource {
    private fun connection(url: String, method: String): HttpURLConnection {
        checkNetwork()
        return openConnection(URL(url)).apply {
            requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") setRequestProperty("X-HTTP-Method-Override", "PATCH")
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $token")
        }
    }

    private fun verify(connection: HttpURLConnection): Int {
        val code = connection.responseCode
        if (code in 200..299 || code == 308) return code
        val detail = connection.errorStream?.bufferedReader()?.use { it.readText().take(8_000) }.orEmpty()
        val message = when {
            code == 401 -> tr("Renouvellement de l’accès Google Drive : l’envoi sera réessayé.")
            detail.contains("accessNotConfigured") || detail.contains("SERVICE_DISABLED") -> tr("L’API Google Drive doit être activée pour Track dans le projet Google Cloud.")
            detail.contains("storageQuotaExceeded") -> tr("Ton Google Drive est plein. Libère de l’espace puis réessaie.")
            code == 403 -> tr("Google Drive a refusé l’accès. Vérifie l’autorisation et l’espace disponible.")
            code == 400 && connection.requestMethod == "GET" -> tr("Google Drive a refusé la recherche ou la lecture des sauvegardes (code 400). Réessaie après mise à jour de Track.")
            code == 429 || code >= 500 -> tr("Google Drive est temporairement indisponible. L’envoi sera réessayé.")
            else -> tr("L’envoi sur Google Drive a échoué (code %s).", code)
        }
        throw DriveHttpError(code, code == 401 || code == 429 || code >= 500 || detail.contains("rateLimitExceeded"), message)
    }

    private fun json(url: String, method: String = "GET", body: JSONObject? = null): JSONObject {
        val connection = connection(url, method)
        try {
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            verify(connection)
            return connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally { connection.disconnect() }
    }

    fun find(query: String): JSONObject? {
        val encoded = URLEncoder.encode("trashed=false and ($query)", "UTF-8")
        return json("https://www.googleapis.com/drive/v3/files?q=$encoded&fields=files(id,appProperties)&pageSize=1")
            .getJSONArray("files").optJSONObject(0)
    }

    fun findMediaVersion(folder: String, mediaId: String, fingerprint: String): JSONObject? =
        find("'$folder' in parents and appProperties has { key='trackMedia' and value='$mediaId' } and appProperties has { key='trackVersion' and value='$fingerprint' }")

    /** Versions déjà présentes dans le dossier, indexées par (média, version). */
    fun mediaVersions(folder: String): Map<Pair<String, String>, JSONObject> {
        require(folder.matches(Regex("[A-Za-z0-9_-]{1,256}")))
        return listAll("'$folder' in parents and mimeType='application/zip'").mapNotNull { file ->
            val properties = file.optJSONObject("appProperties") ?: return@mapNotNull null
            val media = properties.optString("trackMedia").ifEmpty { return@mapNotNull null }
            val version = properties.optString("trackVersion").ifEmpty { return@mapNotNull null }
            (media to version) to file
        }.toMap()
    }

    private fun listAll(query: String, includeTrashed: Boolean = false): List<JSONObject> {
        val rows = mutableListOf<JSONObject>()
        val seenTokens = mutableSetOf<String>()
        var token: String? = null
        val filter = if (includeTrashed) query else "trashed=false and ($query)"
        do {
            val url = "https://www.googleapis.com/drive/v3/files?q=${URLEncoder.encode(filter, "UTF-8")}" +
                "&fields=nextPageToken,incompleteSearch,files(id,appProperties,size,modifiedTime,trashed,explicitlyTrashed)&pageSize=1000&orderBy=modifiedTime%20desc" +
                (token?.let { "&pageToken=${URLEncoder.encode(it, "UTF-8")}" } ?: "")
            val page = json(url)
            check(!page.optBoolean("incompleteSearch", false)) { tr("Recherche Drive incomplète. Réessaie.") }
            val files = page.optJSONArray("files") ?: org.json.JSONArray()
            for (index in 0 until files.length()) rows += files.getJSONObject(index)
            require(rows.size <= 20_000) { tr("Trop d'archives Drive à examiner en une fois.") }
            token = page.optString("nextPageToken").takeIf { it.isNotEmpty() }
            require(token == null || seenTokens.add(token)) { tr("Pagination Drive incohérente.") }
        } while (token != null)
        return rows
    }

    override fun archives(owner: String): List<DriveMediaArchive> {
        val tag = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }
        val folders = listAll("mimeType='application/vnd.google-apps.folder' and appProperties has { key='trackOwner' and value='$tag' }")
        val result = mutableListOf<DriveMediaArchive>()
        folders.forEach { folder ->
            val id = folder.getString("id")
            require(id.matches(Regex("[A-Za-z0-9_-]{1,256}")))
            // List the folder's ZIPs, then validate Track metadata locally. A key-only
            // appProperties search can be rejected by Drive before any import is offered.
            listAll("'$id' in parents and mimeType='application/zip'").forEach { item ->
                val archive = DriveMediaArchive(item.getString("id"), item.optJSONObject("appProperties")?.optString("trackMedia").orEmpty(),
                    runCatchingCancellable { java.time.Instant.parse(item.getString("modifiedTime")).toEpochMilli() }.getOrDefault(0L), item.optString("size").toLongOrNull() ?: -1L)
                if (validDriveMediaArchive(archive)) result += archive
                require(result.size <= 20_000) { tr("Trop d'archives Drive à examiner en une fois.") }
            }
        }
        return result.distinctBy { it.fileId }
    }

    override suspend fun download(archive: DriveMediaArchive, destination: File, checkAccount: () -> Unit) {
        require(validDriveMediaArchive(archive)) { tr("Archive Drive invalide.") }
        checkAccount()
        val connection = connection("https://www.googleapis.com/drive/v3/files/${archive.fileId}?alt=media", "GET")
        try {
            check(verify(connection) == 200) { tr("Téléchargement Drive incomplet.") }
            val length = connection.contentLengthLong
            require(length < 0 || length == archive.size) { tr("La taille de l'archive Drive a changé.") }
            var total = 0L
            connection.inputStream.use { input -> destination.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    checkAccount(); checkNetwork()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= archive.size && total <= MAX_DRIVE_MEDIA_ARCHIVE_BYTES) { tr("Archive Drive trop volumineuse.") }
                    output.write(buffer, 0, count)
                }
            } }
            check(total == archive.size) { tr("Téléchargement Drive incomplet.") }
        } finally { connection.disconnect() }
    }

    /**
     * Copies des photos de physique, corbeille comprise : une copie mise à la corbeille signale
     * une suppression faite depuis un autre appareil ou depuis Drive.
     */
    fun physiqueFiles(owner: String): List<PhysiqueDriveFile> =
        listAll("mimeType='image/jpeg' and appProperties has { key='trackPhysiqueOwner' and value='${driveOwnerTag(owner)}' }", includeTrashed = true)
            .mapNotNull(::parsePhysiqueDriveFile)

    /** Sous-dossier « Photos de physique » du dossier « Track - Médias », créé au premier envoi. */
    fun physiqueFolder(owner: String): String {
        val tag = driveOwnerTag(owner)
        return find("mimeType='application/vnd.google-apps.folder' and appProperties has { key='trackPhysiqueOwner' and value='$tag' }")?.getString("id")
            ?: json("https://www.googleapis.com/drive/v3/files?fields=id", "POST", JSONObject()
                .put("name", tr("Photos de physique")).put("mimeType", "application/vnd.google-apps.folder")
                .put("parents", org.json.JSONArray(listOf(folder(owner))))
                .put("appProperties", JSONObject().put("trackPhysiqueOwner", tag))).getString("id")
    }

    /** Met une copie à la corbeille Drive (récupérable 30 jours). Déjà absente : rien à faire. */
    fun trash(fileId: String) {
        require(fileId.matches(Regex("[A-Za-z0-9_-]{1,256}")))
        try { json("https://www.googleapis.com/drive/v3/files/$fileId?fields=id", "PATCH", JSONObject().put("trashed", true)) }
        catch (e: DriveHttpError) { if (e.status != 404) throw e }
    }

    fun folder(owner: String): String {
        val tag = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }
        return find("mimeType='application/vnd.google-apps.folder' and appProperties has { key='trackOwner' and value='$tag' }")?.getString("id")
            ?: json("https://www.googleapis.com/drive/v3/files?fields=id", "POST", JSONObject()
                .put("name", tr("Track - Médias")).put("mimeType", "application/vnd.google-apps.folder")
                .put("appProperties", JSONObject().put("trackOwner", tag))).getString("id")
    }

    suspend fun upload(file: File, metadata: JSONObject, existingId: String?, checkAccount: () -> Unit,
                       resumeSession: String?, contentType: String = "application/zip", saveSession: (String) -> Unit) {
        val suffix = existingId?.let { "/$it" }.orEmpty()
        val location = resumeSession ?: run {
            val init = connection("https://www.googleapis.com/upload/drive/v3/files$suffix?uploadType=resumable", if (existingId == null) "POST" else "PATCH")
            try {
                init.doOutput = true
                init.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                init.setRequestProperty("X-Upload-Content-Type", contentType)
                init.setRequestProperty("X-Upload-Content-Length", file.length().toString())
                init.outputStream.use { it.write(metadata.toString().toByteArray()) }
                verify(init)
                init.getHeaderField("Location") ?: error(tr("Google Drive n’a pas fourni de destination d’envoi."))
            } finally { init.disconnect() }
        }
        val destination = URL(location)
        check(destination.protocol == "https" && destination.host == "www.googleapis.com") { tr("Destination Google Drive invalide.") }
        saveSession(location)
        var resumedOffset = 0L
        if (resumeSession != null) {
            val probe = connection(location, "PUT")
            try {
                probe.doOutput = true
                probe.setFixedLengthStreamingMode(0)
                probe.setRequestProperty("Content-Range", "bytes */${file.length()}")
                probe.outputStream.use { }
                if (probe.responseCode == 404 || probe.responseCode == 410) {
                    probe.disconnect()
                    return upload(file, metadata, existingId, checkAccount, null, contentType, saveSession)
                }
                val code = verify(probe)
                if (code in 200..299) return
                resumedOffset = probe.getHeaderField("Range")?.substringAfterLast('-')?.toLongOrNull()?.plus(1) ?: 0L
                require(resumedOffset in 0 until file.length()) { tr("Position de reprise Google Drive invalide.") }
            } finally { probe.disconnect() }
        }
        // Google resumable chunks are multiples of 256 KiB, except the last chunk.
        RandomAccessFile(file, "r").use { input ->
            // 8 MiB (a multiple of 256 KiB): 64 requests for a 512 MB video instead of 512.
            val buffer = ByteArray(8 * 1024 * 1024)
            var offset = resumedOffset
            while (offset < file.length()) {
                currentCoroutineContext().ensureActive()
                checkAccount()
                val count = minOf(buffer.size.toLong(), file.length() - offset).toInt()
                input.seek(offset)
                input.readFully(buffer, 0, count)
                val chunk = connection(location, "PUT")
                try {
                    chunk.doOutput = true
                    chunk.setFixedLengthStreamingMode(count)
                    chunk.setRequestProperty("Content-Type", contentType)
                    chunk.setRequestProperty("Content-Range", "bytes $offset-${offset + count - 1}/${file.length()}")
                    chunk.outputStream.use { it.write(buffer, 0, count) }
                    val code = verify(chunk)
                    if (code == 308) {
                        val accepted = chunk.getHeaderField("Range")?.substringAfterLast('-')?.toLongOrNull()?.plus(1) ?: 0L
                        check(accepted > offset && accepted <= offset + count) { tr("Google Drive n’a pas confirmé l’envoi. Réessaie.") }
                        if (accepted == file.length()) throw IOException(tr("Google Drive n’a pas confirmé la fin de l’envoi."))
                        offset = accepted
                    } else {
                        check(offset + count == file.length()) { tr("Réponse Google Drive incomplète.") }
                        offset += count
                    }
                } finally { chunk.disconnect() }
            }
        }
    }
}

private const val DRIVE_NOTIFICATION_CHANNEL = "drive_media_backup"
private const val DRIVE_NOTIFICATION_ID = 41_070

private fun driveTransferNotification(context: Context): android.app.Notification {
    val manager = context.getSystemService(android.app.NotificationManager::class.java)
    manager.createNotificationChannel(android.app.NotificationChannel(
        DRIVE_NOTIFICATION_CHANNEL, tr("Sauvegarde Google Drive"), android.app.NotificationManager.IMPORTANCE_LOW))
    return android.app.Notification.Builder(context, DRIVE_NOTIFICATION_CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_upload)
        .setContentTitle(tr("Sauvegarde des médias sur Google Drive"))
        .setContentText(tr("Envoi en cours…"))
        .setOngoing(true)
        .build()
}

class DriveMediaBackupJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        AppLanguageState.ensureLoaded(this)
        val owner = params.extras.getString("owner") ?: return false
        val email = params.extras.getString("email") ?: return false
        if (FirebaseAuth.getInstance().currentUser?.uid != owner) return false
        if (!params.extras.getBoolean("manual") && !params.extras.getBoolean("recoveryOnly") && !DriveMediaBackup.state(this, owner).automatic) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && params.isUserInitiatedJob) {
            // Obligatoire pour un job lancé par l'utilisateur : sinon le système l'arrête.
            setNotification(params, DRIVE_NOTIFICATION_ID, driveTransferNotification(this), JOB_END_NOTIFICATION_POLICY_REMOVE)
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val operationJob = currentCoroutineContext()[Job]
            var retry = false
            try { DriveMediaBackup.upload(applicationContext, owner, email, params.extras.getBoolean("manual"), params.extras.getBoolean("recoveryOnly"), params.extras.getBoolean("restoreMissing")) }
            catch (e: CancellationException) {
                withContext(NonCancellable + Dispatchers.Main) {
                    if (jobs[params.jobId] === operationJob) runCatchingCancellable {
                        DriveMediaBackup.status(applicationContext, owner, tr("Synchronisation suspendue. Les médias locaux sont conservés."))
                    }
                }
                throw e
            }
            catch (e: DriveHttpError) {
                retry = e.retry
                DriveMediaBackup.status(applicationContext, owner, e.message ?: tr("Envoi interrompu."))
            } catch (e: ApiException) {
                retry = e.statusCode in listOf(7, 8, 15)
                DriveMediaBackup.status(applicationContext, owner,
                    if (retry) tr("Connexion Google indisponible : une nouvelle tentative est prévue.")
                    else tr("Autorisation Google Drive indisponible. Réessaie avec le bouton Google Drive."), reconnect = !retry)
            } catch (_: DriveNetworkRestricted) {
                retry = true
                DriveMediaBackup.status(applicationContext, owner, tr("En attente d’un réseau non facturé, sans données mobiles ni VPN."))
            } catch (_: DrivePreferencesChanged) {
                retry = true
                DriveMediaBackup.status(applicationContext, owner, tr("Préférences modifiées : la sauvegarde sera reprise."))
            } catch (_: IOException) {
                retry = true
                DriveMediaBackup.status(applicationContext, owner, tr("Connexion interrompue : l’envoi reprendra automatiquement."))
            } catch (e: Exception) {
                CrashReporting.recordNonFatal(applicationContext, "Sauvegarde Google Drive", e)
                DriveMediaBackup.status(applicationContext, owner, tr("Sauvegarde interrompue. Réessaie avec le bouton Google Drive."))
            }
            finally {
                withContext(NonCancellable + Dispatchers.Main) {
                    if (jobs[params.jobId] === operationJob) {
                        jobs.remove(params.jobId)
                        jobFinished(params, retry)
                    }
                }
            }
        }
        jobs[params.jobId] = job
        job.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        jobs.remove(params.jobId)?.cancel()
        val owner = params.extras.getString("owner") ?: return false
        val retry = FirebaseAuth.getInstance().currentUser?.uid == owner &&
            (params.extras.getBoolean("manual") || params.extras.getBoolean("recoveryOnly") || DriveMediaBackup.state(this, owner).automatic)
        DriveMediaBackup.status(this, owner, if (retry) tr("Envoi en pause : reprise dès que possible.") else tr("Sauvegarde suspendue."))
        return retry
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
