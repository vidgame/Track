package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class MonthlyRewindTest {
    @Test fun monthlyAvailabilityChangesOnFirstAndSeenMonthDoesNotRepeat() {
        val september = YearMonth.of(2026, 9)
        val october = YearMonth.of(2026, 10)
        assertNull(pendingRewindMonth(LocalDate.of(2026, 10, 31), setOf(september)))
        assertEquals(october, pendingRewindMonth(LocalDate.of(2026, 11, 1), setOf(september)))
        assertNull(pendingRewindMonth(LocalDate.of(2026, 11, 18), setOf(september, october)))
        assertEquals(YearMonth.of(2026, 12), pendingRewindMonth(LocalDate.of(2027, 1, 1), emptySet()))
    }
    private val zone = ZoneId.of("Europe/Brussels")
    private val month = YearMonth.of(2026, 10)
    private val today = LocalDate.of(2026, 10, 28)
    private val exercise = Exercise(1, "Squat", "Jambes")
    private fun record(day: String, weight: Float = 50f, reps: Int = 5, id: Int = 1) = Record(
        id = id, exerciseId = 1, date = LocalDate.parse(day).atStartOfDay(zone).toInstant().toEpochMilli(), weight = weight, reps = reps
    )
    private fun build(rows: List<Record> = emptyList(), activity: List<StepHistoryEntry> = emptyList()) =
        buildMonthlyRewind(listOf(exercise), rows, activity, month, today, zone)

    @Test fun assistedBodyweightSetsCountButNotOnOtherExercises() {
        val dips = Exercise(2, "Dips", "Pecs", isBodyweight = true)
        val assisted = Record(id = 2, exerciseId = 2, date = LocalDate.parse("2026-10-05").atStartOfDay(zone).toInstant().toEpochMilli(),
            weight = -20f, reps = 10, bodyweightKg = 80f)
        val rewind = buildMonthlyRewind(listOf(exercise, dips), listOf(assisted, record("2026-10-06", weight = -20f)), emptyList(), month, today, zone)
        assertEquals(1, rewind.setCount)
        assertEquals(setOf(5), rewind.trainingDays)
        assertEquals(600.0, rewind.volumeKg, 0.001)
        // Sans poids du corps enregistré, l'assistance ne rend pas le volume négatif.
        val noBodyweight = buildMonthlyRewind(listOf(dips), listOf(assisted.copy(bodyweightKg = 0f)), emptyList(), month, today, zone)
        assertEquals(0.0, noBodyweight.volumeKg, 0.0)
    }

    @Test fun emptyMonthsAndPreviousMonthsAloneDoNotTriggerARewind() {
        assertFalse(build().hasActivity())
        assertFalse(build(listOf(record("2026-09-20"))).hasActivity())
        assertFalse(build(activity = listOf(StepHistoryEntry("20261001", 0, 0))).hasActivity())
        assertTrue(build(listOf(record("2026-10-01", weight = 0f))).hasActivity())
        assertTrue(build(activity = listOf(StepHistoryEntry("20261001", 1000, 0))).hasActivity())
        assertFalse(build(activity = listOf(StepHistoryEntry("20261001", 0, 100))).hasActivity())
    }

    @Test fun eligibilityRejectsShortUseAndImportedHistory() {
        val closed = LocalDate.of(2026, 11, 1)
        val since = month.atDay(1)
        assertFalse(build(listOf(record("2026-10-27"), record("2026-10-28"))).isEligible(since, closed))
        val imports = (1..28).map { StepHistoryEntry("202610%02d".format(it), 8000, 1695, CalorieKind.TOTAL) }
        assertFalse(build(activity = imports).isEligible(since, closed))
        val tracked = imports.map { it.copy(observedInTrack = true) }
        assertTrue(build(activity = tracked).isEligible(since, closed))
        assertFalse(build(activity = tracked).isEligible(month.atDay(27), closed))
        assertFalse(build(activity = tracked.take(7)).isEligible(since, closed))
        assertFalse(build(activity = tracked).isEligible(since, today))
        assertTrue(build(listOf(1, 5, 10, 14).map { record("2026-10-%02d".format(it)) }).isEligible(closed, closed))
    }

    @Test fun caloriesNeverMixActiveTotalAndUnknownValues() {
        val summary = build(activity = listOf(
            StepHistoryEntry("20261001", 8717, 1695, CalorieKind.TOTAL),
            StepHistoryEntry("20261002", 8717, 1800),
            StepHistoryEntry("20261003", 8717, 200, CalorieKind.ACTIVE),
            StepHistoryEntry("20261004", 8717, 400, CalorieKind.ACTIVE)
        ))
        assertEquals(300, summary.averageCalories)
        assertEquals(2, summary.calorieDays)
        assertNull(build(activity = listOf(StepHistoryEntry("20261001", 8717, 1695, CalorieKind.TOTAL))).averageCalories)
    }

    @Test fun calendarBoundariesAndFutureRecordsAreRespected() {
        val summary = build(listOf(record("2026-09-30"), record("2026-10-01"), record("2026-10-28"), record("2026-10-29"), record("2026-11-01")))
        assertEquals(setOf(1, 28), summary.trainingDays)
        assertEquals(2, summary.setCount)
        assertEquals(1, summary.previousTrainingDays)
        assertEquals(500.0, summary.volumeKg, .01)
    }

    @Test fun prMustBeatAllPreviousHistoryAndCountsEachExerciseOnce() {
        val summary = build(listOf(record("2026-08-01", 100f), record("2026-09-01", 50f), record("2026-10-01", 80f), record("2026-10-02", 110f), record("2026-10-03", 120f)))
        assertEquals(1, summary.records.size)
        assertEquals(120f, summary.records.single().record.weight)
        assertEquals(20f, summary.records.single().gainPercent!!, .001f)
        assertTrue(build(listOf(record("2026-09-01", 100f), record("2026-10-01", 100f))).records.isEmpty())
    }

    @Test fun firstSetIsBaselineButLaterImprovementsArePrs() {
        assertTrue(build(listOf(record("2026-10-01", 50f))).records.isEmpty())
        assertEquals(1, build(listOf(record("2026-10-01", 50f), record("2026-10-03", 60f))).records.size)
    }

    @Test fun healthHistoryUsesRealStorageFormatAndSeparateCoverage() {
        val summary = build(activity = listOf(
            StepHistoryEntry("20261001", 4000, 200, CalorieKind.ACTIVE), StepHistoryEntry("20261002", 8000, 0),
            StepHistoryEntry("20261003", 0, 400, CalorieKind.ACTIVE), StepHistoryEntry("20260930", 20000, 3000),
            StepHistoryEntry("20261029", 30000, 4000), StepHistoryEntry("invalid", 50000, 5000)
        ))
        assertEquals(6000, summary.averageSteps)
        assertEquals(300, summary.averageCalories)
        assertEquals(2, summary.stepDays)
        assertEquals(2, summary.calorieDays)
        assertNull(summary.dailySteps[2])
        assertNull(build().averageSteps)
        assertNull(build().averageCalories)
    }

    @Test fun trainingDaysAreDeduplicatedAndStreaksAreCalendarBased() {
        val summary = build(listOf(record("2026-10-01"), record("2026-10-01"), record("2026-10-02"), record("2026-10-04")))
        assertEquals(3, summary.trainingDays.size)
        assertEquals(2, summary.longestStreak)
        assertEquals(4, summary.setCount)
    }

    @Test fun bodyweightVolumeUsesTheWeightRecordedOnTheSet() {
        val summary = buildMonthlyRewind(listOf(exercise.copy(isBodyweight = true)), listOf(record("2026-10-01", 10f, 5).copy(bodyweightKg = 70f)), emptyList(), month, today, zone)
        assertEquals(400.0, summary.volumeKg, .01)
    }

    @Test fun invalidAndOrphanSetsDoNotPolluteSummary() {
        val summary = build(listOf(record("2026-10-01", Float.NaN), record("2026-10-01", reps = 0), record("2026-10-01").copy(exerciseId = 99)))
        assertEquals(0, summary.setCount)
        assertTrue(summary.categories.isEmpty())
    }

    @Test fun completedMonthHandlesLeapYearAndLocalMidnight() {
        val leap = buildMonthlyRewind(listOf(exercise), listOf(record("2024-02-29"), record("2024-03-01")), emptyList(), YearMonth.of(2024, 2), today, zone)
        assertEquals(setOf(29), leap.trainingDays)
        assertEquals(29, leap.dailySteps.size)
        assertEquals(LocalDate.of(2024, 2, 29), leap.through)
    }
}
