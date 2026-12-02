package com.example.gymtracker

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.*
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class UpdateExperienceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun installedUpdateShowsReleaseNotesAndAVisibleContinueAction() {
        var dismissed = false
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            UpdateAnnouncementDialog("v1.2.0", "Du nouveau dans Track.",
                "Ta mise à jour est installée. Voici ce qui change pour tes prochaines séances.",
                "Sauvegardes Google Drive\n- Retrouve tes médias après une réinstallation.\n- Garde un œil sur ta sauvegarde automatique.\n\nTon mois en un regard\n- Découvre ton Rewind quand tu as de l’activité à partager.",
                "C’est parti", { dismissed = true }, { dismissed = true }, installed = true)
        } }
        compose.onNodeWithText("MISE À JOUR INSTALLÉE").assertIsDisplayed()
        compose.onNodeWithText("v1.2.0").assertIsDisplayed()
        compose.onNodeWithText("C’est parti").assertIsDisplayed()
        compose.onNode(isDialog()).captureToImage().asAndroidBitmap().let { bitmap ->
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            File(context.getExternalFilesDir(null), "update-experience.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithText("C’est parti").performClick()
        compose.runOnIdle { assertTrue(dismissed) }
    }

    @Test fun longReleaseNotesDoNotHideUpdateOrLaterActions() {
        var update = false
        var later = false
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            UpdateAnnouncementDialog("v1.3.0", "Mise à jour disponible", "Une nouvelle version de Track est prête.",
                (1..35).joinToString("\n") { "- Amélioration $it : un détail de cette version." },
                "Mettre à jour Track", { update = true }, { later = true }, currentVersion = "v1.2.0", secondaryLabel = "Plus tard")
        } }
        val sliderBounds = compose.onNodeWithContentDescription("Progression du défilement").getUnclippedBoundsInRoot()
        val buttonBounds = compose.onNodeWithText("Mettre à jour Track").getUnclippedBoundsInRoot()
        assertTrue((sliderBounds.bottom - sliderBounds.top) > (sliderBounds.right - sliderBounds.left))
        assertTrue(sliderBounds.bottom <= buttonBounds.top)
        compose.onNodeWithContentDescription("Progression du défilement").assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.waitUntil(5000) { compose.onAllNodesWithText("Amélioration 35 : un détail de cette version.").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Amélioration 35 : un détail de cette version.").assertIsDisplayed()
        compose.onNodeWithText("Mettre à jour Track").assertIsDisplayed().performClick()
        compose.onNodeWithText("Plus tard").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(update); assertTrue(later) }
    }

    @Test fun loginChecksAndCloudRestorationOpenTheAnnouncementOnlyOnceAtTheEnd() {
        var ready by mutableStateOf(false)
        var checkingCloud by mutableStateOf(true)
        var checkingUpdate by mutableStateOf(true)
        var opened = 0
        var closed = 0
        compose.setContent { MaterialTheme(colorScheme = darkColorScheme()) {
            if (startupChecksComplete(ready, checkingUpdate, checkingCloud)) {
                DisposableEffect(Unit) { opened++; onDispose { closed++ } }
                UpdateAnnouncementDialog("v1", "Du nouveau dans Track.", "Mise à jour installée.", "Les nouveautés.", "C’est parti", {}, {})
            }
        } }
        compose.runOnIdle { ready = true }
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.runOnIdle { checkingUpdate = false }
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.runOnIdle { ready = false }
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.runOnIdle { ready = true }
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.runOnIdle { checkingCloud = false }
        compose.onNodeWithText("Du nouveau dans Track.").assertIsDisplayed()
        compose.runOnIdle { org.junit.Assert.assertEquals(1, opened); org.junit.Assert.assertEquals(0, closed) }
    }
}
