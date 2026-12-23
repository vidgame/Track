package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class YearRewindTest {
    private val zone = ZoneId.of("Europe/Brussels")
    private val squat = Exercise(1, "Squat", "Jambes")
    private val bench = Exercise(2, "Développé couché", "Pecs")
    private val observedSince = LocalDate.of(2020, 1, 1)
    private fun set(day: String, exercise: Int = 1, weight: Float = 100f, reps: Int = 10) = Record(
        exerciseId = exercise, date = LocalDate.parse(day).atTime(18, 0).atZone(zone).toInstant().toEpochMilli(), weight = weight, reps = reps)
    private fun steps(day: LocalDate, count: Int, observed: Boolean = true) =
        StepHistoryEntry(day.toString().replace("-", ""), count, 200, CalorieKind.ACTIVE, observed)
    private fun build(rows: List<Record>, activity: List<StepHistoryEntry> = emptyList(), today: String = "2026-12-25") =
        buildYearRewind(listOf(squat, bench), rows, activity, 2026, LocalDate.parse(today), zone)

    @Test fun seasonRunsFromDecember25ToJanuary30() {
        assertNull(yearRewindSeason(LocalDate.of(2026, 12, 24)))
        assertEquals(2026, yearRewindSeason(LocalDate.of(2026, 12, 25)))
        assertEquals(2026, yearRewindSeason(LocalDate.of(2026, 12, 31)))
        assertEquals(2026, yearRewindSeason(LocalDate.of(2027, 1, 1)))
        assertEquals(2026, yearRewindSeason(LocalDate.of(2027, 1, 30)))
        assertNull(yearRewindSeason(LocalDate.of(2027, 1, 31)))
        assertNull(yearRewindSeason(LocalDate.of(2027, 7, 1)))
    }

    @Test fun yearCountsOnlyItsOwnSetsAndComparesTheSamePeriod() {
        val data = build(listOf(
            set("2025-03-01"), set("2025-12-28", weight = 500f), // Après le 25 décembre 2025 : hors comparaison.
            set("2026-01-01"), set("2026-01-05", exercise = 2, weight = 50f), set("2026-03-13"), set("2026-03-13"), set("2026-12-26")))
        assertEquals(3, data.trainingDays)
        assertEquals(4, data.setCount)
        assertEquals(40L, data.reps)
        assertEquals(3500.0, data.volumeKg, 0.001)
        assertEquals(1000.0, data.previousVolumeKg, 0.001)
        assertEquals(listOf(2, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0), data.monthlyDays)
        assertEquals(listOf("Squat" to 3, "Développé couché" to 1), data.topExercises)
        assertEquals(listOf(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 13)), data.partyDays)
        assertTrue(data.isPartial)
        assertFalse(build(emptyList(), today = "2027-01-10").isPartial)
    }

    @Test fun recordsNeedAnEarlierReferenceAndWeeksChainAcrossMonths() {
        val data = build(listOf(set("2025-06-01", weight = 100f), set("2026-01-28", weight = 110f), set("2026-02-04", exercise = 2, weight = 40f),
            set("2026-02-09", exercise = 2, weight = 40f), set("2026-03-02")))
        assertEquals(1, data.recordCount)
        assertEquals("Squat", data.records.single().exercise.name)
        assertEquals(10f, data.records.single().gainPercent!!, 0.1f)
        assertEquals(3, data.longestWeekStreak)
    }

    @Test fun everyWindowNeedsItsDataAndTheVerdictComesLast() {
        val rows = (0 until 40).flatMap { week -> List(6) { set(LocalDate.of(2026, 1, 1).plusWeeks(week.toLong()).toString()) } }
        val gymOnly = yearWindows(build(rows))
        assertEquals(YearWindow.Verdict, gymOnly.last())
        assertFalse(YearWindow.NorthPole in gymOnly || YearWindow.Steps in gymOnly || YearWindow.Garland in gymOnly)
        val walk = (0 until 90L).map { steps(LocalDate.of(2026, 5, 1).plusDays(it), 9_000) }
        assertEquals(listOf(YearWindow.NorthPole, YearWindow.Steps, YearWindow.Garland, YearWindow.Verdict), yearWindows(build(emptyList(), walk)))
        assertEquals(listOf(YearWindow.Verdict), yearWindows(build(emptyList())))
        // Autant de loufoque que de sérieux quand tout est renseigné (le verdict mêle les deux).
        val full = (rows + set("2025-01-05", weight = 50f)).let { yearWindows(build(it, walk)) }
        assertEquals(YearWindow.entries.toList(), full)
        assertEquals(6, full.count { it.silly })
        assertEquals(6, full.dropLast(1).count { !it.silly })
    }

    @Test fun conversionsKeepTheirAnnouncedScale() {
        val data = build(List(300) { set("2026-05-01") }, listOf(steps(LocalDate.of(2026, 5, 1), 20_000)))
        assertEquals(2_000L, data.reindeer) // 300 t / 150 kg
        assertEquals(30L, data.trees)
        assertEquals(1.67, data.movies, 0.01) // 3 000 × 3 s = 2 h 30
        assertEquals(15.0, data.walkedKm, 0.001)
        assertEquals(1L, data.garlandDays) // 200 kcal ≈ 233 Wh ; 5 W × 24 h = 120 Wh
    }

    @Test fun titlesRewardTheRarestFeat() {
        assertEquals(YearTitle.Snowflake, yearTitle(build(listOf(set("2026-05-04")))))
        assertEquals(YearTitle.ChristmasGuard, yearTitle(build(listOf(set("2026-12-25")))))
        assertEquals(YearTitle.Metronome, yearTitle(build((0L until 20).map { set(LocalDate.of(2026, 2, 2).plusWeeks(it).toString()) })))
    }

    private val history = listOf("2025-08-01", "2025-08-08", "2025-08-15", "2025-08-22", "2025-09-10",
        "2026-05-01", "2026-05-08", "2026-05-15", "2026-05-22", "2026-12-01", "2026-12-08", "2026-12-15", "2026-12-20").map { set(it) }
    private fun restore(today: String, months: Set<YearMonth> = emptySet(), years: List<YearRewindData> = emptyList(), rows: List<Record> = history) =
        restorableRewinds(listOf(squat), rows, emptyList(), months, years.associateBy { it.year }, LocalDate.parse(today), LocalDate.parse(today), zone)

    @Test fun reinstallingRestoresFinishedMonthsAndYearsFromTheSets() {
        // Première observation = aujourd'hui, comme juste après une réinstallation.
        val restored = restore("2026-12-23")
        assertEquals(listOf(YearMonth.of(2025, 8), YearMonth.of(2026, 5)), restored.months.map { it.month })
        assertEquals(listOf(2025), restored.years.map { it.year }) // 2026 attend le 25 décembre.
        assertEquals(listOf(2025, 2026), restore("2026-12-25").years.map { it.year })
        assertEquals(YearMonth.of(2026, 12), restore("2027-03-01").months.last().month)
        assertTrue(restore("2026-12-23", rows = emptyList()).let { it.months.isEmpty() && it.years.isEmpty() })
    }

    @Test fun restorationNeverReplacesAnArchivedRewind() {
        val archived = build(history, today = "2027-01-02")
        val restored = restore("2027-03-01", setOf(YearMonth.of(2025, 8), YearMonth.of(2026, 5), YearMonth.of(2026, 12)), listOf(archived, archived.copy(year = 2025, through = LocalDate.of(2025, 12, 31))))
        assertTrue(restored.months.isEmpty() && restored.years.isEmpty())
    }

    @Test fun aYearSeenOnChristmasReceivesItsLastDaysButNeverShrinks() {
        val christmas = build(history)
        val updated = restore("2027-01-03", years = listOf(christmas), rows = history + set("2026-12-29")).years.single { it.year == 2026 }
        assertEquals(christmas.trainingDays + 1, updated.trainingDays)
        assertFalse(updated.isPartial)
        assertTrue(restore("2027-01-03", years = listOf(christmas), rows = history.drop(6)).years.none { it.year == 2026 })
        assertTrue(restore("2026-12-25", years = listOf(christmas)).years.none { it.year == 2026 })
    }

    @Test fun shortTrialsAndImportedStepsDoNotMakeAYear() {
        assertFalse(build(listOf(set("2026-05-01"), set("2026-05-02"), set("2026-05-03"), set("2026-05-04"))).isEligible(observedSince))
        assertTrue(build(listOf(set("2026-05-01"), set("2026-05-05"), set("2026-05-09"), set("2026-05-14"))).isEligible(observedSince))
        val days = (0 until 40L).map { LocalDate.of(2026, 5, 1).plusDays(it) }
        assertFalse(build(emptyList(), days.map { steps(it, 5_000, observed = false) }).isEligible(observedSince))
        assertTrue(build(emptyList(), days.map { steps(it, 5_000) }).isEligible(observedSince))
        assertFalse(build(emptyList(), days.map { steps(it, 5_000) }).isEligible(LocalDate.of(2026, 12, 1)))
    }
}
