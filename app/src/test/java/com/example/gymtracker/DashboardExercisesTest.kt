package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class DashboardExercisesTest {
    @Test fun rowsKeepRecencyOrderAndUseTheTwoLatestSetsFromUnsortedHistory() {
        val exercises = listOf(Exercise(1, "Squat", "Jambes"), Exercise(2, "Row", "Dos"),
            Exercise(3, "Sans série", "Pecs"), Exercise(4, "Nouveau", "Bras"))
        val records = listOf(
            Record(1, 1, 300L, 60f, 1), Record(2, 1, 100L, 10f, 1),
            Record(3, 2, 400L, 30f, 1), Record(4, 1, 200L, 50f, 1),
            Record(5, 99, 500L, 100f, 1)
        )
        val rows = buildDashboardExerciseRows(exercises, records)
        assertEquals(listOf(2, 1, 4, 3), rows.map { it.exercise.id })
        assertEquals(20, rows.single { it.exercise.id == 1 }.progress)
        assertEquals(0, rows.single { it.exercise.id == 2 }.progress)
        assertEquals(Long.MIN_VALUE, rows.single { it.exercise.id == 3 }.latestDate)
    }

    @Test fun equalDatesUseRecordIdsForStableChronologyAndBodyweightPerformance() {
        val exercise = Exercise(1, "Tractions", "Dos", true, 70f)
        val records = listOf(Record(1, 1, 100L, 0f, 1, 70f), Record(2, 1, 100L, 7f, 1, 70f))
        assertEquals(10, buildDashboardExerciseRows(listOf(exercise), records).single().progress)
        assertEquals(10, buildDashboardExerciseRows(listOf(exercise), records.reversed()).single().progress)
    }

    @Test fun zeroPerformanceAndEmptyListsDoNotCreateArtificialProgress() {
        val exercise = Exercise(1, "Test", "Dos")
        val records = listOf(Record(1, 1, 100L, 20f, 0), Record(2, 1, 200L, 40f, 5))
        assertEquals(0, buildDashboardExerciseRows(listOf(exercise), records).single().progress)
        assertEquals(emptyList<DashboardExerciseRow>(), buildDashboardExerciseRows(emptyList(), records))
    }
}
