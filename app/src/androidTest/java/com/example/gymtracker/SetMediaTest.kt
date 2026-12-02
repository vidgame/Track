package com.example.gymtracker

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SetMediaTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val exercise = Exercise(31, "Développé couché", "Pectoraux")
    private val record = Record(42, 31, 1792915200000L, 80f, 8, note = "Pause en bas")
    private fun uri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    private fun temp(suffix: String) = File.createTempFile("media-test-", suffix, File(context.cacheDir, "lift-shares").apply { mkdirs() })
    private fun photo(): File = temp(".jpg").also { file ->
        val bitmap = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.CYAN) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
    }

    @Test fun backupRoundTripIsIsolatedDeduplicatedAndKeepsSeriesDetails(): Unit = runBlocking {
        val store = SetMediaStore(context)
        val owner = "media-test-${UUID.randomUUID()}"
        val other = "media-test-${UUID.randomUUID()}"
        val source = photo()
        val backup = temp(".zip")
        try {
            val item = store.add(owner, exercise, record, uri(source))
            source.delete() // Track owns a durable copy, independent of the gallery original.
            assertTrue(store.file(owner, item).exists())
            store.load(other)
            assertTrue(store.entries.value[other]!!.isEmpty())
            assertEquals(1, store.export(owner, uri(backup), true) { it.copy(favoriteAtBackup = true) })
            assertEquals(1, store.restore(other, uri(backup)))
            assertEquals(0, store.restore(other, uri(backup)))
            val restored = store.entries.value[other]!!.single()
            assertEquals(exercise, restored.exercise)
            assertEquals(record, restored.record)
            assertTrue(restored.favoriteAtBackup)
            assertArrayEquals(store.file(owner, item).readBytes(), store.file(other, restored).readBytes())
            val edited = record.copy(date = record.date + 86400000, weight = 85f)
            store.updateRecord(other, record, edited)
            assertTrue(store.entries.value[other]!!.single().matches(edited))
            assertEquals(85f, store.entries.value[other]!!.single().record.weight)
            assertEquals(1, SetMediaStore(context).apply { load(owner) }.entries.value[owner]!!.size)
            store.remove(other, restored)
            assertFalse(store.file(other, restored).exists())
            assertTrue(store.file(owner, item).exists())
            store.remove(owner, item)
        } finally { source.delete(); backup.delete() }
    }

    @Test fun incompleteAndUnsafeArchivesCannotModifyExistingLibrary(): Unit = runBlocking {
        val store = SetMediaStore(context)
        val owner = "media-test-${UUID.randomUUID()}"
        val source = photo()
        val backup = temp(".zip")
        val item = store.add(owner, exercise, record, uri(source))
        try {
            for (name in listOf("../escaped.media", "track-media.json")) {
                ZipOutputStream(backup.outputStream()).use { zip ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(if (name == "track-media.json") JSONObject().put("format", 1).put("media", org.json.JSONArray(listOf(item.json()))).toString().toByteArray() else byteArrayOf(1))
                    zip.closeEntry()
                }
                try { store.restore(owner, uri(backup)); fail("Archive should be rejected") }
                catch (_: IllegalArgumentException) { }
                catch (_: java.util.zip.ZipException) { } // Android 14+ rejects traversal before our parser.
                assertEquals(listOf(item), store.entries.value[owner])
                assertTrue(store.file(owner, item).exists())
            }
        } finally { store.remove(owner, item); source.delete(); backup.delete() }
    }

    @Test fun corruptPhotoDoesNotLeaveAnAttachment(): Unit = runBlocking {
        val store = SetMediaStore(context)
        val owner = "media-test-${UUID.randomUUID()}"
        val source = temp(".jpg").apply { writeText("not a photo") }
        try {
            try { store.add(owner, exercise, record, uri(source)); fail("Photo should be rejected") } catch (_: IllegalStateException) { }
            store.load(owner)
            assertTrue(store.entries.value[owner]!!.isEmpty())
        } finally { source.delete() }
    }

    @Test fun cameraRotationIsRespectedInThumbnailsAndViewer(): Unit = runBlocking {
        val source = photo()
        try {
            android.media.ExifInterface(source.path).apply {
                setAttribute(android.media.ExifInterface.TAG_ORIENTATION, "6")
                saveAttributes()
            }
            for (size in listOf(512, 2048)) {
                val bitmap = decodeSetPhoto(source, size)!!
                assertEquals(160, bitmap.width)
                assertEquals(120, bitmap.height)
                bitmap.recycle()
            }
        } finally { source.delete() }
    }

    @Test fun photosOnlyBackupExcludesVideoAndFullBackupRestoresBoth(): Unit = runBlocking {
        val store = SetMediaStore(context)
        val owner = "media-test-${UUID.randomUUID()}"
        val other = "media-test-${UUID.randomUUID()}"
        val source = photo()
        val video = temp(".mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("media-sample.mp4").use { input ->
            video.outputStream().use { input.copyTo(it) }
        }
        val backup = temp(".zip")
        try {
            store.add(owner, exercise, record, uri(source))
            val movie = store.add(owner, exercise, record, uri(video))
            assertTrue(movie.isVideo)
            assertEquals(1, store.export(owner, uri(backup), true) { it })
            assertEquals(1, store.restore(other, uri(backup)))
            assertFalse(store.entries.value[other]!!.single().isVideo)
            assertEquals(2, store.export(owner, uri(backup), false) { it })
            assertEquals(1, store.restore(other, uri(backup)))
            assertEquals(1, store.entries.value[other]!!.count { it.isVideo })
            val restored = store.entries.value[other]!!.first { it.isVideo }
            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(store.file(other, restored).path)
                assertEquals("1000", retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION))
            } finally { retriever.release() }
        } finally {
            for (account in listOf(owner, other)) store.entries.value[account].orEmpty().toList().forEach { store.remove(account, it) }
            source.delete(); video.delete(); backup.delete()
        }
    }

    @Test fun libraryShowsContextAndUsesTheSeriesFavorite() {
        val store = SetMediaStore.get(context)
        val owner = "media-test-${UUID.randomUUID()}"
        val source = photo()
        val item = runBlocking { store.add(owner, exercise, record, uri(source)) }
        val favorites = mutableStateMapOf<Int, Boolean>()
        try {
            compose.setContent { MaterialTheme(colorScheme = darkColorScheme(background = DarkBg, surface = CardBg, primary = NeonBlue, onBackground = TextWhite)) {
                SetMediaLibraryDialog(owner, listOf(exercise), listOf(record), favorites,
                    { id -> favorites[id] = !(favorites[id] ?: false) }, {})
            } }
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Développé couché").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("80.0kg × 8 reps").assertIsDisplayed()
            compose.onNodeWithText("Pause en bas").assertIsDisplayed()
            compose.onNodeWithContentDescription("Ouvrir le média de Développé couché").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Photo de Développé couché").fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithContentDescription("Retour").onLast().performClick()
            compose.onNodeWithContentDescription("Ajouter la série aux favoris").performClick()
            compose.runOnIdle { assertTrue(favorites[record.id] == true) }
            compose.onNodeWithContentDescription("Séries favorites").performClick()
            compose.onNodeWithText("Développé couché").assertIsDisplayed()
            compose.onNodeWithContentDescription("Retirer la série des favoris").performClick()
            compose.onNodeWithText("Aucun média pour ces filtres.").assertIsDisplayed()
            compose.onNodeWithContentDescription("Séries favorites").performClick()
            compose.onNodeWithContentDescription("Sauvegardes").performClick()
            compose.onNodeWithText("Sauvegarder").assertIsNotEnabled()
            compose.onNodeWithText("Exporter un fichier").performClick()
            compose.onNodeWithText("Photos uniquement").assertIsDisplayed()
            compose.onNodeWithText("Annuler").performClick()
            compose.onNodeWithText("Exporter mes médias").assertDoesNotExist()
            compose.waitForIdle()
            InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(400, 5000)
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { image ->
                File(context.getExternalFilesDir(null), "media-library.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                image.recycle()
            }
        } finally { runBlocking { store.remove(owner, item) }; source.delete() }
    }

    @Test fun libraryCanRetryDriveRecoveryWithNoLocalMediaAndKeepsManualImport() {
        val owner = "media-test-${UUID.randomUUID()}"
        var recoveries = 0
        var authorizations = 0
        compose.setContent { MaterialTheme {
            SetMediaLibraryDialog(owner, listOf(exercise), listOf(record), emptyMap(), {}, {},
                driveActions = DriveMediaActions(available = true, authorizing = false, error = null,
                    authorize = { _, _ -> authorizations++ }, clearError = {}, recover = { recoveries++ }))
        } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Ta médiathèque est vide").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Sauvegardes").performClick()
        compose.onNodeWithText("Réimporter").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, recoveries); assertEquals(0, authorizations) }
        compose.onNodeWithText("Réimporter une sauvegarde Track").assertDoesNotExist()
        compose.onNodeWithContentDescription("Sauvegardes").performClick()
        compose.onNodeWithText("Réimporter un fichier").assertIsEnabled().performClick()
        compose.onNodeWithText("Réimporter une sauvegarde Track").assertIsDisplayed()
        compose.onNodeWithText("Choisir un fichier").assertIsDisplayed()
        compose.onNodeWithText("Annuler").performClick()
        compose.runOnIdle { assertEquals(1, recoveries) }
    }

    @Test fun aRecoveredFileRefreshesAnAlreadyOpenViewerAndItsThumbnail() {
        val store = SetMediaStore.get(context)
        val owner = "media-test-${UUID.randomUUID()}"
        val source = photo(); val backup = temp(".zip")
        val item = runBlocking { store.add(owner, exercise, record, uri(source)) }
        try {
            runBlocking { store.export(owner, uri(backup), false) { it } }
            assertTrue(store.file(owner, item).delete())
            compose.setContent { MaterialTheme {
                SetMediaLibraryDialog(owner, listOf(exercise), listOf(record), emptyMap(), {}, {})
            } }
            compose.onNodeWithContentDescription("Ouvrir le média").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Média indisponible ou format non pris en charge sur ce téléphone.").fetchSemanticsNodes().isNotEmpty() }
            runBlocking { assertEquals(1, store.restore(owner, uri(backup), recoveryMediaId = item.id)) }
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Photo de Développé couché").fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithContentDescription("Retour").onLast().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Ouvrir le média de Développé couché").fetchSemanticsNodes().isNotEmpty() }
        } finally { runBlocking { store.remove(owner, item) }; source.delete(); backup.delete() }
    }

    @Test fun videoCanBePlayedFromTheLibrary() {
        val store = SetMediaStore.get(context)
        val owner = "media-test-${UUID.randomUUID()}"
        val source = temp(".mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("media-sample.mp4").use { input ->
            source.outputStream().use { input.copyTo(it) }
        }
        val item = runBlocking { store.add(owner, exercise, record, uri(source)) }
        try {
            compose.setContent { MaterialTheme(colorScheme = darkColorScheme(background = DarkBg, surface = CardBg, primary = NeonBlue, onBackground = TextWhite)) {
                SetMediaLibraryDialog(owner, listOf(exercise), listOf(record), emptyMap(), {}, {})
            } }
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Ouvrir le média").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Ouvrir le média").performClick()
            var ready = false
            compose.waitUntil(10_000) {
                androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom(android.widget.VideoView::class.java))
                    .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
                    .check { view, error ->
                        if (error != null) throw error
                        ready = (view as android.widget.VideoView).duration == 1000
                    }
                ready
            }
            compose.onNodeWithText("Média indisponible ou format non pris en charge sur ce téléphone.").assertDoesNotExist()
            compose.onAllNodesWithContentDescription("Retour").onLast().performClick()
            compose.onNodeWithText("Mes médias").assertIsDisplayed()
        } finally { runBlocking { store.remove(owner, item) }; source.delete() }
    }
}
