package com.example.gymtracker

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipException

internal const val MAX_DRIVE_MEDIA_ARCHIVE_BYTES = MAX_MEDIA_BYTES + 8L * 1024 * 1024 + 64L * 1024

internal data class DriveMediaArchive(val fileId: String, val mediaId: String, val modifiedAt: Long, val size: Long)
internal data class DriveRecoveryResult(val restored: Int, val missing: Int)

internal fun validDriveMediaArchive(archive: DriveMediaArchive): Boolean =
    archive.fileId.matches(Regex("[A-Za-z0-9_-]{1,256}")) &&
        runCatchingCancellable { UUID.fromString(archive.mediaId).toString() == archive.mediaId }.getOrDefault(false) &&
        archive.size in 1..MAX_DRIVE_MEDIA_ARCHIVE_BYTES

internal interface DriveRecoverySource {
    fun archives(owner: String): List<DriveMediaArchive>
    suspend fun download(archive: DriveMediaArchive, destination: File, checkAccount: () -> Unit)
}

/** Detection never downloads or imports files. Keep every version for recovery fallback. */
internal suspend fun missingDriveMediaArchives(
    owner: String, archives: List<DriveMediaArchive>, store: SetMediaStore
): List<DriveMediaArchive> {
    val missingIds = mutableSetOf<String>()
    for (id in archives.filter(::validDriveMediaArchive).map { it.mediaId }.distinct()) {
        if (store.needsRecovery(owner, id)) missingIds += id
    }
    return archives.filter { validDriveMediaArchive(it) && it.mediaId in missingIds }
}

/** Read-only on Drive; only missing local files can be added. Older valid versions are fallback candidates. */
internal suspend fun recoverDriveMedia(
    context: Context, owner: String, source: DriveRecoverySource, store: SetMediaStore,
    checkAccount: () -> Unit, approvedArchives: List<DriveMediaArchive>? = null, progress: (Int) -> Unit = {}
): DriveRecoveryResult = withContext(Dispatchers.IO) {
    checkAccount()
    val archives = (approvedArchives ?: source.archives(owner)).filter(::validDriveMediaArchive)
        .sortedWith(compareByDescending<DriveMediaArchive> { it.modifiedAt }.thenBy { it.fileId })
    val missing = mutableSetOf<String>()
    var restored = 0
    for (archive in archives) {
        currentCoroutineContext().ensureActive()
        checkAccount()
        if (!store.needsRecovery(owner, archive.mediaId)) continue
        missing += archive.mediaId
        progress(restored)
        val directory = File(context.cacheDir, "drive-media-recovery").apply { check(mkdirs() || isDirectory) }
        val partial = File.createTempFile("recover-", ".zip", directory)
        try {
            try { source.download(archive, partial, checkAccount) }
            catch (e: DriveHttpError) { if (e.status == 404) continue else throw e }
            currentCoroutineContext().ensureActive()
            checkAccount()
            try {
                restored += store.restore(owner, Uri.fromFile(partial), recoveryMediaId = archive.mediaId, checkAccount = checkAccount)
            } catch (e: CancellationException) { throw e }
            catch (_: ZipException) { /* Try an earlier version; retain all local files. */ }
            catch (_: java.io.EOFException) { /* Truncated archive: try an earlier copy. */ }
            catch (e: IOException) { throw e }
            catch (_: Exception) { /* Invalid/mismatched archive: try an earlier version. */ }
            if (!store.needsRecovery(owner, archive.mediaId)) missing -= archive.mediaId
        } finally { partial.delete() }
    }
    store.snapshot(owner).forEach { item ->
        if (!store.file(owner, item).exists() && store.needsRecovery(owner, item.id)) missing += item.id
    }
    DriveRecoveryResult(restored, missing.size)
}
