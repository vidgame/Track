package com.example.gymtracker

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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

/** Tous les écrans du rewind en anglais : aucun texte affiché ou lu par TalkBack ne doit rester en français. */
class RewindEnglishTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("monthly_rewinds", Context.MODE_PRIVATE)
    private val owner = "english-rewind-test-${System.nanoTime()}"
    private val zone = ZoneId.systemDefault()
    private val exercises = listOf(Exercise(1, "Bench press", "Pecs"), Exercise(2, "Squat", "Jambes"), Exercise(3, "Pull-ups", "Dos", true), Exercise(4, "Curl", "Bras"))
    private val rows = (0 until 103).flatMap { week -> listOf(0L, 1L, 4L).flatMap { shift ->
        val day = LocalDate.of(2025, 1, 6).plusWeeks(week.toLong()).plusDays(shift)
        exercises.flatMap { ex -> List(ex.id) { Record(exerciseId = ex.id, date = day.atTime(18, 0).atZone(zone).toInstant().toEpochMilli(), weight = if (ex.id == 3) week / 10f else 50f + week * .4f * ex.id, reps = 10, bodyweightKg = if (ex.id == 3) 75f else 0f) } }
    } }
    private val walk = (0 until 350L).map { val day = LocalDate.of(2026, 1, 1).plusDays(it); StepHistoryEntry(day.toString().replace("-", ""), 5_000 + (it * 377 % 7_000).toInt(), 320, CalorieKind.ACTIVE, true) }
    private val french = Regex("[àâçéèêëîïôùûœ]|\\b(le|la|les|de|des|du|un|une|et|en|ton|ta|tes|pas|jour|jours|mois|semaine|avec|sur|par|pour|dans)\\b", RegexOption.IGNORE_CASE)

    @Before fun english() { AppLanguageState.setForTest(AppLanguage.English) }
    @After fun cleanup() {
        AppLanguageState.setForTest(AppLanguage.French)
        val editor = prefs.edit()
        prefs.all.keys.filter { owner in it }.forEach(editor::remove)
        editor.commit()
    }

    private fun check(name: String) {
        val texts = compose.onAllNodes(SemanticsMatcher("tout") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }
        assertTrue("$name : aucun texte", texts.isNotEmpty())
        assertEquals("$name : textes restés en français", emptyList<String>(), texts.filter { french.containsMatchIn(it) }.distinct())
        assertEquals("$name : pourcentages à la française", emptyList<String>(), texts.filter { Regex("\\d[ \u00A0\u202F]%").containsMatchIn(it) })
        compose.onNode(isDialog()).captureToImage().asAndroidBitmap().let { bitmap ->
            File(context.getExternalFilesDir(null)!!, "en-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    private fun month(d: MonthlyRewindData, complete: Boolean, name: String) {
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindScreen(d, activityComplete = complete, onRecalculate = {}) {} } }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithContentDescription("Pause").performClick()
        val pages = rewindPages(d)
        fun tap() = compose.onNode(isDialog()).performTouchInput { down(percentOffset(.8f, .5f)); advanceEventTime(60); up() }
        if (d.trainingDays.isNotEmpty()) { check("$name-0"); tap() }
        pages.forEachIndexed { index, page ->
            compose.mainClock.advanceTimeBy(1_200)
            compose.onNodeWithTag("rewind-page-${page.name}").assertIsDisplayed()
            check("$name-${index + 1}")
            if (index < pages.lastIndex) tap()
        }
    }

    @Test fun everyPageOfAMonth() = month(buildMonthlyRewind(exercises, rows, walk, YearMonth.of(2026, 10), LocalDate.of(2026, 11, 1), zone), complete = false, "month")

    @Test fun aMonthWithoutSteps() = month(buildMonthlyRewind(exercises, rows, emptyList(), YearMonth.of(2026, 9), LocalDate.of(2026, 10, 1), zone), complete = true, "nosteps")

    @Test fun aMonthOfWalkingOnly() = month(buildMonthlyRewind(exercises, emptyList(), walk, YearMonth.of(2026, 8), LocalDate.of(2026, 9, 1), zone), complete = true, "walk")

    @Test fun theCollection() {
        PedometerManager.initialHistoryLoadFinished.value = true
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { MonthlyRewindLibrary(owner, loadWorkouts = { exercises to rows }) {} } }
        compose.waitUntil(20_000) { compose.mainClock.advanceTimeByFrame(); compose.onAllNodesWithTag("year-rewind-2025").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("My rewinds").assertIsDisplayed()
        check("collection")
    }

    @Test fun everyWindowOfTheHolidayRewind() {
        val data = buildYearRewind(exercises, rows, walk, 2026, LocalDate.of(2026, 12, 25), zone)
        val windows = yearWindows(data)
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { YearRewindScreen(data) {} } }
        compose.mainClock.advanceTimeBy(1_500)
        check("year-0")
        compose.mainClock.autoAdvance = true
        val first = compose.onNodeWithTag("winter-door-0").performScrollTo()
        compose.mainClock.autoAdvance = false
        first.performClick()
        compose.mainClock.advanceTimeBy(300)
        windows.forEachIndexed { index, window ->
            compose.mainClock.advanceTimeBy(2_600)
            compose.onNodeWithTag("winter-page-${window.name}").assertIsDisplayed()
            check("year-${index + 1}")
            if (index < windows.lastIndex) compose.onNodeWithText(tr("Fenêtre suivante")).performClick()
        }
    }
}
