package com.example.gymtracker

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class MonthlyRewindUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun automaticLaunchDoesNotOpenAnyDialogForAnEmptyMonth() {
        val empty = buildMonthlyRewind(emptyList(), emptyList(), emptyList(), YearMonth.of(2026, 10), LocalDate.of(2026, 10, 28))
        compose.setContent { MaterialTheme {
            MonthlyRewindLaunch(MonthlyRewindLaunchState(true, empty, false, false) {})
        } }
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.onNodeWithContentDescription("Fermer le rewind").assertDoesNotExist()
    }

    @Test fun lateStartupPromptsWaitForTheOpenRewindWithoutResettingItsPage() {
        val data = buildMonthlyRewind(emptyList(), emptyList(), listOf(StepHistoryEntry("20261001", 1000, 0)), YearMonth.of(2026, 10), LocalDate.of(2026, 10, 28))
        var rewindPending by mutableStateOf(true)
        var updatePending by mutableStateOf(false)
        var drivePending by mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme {
            var active by remember { mutableStateOf<StartupPrompt?>(null) }
            val pending = buildSet {
                if (rewindPending) add(StartupPrompt.Rewind)
                if (updatePending) add(StartupPrompt.RecommendedUpdate)
                if (drivePending) add(StartupPrompt.DriveRecovery)
            }
            val prompt = nextStartupPrompt(active, pending, true)
            SideEffect { active = prompt }
            when (prompt) {
                StartupPrompt.Rewind -> MonthlyRewindLaunch(MonthlyRewindLaunchState(true, data, true, false) { rewindPending = false })
                StartupPrompt.RecommendedUpdate -> AlertDialog(onDismissRequest = { updatePending = false },
                    title = { Text("Mise à jour en attente") }, confirmButton = { TextButton(onClick = { updatePending = false }) { Text("Plus tard") } })
                StartupPrompt.DriveRecovery -> AlertDialog(onDismissRequest = { drivePending = false },
                    title = { Text("Réimporter mes médias") }, confirmButton = { TextButton(onClick = { drivePending = false }) { Text("Plus tard") } })
                else -> Unit
            }
        } }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithContentDescription("Mettre en pause").performClick()
        compose.onNodeWithText("Voir mon mois").performClick()
        compose.mainClock.advanceTimeBy(1200)
        compose.runOnIdle { updatePending = true; drivePending = true }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithText("01 / LA RÉGULARITÉ").assertIsDisplayed()
        compose.onNodeWithContentDescription("Reprendre le défilement").assertIsDisplayed()
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onNodeWithText("Mise à jour en attente").assertDoesNotExist()
        compose.onNodeWithContentDescription("Fermer le rewind").performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Mise à jour en attente").assertIsDisplayed()
        compose.onNodeWithText("Réimporter mes médias").assertDoesNotExist()
        compose.onNodeWithText("Plus tard").performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Réimporter mes médias").assertIsDisplayed()
        compose.onAllNodes(isDialog()).assertCountEquals(1)
    }

    @Test fun sixPagesNavigatePauseAndCloseWithRealisticData() {
        val zone = ZoneId.systemDefault()
        val exercises = listOf(Exercise(1, "Développé couché", "Pectoraux"), Exercise(2, "Squat", "Jambes"), Exercise(3, "Tractions", "Dos", true))
        val rows = exercises.flatMap { ex ->
            listOf(Record(exerciseId = ex.id, date = LocalDate.of(2026, 9, 15).atStartOfDay(zone).toInstant().toEpochMilli(), weight = 40f, reps = 8)) +
                (1..24).filter { it % 3 != 0 }.map { day -> Record(exerciseId = ex.id, date = LocalDate.of(2026, 10, day).atStartOfDay(zone).toInstant().toEpochMilli(), weight = 40f + day, reps = 10, bodyweightKg = if (ex.isBodyweight) 70f else 0f) }
        }
        val data = buildMonthlyRewind(exercises, rows, (1..27).map { StepHistoryEntry("202610${it.toString().padStart(2, '0')}", 4000 + it * 233 % 7000, 200 + it * 11) }, YearMonth.of(2026, 10), LocalDate.of(2026, 10, 28), zone)
        var closed = false
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindScreen(data) { closed = true } } }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithContentDescription("Mettre en pause").performClick()
        val directory = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)!!
        repeat(6) { page ->
            compose.mainClock.advanceTimeBy(1200)
            compose.onNode(isDialog()).captureToImage().asAndroidBitmap().let { bitmap ->
                File(directory, "rewind-${page + 1}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            if (page < 5) compose.onNodeWithText(if (page == 0) "Voir mon mois" else "La suite").performClick()
        }
        compose.onNodeWithText("C’est parti pour la suite").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test fun emptyMonthRemainsNavigableAndDoesNotInventHealthData() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindScreen(buildMonthlyRewind(emptyList(), emptyList(), emptyList(), YearMonth.of(2026, 10), LocalDate.of(2026, 10, 28))) {} } }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithContentDescription("Mettre en pause").performClick()
        repeat(4) { page ->
            compose.onNodeWithText(if (page == 0) "Voir mon mois" else "La suite").performClick()
            compose.mainClock.advanceTimeBy(1200)
        }
        compose.onNodeWithText("Pas de données d’activité pour ce mois.", substring = true).assertExists()
        compose.onNodeWithContentDescription("Fermer le rewind").assertExists()
    }

    @Test fun storiesAdvanceAutomaticallyAndPauseStopsTheClock() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindScreen(buildMonthlyRewind(emptyList(), emptyList(), emptyList(), YearMonth.of(2026, 10), LocalDate.of(2026, 10, 28))) {} } }
        compose.mainClock.advanceTimeBy(12000)
        compose.onNodeWithText("01 / LA RÉGULARITÉ").assertIsDisplayed()
        compose.onNodeWithContentDescription("Mettre en pause").performClick()
        compose.mainClock.advanceTimeBy(25000)
        compose.onNodeWithText("01 / LA RÉGULARITÉ").assertIsDisplayed()
        compose.onNodeWithContentDescription("Reprendre le défilement").performClick()
        compose.mainClock.advanceTimeBy(12000)
        compose.onNodeWithText("02 / LES RECORDS").assertIsDisplayed()
    }

    @Test fun holdingTheScreenPausesUntilRelease() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindScreen(buildMonthlyRewind(emptyList(), emptyList(), emptyList(), YearMonth.of(2026, 10), LocalDate.of(2026, 10, 28))) {} } }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNode(isDialog()).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(15000)
        compose.onNodeWithText("Voir mon mois").assertIsDisplayed()
        compose.onNode(isDialog()).performTouchInput { up() }
        compose.mainClock.advanceTimeBy(12000)
        compose.onNodeWithText("01 / LA RÉGULARITÉ").assertIsDisplayed()
    }
}
