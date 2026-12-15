package com.example.gymtracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID

/** Taille maximale d'une photo importée, avant réduction (les photos de téléphone font 3 à 15 Mo). */
private const val MAX_PHYSIQUE_SOURCE_BYTES = 64L * 1024 * 1024
/** Plus grand côté de la photo enregistrée : assez pour comparer, léger à sauvegarder. */
private const val PHYSIQUE_MAX_SIDE = 2560
/** Taille maximale d'une photo enregistrée (et d'une photo récupérée depuis Google Drive). */
internal const val MAX_PHYSIQUE_STORED_BYTES = 15L * 1024 * 1024
internal const val MAX_PHYSIQUE_COUNT = 1000

/**
 * Photo de physique. [takenAt] est la date de prise de vue (EXIF), ou la date d'import si la
 * photo n'en porte pas. [uploaded] : une copie est sur le Google Drive de l'utilisateur.
 * [pendingDeletion] : supprimée sur ce téléphone, sa copie Drive part à la corbeille à la
 * prochaine synchronisation (l'entrée évite qu'elle soit re-téléchargée entre-temps).
 */
internal data class PhysiquePhoto(
    val id: String,
    val takenAt: Long,
    val addedAt: Long,
    val size: Long,
    val takenAtFromImport: Boolean = false,
    val uploaded: Boolean = false,
    val pendingDeletion: Boolean = false
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("takenAt", takenAt).put("addedAt", addedAt)
        .put("size", size).put("fromImport", takenAtFromImport).put("uploaded", uploaded).put("pendingDeletion", pendingDeletion)

    companion object {
        fun validId(id: String) = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)

        fun fromJson(json: JSONObject): PhysiquePhoto {
            val id = json.getString("id")
            require(validId(id)) { tr("Identifiant de photo invalide.") }
            return PhysiquePhoto(id, json.getLong("takenAt"), json.getLong("addedAt"), json.getLong("size"),
                json.optBoolean("fromImport", false), json.optBoolean("uploaded", false), json.optBoolean("pendingDeletion", false))
        }
    }
}

/** Date EXIF « yyyy:MM:dd HH:mm:ss » (heure locale de l'appareil photo), si elle est plausible. */
internal fun parseExifDate(value: String?, now: Long = System.currentTimeMillis()): Long? {
    if (value.isNullOrBlank()) return null
    val parsed = runCatching {
        SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).apply { isLenient = false }.parse(value.trim())?.time
    }.getOrNull() ?: return null
    // Avant 1990 ou dans le futur : horloge de l'appareil photo non réglée.
    return parsed.takeIf { it in 631_152_000_000L..(now + 86_400_000L) }
}

/**
 * Copie d'une photo de physique sur Google Drive. [deleted] : l'utilisateur l'a mise à la
 * corbeille (elle-même, pas seulement son dossier) depuis un autre appareil ou depuis Drive.
 */
internal data class PhysiqueDriveFile(
    val fileId: String, val photoId: String, val takenAt: Long, val fromImport: Boolean, val size: Long, val deleted: Boolean
)

/** Ce qu'une synchronisation avec Google Drive doit faire, calculé sans réseau. */
internal data class PhysiqueDrivePlan(
    /** Photos supprimées sur ce téléphone → copies Drive à mettre à la corbeille. */
    val trash: Map<String, List<String>> = emptyMap(),
    /** Photos locales sans copie Drive (nouvelles, ou copie supprimée définitivement de Drive). */
    val upload: List<PhysiquePhoto> = emptyList(),
    /** Photos déjà sur Drive mais pas encore notées comme envoyées (envoi interrompu). */
    val markUploaded: Set<String> = emptySet(),
    /** Photos de Drive absentes de ce téléphone (autre appareil, réinstallation). */
    val download: List<PhysiqueDriveFile> = emptyList(),
    /** Photos mises à la corbeille ailleurs → retirées de ce téléphone. */
    val removeLocal: Set<String> = emptySet()
)

/**
 * Compare le téléphone et Drive. Une photo n'est retirée du téléphone que si sa copie Drive a
 * été mise à la corbeille elle-même : une copie absente (dossier supprimé, corbeille vidée) est
 * renvoyée, jamais interprétée comme une suppression.
 */
internal fun planPhysiqueDriveSync(
    local: List<PhysiquePhoto>, remote: List<PhysiqueDriveFile>, maxCount: Int = MAX_PHYSIQUE_COUNT
): PhysiqueDrivePlan {
    val valid = remote.filter { PhysiquePhoto.validId(it.photoId) }
    val present = valid.filterNot { it.deleted }.groupBy { it.photoId }
    val deleted = valid.filter { it.deleted && it.photoId !in present }.map { it.photoId }.toSet()
    val active = local.filterNot { it.pendingDeletion }
    val removeLocal = active.filter { it.id in deleted }.map { it.id }.toSet()
    val kept = active.filterNot { it.id in removeLocal }
    val knownIds = local.map { it.id }.toSet()
    val room = (maxCount - kept.size).coerceAtLeast(0)
    return PhysiqueDrivePlan(
        trash = local.filter { it.pendingDeletion }.associate { photo -> photo.id to present[photo.id].orEmpty().map { it.fileId } },
        upload = kept.filter { it.id !in present },
        markUploaded = kept.filter { !it.uploaded && it.id in present }.map { it.id }.toSet(),
        download = present.filterKeys { it !in knownIds }.values.map { it.first() }
            .sortedByDescending { it.takenAt }.take(room),
        removeLocal = removeLocal
    )
}

/** Fichier Drive → copie de photo de physique, ou null s'il n'est pas reconnu (ou dans un dossier mis à la corbeille). */
internal fun parsePhysiqueDriveFile(file: JSONObject): PhysiqueDriveFile? {
    val fileId = file.optString("id")
    if (!fileId.matches(Regex("[A-Za-z0-9_-]{1,256}"))) return null
    val properties = file.optJSONObject("appProperties") ?: return null
    val photoId = properties.optString("trackPhysique")
    if (!PhysiquePhoto.validId(photoId)) return null
    val takenAt = properties.optString("trackTakenAt").toLongOrNull()?.takeIf { it > 0 } ?: return null
    val size = file.optString("size").toLongOrNull()?.takeIf { it in 1..MAX_PHYSIQUE_STORED_BYTES } ?: return null
    val trashed = file.optBoolean("trashed", false)
    // Mise à la corbeille avec son dossier : on ignore la copie (la photo sera renvoyée).
    if (trashed && !file.optBoolean("explicitlyTrashed", false)) return null
    return PhysiqueDriveFile(fileId, photoId, takenAt, properties.optString("trackFromImport") == "1", size, deleted = trashed)
}

/**
 * Photos de physique d'un compte, sur le téléphone (filesDir, affichage hors ligne). La copie
 * de sauvegarde est sur le Google Drive de l'utilisateur (DriveMediaBackup) : rien ne passe par
 * Firebase. Le compte invité reste uniquement local.
 */
internal class PhysiquePhotoStore(private val context: Context) {
    private val mutex = Mutex()
    val entries = MutableStateFlow<Map<String, List<PhysiquePhoto>>>(emptyMap())

    private fun ownerDirectory(owner: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(context.filesDir, "physique-photos/$hash")
    }

    private fun directory(owner: String): File = ownerDirectory(owner).apply { check(mkdirs() || isDirectory) }

    fun file(owner: String, photo: PhysiquePhoto) = file(owner, photo.id)
    private fun file(owner: String, id: String) = File(directory(owner), "$id.jpg")

    /** Fichier temporaire pour l'appareil photo, partagé via le FileProvider de l'app. */
    fun newCaptureFile(): File {
        val dir = File(context.cacheDir, "physique-capture").apply { check(mkdirs() || isDirectory) }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
        return File(dir, "${UUID.randomUUID()}.jpg")
    }

    private fun index(owner: String) = AtomicFile(File(directory(owner), "index.json"))

    private fun read(owner: String): List<PhysiquePhoto> {
        val index = index(owner)
        if (!index.baseFile.exists()) return emptyList()
        val array = JSONArray(String(index.readFully(), Charsets.UTF_8))
        return (0 until array.length()).mapNotNull { runCatching { PhysiquePhoto.fromJson(array.getJSONObject(it)) }.getOrNull() }
    }

    private fun write(owner: String, photos: List<PhysiquePhoto>) {
        val index = index(owner)
        val stream = index.startWrite()
        try {
            stream.write(JSONArray(photos.map { it.json() }).toString().toByteArray(Charsets.UTF_8))
            index.finishWrite(stream)
        } catch (e: Exception) {
            index.failWrite(stream)
            throw e
        }
        entries.value = entries.value + (owner to photos)
    }

    private suspend fun update(owner: String, change: (List<PhysiquePhoto>) -> List<PhysiquePhoto>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = read(owner)
            val next = change(current)
            if (next != current) write(owner, next)
        }
    }

    /** Photos visibles (sans celles en attente de suppression), de la plus récente à la plus ancienne. */
    fun visible(photos: List<PhysiquePhoto>) = photos.filterNot { it.pendingDeletion }
        .sortedWith(compareByDescending<PhysiquePhoto> { it.takenAt }.thenByDescending { it.addedAt })

    suspend fun load(owner: String) = withContext(Dispatchers.IO) {
        mutex.withLock { entries.value = entries.value + (owner to read(owner)) }
    }

    suspend fun snapshot(owner: String): List<PhysiquePhoto> = withContext(Dispatchers.IO) { mutex.withLock { read(owner) } }

    /** Copie la photo, réduite et redressée (sans les métadonnées EXIF ni la position GPS). */
    suspend fun add(owner: String, uri: Uri, capturedNow: Boolean = false): PhysiquePhoto = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val staging = File(directory(owner), "$id.import")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error(tr("Impossible de lire cette photo."))
            input.use { source -> staging.outputStream().use { copyMediaBounded(source, it, MAX_PHYSIQUE_SOURCE_BYTES) } }
            val now = System.currentTimeMillis()
            val exifDate = runCatchingCancellable {
                val exif = ExifInterface(staging.path)
                parseExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
                    ?: parseExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME))
            }.getOrNull()
            val takenAt = when {
                capturedNow -> now
                exifDate != null -> exifDate
                else -> mediaStoreDateTaken(uri, now)
            }
            val bitmap = decodeSetPhoto(staging, PHYSIQUE_MAX_SIDE) ?: error(tr("Format de photo non pris en charge."))
            try {
                mutex.withLock {
                    val current = read(owner)
                    require(current.count { !it.pendingDeletion } < MAX_PHYSIQUE_COUNT) { tr("Tu as atteint la limite de %s photos de physique.", MAX_PHYSIQUE_COUNT) }
                    val target = file(owner, id)
                    var quality = 90
                    while (true) {
                        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
                        if (target.length() <= MAX_PHYSIQUE_STORED_BYTES || quality <= 50) break
                        quality -= 15
                    }
                    require(target.length() in 1..MAX_PHYSIQUE_STORED_BYTES) { target.delete(); tr("Photo trop volumineuse.") }
                    PhysiquePhoto(id, takenAt ?: now, now, target.length(), takenAtFromImport = takenAt == null)
                        .also { write(owner, current + it) }
                }
            } finally {
                bitmap.recycle()
            }
        } finally {
            staging.delete()
        }
    }

    /** Date de prise de vue connue de la galerie (souvent absente des photos partagées). */
    private fun mediaStoreDateTaken(uri: Uri, now: Long): Long? = runCatchingCancellable {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATE_TAKEN), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0).takeIf { it in 631_152_000_000L..(now + 86_400_000L) } else null
        }
    }.getOrNull()

    /**
     * Supprime la photo du téléphone. Pour un compte connecté, une entrée « à supprimer » reste
     * jusqu'à ce que la copie Drive soit mise à la corbeille : sinon la synchronisation suivante
     * la re-téléchargerait.
     */
    suspend fun remove(owner: String, photo: PhysiquePhoto) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = read(owner)
            file(owner, photo).delete()
            write(owner, current.mapNotNull {
                when {
                    it.id != photo.id -> it
                    owner != GUEST_ACCOUNT -> it.copy(pendingDeletion = true)
                    else -> null
                }
            })
        }
    }

    /** Copies Drive confirmées (les photos supprimées entre-temps restent à supprimer). */
    suspend fun markUploaded(owner: String, ids: Set<String>) {
        if (ids.isNotEmpty()) update(owner) { list -> list.map { if (it.id in ids && !it.pendingDeletion) it.copy(uploaded = true) else it } }
    }

    /** Copies Drive mises à la corbeille : les entrées « à supprimer » peuvent disparaître. */
    suspend fun forgetDeleted(owner: String, ids: Set<String>) {
        if (ids.isNotEmpty()) update(owner) { list -> list.filterNot { it.id in ids && it.pendingDeletion } }
    }

    /** Photos mises à la corbeille depuis un autre appareil ou depuis Drive. */
    suspend fun removeLocal(owner: String, ids: Set<String>) {
        if (ids.isEmpty()) return
        update(owner) { list ->
            list.filterNot { photo -> (photo.id in ids).also { if (it) file(owner, photo).delete() } }
        }
    }

    /** Ajoute une photo téléchargée depuis Drive, après avoir vérifié que c'est bien une image. */
    suspend fun importFromDrive(owner: String, remote: PhysiqueDriveFile, downloaded: File): Boolean = withContext(Dispatchers.IO) {
        require(downloaded.length() in 1..MAX_PHYSIQUE_STORED_BYTES) { tr("Photo Google Drive invalide.") }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(downloaded.path, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { tr("Photo Google Drive invalide.") }
        mutex.withLock {
            val current = read(owner)
            if (current.any { it.id == remote.photoId } || current.count { !it.pendingDeletion } >= MAX_PHYSIQUE_COUNT) return@withLock false
            val target = file(owner, remote.photoId)
            if (!downloaded.renameTo(target)) {
                downloaded.copyTo(target, overwrite = true)
                downloaded.delete()
            }
            write(owner, current + PhysiquePhoto(remote.photoId, remote.takenAt, System.currentTimeMillis(), target.length(),
                takenAtFromImport = remote.fromImport, uploaded = true))
            true
        }
    }

    /** Suppression du compte : efface la copie locale. Les copies Google Drive ne sont pas touchées. */
    suspend fun deleteOwnerPhotos(owner: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            ownerDirectory(owner).deleteRecursively()
            entries.value = entries.value - owner
        }
    }

    companion object {
        @Volatile private var instance: PhysiquePhotoStore? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: PhysiquePhotoStore(context.applicationContext).also { instance = it }
        }
    }
}
