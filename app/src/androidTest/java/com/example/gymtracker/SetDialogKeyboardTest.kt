package com.example.gymtracker

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Le bouton de validation reste visible au-dessus du clavier, quel que soit le champ en cours de saisie. */
class SetDialogKeyboardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation = instrumentation.uiAutomation
    private val context = instrumentation.targetContext
    private var savedProMode = false
    private var savedScale = EffortScale.RIR
    private var savedImeSetting = ""

    @Before fun setUp() {
        savedProMode = EffortPreferences.proMode(context)
        savedScale = EffortPreferences.scale(context)
        // Sans ce réglage, un émulateur doté d'un clavier physique n'affiche pas le clavier à l'écran.
        savedImeSetting = shell("settings get secure show_ime_with_hard_keyboard")
        shell("settings put secure show_ime_with_hard_keyboard 1")
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }

    @After fun tearDown() {
        EffortPreferences.setProMode(context, savedProMode)
        EffortPreferences.setScale(context, savedScale)
        if (savedImeSetting == "null") shell("settings delete secure show_ime_with_hard_keyboard")
        else shell("settings put secure show_ime_with_hard_keyboard $savedImeSetting")
    }

    private fun shell(command: String): String =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .bufferedReader().use { it.readText().trim() }

    /** Haut du clavier à l'écran, null s'il est fermé. */
    private fun keyboardTop(): Int? = automation.windows
        .firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        ?.let { window -> Rect().also(window::getBoundsInScreen) }
        ?.takeIf { it.height() > 200 }?.top

    /** Haut du clavier annoncé aux applications par le système. */
    private fun reportedKeyboardTop(): Int = compose.runOnUiThread {
        val decor = compose.activity.window.decorView
        val location = IntArray(2).also(decor::getLocationOnScreen)
        location[1] + decor.height - decor.rootWindowInsets.getInsets(android.view.WindowInsets.Type.ime()).bottom
    }

    /**
     * Attend que le clavier soit ouvert et immobile (il se ferme un instant entre deux champs).
     * Au tout premier affichage sur un appareil neuf, Gboard montre quelques secondes une bulle d'aide
     * au-dessus des touches : sa fenêtre dépasse alors du clavier annoncé aux applications. On attend
     * que les deux mesures concordent.
     */
    private fun settledKeyboardTop(): Int {
        var last: Int? = null
        var stable = 0
        compose.waitUntil(15_000L) {
            Thread.sleep(100)
            val top = keyboardTop()
            stable = if (top != null && top == last && top == reportedKeyboardTop()) stable + 1 else 0
            last = top
            stable >= 7
        }
        compose.waitForIdle()
        return checkNotNull(last)
    }

    private fun problem(field: String, button: String, buttonExpected: Boolean): String? {
        compose.onNodeWithText(field).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        compose.onNodeWithText(field).performClick()
        val top = settledKeyboardTop()
        fun hidden(label: String): String? {
            val node = compose.onNodeWithText(label).fetchSemanticsNode()
            val bottom = node.positionOnScreen.y + node.size.height
            val visible = node.boundsInWindow.height
            return if (bottom <= top + 1 && visible >= node.size.height - 1) null
            else "$field -> « $label » caché : bas $bottom, clavier $top, hauteur visible $visible/${node.size.height}"
        }
        return listOfNotNull(hidden(field), if (buttonExpected) hidden(button) else null).takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    private fun assertVisible(button: String, fields: List<String>, buttonExpected: Boolean = true) {
        val problems = fields.mapNotNull { problem(it, button, buttonExpected) }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    private fun rotateToLandscape() {
        compose.activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        compose.waitUntil(10_000L) {
            compose.activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        }
    }

    private fun showSetDialog(proMode: Boolean, bodyweight: Boolean) {
        EffortPreferences.setProMode(context, proMode)
        EffortPreferences.setScale(context, EffortScale.RIR)
        compose.setContent {
            MaterialTheme { PremiumLogDialog(Exercise(1, "Test", "Pecs", isBodyweight = bodyweight), null, 80f, {}, {}) }
        }
    }

    @Test fun normalMode() {
        showSetDialog(proMode = false, bodyweight = false)
        assertVisible("Enregistrer", listOf("Poids", "Reps", "Notes"))
    }

    @Test fun normalModeBodyweight() {
        showSetDialog(proMode = false, bodyweight = true)
        assertVisible("Enregistrer", listOf("Leste", "Reps", "Poids du corps", "Notes"))
    }

    @Test fun proMode() {
        showSetDialog(proMode = true, bodyweight = false)
        assertVisible("Enregistrer", listOf("Poids", "Reps", "RIR (facultatif)", "Notes"))
    }

    @Test fun proModeBodyweight() {
        showSetDialog(proMode = true, bodyweight = true)
        assertVisible("Enregistrer", listOf("Leste", "Reps", "Poids du corps", "RIR (facultatif)", "Notes"))
    }

    @Test fun invalidValuesStayExplainedAboveTheKeyboard() {
        showSetDialog(proMode = true, bodyweight = true)
        compose.onNodeWithText("RIR (facultatif)").performTextInput("99")
        compose.onNodeWithText("Leste").performClick()
        settledKeyboardTop()
        compose.onNodeWithText("Enregistrer").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Saisis un poids valide", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Le RIR doit être un nombre entier entre 0 et 10.", useUnmergedTree = true).assertIsDisplayed()
    }

    /** En paysage, la place manque pour garder le bouton fixe : le champ reste visible et le bouton s'atteint en défilant. */
    @Test fun landscape() {
        rotateToLandscape()
        showSetDialog(proMode = true, bodyweight = false)
        assertVisible("Enregistrer", listOf("Poids", "RIR (facultatif)", "Notes"), buttonExpected = false)
        compose.onNodeWithText("Enregistrer").performScrollTo().assertIsDisplayed()
    }

    @Test fun landscapeNewExercise() {
        rotateToLandscape()
        compose.setContent { MaterialTheme { PremiumAddExerciseDialog({}, { _, _, _, _ -> }) } }
        assertVisible("Créer", listOf("Rechercher un exercice"), buttonExpected = false)
        compose.onNodeWithText("Saisie libre").performScrollTo().performClick()
        assertVisible("Créer", listOf("Nom"), buttonExpected = false)
        compose.onNodeWithText("Créer").performScrollTo().assertIsDisplayed()
    }

    @Test fun touchingOutsideClosesButTouchingTheCardDoesNot() {
        var closed = 0
        EffortPreferences.setProMode(context, false)
        compose.setContent {
            MaterialTheme { PremiumLogDialog(Exercise(1, "Test", "Pecs"), null, 80f, { closed++ }, {}) }
        }
        compose.onNodeWithText("Nouvelle Série").performTouchInput { click() }
        compose.runOnIdle { org.junit.Assert.assertEquals(0, closed) }
        compose.onNode(isDialog()).performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f, 5f)) }
        compose.runOnIdle { org.junit.Assert.assertEquals(1, closed) }
    }

    /** Long historique : le nom débloque « Supprimer », qui reste visible au-dessus du clavier. */
    @Test fun deleteExerciseAsksForItsName() {
        var deleted = 0
        compose.setContent { MaterialTheme { DeleteExerciseDialog("Développé couché", 31, { deleted++ }, {}) } }
        compose.onNodeWithText("31 séries", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Supprimer").assertIsNotEnabled()
        assertVisible("Supprimer", listOf("Nom de l’exercice"))
        compose.onNodeWithText("Nom de l’exercice").performTextInput("developpe couche")
        compose.onNodeWithText("Supprimer").assertIsEnabled().performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals(1, deleted) }
    }

    @Test fun newExercise() {
        compose.setContent { MaterialTheme { PremiumAddExerciseDialog({}, { _, _, _, _ -> }) } }
        assertVisible("Créer", listOf("Rechercher un exercice"))
        compose.onNodeWithText("Saisie libre").performClick()
        assertVisible("Créer", listOf("Nom"))
    }
}
