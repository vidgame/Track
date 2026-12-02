package com.example.gymtracker

import android.graphics.Bitmap
import android.content.Context
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URLDecoder
import java.io.ByteArrayInputStream
import org.json.JSONArray
import org.json.JSONObject

class DriveMediaRecoveryTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val exercise = Exercise(7, "Squat", "Jambes")
    private val record = Record(11, 7, 1700000000000L, 50f, 5, note = "À conserver")
    private fun owner() = "recovery-test-${UUID.randomUUID()}"
    private fun temp(suffix: String) = File.createTempFile("recovery-test-", suffix, File(context.cacheDir, "lift-shares").apply { mkdirs() })
    private fun mediaUri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    private fun photo() = temp(".jpg").also { file ->
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }; bitmap.recycle()
    }
    private class Source(private val files: List<Pair<DriveMediaArchive, File>>, val expectedOwner: String,
                         val afterDownload: () -> Unit = {}) : DriveRecoverySource {
        var downloads = 0
        override fun archives(owner: String): List<DriveMediaArchive> { assertEquals(expectedOwner, owner); return files.map { it.first } }
        override suspend fun download(archive: DriveMediaArchive, destination: File, checkAccount: () -> Unit) {
            checkAccount(); downloads++
            files.first { it.first.fileId == archive.fileId }.second.inputStream().use { input -> destination.outputStream().use { copyMediaBounded(input, it) } }
            afterDownload()
        }
    }

    @Test fun restoresAnEmptyLibraryOnceWithoutQueueingUploads(): Unit = runBlocking {
        var scheduled = 0
        val store = SetMediaStore(context) { scheduled++ }
        val original = owner(); val target = owner(); val image = photo(); val zip = temp(".zip")
        try {
            val item = store.add(original, exercise, record, mediaUri(image))
            store.export(original, Uri.fromFile(zip), false) { it }
            val source = Source(listOf(DriveMediaArchive("file1", item.id, 1, zip.length()) to zip), target)
            scheduled = 0
            assertEquals(DriveRecoveryResult(1, 0), recoverDriveMedia(context, target, source, store, {}))
            val restored = store.snapshot(target).single()
            assertEquals(record, restored.record)
            assertArrayEquals(store.file(original, item).readBytes(), store.file(target, restored).readBytes())
            assertEquals(0, scheduled)
            assertEquals(DriveRecoveryResult(0, 0), recoverDriveMedia(context, target, source, store, {}))
            assertEquals(1, source.downloads)
        } finally {
            for (account in listOf(original, target)) store.snapshot(account).forEach { store.remove(account, it) }
            image.delete(); zip.delete()
        }
    }

    @Test fun reimportingAFavoriteFindsItsExistingDriveBackupWithoutCreatingAnotherVersion(): Unit = runBlocking {
        val store = SetMediaStore(context) {}
        val original = owner(); val target = owner(); val image = photo(); val zip = temp(".zip")
        val preferences = context.getSharedPreferences("drive-roundtrip-$target", Context.MODE_PRIVATE)
        try {
            val item = store.add(original, exercise, record, mediaUri(image)).copy(favoriteAtBackup = true)
            val originalFingerprint = driveMediaFingerprint(item)
            store.export(original, Uri.fromFile(zip), false) { item }
            val source = Source(listOf(DriveMediaArchive("existing-backup", item.id, 1, zip.length()) to zip), target)
            recoverDriveMedia(context, target, source, store, {})
            assertFalse(preferences.contains("fav_${record.id}"))
            val imported = store.snapshot(target).single()
            val prepared = prepareDriveMediaBackup(store, target, imported, preferences)
            assertEquals("A reimport alone must not change the backup version", originalFingerprint, driveMediaFingerprint(prepared))
            val api = DriveMediaApi("synthetic", openConnection = { url ->
                val query = URLDecoder.decode(url.query, "UTF-8")
                val files = JSONArray()
                if (query.contains("value='$originalFingerprint'") && query.contains("value='${item.id}'")) {
                    files.put(JSONObject().put("id", "existing-backup")
                        .put("appProperties", JSONObject().put("trackVersion", originalFingerprint)))
                }
                object : HttpURLConnection(url) {
                    override fun connect() {}
                    override fun disconnect() {}
                    override fun usingProxy() = false
                    override fun getResponseCode() = 200
                    override fun getInputStream() = ByteArrayInputStream(JSONObject().put("files", files).toString().toByteArray())
                }
            }, checkNetwork = {})
            repeat(3) {
                val nextBackup = prepareDriveMediaBackup(store, target, imported, preferences)
                assertEquals("existing-backup", api.findMediaVersion("folder", item.id, driveMediaFingerprint(nextBackup))?.getString("id"))
            }
            preferences.edit().putBoolean("fav_${record.id}", false).commit()
            assertFalse(prepareDriveMediaBackup(store, target, imported, preferences).favoriteAtBackup)
            assertNotEquals(originalFingerprint, driveMediaFingerprint(prepareDriveMediaBackup(store, target, imported, preferences)))
            preferences.edit().putBoolean("fav_${record.id}", true).commit()
            assertEquals(originalFingerprint, driveMediaFingerprint(prepareDriveMediaBackup(store, target, imported, preferences)))
            val updated = imported.copy(record = imported.record.copy(note = "Note modifiée"))
            assertNotEquals(originalFingerprint, driveMediaFingerprint(prepareDriveMediaBackup(store, target, updated, preferences)))
            // Manual imports preserve the same ID and also find the existing version.
            assertEquals(0, store.restore(target, Uri.fromFile(zip)))
            assertEquals(1, store.snapshot(target).size)
            assertEquals(originalFingerprint, driveMediaFingerprint(prepareDriveMediaBackup(store, target, store.snapshot(target).single(), preferences)))
        } finally {
            for (account in listOf(original, target)) store.snapshot(account).forEach { store.remove(account, it) }
            context.deleteSharedPreferences("drive-roundtrip-$target")
            image.delete(); zip.delete()
        }
    }

    @Test fun detectionDoesNotImportAndConsentOnlyRestoresDisplayedArchives(): Unit = runBlocking {
        val store = SetMediaStore(context) {}
        val original = owner(); val target = owner(); val image = photo()
        val firstZip = temp(".zip"); val secondZip = temp(".zip")
        try {
            val first = store.add(original, exercise, record, mediaUri(image))
            val second = store.add(original, exercise, record, mediaUri(image))
            store.export(original, Uri.fromFile(firstZip), false, onlyIds = setOf(first.id)) { it }
            store.export(original, Uri.fromFile(secondZip), false, onlyIds = setOf(second.id)) { it }
            val displayed = DriveMediaArchive("first", first.id, 1, firstZip.length())
            val later = DriveMediaArchive("second", second.id, 2, secondZip.length())
            val source = Source(listOf(displayed to firstZip, later to secondZip), target)
            assertEquals(listOf(displayed, later), missingDriveMediaArchives(target, source.archives(target), store))
            assertEquals(0, source.downloads)
            assertTrue(store.snapshot(target).isEmpty())
            recoverDriveMedia(context, target, source, store, {}, approvedArchives = emptyList())
            assertEquals(0, source.downloads)
            assertTrue(store.snapshot(target).isEmpty())
            assertEquals(DriveRecoveryResult(1, 0),
                recoverDriveMedia(context, target, source, store, {}, approvedArchives = listOf(displayed)))
            assertEquals(listOf(first.id), store.snapshot(target).map { it.id })
            assertEquals(listOf(later), missingDriveMediaArchives(target, source.archives(target), store))
            assertEquals(1, source.downloads)
        } finally {
            for (account in listOf(original, target)) store.snapshot(account).forEach { store.remove(account, it) }
            image.delete(); firstZip.delete(); secondZip.delete()
        }
    }

    @Test fun repairsMissingFileWithoutReplacingUpdatedLocalSeriesDetails(): Unit = runBlocking {
        val store = SetMediaStore(context) {}
        val account = owner(); val image = photo(); val zip = temp(".zip")
        try {
            val item = store.add(account, exercise, record, mediaUri(image))
            store.export(account, Uri.fromFile(zip), false) { it }
            val updated = record.copy(note = "Note plus récente", weight = 60f)
            store.updateRecord(account, record, updated)
            assertTrue(store.file(account, item).delete())
            val source = Source(listOf(DriveMediaArchive("file1", item.id, 1, zip.length()) to zip), account)
            assertEquals(DriveRecoveryResult(1, 0), recoverDriveMedia(context, account, source, store, {}))
            assertEquals(updated, store.snapshot(account).single().record)
            assertEquals(item.sha256, mediaSha256(store.file(account, item)))
        } finally { store.snapshot(account).forEach { store.remove(account, it) }; image.delete(); zip.delete() }
    }

    @Test fun invalidLatestArchiveFallsBackToAnOlderValidCopy(): Unit = runBlocking {
        val store = SetMediaStore(context) {}
        val original = owner(); val target = owner(); val image = photo(); val zip = temp(".zip"); val broken = temp(".zip")
        try {
            val item = store.add(original, exercise, record, mediaUri(image))
            store.export(original, Uri.fromFile(zip), false) { it }
            broken.writeText("not a Track ZIP")
            val source = Source(listOf(DriveMediaArchive("older", item.id, 1, zip.length()) to zip,
                DriveMediaArchive("latest", item.id, 2, broken.length()) to broken), target)
            assertEquals(DriveRecoveryResult(1, 0), recoverDriveMedia(context, target, source, store, {}))
            assertEquals(2, source.downloads)
        } finally {
            for (account in listOf(original, target)) store.snapshot(account).forEach { store.remove(account, it) }
            image.delete(); zip.delete(); broken.delete()
        }
    }

    @Test fun deletionIntentSurvivesReloadButExplicitManualRestoreCanUndoIt(): Unit = runBlocking {
        var store = SetMediaStore(context) {}
        val account = owner(); val image = photo(); val zip = temp(".zip")
        try {
            val item = store.add(account, exercise, record, mediaUri(image))
            store.export(account, Uri.fromFile(zip), false) { it }
            store.remove(account, item)
            store = SetMediaStore(context) {}
            val source = Source(listOf(DriveMediaArchive("file1", item.id, 1, zip.length()) to zip), account)
            assertEquals(DriveRecoveryResult(0, 0), recoverDriveMedia(context, account, source, store, {}))
            assertEquals(0, source.downloads)
            assertTrue(store.snapshot(account).isEmpty())
            assertEquals(1, store.restore(account, Uri.fromFile(zip)))
            assertTrue(store.file(account, item).delete())
            assertTrue(store.needsRecovery(account, item.id))
            assertEquals(DriveRecoveryResult(1, 0), recoverDriveMedia(context, account, source, store, {}))
        } finally { store.snapshot(account).forEach { store.remove(account, it) }; image.delete(); zip.delete() }
    }

    @Test fun changingAccountDuringDownloadCannotPublishAnyMedia(): Unit = runBlocking {
        val store = SetMediaStore(context) {}
        val original = owner(); val target = owner(); val image = photo(); val zip = temp(".zip")
        var authorized = true
        try {
            val item = store.add(original, exercise, record, mediaUri(image))
            store.export(original, Uri.fromFile(zip), false) { it }
            val source = Source(listOf(DriveMediaArchive("file1", item.id, 1, zip.length()) to zip), target) { authorized = false }
            try {
                recoverDriveMedia(context, target, source, store, { if (!authorized) throw CancellationException("Account changed") })
                fail("Recovery must be cancelled")
            } catch (_: CancellationException) { }
            assertTrue(store.snapshot(target).isEmpty())
            assertFalse(store.file(target, item).exists())
            assertTrue(File(context.cacheDir, "drive-media-recovery").listFiles().orEmpty().isEmpty())
        } finally {
            for (account in listOf(original, target)) store.snapshot(account).forEach { store.remove(account, it) }
            image.delete(); zip.delete()
        }
    }

    @Test fun existingLocalFilesAreNeverDownloadedOrReplaced(): Unit = runBlocking {
        val store = SetMediaStore(context) {}
        val account = owner(); val image = photo(); val broken = temp(".zip")
        try {
            val item = store.add(account, exercise, record, mediaUri(image))
            val before = store.file(account, item).readBytes()
            broken.writeText("unrelated remote bytes")
            val source = Source(listOf(DriveMediaArchive("file1", item.id, 1, broken.length()) to broken), account)
            assertEquals(DriveRecoveryResult(0, 0), recoverDriveMedia(context, account, source, store, {}))
            assertEquals(0, source.downloads)
            assertArrayEquals(before, store.file(account, item).readBytes())
        } finally { store.snapshot(account).forEach { store.remove(account, it) }; image.delete(); broken.delete() }
    }

    @Test fun mismatchedArchiveCannotCreateAnotherMediaAndMissingCopiesAreReported(): Unit = runBlocking {
        val store = SetMediaStore(context) {}
        val original = owner(); val target = owner(); val image = photo(); val zip = temp(".zip")
        try {
            val item = store.add(original, exercise, record, mediaUri(image))
            store.export(original, Uri.fromFile(zip), false) { it }
            val wrongId = UUID.randomUUID().toString()
            val source = Source(listOf(DriveMediaArchive("file1", wrongId, 1, zip.length()) to zip), target)
            assertEquals(DriveRecoveryResult(0, 1), recoverDriveMedia(context, target, source, store, {}))
            assertTrue(store.snapshot(target).isEmpty())
            assertTrue(store.file(original, item).delete())
            assertEquals(DriveRecoveryResult(0, 1), recoverDriveMedia(context, original, Source(emptyList(), original), store, {}))
        } finally {
            for (account in listOf(original, target)) store.snapshot(account).forEach { store.remove(account, it) }
            image.delete(); zip.delete()
        }
    }
}
