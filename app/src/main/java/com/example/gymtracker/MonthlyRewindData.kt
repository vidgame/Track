package com.example.gymtracker

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

internal fun pendingRewindMonth(today: LocalDate, viewed: Set<YearMonth>): YearMonth? =
    YearMonth.from(today).minusMonths(1).takeUnless { it in viewed }

internal data class RewindRecord(val exercise: Exercise, val record: Record, val gainPercent: Float?)

internal data class MonthlyRewindData(
    val month: YearMonth,
    val through: LocalDate,
    val trainingDays: Set<Int>,
    val setCount: Int,
    val reps: Long,
    val volumeKg: Double,
    val previousVolumeKg: Double,
    val previousTrainingDays: Int,
    val exerciseCount: Int,
    val categories: List<Pair<String, Int>>,
    val records: List<RewindRecord>,
    val dailySteps: List<Int?>,
    val averageSteps: Int?,
    val averageCalories: Int?,
    val stepDays: Int,
    val calorieDays: Int,
    val longestStreak: Int,
    val observedStepDays: Set<Int> = emptySet()
)

internal fun MonthlyRewindData.hasActivity(): Boolean = setCount > 0 || stepDays > 0 || calorieDays > 0

/** A completed month needs sustained evidence, not an option toggle or a short trial.
 * Imported steps only count from the date TRACK first observed this account locally.
 * Existing workout history remains usable when upgrading the app. */
internal fun MonthlyRewindData.isEligible(firstObserved: LocalDate, today: LocalDate = LocalDate.now()): Boolean {
    if (!month.isBefore(YearMonth.from(today))) return false
    fun sustained(days: List<Int>, minimum: Int) = days.size >= minimum &&
        days.maxOrNull()!! - days.minOrNull()!! >= 13
    if (sustained(trainingDays.toList(), 4)) return true
    val observedDays = observedStepDays.filter { !month.atDay(it).isBefore(firstObserved) }
    return sustained(observedDays, 7)
}

internal fun buildMonthlyRewind(
    exercises: List<Exercise>,
    records: List<Record>,
    activity: List<StepHistoryEntry>,
    month: YearMonth,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault()
): MonthlyRewindData {
    val through = minOf(month.atEndOfMonth(), today)
    val byId = exercises.associateBy { it.id }
    val valid = rewindSets(byId, records, through, zone)
    val current = valid.filter { YearMonth.from(it.day) == month }
    val previous = valid.filter { YearMonth.from(it.day) == month.minusMonths(1) }
    val days = current.map { it.day.dayOfMonth }.toSortedSet()
    var streak = 0
    var longest = 0
    var last = -2
    days.forEach { day ->
        streak = if (day == last + 1) streak + 1 else 1
        longest = maxOf(longest, streak)
        last = day
    }
    val prs = rewindRecords(byId, valid, month.atDay(1))
    val activityByDate = activity.mapNotNull { entry ->
        val day = rewindDay(entry) ?: return@mapNotNull null
        if (YearMonth.from(day) != month || day.isAfter(through)) null else day to entry
    }.toMap()
    val steps = activityByDate.values.filter { it.steps > 0 }
    // Health Connect already supplies kcal: no step-based formula or total-energy fallback.
    // Unknown legacy values cannot safely be classified and are excluded.
    val calories = activityByDate.values.filter { it.calorieKind == CalorieKind.ACTIVE && it.caloriesKcal > 0 }
    return MonthlyRewindData(
        month, through, days, current.size, current.sumOf { it.record.reps.toLong() }, current.sumOf { it.volumeKg }, previous.sumOf { it.volumeKg },
        previous.map { it.day }.distinct().size, current.map { it.record.exerciseId }.distinct().size,
        current.groupingBy { byId.getValue(it.record.exerciseId).category }.eachCount().toList().sortedByDescending { it.second },
        prs, (1..month.lengthOfMonth()).map { day -> activityByDate[month.atDay(day)]?.steps?.takeIf { it > 0 } },
        steps.takeIf { it.isNotEmpty() }?.map { it.steps }?.average()?.toInt(),
        calories.takeIf { it.isNotEmpty() }?.map { it.caloriesKcal }?.average()?.toInt(),
        steps.size, calories.size, longest,
        activityByDate.filter { (_, entry) -> entry.observedInTrack && entry.steps > 0 }.keys.map { it.dayOfMonth }.toSet()
    )
}

/** Un bilan archivé sans activité, complété par les pas retrouvés depuis dans Santé Connect. Null s'il n'y a rien à ajouter. */
internal fun MonthlyRewindData.withFoundActivity(activity: List<StepHistoryEntry>): MonthlyRewindData? {
    if (stepDays > 0 || calorieDays > 0) return null
    val found = buildMonthlyRewind(emptyList(), emptyList(), activity, month, through)
    return if (found.stepDays == 0) null else copy(
        dailySteps = found.dailySteps, averageSteps = found.averageSteps, averageCalories = found.averageCalories,
        stepDays = found.stepDays, calorieDays = found.calorieDays, observedStepDays = found.observedStepDays
    )
}
