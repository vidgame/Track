package com.example.gymtracker

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

internal data class PedometerWeekSummary(
    val averageSteps: Int?, val stepDays: Int,
    val averageActiveCalories: Int?, val activeCalorieDays: Int
)

internal fun pedometerWeekStart(today: LocalDate, weekOffset: Int): LocalDate =
    today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(weekOffset.toLong())

/** Missing and future days are not measured zeroes. Calories use one energy type. */
internal fun summarizePedometerWeek(
    history: List<StepHistoryEntry>, weekOffset: Int, today: LocalDate = LocalDate.now()
): PedometerWeekSummary {
    val start = pedometerWeekStart(today, weekOffset)
    val end = minOf(start.plusDays(6), today)
    val entries = history.associateBy { it.dayKey }.values.filter {
        val date = runCatchingCancellable { LocalDate.parse(it.dayKey, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()
        date != null && !date.isBefore(start) && !date.isAfter(end)
    }
    val steps = entries.filter { it.steps > 0 || (it.steps == 0 && it.observedInTrack) }
    val active = entries.filter { it.calorieKind == CalorieKind.ACTIVE && it.caloriesKcal >= 0 }
    return PedometerWeekSummary(
        steps.takeIf { it.isNotEmpty() }?.map { it.steps }?.average()?.roundToInt(), steps.size,
        active.takeIf { it.isNotEmpty() }?.map { it.caloriesKcal }?.average()?.roundToInt(), active.size
    )
}
