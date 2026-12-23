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
        val data = october()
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
        tap()
        compose.runOnIdle { updatePending = true; drivePending = true }
        compose.mainClock.advanceTimeBy(1000)
        page(RewindStoryPage.Consistency).assertIsDisplayed()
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

    /** Appui bref sur la page, à droite (suivante) ou à gauche (précédente). */
    private fun tap(x: Float = .8f) {
        compose.onNode(isDialog()).performTouchInput { down(percentOffset(x, .5f)); advanceEventTime(60); up() }
        compose.mainClock.advanceTimeBy(1200)
    }
    private fun page(page: RewindStoryPage) = compose.onNodeWithTag("rewind-page-${page.name}")
    private fun october(): MonthlyRewindData {
        val zone = ZoneId.systemDefault()
        val exercises = listOf(Exercise(1, "Développé couché", "Pecs"), Exercise(2, "Squat", "Jambes"), Exercise(3, "Tractions", "Dos", true), Exercise(4, "Curl", "Bras"))
        fun row(ex: Exercise, day: LocalDate, weight: Float) = Record(exerciseId = ex.id, date = day.atStartOfDay(zone).toInstant().toEpochMilli(), weight = weight, reps = 10, bodyweightKg = if (ex.isBodyweight) 70f else 0f)
        val rows = exercises.flatMap { ex ->
            listOf(3, 9, 15, 21).map { row(ex, LocalDate.of(2026, 9, it), 40f) } +
                (1..24).filter { it % 3 != 0 }.flatMap { day -> List(ex.id) { row(ex, LocalDate.of(2026, 10, day), 40f + day * ex.id / 3f) } }
        }
        val steps = (1..27).filter { it % 9 != 0 }.map { StepHistoryEntry("202610${it.toString().padStart(2, '0')}", 4000 + it * 1733 % 7000, 200 + it * 11, CalorieKind.ACTIVE) }
        return buildMonthlyRewind(exercises, rows, steps, YearMonth.of(2026, 10), LocalDate.of(2026, 11, 1), zone)
    }

    @Test fun sixPagesNavigatePauseAndCloseWithRealisticData() {
        val data = october()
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
            if (page < 5) tap()
        }
        compose.onNodeWithText("C’est parti pour la suite").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test fun thePagesReadInEnglishToo() {
        AppLanguageState.setForTest(AppLanguage.English)
        try {
            compose.mainClock.autoAdvance = false
            compose.setContent { MaterialTheme { MonthlyRewindScreen(october()) {} } }
            compose.mainClock.advanceTimeBy(1000)
            compose.onNodeWithContentDescription("Pause").performClick()
            val directory = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)!!
            for ((page, text) in listOf(2 to "training days", 3 to "You moved your limits", 4 to "Real work, real results", 5 to "And between workouts?")) {
                tap()
                compose.onNode(hasText(text, substring = true) and hasAnyAncestor(hasTestTag("rewind-page-${RewindStoryPage.entries[page - 1].name}"))).assertIsDisplayed()
                compose.onNode(isDialog()).captureToImage().asAndroidBitmap().let { bitmap ->
                    File(directory, "rewind-en-$page.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        } finally { AppLanguageState.setForTest(AppLanguage.French) }
    }

    @Test fun aMonthWithoutHealthDataSkipsThePageAndDoesNotInventIt() {
        val data = october().copy(dailySteps = List(31) { null }, averageSteps = null, averageCalories = null, stepDays = 0, calorieDays = 0, records = emptyList())
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindScreen(data) {} } }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithContentDescription("Mettre en pause").performClick()
        for (expected in listOf(RewindStoryPage.Consistency, RewindStoryPage.Volume, RewindStoryPage.Recap)) {
            tap()
            page(expected).assertIsDisplayed()
        }
        compose.onNodeWithText("Connecte Santé Connect", substring = true).assertExists()
        compose.onNodeWithContentDescription("Fermer le rewind").assertExists()
    }

    @Test fun aTapMovesForwardOrBackWithoutWaiting() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindScreen(october()) {} } }
        compose.mainClock.advanceTimeBy(1000)
        tap(.8f); page(RewindStoryPage.Consistency).assertIsDisplayed()
        tap(.8f); page(RewindStoryPage.Records).assertIsDisplayed()
        tap(.1f); page(RewindStoryPage.Consistency).assertIsDisplayed()
    }

    @Test fun storiesAdvanceAutomaticallyAndPauseStopsTheClock() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindScreen(october()) {} } }
        compose.mainClock.advanceTimeBy(9000)
        page(RewindStoryPage.Consistency).assertIsDisplayed()
        compose.onNodeWithContentDescription("Mettre en pause").performClick()
        compose.mainClock.advanceTimeBy(25000)
        page(RewindStoryPage.Consistency).assertIsDisplayed()
        compose.onNodeWithContentDescription("Reprendre le défilement").performClick()
        compose.mainClock.advanceTimeBy(9000)
        page(RewindStoryPage.Records).assertIsDisplayed()
    }

    @Test fun holdingTheScreenPausesUntilRelease() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindScreen(october()) {} } }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNode(isDialog()).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(15000)
        page(RewindStoryPage.Cover).assertIsDisplayed()
        compose.onNode(isDialog()).performTouchInput { up() }
        compose.mainClock.advanceTimeBy(9000)
        page(RewindStoryPage.Consistency).assertIsDisplayed()
    }
}
