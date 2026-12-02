package com.example.gymtracker

import java.util.Calendar
import java.util.TimeZone

/** A display group for one exercise and one local calendar day. */
internal data class WorkoutHistoryDay(val day: Long, val records: List<Record>)

internal fun startOfDay(millis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long =
    Calendar.getInstance(timeZone).apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

internal fun groupWorkoutHistoryByDay(
    records: List<Record>,
    timeZone: TimeZone = TimeZone.getDefault()
): List<WorkoutHistoryDay> = records
    .groupBy { startOfDay(it.date, timeZone) }
    .map { (day, dayRecords) ->
        WorkoutHistoryDay(day, dayRecords.sortedWith(compareByDescending<Record> { it.date }.thenByDescending { it.id }))
    }
    .sortedByDescending { it.day }
