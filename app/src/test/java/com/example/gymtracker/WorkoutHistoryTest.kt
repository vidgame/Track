package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

class WorkoutHistoryTest {
    private val zone = TimeZone.getTimeZone("Europe/Brussels")
    private fun timestamp(day: Int, hour: Int, minute: Int = 0): Long =
        GregorianCalendar(zone).apply {
            clear()
            set(2026, Calendar.OCTOBER, day, hour, minute)
        }.timeInMillis

    private fun record(id: Int, date: Long) = Record(id = id, exerciseId = 1, date = date, weight = 50f, reps = 8)

    @Test fun groupsByLocalDayAndKeepsEverySetInNewestFirstOrder() {
        val records = listOf(
            record(1, timestamp(24, 23, 59)),
            record(2, timestamp(25, 0)),
            record(3, timestamp(25, 12)),
            record(4, timestamp(25, 12)),
            record(5, timestamp(26, 0))
        )
        val groups = groupWorkoutHistoryByDay(records, zone)
        assertEquals(listOf(timestamp(26, 0), timestamp(25, 0), timestamp(24, 0)), groups.map { it.day })
        assertEquals(listOf(listOf(5), listOf(4, 3, 2), listOf(1)), groups.map { day -> day.records.map { it.id } })
    }

    @Test fun emptyAndEditedHistoryAreRegrouped() {
        assertTrue(groupWorkoutHistoryByDay(emptyList(), zone).isEmpty())
        val original = record(1, timestamp(24, 12))
        val edited = original.copy(date = timestamp(25, 12))
        assertEquals(timestamp(24, 0), groupWorkoutHistoryByDay(listOf(original), zone).single().day)
        assertEquals(timestamp(25, 0), groupWorkoutHistoryByDay(listOf(edited), zone).single().day)
    }
}
