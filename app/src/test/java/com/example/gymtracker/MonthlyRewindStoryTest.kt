package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class MonthlyRewindStoryTest {
    private val zone = ZoneId.of("Europe/Brussels")
    private val month = YearMonth.of(2026, 10)
    private fun build(rows: List<Record>, activity: List<StepHistoryEntry> = emptyList()) =
        buildMonthlyRewind(listOf(Exercise(1, "Squat", "Jambes")), rows, activity, month, LocalDate.of(2026, 11, 1), zone)
    private fun set(day: String, weight: Float) = Record(exerciseId = 1, date = LocalDate.parse(day).atStartOfDay(zone).toInstant().toEpochMilli(), weight = weight, reps = 5)

    @Test fun pagesWithoutDataAreSkipped() {
        val steps = listOf(StepHistoryEntry("20261004", 8_000))
        assertEquals(listOf(RewindStoryPage.Cover, RewindStoryPage.Recap), rewindPages(build(emptyList())))
        assertEquals(listOf(RewindStoryPage.Cover, RewindStoryPage.Steps, RewindStoryPage.Recap), rewindPages(build(emptyList(), steps)))
        assertEquals(listOf(RewindStoryPage.Cover, RewindStoryPage.Consistency, RewindStoryPage.Volume, RewindStoryPage.Recap), rewindPages(build(listOf(set("2026-10-02", 50f)))))
        assertEquals(RewindStoryPage.entries.toList(), rewindPages(build(listOf(set("2026-10-02", 50f), set("2026-10-09", 60f)), steps)))
    }

    @Test fun theMonthPlateCountsWorkoutsOrElseWalkingDays() {
        val steps = listOf(StepHistoryEntry("20261004", 8_000), StepHistoryEntry("20261009", 9_000))
        assertEquals(1, build(listOf(set("2026-10-02", 50f)), steps).plateDays())
        assertEquals(2, build(emptyList(), steps).plateDays())
    }

    @Test fun recordDaysAreTheDaysOfTheNewPrs() {
        val month = build(listOf(set("2026-09-02", 50f), set("2026-10-02", 45f), set("2026-10-09", 60f)))
        assertEquals(setOf(9), month.recordDays(zone))
        assertTrue(build(listOf(set("2026-10-02", 50f))).recordDays(zone).size <= 1)
    }

    @Test fun theBarOfACardGetsLoadedWithTrainingDays() {
        assertEquals(listOf(0, 1, 1, 2, 4, 5, 5), listOf(0, 1, 4, 5, 16, 17, 31).map(::tilePlates))
    }

    @Test fun everyMonthHasItsOwnSky() {
        val skies = (1..12).map { monthSky(YearMonth.of(2026, it)) }
        assertEquals(12, skies.map { Triple(it.top, it.middle, it.horizon) }.toSet().size)
        assertTrue(skies.all { it.sunX in 0f..1f && it.sunY in 0f..1f })
    }
}
