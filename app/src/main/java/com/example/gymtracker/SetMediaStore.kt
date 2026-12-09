package com.example.gymtracker

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal const val MAX_MEDIA_BYTES = 512L * 1024 * 1024
private const val MAX_ARCHIVE_BYTES = 4L * 1024 * 1024 * 1024
private const val MAX_MEDIA_COUNT = 2000

/** Separate from workout snapshots and Firestore: only files on this device. */
internal data class SetMedia(
    val id: String,
    val mime: String,
    val exercise: Exercise,
    val record: Record,
    val addedAt: Long = System.currentTimeMillis(),
    val favoriteAtBackup: Boolean = false,
    val sha256: String? = null
) {
    val isVideo get() = mime.startsWith("video/")
    fun matches(candidate: Record) = record.id == candidate.id && record.exerciseId == candidate.exerciseId && record.date == candidate.date

    fun json() = JSONObject().put("id", id).put("mime", mime).put("addedAt", addedAt).put("favorite", favoriteAtBackup)
        .put("set", WorkoutSnapshot(listOf(exercise), listOf(record)).toJson()).apply {
            sha256?.let { put("sha256", it) }
        }

    companion object {
        fun fromJson(json: JSONObject): SetMedia {
            val id = json.getString("id")
            require(UUID.fromString(id).toString() == id) { tr("Identifiant de média invalide.") }
            val mime = json.getString("mime")
            require(mime.startsWith("image/") || mime.startsWith("video/")) { tr("Type de média invalide.") }
            val snapshot = WorkoutSnapshot.fromJson(json.getString("set"))
            snapshot.validate()
            require(snapshot.exercises.size == 1 && snapshot.records.size == 1)
            require(snapshot.records.single().exerciseId == snapshot.exercises.single().id)
            val sha256 = if (json.has("sha256")) json.getString("sha256").also {
                require(it.matches(Regex("[0-9a-f]{64}"))) { tr("Somme de contrôle de média invalide.") }
            } else null
            return SetMedia(id, mime, snapshot.exercises.single(), snapshot.records.single(), json.getLong("addedAt"), json.optBoolean("favorite", false), sha256)
        }
    }
}

internal fun copyMediaBounded(input: InputStream, output: OutputStream, limit: Long = MAX_MEDIA_BYTES): Long {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        require(total <= limit) { tr("Fichier trop volumineux (maximum %s Mo).", limit / 1024 / 1024) }
        output.write(buffer, 0, count)
    }
    require(total > 0) { tr("Le fichier est vide.") }
    return total
}

internal fun mediaSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal class SetMediaStore(private val context: Context,
    private val scheduleBackup: (String) -> Unit = { DriveMediaBackup.scheduleIfEnabled(context, it) }
) {
    private val mutex = Mutex()
    val entries = MutableStateFlow<Map<String, List<SetMedia>>>(emptyMap())
    val contentRevision = MutableStateFlow(0L)
    private fun directory(owner: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(context.filesDir, "set-media/$hash").apply { check(mkdirs() || isDirectory) }
    }

    fun file(owner: String, item: SetMedia) = File(directory(owner), "${item.id}.media")

    /** Deletes every local media file and index of an account (account deletion). */
    suspend fun deleteOwner(owner: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            directory(owner).deleteRecursively()
            entries.value = entries.value - owner
            contentRevision.value = contentRevision.value + 1
        }
    }

    private fun read(owner: String): List<SetMedia> {
        val index = AtomicFile(File(directory(owner), "index.json"))
        if (!index.baseFile.exists() && !File(index.baseFile.path + ".bak").exists()) return emptyList()
        val array = index.openRead().bufferedReader().use { JSONArray(it.readText()) }
        return (0 until array.length()).map { SetMedia.fromJson(array.getJSONObject(it)) }
    }

    private fun deletedIds(owner: String): Set<String> {
        val atomic = AtomicFile(File(directory(owner), "deleted.json"))
        if (!atomic.baseFile.exists() && !File(atomic.baseFile.path + ".bak").exists()) return emptySet()
        val array = atomic.openRead().bufferedReader().use { JSONArray(it.readText()) }
        return (0 until array.length()).map { array.getString(it) }.toSet()
    }

    private fun writeDeletedIds(owner: String, ids: Set<String>) {
        val atomic = AtomicFile(File(directory(owner), "deleted.json"))
        val stream = atomic.startWrite()
        try {
            stream.write(JSONArray(ids.sorted()).toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (e: Exception) { atomic.failWrite(stream); throw e }
    }

    suspend fun needsRecovery(owner: String, id: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (id in deletedIds(owner)) return@withLock false
            val local = read(owner).firstOrNull { it.id == id }
            local == null || !file(owner, local).exists()
        }
    }

    private fun write(owner: String, items: List<SetMedia>, schedule: Boolean = true) {
        val atomic = AtomicFile(File(directory(owner), "index.json"))
        val stream = atomic.startWrite()
        try {
            stream.write(JSONArray(items.map { it.json() }).toString().toByteArray())
            atomic.finishWrite(stream)
        } catch (e: Exception) { atomic.failWrite(stream); throw e }
        entries.value = entries.value + (owner to items)
        contentRevision.value++
        // This index is already committed. Scheduling/reporting must never trigger rollback cleanup.
        runCatchingCancellable { if (schedule) scheduleBackup(owner) }.onFailure {
            android.util.Log.w("TrackMedia", "Média conservé ; planification différée")
        }
    }

    suspend fun snapshot(owner: String): List<SetMedia> = withContext(Dispatchers.IO) {
        mutex.withLock { read(owner) }
    }

    suspend fun load(owner: String) = withContext(Dispatchers.IO) {
        mutex.withLock { entries.value = entries.value + (owner to read(owner)) }
    }

    suspend fun add(owner: String, exercise: Exercise, record: Record, uri: Uri) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = read(owner)
            require(existing.size < MAX_MEDIA_COUNT) { tr("La médiathèque est pleine (2 000 médias).") }
            val mime = context.contentResolver.getType(uri) ?: error(tr("Type du fichier inconnu."))
            require(mime.startsWith("image/") || mime.startsWith("video/")) { tr("Choisis une photo ou une vidéo.") }
            var item = SetMedia(UUID.randomUUID().toString(), mime, exercise, record)
            val target = file(owner, item)
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { copyMediaBounded(input, it) }
                } ?: error(tr("Le fichier n’est plus accessible."))
                validateFile(target, item)
                item = item.copy(sha256 = mediaSha256(target))
                write(owner, existing + item)
            } catch (e: Exception) { target.delete(); throw e }
            item
        }
    }

    private suspend fun validateFile(file: File, item: SetMedia) {
        if (item.isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                require(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes") { tr("Vidéo illisible.") }
            } finally { retriever.release() }
        } else {
            val bitmap = decodeSetPhoto(file) ?: error(tr("Photo illisible ou format non pris en charge."))
            bitmap.recycle()
        }
    }

    suspend fun remove(owner: String, item: SetMedia) = withContext(Dispatchers.IO) {
        mutex.withLock {
            // Record user intent before removing anything so recovery cannot resurrect it.
            val previous = deletedIds(owner)
            writeDeletedIds(owner, previous + item.id)
            // Commit the index before removing the file, so a failed write loses nothing.
            try { write(owner, read(owner).filterNot { it.id == item.id }) }
            catch (e: Exception) {
                runCatchingCancellable { writeDeletedIds(owner, previous) }
                throw e
            }
            file(owner, item).delete()
        }
    }

    suspend fun updateRecord(owner: String, previous: Record, current: Record) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val items = read(owner)
            if (items.any { it.matches(previous) }) {
                write(owner, items.map { if (it.matches(previous)) it.copy(record = current) else it })
            }
        }
    }

    suspend fun export(owner: String, destination: Uri, photosOnly: Boolean,
                       onlyIds: Set<String>? = null, resolve: (SetMedia) -> SetMedia): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            // Une empreinte déjà connue est vérifiée pendant la copie dans l'archive : le
            // fichier n'est lu qu'une fois. Les autres sont calculées avant le manifeste.
            val items = read(owner).filter { (!photosOnly || !it.isVideo) && (onlyIds == null || it.id in onlyIds) }.map(resolve).map { item ->
                if (item.sha256 != null) item else item.copy(sha256 = mediaSha256(file(owner, item)))
            }
            require(items.isNotEmpty()) { tr("Aucun média à sauvegarder.") }
            require(items.sumOf { file(owner, it).length() } <= MAX_ARCHIVE_BYTES - 8L * 1024 * 1024) {
                tr("Sauvegarde trop volumineuse (maximum 4 Go). Choisis les photos uniquement.")
            }
            try { context.contentResolver.openOutputStream(destination, "wt")?.use { output ->
                ZipOutputStream(output.buffered()).use { zip ->
                    // Photos and videos are already compressed: deflating them only costs CPU.
                    zip.setLevel(java.util.zip.Deflater.NO_COMPRESSION)
                    zip.putNextEntry(ZipEntry("track-media.json"))
                    // Additive extension: old Track readers still understand format 1.
                    val manifest = JSONObject().put("format", 1).put("integrityVersion", 1).put("media", JSONArray(items.map { it.json() }))
                    zip.write(manifest.toString().toByteArray())
                    zip.closeEntry()
                    items.forEach { item ->
                        zip.putNextEntry(ZipEntry("${item.id}.media"))
                        val digest = MessageDigest.getInstance("SHA-256")
                        java.security.DigestInputStream(file(owner, item).inputStream(), digest).use { copyMediaBounded(it, zip) }
                        zip.closeEntry()
                        // L'archive incomplète n'est jamais publiée : l'appelant la supprime.
                        check(digest.digest().joinToString("") { "%02x".format(it) } == item.sha256) {
                            tr("Média modifié ou endommagé : %s. La sauvegarde est arrêtée.", item.id)
                        }
                    }
                }
            } ?: error(tr("Destination indisponible.")) } catch (e: Exception) {
                // Never leave a truncated archive that looks like a valid backup.
                runCatching {
                    if (destination.scheme == "file") java.io.File(checkNotNull(destination.path)).delete()
                    else android.provider.DocumentsContract.deleteDocument(context.contentResolver, destination)
                }
                throw e
            }
            items.size
        }
    }

    /** Stage and validate the whole archive before publishing anything. No path from ZIP is extracted. */
    suspend fun restore(owner: String, source: Uri, recoveryMediaId: String? = null,
                        checkAccount: () -> Unit = {}): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            checkAccount()
            val staging = File(directory(owner), "import-${UUID.randomUUID()}").apply { check(mkdir()) }
            val moved = mutableListOf<File>()
            var committed = false
            try {
                val seen = mutableSetOf<String>()
                var total = 0L
                var manifest: List<SetMedia>? = null
                context.contentResolver.openInputStream(source)?.use { input ->
                    ZipInputStream(input.buffered()).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            require(!entry.isDirectory && seen.add(entry.name) && seen.size <= MAX_MEDIA_COUNT + 1) { tr("Archive invalide.") }
                            if (entry.name == "track-media.json") {
                                val bytes = java.io.ByteArrayOutputStream()
                                total += copyMediaBounded(zip, bytes, 8L * 1024 * 1024)
                                val json = JSONObject(bytes.toString("UTF-8"))
                                require(json.getInt("format") == 1) { tr("Version de sauvegarde inconnue.") }
                                require(!json.has("integrityVersion") || json.getInt("integrityVersion") == 1) { tr("Version d'intégrité inconnue.") }
                                val array = json.getJSONArray("media")
                                require(array.length() <= MAX_MEDIA_COUNT)
                                manifest = (0 until array.length()).map { SetMedia.fromJson(array.getJSONObject(it)).also { item ->
                                    require(!json.has("integrityVersion") || item.sha256 != null) { tr("Somme de contrôle manquante.") }
                                } }
                            } else {
                                val id = entry.name.removeSuffix(".media")
                                require(entry.name == "$id.media" && UUID.fromString(id).toString() == id) { tr("Nom de fichier invalide.") }
                                File(staging, entry.name).outputStream().use {
                                    total += copyMediaBounded(zip, it, minOf(MAX_MEDIA_BYTES, MAX_ARCHIVE_BYTES - total))
                                }
                            }
                            require(total <= MAX_ARCHIVE_BYTES) { tr("Sauvegarde trop volumineuse (maximum 4 Go).") }
                            zip.closeEntry()
                        }
                    }
                } ?: error(tr("Sauvegarde inaccessible."))
                val manifestItems = manifest ?: error(tr("Ce fichier n’est pas une sauvegarde Track."))
                if (recoveryMediaId != null) require(manifestItems.size == 1 && manifestItems.single().id == recoveryMediaId) {
                    tr("L'archive Drive ne correspond pas au média attendu.")
                }
                require(manifestItems.map { it.id }.distinct().size == manifestItems.size)
                require(seen == manifestItems.map { "${it.id}.media" }.toSet() + "track-media.json") { tr("Sauvegarde incomplète.") }
                val items = manifestItems.map { item ->
                    val actual = mediaSha256(File(staging, "${item.id}.media"))
                    require(item.sha256 == null || item.sha256 == actual) { tr("Sauvegarde endommagée : somme de contrôle incorrecte pour %s.", item.id) }
                    item.copy(sha256 = actual)
                }
                items.forEach { validateFile(File(staging, "${it.id}.media"), it) }
                val existing = read(owner)
                if (recoveryMediaId != null) {
                    if (recoveryMediaId in deletedIds(owner)) return@withLock 0
                    existing.firstOrNull { it.id == recoveryMediaId }?.let { current ->
                        // Never overwrite a local file, even if its contents look damaged.
                        if (file(owner, current).exists()) return@withLock 0
                    }
                }
                val repaired = mutableMapOf<String, SetMedia>()
                items.forEach { item -> existing.firstOrNull { it.id == item.id }?.let { previous ->
                    if (recoveryMediaId != null && !file(owner, previous).exists()) {
                        require((previous.sha256 == null || previous.sha256 == item.sha256) && previous.mime == item.mime) {
                            tr("Cette version Drive ne correspond pas au fichier perdu.")
                        }
                        repaired[item.id] = previous.copy(sha256 = item.sha256)
                    } else require(file(owner, previous).exists() && mediaSha256(file(owner, previous)) == item.sha256 && previous.mime == item.mime) {
                        tr("Conflit de média %s : cet identifiant désigne déjà un contenu différent. Aucun fichier remplacé.", item.id)
                    }
                } }
                val added = items.filter { item -> existing.none { it.id == item.id } }
                require(existing.size + added.size <= MAX_MEDIA_COUNT) { tr("La médiathèque serait trop volumineuse.") }
                (added + repaired.values).forEach { item ->
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    checkAccount()
                    val target = file(owner, item)
                    if (target.exists()) {
                        // A killed import may have moved this file before committing its index.
                        // Reuse only identical bytes; never delete/replace an unexplained file.
                        check(mediaSha256(target) == item.sha256) { tr("Un fichier différent existe déjà pour ce média. Aucun fichier remplacé.") }
                    } else {
                        check(File(staging, "${item.id}.media").renameTo(target)) { tr("Espace de stockage insuffisant.") }
                        moved += target
                    }
                }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                checkAccount()
                write(owner, existing.map { repaired[it.id] ?: it } + added, schedule = recoveryMediaId == null)
                committed = true
                if (recoveryMediaId == null) runCatchingCancellable { writeDeletedIds(owner, deletedIds(owner) - items.map { it.id }.toSet()) }
                added.size + repaired.size
            } finally {
                if (!committed) moved.forEach { it.delete() }
                staging.deleteRecursively()
            }
        }
    }

    companion object {
        @Volatile private var instance: SetMediaStore? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: SetMediaStore(context.applicationContext).also { instance = it }
        }
    }
}
