package com.example.gymtracker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * La page du podomètre ne défile que si elle ne tient pas à l'écran (petit écran, paysage,
 * grande police) : sans conteneur défilant, il n'y a rien à faire défiler.
 */
private fun SemanticsNodeInteraction.scrollToIfPageScrolls(): SemanticsNodeInteraction =
    try { performScrollTo() } catch (e: AssertionError) {
        if (e.message?.contains("Scroll SemanticsAction") == true) this else throw e
    }

class PedometerDetailUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun crossingMondayUpdatesTheWeekTitleAndItsStatisticsTogether() {
        val date = mutableStateOf(LocalDate.of(2026, 11, 1))
        val original = PedometerManager.history.toList()
        try {
            compose.runOnUiThread {
                PedometerManager.history.clear()
                PedometerManager.history.addAll(listOf(
                    StepHistoryEntry("20261026", 1000, 200, CalorieKind.ACTIVE),
                    StepHistoryEntry("20261102", 6000, 600, CalorieKind.ACTIVE)
                ))
            }
            compose.setContent { MaterialTheme { PedometerDetailContent(date.value) {} } }
            compose.onNodeWithText("Semaine du 26/10 au 01/11").assertIsDisplayed()
            compose.onNodeWithText("200 kcal/j").scrollToIfPageScrolls().assertIsDisplayed()
            compose.runOnUiThread { date.value = LocalDate.of(2026, 11, 2) }
            compose.onNodeWithText("600 kcal/j").scrollToIfPageScrolls().assertIsDisplayed()
            compose.onNodeWithText("Semaine du 02/11 au 08/11").scrollToIfPageScrolls().assertIsDisplayed()
            compose.onNodeWithText("Semaine du 26/10 au 01/11").assertDoesNotExist()
        } finally {
            compose.runOnUiThread {
                PedometerManager.history.clear()
                PedometerManager.history.addAll(original)
            }
        }
    }

    @Test fun previousWeekShowsItsOwnCaloriesDespiteMissingCaloriesToday() {
        val today = LocalDate.now()
        val previousMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1)
        fun key(date: LocalDate) = date.format(DateTimeFormatter.BASIC_ISO_DATE)
        val original = PedometerManager.history.toList()
        try {
            compose.runOnUiThread {
                PedometerManager.history.clear()
                PedometerManager.history.addAll(listOf(
                    StepHistoryEntry(key(previousMonday), 1000, 200, CalorieKind.ACTIVE),
                    StepHistoryEntry(key(previousMonday.plusDays(1)), 3000, 400, CalorieKind.ACTIVE),
                    StepHistoryEntry(key(today), 4000)
                ))
            }
            compose.setContent { MaterialTheme { PedometerDetailScreen {} } }
            compose.onNodeWithContentDescription("Semaine précédente").scrollToIfPageScrolls().performClick()
            compose.onNodeWithText("300 kcal/j").scrollToIfPageScrolls().assertIsDisplayed()
            compose.onNodeWithText("2 jours renseignés · hors repos").assertIsDisplayed()
            compose.onNodeWithContentDescription("Semaine suivante").scrollToIfPageScrolls().performClick()
            compose.onNodeWithText("300 kcal/j").assertDoesNotExist()
        } finally {
            compose.runOnUiThread {
                PedometerManager.history.clear()
                PedometerManager.history.addAll(original)
            }
        }
    }
}
