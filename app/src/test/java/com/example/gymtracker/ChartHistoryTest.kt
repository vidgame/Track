package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class ChartHistoryTest {
    private val now = GregorianCalendar(2026, Calendar.OCTOBER, 24, 12, 0).timeInMillis
    private fun monthsAgo(months: Int) = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.MONTH, -months) }.timeInMillis
    private fun record(months: Int) = Record(exerciseId = 1, date = monthsAgo(months), weight = 35f, reps = 4)

    @Test fun recentHistoryUsesThreeMonths() {
        assertEquals(ChartRange.THREE_MONTHS, chartRangeForHistory(listOf(record(1), record(8)), now = now))
    }

    @Test fun sevenMonthOldHistoryIsVisibleAtOpening() {
        val records = listOf(record(7), record(8))
        val range = chartRangeForHistory(records, now = now)
        assertEquals(ChartRange.YEAR, range)
        assertTrue(records.all { it.date >= getRangeStart(now, range) })
    }

    @Test fun fourMonthOldHistoryUsesSixMonths() {
        assertEquals(ChartRange.SIX_MONTHS, chartRangeForHistory(listOf(record(4)), now = now))
    }

    @Test fun historyOlderThanOneYearUsesAllTime() {
        assertEquals(ChartRange.ALL, chartRangeForHistory(listOf(record(18)), now = now))
    }

    @Test fun emptyHistoryKeepsTheNormalDefault() {
        assertEquals(ChartRange.THREE_MONTHS, chartRangeForHistory(emptyList(), now = now))
    }

    @Test fun manualChoiceIsNeverOverriddenByAutoSelection() {
        assertEquals(ChartRange.WEEK, chartRangeForHistory(listOf(record(8)), ChartRange.WEEK, now))
        assertEquals(ChartRange.ALL, chartRangeForHistory(listOf(record(1)), ChartRange.ALL, now))
    }
}
