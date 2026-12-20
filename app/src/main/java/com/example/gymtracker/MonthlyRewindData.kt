package com.example.gymtracker

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
    fun date(record: Record) = Instant.ofEpochMilli(record.date).atZone(zone).toLocalDate()
    val valid = records.filter {
        // Lest négatif (assistance) : une vraie série au poids du corps, comptée comme les autres.
        it.exerciseId in byId && it.reps > 0 && it.weight.isFinite() && (it.weight >= 0f || byId.getValue(it.exerciseId).isBodyweight) &&
            it.bodyweightKg.isFinite() && !date(it).isAfter(through)
    }
    val current = valid.filter { YearMonth.from(date(it)) == month }
    val previous = valid.filter { YearMonth.from(date(it)) == month.minusMonths(1) }
    fun volume(rows: List<Record>) = rows.sumOf { row ->
        val bodyweight = if (byId.getValue(row.exerciseId).isBodyweight) row.bodyweightKg.coerceAtLeast(0f) else 0f
        (row.weight.toDouble() + bodyweight).coerceAtLeast(0.0) * row.reps
    }
    val days = current.map { date(it).dayOfMonth }.toSortedSet()
    var streak = 0
    var longest = 0
    var last = -2
    days.forEach { day ->
        streak = if (day == last + 1) streak + 1 else 1
        longest = maxOf(longest, streak)
        last = day
    }
    // One all-time estimated 1RM record per exercise. A first observation is a baseline, not a PR.
    val prs = current.groupBy { it.exerciseId }.mapNotNull { (id, rows) ->
        val exercise = byId.getValue(id)
        val baseline = valid.filter { it.exerciseId == id && date(it).isBefore(month.atDay(1)) }
            .maxOfOrNull { calculatePerformance(exercise, it) }
            ?: calculatePerformance(exercise, rows.minWith(compareBy<Record> { it.date }.thenBy { it.id }))
        val best = rows.maxBy { calculatePerformance(exercise, it) }
        val performance = calculatePerformance(exercise, best)
        if (performance <= baseline || !performance.isFinite()) null
        else RewindRecord(exercise, best, if (baseline > 0f) (performance / baseline - 1f) * 100f else null)
    }.sortedByDescending { it.gainPercent ?: 0f }
    val activityByDate = activity.mapNotNull { entry ->
        val day = runCatchingCancellable { LocalDate.parse(entry.dayKey, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() ?: return@mapNotNull null
        if (YearMonth.from(day) != month || day.isAfter(through)) null else day to entry
    }.toMap()
    val steps = activityByDate.values.filter { it.steps > 0 }
    // Health Connect already supplies kcal: no step-based formula or total-energy fallback.
    // Unknown legacy values cannot safely be classified and are excluded.
    val calories = activityByDate.values.filter { it.calorieKind == CalorieKind.ACTIVE && it.caloriesKcal > 0 }
    return MonthlyRewindData(
        month, through, days, current.size, current.sumOf { it.reps.toLong() }, volume(current), volume(previous),
        previous.map { date(it) }.distinct().size, current.map { it.exerciseId }.distinct().size,
        current.groupingBy { byId.getValue(it.exerciseId).category }.eachCount().toList().sortedByDescending { it.second },
        prs, (1..month.lengthOfMonth()).map { day -> activityByDate[month.atDay(day)]?.steps?.takeIf { it > 0 } },
        steps.takeIf { it.isNotEmpty() }?.map { it.steps }?.average()?.toInt(),
        calories.takeIf { it.isNotEmpty() }?.map { it.caloriesKcal }?.average()?.toInt(),
        steps.size, calories.size, longest,
        activityByDate.filter { (_, entry) -> entry.observedInTrack && entry.steps > 0 }.keys.map { it.dayOfMonth }.toSet()
    )
}
