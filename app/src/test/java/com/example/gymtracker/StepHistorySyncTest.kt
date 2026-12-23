package com.example.gymtracker

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class StepHistorySyncTest {
    private val today = LocalDate.of(2026, 12, 24)
    private val oldest = today.minusDays(HISTORY_DAYS - 1L)
    private fun LocalDate.steps() = 4_000 + toEpochDay().toInt() % 5_000

    /** Santé Connect avec des pas tous les jours depuis [since]. */
    private inner class Source(val since: LocalDate = oldest, val active: Boolean = true, val failing: Set<String> = emptySet(), val ignored: List<RecordedSteps> = emptyList()) : StepSource {
        val calls = mutableListOf<String>()
        private fun read(name: String, from: LocalDate, to: LocalDate, value: (LocalDate) -> Int): Map<String, Int> {
            calls += name
            if (name in failing) error("quota")
            return generateSequence(maxOf(from, since)) { it.plusDays(1) }.takeWhile { it <= to }.associate { it.stepKey() to value(it) }
        }
        override suspend fun steps(from: LocalDate, to: LocalDate) = read("steps", from, to) { it.steps() }
        override suspend fun activeCalories(from: LocalDate, to: LocalDate) = if (active) read("active", from, to) { 300 } else null
        override suspend fun totalCalories(from: LocalDate, to: LocalDate) = read("total", from, to) { 2_200 }
        override suspend fun recordedSteps(from: LocalDate, to: LocalDate): List<RecordedSteps> {
            calls += "records"
            if ("records" in failing) error("quota")
            return ignored.filter { it.dayKey in from.stepKey()..to.stepKey() }
        }
    }
    private fun chunks(from: LocalDate) = generateSequence(historyChunk(from, today)) { historyChunk(it.start.minusDays(1), today) }.toList()

    @Test fun recentDaysThenChunksCoverTheWholeHistoryOnceWithoutAnyGap() {
        val start = nextBackfill(today, 1_000_000_000L, 0L, null)!!
        val periods = listOf(today.minusDays(RECENT_HISTORY_DAYS - 1L)..today) + chunks(start.next)
        val days = periods.flatMap { p -> generateSequence(p.start) { it.plusDays(1) }.takeWhile { it <= p.endInclusive }.toList() }
        assertEquals(HISTORY_DAYS, days.size)
        assertEquals(HISTORY_DAYS, days.toSet().size)
        assertEquals(oldest, days.min())
    }

    @Test fun anInterruptedReadResumesWhereItStoppedEvenDaysLater() {
        val saved = HistoryBackfill(today.minusDays(3), LocalDate.of(2026, 5, 1))
        assertEquals(saved, nextBackfill(today, 1_000_000_000L, 0L, saved))
        // Trop vieille : les 30 derniers jours ne combleraient plus le trou.
        assertEquals(today.minusDays(30), nextBackfill(today, 1_000_000_000L, 0L, saved.copy(startedOn = today.minusDays(29)))?.next)
        // L'horloge du téléphone a reculé.
        assertEquals(today, nextBackfill(today, 1_000_000_000L, 0L, saved.copy(startedOn = today.plusDays(2)))?.startedOn)
    }

    @Test fun aFinishedHistoryIsReadAgainOnlyAfterSixHours() {
        val now = 1_000_000_000L
        assertNull(nextBackfill(today, now, now - 60_000, null))
        assertNotNull(nextBackfill(today, now, now - 6 * 3_600_000L, null))
        assertNotNull(nextBackfill(today, now, now + 60_000, null))
    }

    @Test fun unreadableCaloriesNeverLoseTheSteps() = runTest {
        val day = today.minusDays(1)
        val known = mapOf(day.stepKey() to StepHistoryEntry(day.stepKey(), 10, 450, CalorieKind.ACTIVE, observedInTrack = true))
        val read = readStepDays(Source(failing = setOf("active", "total")), day..today, today, known)
        assertEquals(listOf(day.steps(), today.steps()), read.map { it.steps })
        assertEquals(StepHistoryEntry(day.stepKey(), day.steps(), 450, CalorieKind.ACTIVE, true), read.first())
        assertEquals(CalorieKind.UNKNOWN, read.last().calorieKind)
    }

    @Test fun unreadableStepsAreReportedSoThePeriodIsReadAgain() = runTest {
        assertTrue(runCatching { readStepDays(Source(failing = setOf("steps")), today..today, today, emptyMap()) }.isFailure)
    }

    @Test fun stepsMissingFromTheTotalsAreFoundInTheRecordsWithoutCountingThemTwice() = runTest {
        val since = today.minusDays(3)
        val old = today.minusDays(8).stepKey()
        val ignored = listOf(RecordedSteps(old, "ancienne.app", 3_000), RecordedSteps(old, "ancienne.app", 2_500), RecordedSteps(old, "montre", 5_100), RecordedSteps(since.stepKey(), "montre", 99_999))
        val read = readStepDays(Source(since = since, ignored = ignored), today.minusDays(20)..today, today, emptyMap())
        assertEquals(listOf(old) + (0..3L).map { since.plusDays(it).stepKey() }, read.map { it.dayKey })
        assertEquals(5_500, read.first().steps)
        // Un jour déjà totalisé par Santé Connect garde son total.
        assertEquals(since.steps(), read[1].steps)
        val quota = Source(since = since, failing = setOf("records"))
        assertEquals(4, readStepDays(quota, today.minusDays(20)..today, today, emptyMap()).size)
        assertTrue(runCatching { readStepDays(quota, today.minusDays(20)..today, today, emptyMap(), complete = true) }.isFailure)
    }

    @Test fun gapsAreTheRunsOfDaysWithoutSteps() {
        val monday = LocalDate.of(2026, 12, 14)
        fun day(n: Long) = monday.plusDays(n)
        assertEquals(listOf(day(0)..day(1), day(3)..day(3), day(6)..day(6)),
            stepGaps(day(0)..day(6), mapOf(day(2).stepKey() to 10, day(3).stepKey() to 0, day(4).stepKey() to 5, day(5).stepKey() to 5)))
        assertEquals(emptyList<ClosedRange<LocalDate>>(), stepGaps(day(2)..day(2), mapOf(day(2).stepKey() to 10)))
    }

    @Test fun slowTotalEnergyIsOnlyReadWithoutActiveCalories() = runTest {
        val withActive = Source()
        readStepDays(withActive, today.minusDays(5)..today, today, emptyMap())
        assertEquals(listOf("steps", "active"), withActive.calls)
        val without = readStepDays(Source(active = false), today.minusDays(5)..today, today, emptyMap())
        assertTrue(without.all { it.calorieKind == CalorieKind.TOTAL && it.caloriesKcal == 2_200 })
    }

    @Test fun daysWithRestingEnergyOnlyAreNotKeptAsActivity() = runTest {
        val since = today.minusDays(2)
        val source = object : StepSource by Source(since = since, active = false) {
            override suspend fun totalCalories(from: LocalDate, to: LocalDate) =
                generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.associate { it.stepKey() to 1_700 }
        }
        assertEquals(since.stepKey(), readStepDays(source, today.minusDays(20)..today, today, emptyMap()).first().dayKey)
    }

    @Test fun anEmptyAnswerDoesNotEraseTheKnownHistory() {
        val period = today.minusDays(29)..today
        val old = listOf(StepHistoryEntry("20260301", 9_000), StepHistoryEntry("20261210", 7_000), StepHistoryEntry(today.stepKey(), 100))
        val empty = listOf(StepHistoryEntry(today.stepKey(), 0, observedInTrack = true))
        assertEquals(old.dropLast(1) + empty, mergeStepDays(old, empty, period))
        // Une vraie réponse remplace la période, et elle seule.
        val read = listOf(StepHistoryEntry("20261211", 5_000))
        assertEquals(old.take(1) + read, mergeStepDays(old, read, period))
    }

    @Test fun anArchivedMonthReceivesTheStepsFoundLater() {
        val march = YearMonth.of(2026, 3)
        val archived = buildMonthlyRewind(emptyList(), emptyList(), emptyList(), march, LocalDate.of(2026, 4, 1)).copy(trainingDays = setOf(6, 7), setCount = 23)
        assertNull(archived.withFoundActivity(listOf(StepHistoryEntry("20260405", 8_000))))
        val filled = archived.withFoundActivity(listOf(StepHistoryEntry("20260306", 6_000), StepHistoryEntry("20260307", 8_000)))!!
        assertEquals(7_000, filled.averageSteps)
        assertEquals(2, filled.stepDays)
        assertEquals(setOf(6, 7), filled.trainingDays)
        assertEquals(23, filled.setCount)
        assertTrue(RewindStoryPage.Steps in rewindPages(filled))
        // Des pas déjà archivés ne changent plus.
        assertNull(filled.withFoundActivity(listOf(StepHistoryEntry("20260306", 1))))
    }
}
