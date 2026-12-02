package com.example.gymtracker

import android.graphics.BitmapFactory
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class LiftShareTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val exercise = Exercise(1, "Tractions prise neutre", "Dos", true, 83f)
    private val record = Record(1, 1, 1773446400000L, 12.5f, 8, 83f, "Note confidentielle")

    @Test fun exportedJpegHasReadableUriAndBrandingSurvivesOptions() {
        val data = liftShareData(exercise, record, true)
        val full = renderLiftShareCard(context, data, true, true)
        val minimal = renderLiftShareCard(context, data, false, false)
        val logoFull = android.graphics.Bitmap.createBitmap(full, 62, 699, 270, 90)
        val logoMinimal = android.graphics.Bitmap.createBitmap(minimal, 62, 699, 270, 90)
        assertTrue(logoFull.sameAs(logoMinimal))
        assertFalse(full.sameAs(minimal))
        val file = writeLiftShareJpeg(context, full)
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val decoded = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }!!
            assertEquals(1080, decoded.width)
            assertEquals(810, decoded.height)
            assertTrue(file.length() in 10_000..1_000_000)
            val output = File(context.getExternalFilesDir(null), "share-preview.jpg")
            file.copyTo(output, overwrite = true)
            decoded.recycle()
        } finally { file.delete(); full.recycle(); minimal.recycle(); logoFull.recycle(); logoMinimal.recycle() }
    }

    @Test fun previewSupportsOptionsAndDoesNotExposeBodyMass() {
        compose.setContent { MaterialTheme { LiftShareDialog(exercise, record, true) {} } }
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Carte : Tractions prise neutre, PDC + 12,5 kg, 8 répétitions").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Afficher la date").assertIsDisplayed()
        compose.onNodeWithText("Badge record perso").assertIsDisplayed()
        compose.onAllNodes(isToggleable()).assertCountEquals(2)
        compose.onAllNodes(isToggleable())[0].performClick()
        compose.onAllNodes(isToggleable())[1].performClick()
        compose.onNodeWithText("Afficher le nom de l’app").assertDoesNotExist()
        compose.onNodeWithText("83", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Note confidentielle").assertDoesNotExist()
        compose.waitForIdle()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Carte : Tractions prise neutre, PDC + 12,5 kg, 8 répétitions").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Partager", useUnmergedTree = true).assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Enregistrer", useUnmergedTree = true).assertIsDisplayed().assertIsEnabled()
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { image ->
            File(context.getExternalFilesDir(null), "share-screen.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
    }

    @Test fun normalSeriesDoesNotOfferFalsePersonalRecordBadge() {
        compose.setContent { MaterialTheme { LiftShareDialog(exercise, record, false) {} } }
        compose.onNodeWithText("Badge record perso").assertDoesNotExist()
        compose.onAllNodes(isToggleable()).assertCountEquals(1)
    }

    @Test fun mediaButtonFromRecordDetailsOpensSeriesLibrary() {
        compose.setContent { MaterialTheme { PRDetailsDialog(exercise, record, false, {}, {}) } }
        compose.onNodeWithText("Média").performClick()
        compose.onNodeWithText("Médias de la série").assertIsDisplayed()
        compose.onNodeWithText("Ajouter une photo ou vidéo").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Retour").onLast().performClick()
        compose.onNodeWithText("Médias de la série").assertDoesNotExist()
        compose.onNodeWithText("Partager").performClick()
        compose.onNodeWithText("Aperçu du partage").assertIsDisplayed()
    }

    @Test fun seriesMediaScreenSurvivesStateRestoration() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { MaterialTheme { PRDetailsDialog(exercise, record, false, {}, {}) } }
        compose.onNodeWithText("Média").performClick()
        compose.onNodeWithText("Photos et vidéos").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Médias de la série").assertIsDisplayed()
        compose.onNodeWithText("Ajouter une photo ou vidéo").assertIsDisplayed()
        compose.onNodeWithText("Photos et vidéos").assertIsDisplayed()
    }
}
