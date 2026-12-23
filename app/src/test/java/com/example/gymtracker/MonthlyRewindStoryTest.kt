package com.example.gymtracker

import androidx.compose.ui.geometry.Offset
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
        assertEquals(listOf(RewindStoryPage.Cover, RewindStoryPage.Volume, RewindStoryPage.Recap), rewindPages(build(listOf(set("2026-10-02", 50f)))))
        assertEquals(RewindStoryPage.entries.toList(), rewindPages(build(listOf(set("2026-10-02", 50f), set("2026-10-09", 60f)), steps)))
    }

    @Test fun theMonthPlateCountsWorkoutsOrElseWalkingDays() {
        val steps = listOf(StepHistoryEntry("20261004", 8_000), StepHistoryEntry("20261009", 9_000))
        assertEquals(1, build(listOf(set("2026-10-02", 50f)), steps).plateDays())
        assertEquals(2, build(emptyList(), steps).plateDays())
    }

    @Test fun thePlateRollsWithoutSlippingUntilItBecomesTheFirstDay() {
        val rest = Offset(540f, 1233f)
        val turn = Offset(132f, 1188f)
        val peg = Offset(676f, 1188f)
        fun pose(t: Float) = platePose(t, rest, 453f, turn, peg, 63f)
        assertEquals(PlatePose(rest, 453f, 0f), pose(OPENING_ROLL))
        assertEquals(peg, pose(OPENING_HUNG).center)
        assertEquals(63f, pose(OPENING_HUNG).radius, .01f)
        val steps = (0..2000).map { pose(OPENING_ROLL + (OPENING_HUNG - OPENING_ROLL) * it / 2000) }
        steps.zipWithNext { a, b ->
            val rolled = Math.toRadians((b.degrees - a.degrees).toDouble()) * (a.radius + b.radius) / 2
            assertEquals((b.center.x - a.center.x).toDouble(), rolled, .05)
        }
    }

    @Test fun everyDayAndTheNumbersAreInPlaceBeforeThePageTurns() {
        assertTrue(OPENING_DONE < OPENING_SECONDS - 2f)
        for (count in 1..31) {
            assertEquals(0f, dayHung(OPENING_HUNG - .01f, 0, count), 0f)
            for (index in 0 until count) assertEquals("$index / $count", 1f, dayHung(OPENING_DONE, index, count), .001f)
            assertEquals(1f, statsShown(OPENING_DONE, count), .001f)
        }
        // Dans l'ordre du mois.
        val halfway = List(12) { dayHung(OPENING_HUNG + .7f, it, 12) }
        assertEquals(halfway.sortedDescending(), halfway)
    }

    @Test fun theBarOfACardGetsLoadedWithTrainingDays() {
        assertEquals(listOf(0, 1, 1, 2, 4, 5, 5), listOf(0, 1, 4, 5, 16, 17, 31).map(::tilePlates))
    }

    @Test fun everyMonthHasAnIconForEveryLoad() {
        assertEquals("month-01-0", monthIconName(YearMonth.of(2026, 1), 0))
        assertEquals("month-10-4", monthIconName(YearMonth.of(2026, 10), 16))
        val packed = rewindImages()
        for (month in 1..12) for (days in 0..31) monthIconName(YearMonth.of(2026, month), days).let { assertTrue(it, it in packed) }
    }

    @Test fun everySceneOfTheStoryIsPacked() {
        val packed = rewindImages()
        assertTrue((RewindScene.entries.map { it.file } + listOf("disc", "peg")).all { it in packed })
    }

    private fun rewindImages() = java.io.File("src/main/assets/rewind").list().orEmpty().map { it.removeSuffix(".webp") }.toSet()
}
