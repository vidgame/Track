package com.example.gymtracker

import kotlin.math.roundToInt

internal data class DashboardExerciseRow(val exercise: Exercise, val progress: Int, val latestDate: Long)

/** Scan history once rather than sorting every exercise's history and calculating inside lazy rows. */
internal fun buildDashboardExerciseRows(exercises: List<Exercise>, records: List<Record>): List<DashboardExerciseRow> {
    val latest = mutableMapOf<Int, Record>()
    val previous = mutableMapOf<Int, Record>()
    val chronology = compareBy<Record> { it.date }.thenBy { it.id }
    records.forEach { record ->
        val last = latest[record.exerciseId]
        if (last == null || chronology.compare(record, last) > 0) {
            if (last != null) previous[record.exerciseId] = last
            latest[record.exerciseId] = record
        } else if (previous[record.exerciseId]?.let { chronology.compare(record, it) > 0 } != false) {
            previous[record.exerciseId] = record
        }
    }
    return exercises.map { exercise ->
        val last = latest[exercise.id]
        val before = previous[exercise.id]
        val progress = if (last != null && before != null) {
            val old = calculatePerformance(exercise, before)
            val current = calculatePerformance(exercise, last)
            if (old > 0f) ((current - old) / old * 100f).roundToInt() else 0
        } else 0
        DashboardExerciseRow(exercise, progress, last?.date ?: Long.MIN_VALUE)
    }.sortedWith(compareByDescending<DashboardExerciseRow> { it.latestDate }.thenByDescending { it.exercise.id })
}
