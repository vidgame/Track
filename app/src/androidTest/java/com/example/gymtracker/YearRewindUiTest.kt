package com.example.gymtracker

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class YearRewindUiTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("monthly_rewinds", Context.MODE_PRIVATE)
    private val owner = "year-rewind-test-${System.nanoTime()}"
    private val zone = ZoneId.systemDefault()
    private val exercises = listOf(Exercise(1, "Développé couché", "Pecs"), Exercise(2, "Squat", "Jambes"), Exercise(3, "Tractions", "Dos", true))
    private fun row(day: LocalDate, exercise: Int, weight: Float, reps: Int = 10) = Record(exerciseId = exercise,
        date = day.atTime(18, 0).atZone(zone).toInstant().toEpochMilli(), weight = weight, reps = reps, bodyweightKg = if (exercise == 3) 75f else 0f)
    /** Deux ans d'entraînement, trois jours par semaine. */
    private val rows = (0 until 103).flatMap { week -> listOf(0L, 2L, 4L).flatMap { shift ->
        val day = LocalDate.of(2025, 1, 6).plusWeeks(week.toLong()).plusDays(shift)
        exercises.flatMap { ex -> List(3) { row(day, ex.id, if (ex.id == 3) week / 10f else 50f + week * .4f * ex.id) } }
    } }
    private fun year(today: LocalDate = LocalDate.of(2026, 12, 25)): YearRewindData {
        val walk = (0 until 350L).map { val day = LocalDate.of(2026, 1, 1).plusDays(it); StepHistoryEntry(day.toString().replace("-", ""), 5_000 + (it * 377 % 7_000).toInt(), 320, CalorieKind.ACTIVE, true) }
        return buildYearRewind(exercises, rows, walk, 2026, today, zone)
    }

    @Before fun french() { AppLanguageState.setForTest(AppLanguage.French) }
    @After fun cleanup() {
        val editor = prefs.edit()
        prefs.all.keys.filter { owner in it }.forEach(editor::remove)
        editor.commit()
    }
    private fun capture(name: String) = compose.onNode(isDialog()).captureToImage().asAndroidBitmap().let { bitmap ->
        File(context.getExternalFilesDir(null)!!, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** performScrollTo exige une horloge libre. */
    private fun door(index: Int): SemanticsNodeInteraction {
        compose.mainClock.autoAdvance = true
        val node = compose.onNodeWithTag("winter-door-$index").performScrollTo()
        compose.mainClock.autoAdvance = false
        return node
    }

    @Test fun yearRewindSurvivesRestartAndStaysOutOfTheMonths() {
        val data = year()
        assertTrue(MonthlyRewindArchive(prefs, owner).saveYear(data, pendingLaunch = true))
        val reloaded = MonthlyRewindArchive(prefs, owner)
        assertEquals(data, reloaded.pendingYear())
        assertTrue(reloaded.months().isEmpty())
        assertNull(MonthlyRewindArchive(prefs, "$owner-b").pendingYear())
        reloaded.acknowledgeYear()
        assertNull(MonthlyRewindArchive(prefs, owner).pendingYear())
        assertEquals(listOf(data), reloaded.years())
    }

    @Test fun libraryRestoresLostRewindsWithoutQueuingAny() {
        val archive = MonthlyRewindArchive(prefs, owner)
        PedometerManager.initialHistoryLoadFinished.value = true
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindLibrary(owner, loadWorkouts = { exercises to rows }) {} } }
        compose.waitUntil(20_000) { compose.mainClock.advanceTimeByFrame(); archive.months().size > 12 }
        assertTrue(archive.months().contains(YearMonth.of(2025, 1)))
        assertTrue(archive.years().any { it.year == 2025 })
        assertNull(archive.pendingLaunch())
        assertNull(archive.pendingYear())
        compose.waitUntil(5_000) { compose.mainClock.advanceTimeByFrame(); compose.onAllNodesWithTag("year-rewind-2025").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(400)
        capture("mois-collection")
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("rewind-collection").performScrollToIndex(9)
        compose.mainClock.autoAdvance = false
        capture("mois-collection2")
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("rewind-collection").performScrollToIndex(0)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("year-rewind-2025").performClick()
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("Ton année, une fenêtre à la fois.").assertExists()
    }

    @Test fun everyWindowOpensInTurnAndTheLastOneCloses() {
        val data = year()
        val windows = yearWindows(data)
        assertEquals(YearWindow.entries.toList(), windows)
        var closed = false
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { YearRewindScreen(data) { closed = true } } }
        compose.mainClock.advanceTimeBy(1_500)
        capture("noel-couverture")
        door(0).performClick()
        compose.mainClock.advanceTimeBy(300)
        capture("noel-battant")
        windows.forEachIndexed { index, window ->
            compose.mainClock.advanceTimeBy(2_600)
            compose.onNodeWithTag("winter-page-${window.name}").assertIsDisplayed()
            capture("noel-${index + 1}")
            if (index == 3) {
                compose.onNodeWithText("Calendrier").performClick()
                compose.mainClock.advanceTimeBy(1_000)
                door(12)
                compose.mainClock.advanceTimeBy(300)
                capture("noel-calendrier")
                door(3).performClick()
                compose.mainClock.advanceTimeBy(1_000)
            }
            compose.onNodeWithText(if (index == windows.lastIndex) "Bonne année !" else "Fenêtre suivante").performClick()
        }
        compose.runOnIdle { assertTrue(closed) }
    }
}
