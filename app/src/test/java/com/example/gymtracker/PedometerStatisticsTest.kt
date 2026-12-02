package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PedometerStatisticsTest {
    private val monday = LocalDate.of(2026, 11, 2)

    @Test fun mondayDoesNotDivideOneDayOfWalkingBySeven() {
        val summary = summarizePedometerWeek(listOf(StepHistoryEntry("20261102", 7000)), 0, monday)
        assertEquals(7000, summary.averageSteps)
        assertEquals(1, summary.stepDays)
    }

    @Test fun missingDaysDifferFromMeasuredZeroesAndFutureEntriesAreExcluded() {
        val summary = summarizePedometerWeek(listOf(
            StepHistoryEntry("20261102", 6000),
            StepHistoryEntry("20261103", 0, observedInTrack = true),
            StepHistoryEntry("20261104", 0), // Local placeholder, no measurement.
            StepHistoryEntry("20261106", 9000),
            StepHistoryEntry("invalid", 10000)
        ), 0, monday.plusDays(3))
        assertEquals(3000, summary.averageSteps)
        assertEquals(2, summary.stepDays)
    }

    @Test fun pastWeekCaloriesDoNotDependOnWhetherTodayHasCalories() {
        val summary = summarizePedometerWeek(listOf(
            StepHistoryEntry("20261026", 1000, 200, CalorieKind.ACTIVE),
            StepHistoryEntry("20261027", 2000, 400, CalorieKind.ACTIVE),
            StepHistoryEntry("20261102", 3000)
        ), 1, monday)
        assertEquals(300, summary.averageActiveCalories)
        assertEquals(2, summary.activeCalorieDays)
        assertEquals(1500, summary.averageSteps)
    }

    @Test fun activeCaloriesNeverIncludeTotalUnknownOrUnmeasuredDays() {
        val summary = summarizePedometerWeek(listOf(
            StepHistoryEntry("20261102", 1000, 300, CalorieKind.ACTIVE),
            StepHistoryEntry("20261103", 1000, 0, CalorieKind.ACTIVE),
            StepHistoryEntry("20261104", 1000, 1695, CalorieKind.TOTAL),
            StepHistoryEntry("20261105", 1000, 2000)
        ), 0, monday.plusDays(3))
        assertEquals(150, summary.averageActiveCalories)
        assertEquals(2, summary.activeCalorieDays)
    }

    @Test fun emptyWeeksShowMissingValuesAndYearBoundariesUseCalendarWeeks() {
        val empty = summarizePedometerWeek(emptyList(), 0, monday)
        assertNull(empty.averageSteps)
        assertNull(empty.averageActiveCalories)
        val summary = summarizePedometerWeek(listOf(
            StepHistoryEntry("20251228", 9000),
            StepHistoryEntry("20251229", 1000), StepHistoryEntry("20260101", 3000)
        ), 0, LocalDate.of(2026, 1, 1))
        assertEquals(2000, summary.averageSteps)
        assertEquals(2, summary.stepDays)
    }
}
