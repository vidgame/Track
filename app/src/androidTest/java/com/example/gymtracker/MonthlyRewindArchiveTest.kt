package com.example.gymtracker

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class MonthlyRewindArchiveTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("rewind_test_archive", Context.MODE_PRIVATE)
    @After fun cleanup() { prefs.edit().clear().commit() }

    @Test fun queuedRewindSurvivesRestartUntilExplicitlyDismissed() {
        val month = YearMonth.of(2026, 9)
        val data = buildMonthlyRewind(emptyList(), emptyList(), listOf(StepHistoryEntry("20260904", 1000, 0)), month, LocalDate.of(2026, 10, 1)).copy(trainingDays = setOf(1, 5, 10, 14), setCount = 4)
        assertTrue(MonthlyRewindArchive(prefs, "account-a").save(data, pendingLaunch = true))
        val reloaded = MonthlyRewindArchive(prefs, "account-a")
        assertEquals(month, reloaded.pendingLaunch())
        assertNull(MonthlyRewindArchive(prefs, "account-b").pendingLaunch())
        assertEquals(listOf(month), reloaded.months())
        reloaded.acknowledgeLaunch()
        assertNull(MonthlyRewindArchive(prefs, "account-a").pendingLaunch())
        assertEquals(data, reloaded.read(month))
    }

    @Test fun legacyCaloriesAreHiddenAndObservedDaysSurviveReload() {
        val archive = MonthlyRewindArchive(prefs, "account-a")
        val data = buildMonthlyRewind(emptyList(), emptyList(),
            listOf(StepHistoryEntry("20260904", 8717, 300, CalorieKind.ACTIVE, true)),
            YearMonth.of(2026, 9), LocalDate.of(2026, 10, 1))
        assertTrue(archive.save(data))
        assertEquals(data, archive.read(data.month))
        val legacy = rewindToJson(data).apply { remove("calorieKind"); remove("observedStepDays") }
        val restored = rewindFromJson(legacy)
        assertNull(restored.averageCalories)
        assertEquals(0, restored.calorieDays)
        assertTrue(restored.observedStepDays.isEmpty())
        assertFalse(restored.isEligible(LocalDate.of(2026, 9, 1)))
    }

    @Test fun anOldEmptyRewindIsNeverQueuedForAutomaticDisplay() {
        val month = YearMonth.of(2026, 9)
        val archive = MonthlyRewindArchive(prefs, "account-a")
        val data = buildMonthlyRewind(emptyList(), emptyList(), emptyList(), month, LocalDate.of(2026, 10, 1))
        assertTrue(archive.save(data, pendingLaunch = true))
        assertNull(archive.pendingLaunch())
        prefs.edit().putString("pendingLaunch|account-a", month.toString()).commit()
        assertNull(MonthlyRewindArchive(prefs, "account-a").pendingLaunch())
    }

    @Test fun archivesSurviveReloadAndStaySeparatedByAccount() {
        val date = LocalDate.of(2026, 9, 4).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exercise = Exercise(4, "Squat", "Jambes")
        val first = buildMonthlyRewind(listOf(exercise), listOf(Record(exerciseId = 4, date = date, weight = 42.5f, reps = 8)), listOf(StepHistoryEntry("20260904", 6000, 300)), YearMonth.of(2026, 9), LocalDate.of(2026, 10, 1))
        val second = buildMonthlyRewind(emptyList(), emptyList(), emptyList(), YearMonth.of(2026, 10), LocalDate.of(2026, 11, 1))
        assertTrue(MonthlyRewindArchive(prefs, "account-a").save(first))
        assertTrue(MonthlyRewindArchive(prefs, "account-a").save(second))
        val reloaded = MonthlyRewindArchive(prefs, "account-a")
        assertEquals(listOf(second.month, first.month), reloaded.months())
        assertEquals(first, reloaded.read(first.month))
        assertTrue(MonthlyRewindArchive(prefs, "account-b").months().isEmpty())
        assertNull(MonthlyRewindArchive(prefs, "account-b").read(first.month))
    }

    @Test fun archiveListsViewedMonthsAndCanReplayThem() {
        val owner = "rewind-test-${System.nanoTime()}"
        val archivePrefs = context.getSharedPreferences("monthly_rewinds", Context.MODE_PRIVATE)
        val archive = MonthlyRewindArchive(archivePrefs, owner)
        val month = YearMonth.of(2026, 9)
        try {
            assertTrue(archive.save(buildMonthlyRewind(emptyList(), emptyList(), listOf(StepHistoryEntry("20260904", 1000, 0)), month, LocalDate.of(2026, 10, 1))))
            compose.mainClock.autoAdvance = false
            compose.setContent { MaterialTheme { MonthlyRewindLibrary(owner) {} } }
            compose.onNodeWithText("Mes rewinds").assertIsDisplayed()
            compose.onNodeWithContentDescription("Septembre 2026").performClick()
            compose.mainClock.advanceTimeBy(1200)
            compose.onNodeWithTag("rewind-page-Cover").assertIsDisplayed()
            compose.onNodeWithContentDescription("Fermer le rewind").performClick()
            compose.mainClock.advanceTimeBy(100)
            compose.onNodeWithContentDescription("Septembre 2026").assertIsDisplayed()
        } finally { archivePrefs.edit().remove("$owner|$month").commit() }
    }

    @Test fun recalculationRetainsPreviousVersionAndTracksPartialActivity() {
        val archive = MonthlyRewindArchive(prefs, "account-a")
        val month = YearMonth.of(2026, 9)
        val original = buildMonthlyRewind(emptyList(), emptyList(), listOf(StepHistoryEntry("20260904", 1000, 0)), month, LocalDate.of(2026, 10, 1))
        assertTrue(archive.save(original, activityComplete = false))
        assertFalse(archive.isActivityComplete(month))
        val updated = original.copy(setCount = 5)
        assertTrue(archive.save(updated, activityComplete = true))
        assertEquals(updated, archive.read(month))
        assertTrue(archive.isActivityComplete(month))
        assertEquals(original, rewindFromJson(org.json.JSONObject(archive.revisions(month).single())))
        assertEquals(listOf(month), archive.months())
    }

    @Test fun recalculationButtonUsesCurrentDataAndPreservesThePreviousSummary() {
        val owner = "rewind-test-${System.nanoTime()}"
        val archivePrefs = context.getSharedPreferences("monthly_rewinds", Context.MODE_PRIVATE)
        val archive = MonthlyRewindArchive(archivePrefs, owner)
        val month = YearMonth.of(2026, 9)
        val original = buildMonthlyRewind(emptyList(), emptyList(), listOf(StepHistoryEntry("20260904", 1000, 0)), month, LocalDate.of(2026, 10, 1))
        try {
            assertTrue(archive.save(original, false))
            compose.setContent { MaterialTheme { MonthlyRewindLibrary(owner, onRecalculate = { original.copy(setCount = 5) }) {} } }
            compose.onNodeWithContentDescription("Septembre 2026").performClick()
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
            compose.onNodeWithText("Recalculer").performScrollTo().performClick()
            compose.waitUntil(10_000) { archive.read(month)?.setCount == 5 }
            assertEquals(original, rewindFromJson(org.json.JSONObject(archive.revisions(month).single())))
        } finally {
            val editor = archivePrefs.edit()
            archivePrefs.all.keys.filter { it.startsWith("$owner|") || it.startsWith("revision|$owner|") }.forEach(editor::remove)
            editor.commit()
        }
    }
}
