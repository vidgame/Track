package com.example.gymtracker

import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import android.util.AtomicFile
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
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
/** Limite côté cloud (voir les règles Storage et Firestore). */
internal const val MAX_PHYSIQUE_STORED_BYTES = 15L * 1024 * 1024
private const val MAX_PHYSIQUE_COUNT = 1000

/**
 * Photo de physique. [takenAt] est la date de prise de vue (EXIF), ou la date d'import si la
 * photo n'en porte pas. [uploaded] : fichier et métadonnées présents dans le cloud.
 * [pendingDeletion] : supprimée sur ce téléphone, à supprimer du cloud à la prochaine synchro.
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

    fun cloudFields(): Map<String, Any> = mapOf(
        "taken_at" to takenAt, "added_at" to addedAt, "size" to size,
        "from_import" to takenAtFromImport, "mime" to "image/jpeg"
    )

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
 * Photos de physique d'un compte : copie locale dans filesDir (affichage hors ligne), fichier dans
 * Firebase Storage (users/{uid}/physique/{id}.jpg) et métadonnées dans Firestore
 * (users/{uid}/physique_photos/{id}). Le compte invité reste uniquement local.
 */
internal class PhysiquePhotoStore(private val context: Context) {
    private val mutex = Mutex()
    val entries = MutableStateFlow<Map<String, List<PhysiquePhoto>>>(emptyMap())

    private fun directory(owner: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(context.filesDir, "physique-photos/$hash").apply { check(mkdirs() || isDirectory) }
    }

    fun file(owner: String, photo: PhysiquePhoto) = File(directory(owner), "${photo.id}.jpg")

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

    /** Photos visibles (sans celles en attente de suppression), de la plus récente à la plus ancienne. */
    fun visible(photos: List<PhysiquePhoto>) = photos.filterNot { it.pendingDeletion }
        .sortedWith(compareByDescending<PhysiquePhoto> { it.takenAt }.thenByDescending { it.addedAt })

    suspend fun load(owner: String) = withContext(Dispatchers.IO) {
        mutex.withLock { entries.value = entries.value + (owner to read(owner)) }
    }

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
            val photo = mutex.withLock {
                val current = read(owner)
                require(current.count { !it.pendingDeletion } < MAX_PHYSIQUE_COUNT) { tr("Tu as atteint la limite de %s photos de physique.", MAX_PHYSIQUE_COUNT) }
                val target = File(directory(owner), "$id.jpg")
                var quality = 90
                while (true) {
                    target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
                    if (target.length() <= MAX_PHYSIQUE_STORED_BYTES || quality <= 50) break
                    quality -= 15
                }
                bitmap.recycle()
                require(target.length() in 1..MAX_PHYSIQUE_STORED_BYTES) { target.delete(); tr("Photo trop volumineuse.") }
                PhysiquePhoto(id, takenAt ?: now, now, target.length(), takenAtFromImport = takenAt == null)
                    .also { write(owner, current + it) }
            }
            photo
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

    /** Supprime la photo du téléphone ; le cloud suit à la prochaine synchronisation. */
    suspend fun remove(owner: String, photo: PhysiquePhoto) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = read(owner)
            file(owner, photo).delete()
            write(owner, current.mapNotNull {
                when {
                    it.id != photo.id -> it
                    it.uploaded -> it.copy(pendingDeletion = true)
                    else -> null
                }
            })
        }
    }

    private fun cloudUser(owner: String): String? = FirebaseAuth.getInstance().currentUser?.uid
        ?.takeIf { owner != GUEST_ACCOUNT && it == owner }

    fun cloudAvailable(owner: String) = cloudUser(owner) != null

    private fun storageRef(uid: String, id: String) =
        FirebaseStorage.getInstance().reference.child("users/$uid/physique/$id.jpg")

    private fun collection(uid: String) =
        FirebaseFirestore.getInstance().collection("users").document(uid).collection("physique_photos")

    /** Résultat d'une synchronisation : photos envoyées, récupérées et supprimées. */
    data class SyncResult(val uploaded: Int, val downloaded: Int, val removed: Int)

    /**
     * Envoie les nouvelles photos, applique les suppressions faites hors ligne, récupère les photos
     * enregistrées depuis un autre appareil et retire celles supprimées ailleurs.
     * Ne fait rien pour le compte invité ou si un autre compte est connecté.
     */
    suspend fun sync(owner: String): SyncResult? = withContext(Dispatchers.IO) {
        val uid = cloudUser(owner) ?: return@withContext null
        mutex.withLock {
            var uploaded = 0
            var downloaded = 0
            var removed = 0
            var photos = read(owner)

            // 1. Suppressions en attente.
            for (photo in photos.filter { it.pendingDeletion }) {
                try { storageRef(uid, photo.id).delete().await() }
                catch (e: StorageException) { if (e.errorCode != StorageException.ERROR_OBJECT_NOT_FOUND) throw e }
                collection(uid).document(photo.id).delete().await()
                photos = photos.filterNot { it.id == photo.id }
                write(owner, photos)
            }

            // 2. Envois : fichier d'abord, puis métadonnées (une photo listée a toujours son fichier).
            for (photo in photos.filter { !it.uploaded }) {
                val local = file(owner, photo)
                if (!local.isFile) { photos = photos.filterNot { it.id == photo.id }; write(owner, photos); continue }
                storageRef(uid, photo.id).putFile(Uri.fromFile(local),
                    StorageMetadata.Builder().setContentType("image/jpeg").build()).await()
                collection(uid).document(photo.id).set(photo.cloudFields()).await()
                photos = photos.map { if (it.id == photo.id) it.copy(uploaded = true) else it }
                write(owner, photos)
                uploaded++
            }

            // 3. État du serveur (jamais le cache Firestore, qui pourrait être incomplet).
            val remote = collection(uid).get(Source.SERVER).await().documents.mapNotNull { doc ->
                if (!PhysiquePhoto.validId(doc.id)) return@mapNotNull null
                val takenAt = doc.getLong("taken_at") ?: return@mapNotNull null
                PhysiquePhoto(doc.id, takenAt, doc.getLong("added_at") ?: takenAt, doc.getLong("size") ?: 0L,
                    doc.getBoolean("from_import") == true, uploaded = true)
            }
            val remoteIds = remote.map { it.id }.toSet()

            // 4. Supprimées depuis un autre appareil.
            photos.filter { it.uploaded && !it.pendingDeletion && it.id !in remoteIds }.forEach { photo ->
                file(owner, photo).delete()
                photos = photos.filterNot { it.id == photo.id }
                removed++
            }
            if (removed > 0) write(owner, photos)

            // 5. Ajoutées depuis un autre appareil (ou après réinstallation).
            val known = photos.map { it.id }.toSet()
            for (photo in remote.filter { it.id !in known }) {
                val target = file(owner, photo)
                val partial = File(target.path + ".part")
                try {
                    storageRef(uid, photo.id).getFile(partial).await()
                    check(partial.length() in 1..MAX_PHYSIQUE_STORED_BYTES && partial.renameTo(target))
                } catch (e: StorageException) {
                    partial.delete()
                    // Fichier absent du cloud : ses métadonnées seules sont inutilisables, on les ignore.
                    if (e.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND) continue
                    throw e
                }
                photos = photos + photo.copy(size = target.length())
                write(owner, photos)
                downloaded++
            }
            // Mises à jour des dates faites ailleurs (photos déjà présentes).
            val byId = remote.associateBy { it.id }
            val refreshed = photos.map { local -> byId[local.id]?.takeIf { local.uploaded && it.takenAt != local.takenAt }
                ?.let { local.copy(takenAt = it.takenAt, takenAtFromImport = it.takenAtFromImport) } ?: local }
            if (refreshed != photos) write(owner, refreshed)
            SyncResult(uploaded, downloaded, removed)
        }
    }

    /**
     * Suppression du compte : efface les photos du cloud (fichiers et métadonnées) puis la copie
     * locale. Appelée uniquement par GymViewModel.deleteAccount, avant l'effacement des sauvegardes.
     */
    suspend fun eraseAccount(uid: String) = withContext(Dispatchers.IO) {
        check(cloudUser(uid) == uid) { tr("Le compte a changé. Rien n'a été supprimé.") }
        mutex.withLock {
            val folder = FirebaseStorage.getInstance().reference.child("users/$uid/physique")
            var page = folder.list(500).await()
            while (true) {
                page.items.forEach { item ->
                    try { item.delete().await() }
                    catch (e: StorageException) { if (e.errorCode != StorageException.ERROR_OBJECT_NOT_FOUND) throw e }
                }
                val token = page.pageToken ?: break
                page = folder.list(500, token).await()
            }
            while (true) {
                val rows = collection(uid).limit(400).get(Source.SERVER).await().documents
                if (rows.isEmpty()) break
                val batch = FirebaseFirestore.getInstance().batch()
                rows.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            directory(uid).deleteRecursively()
            entries.value = entries.value - uid
        }
    }

    companion object {
        @Volatile private var instance: PhysiquePhotoStore? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: PhysiquePhotoStore(context.applicationContext).also { instance = it }
        }
    }
}
