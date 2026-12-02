package com.example.gymtracker

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.util.UUID
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApprovedSecurityTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val exercise = Exercise(31, "Squat", "Jambes")
    private val record = Record(42, 31, 1700000000000L, 42.5f, 5)
    private fun file(suffix: String) = File.createTempFile("approved-", suffix, File(context.cacheDir, "lift-shares").apply { mkdirs() })
    private fun uri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    private fun photo() = file(".jpg").also { target ->
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
    }
    private fun rewrite(source: File, destination: File, transform: (String, ByteArray) -> ByteArray) {
        ZipFile(source).use { zip -> ZipOutputStream(destination.outputStream()).use { output ->
            zip.entries().asSequence().forEach { entry ->
                output.putNextEntry(ZipEntry(entry.name))
                output.write(transform(entry.name, zip.getInputStream(entry).use { it.readBytes() }))
                output.closeEntry()
            }
        } }
    }

    @Test fun legacyTokenMigratesOnlyAfterVerifiedEncryptionAndReloads() {
        val name = "approved-token-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val alias = "approved-${UUID.randomUUID()}"
        try {
            prefs.edit().putString("github_token", "synthetic-token").commit()
            val first = AdminTokenStore(context, prefs, alias).load()
            assertEquals("synthetic-token", first.token)
            assertNull(first.warning)
            assertFalse(prefs.contains("github_token"))
            assertFalse(prefs.getString(ENCRYPTED_ADMIN_TOKEN, "")!!.contains("synthetic-token"))
            assertEquals("synthetic-token", AdminTokenStore(context, prefs, alias).load().token)
        } finally {
            prefs.edit().clear().commit()
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
        }
    }

    @Test fun damagedCiphertextIsKeptAndReportedWithoutGeneratingReplacementKey() {
        val prefs = context.getSharedPreferences("approved-corrupt-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        try {
            prefs.edit().putString(ENCRYPTED_ADMIN_TOKEN, "damaged").commit()
            val loaded = AdminTokenStore(context, prefs, "missing-${UUID.randomUUID()}").load()
            assertEquals("", loaded.token)
            assertNotNull(loaded.warning)
            assertEquals("damaged", prefs.getString(ENCRYPTED_ADMIN_TOKEN, null))
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun installedCertificateIsAcceptedAndNonApkIsRejected() {
        validateUpdateSignature(context, context.applicationInfo.sourceDir)
        val invalid = file(".apk")
        try {
            invalid.writeText("not an APK")
            assertThrows(Exception::class.java) { validateUpdateSignature(context, invalid.path) }
        } finally { invalid.delete() }
    }

    @Test fun schedulingFailureAfterCommitCannotDeleteAddedOrRestoredFiles(): Unit = runBlocking {
        val store = SetMediaStore(context) { throw IllegalStateException("synthetic scheduling/status failure") }
        val owner = "approved-${UUID.randomUUID()}"
        val target = "approved-${UUID.randomUUID()}"
        val image = photo(); val archive = file(".zip")
        try {
            val item = store.add(owner, exercise, record, uri(image))
            assertTrue(store.file(owner, item).exists())
            store.export(owner, uri(archive), false) { it }
            assertEquals(1, store.restore(target, uri(archive)))
            val restored = store.snapshot(target).single()
            assertTrue(store.file(target, restored).exists())
            assertEquals(item.sha256, mediaSha256(store.file(target, restored)))
        } finally {
            store.snapshot(owner).forEach { store.remove(owner, it) }
            store.snapshot(target).forEach { store.remove(target, it) }
            image.delete(); archive.delete()
        }
    }

    @Test fun checksumsRejectTamperingAndLegacyArchivesStillImport(): Unit = runBlocking {
        val store = SetMediaStore(context)
        val owner = "approved-${UUID.randomUUID()}"; val target = "approved-${UUID.randomUUID()}"
        val image = photo(); val archive = file(".zip"); val changed = file(".zip"); val legacy = file(".zip")
        try {
            store.add(owner, exercise, record, uri(image))
            store.export(owner, uri(archive), false) { it }
            rewrite(archive, changed) { name, bytes -> if (name.endsWith(".media")) bytes + byteArrayOf(0) else bytes }
            try { store.restore(target, uri(changed)); fail("Tampering must fail") } catch (_: IllegalArgumentException) { }
            assertTrue(store.snapshot(target).isEmpty())
            rewrite(archive, legacy) { name, bytes ->
                if (name != "track-media.json") bytes else JSONObject(String(bytes, Charsets.UTF_8)).apply {
                    remove("integrityVersion")
                    getJSONArray("media").let { a -> (0 until a.length()).forEach { a.getJSONObject(it).remove("sha256") } }
                }.toString().toByteArray(Charsets.UTF_8)
            }
            assertEquals(1, store.restore(target, uri(legacy)))
            assertNotNull(store.snapshot(target).single().sha256)
        } finally {
            store.snapshot(owner).forEach { store.remove(owner, it) }; store.snapshot(target).forEach { store.remove(target, it) }
            listOf(image,archive,changed,legacy).forEach { it.delete() }
        }
    }

    @Test fun uuidCollisionWithDifferentBytesIsExplicitAndPreservesLocalFile(): Unit = runBlocking {
        val store = SetMediaStore(context)
        val owner = "approved-${UUID.randomUUID()}"
        val image = photo(); val archive = file(".zip"); val changed = file(".zip")
        try {
            val item = store.add(owner, exercise, record, uri(image))
            val original = store.file(owner, item).readBytes()
            store.export(owner, uri(archive), false) { it }
            // An old archive has no hash; a valid but different JPEG with the same UUID must still fail.
            rewrite(archive, changed) { name, bytes ->
                if (name.endsWith(".media")) bytes + byteArrayOf(0) else JSONObject(String(bytes, Charsets.UTF_8)).apply {
                    remove("integrityVersion"); getJSONArray("media").getJSONObject(0).remove("sha256")
                }.toString().toByteArray(Charsets.UTF_8)
            }
            try { store.restore(owner, uri(changed)); fail("Collision must fail") } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("Conflit")) }
            assertArrayEquals(original, store.file(owner, item).readBytes())
            assertEquals(1, store.snapshot(owner).size)
        } finally {
            store.snapshot(owner).forEach { store.remove(owner, it) }; listOf(image,archive,changed).forEach { it.delete() }
        }
    }

    @Test fun interruptedImportCanReuseIdenticalOrphanWithoutReplacingOtherFiles(): Unit = runBlocking {
        val store = SetMediaStore(context)
        val owner = "approved-${UUID.randomUUID()}"; val target = "approved-${UUID.randomUUID()}"
        val image = photo(); val archive = file(".zip")
        try {
            val item = store.add(owner, exercise, record, uri(image))
            store.export(owner, uri(archive), false) { it }
            val orphan = store.file(target, item)
            orphan.writeText("unexplained file")
            try { store.restore(target, uri(archive)); fail("Different orphan must be preserved") } catch (_: IllegalStateException) { }
            assertEquals("unexplained file", orphan.readText())
            assertTrue(store.snapshot(target).isEmpty())
            orphan.writeBytes(store.file(owner, item).readBytes())
            assertEquals(1, store.restore(target, uri(archive)))
            assertEquals(item.sha256, mediaSha256(orphan))
        } finally {
            store.snapshot(owner).forEach { store.remove(owner, it) }; store.snapshot(target).forEach { store.remove(target, it) }
            image.delete(); archive.delete()
        }
    }
}
