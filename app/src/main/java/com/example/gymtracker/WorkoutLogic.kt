package com.example.gymtracker

import kotlin.math.abs

data class Goal(
    val id: String,
    val name: String,
    val targetWeight: Float,
    val targetReps: Int = 1,
    val isCompleted: Boolean = false,
    val linkedExerciseId: Int? = null,
    val autoValidate: Boolean = true,
    val exactMatch: Boolean = false
)

enum class CalorieKind { UNKNOWN, ACTIVE, TOTAL }

data class StepHistoryEntry(
    val dayKey: String, val steps: Int, val caloriesKcal: Int = 0,
    val calorieKind: CalorieKind = CalorieKind.UNKNOWN,
    val observedInTrack: Boolean = false
)

/** Répétitions d'une série : au-delà, le compagnon PC refuse la série à l'import. */
internal const val MAX_REPS = 1000

/**
 * Charge saisie au plus (série, objectif, poids du corps). Au-delà, c'est une faute de frappe ;
 * une valeur gigantesque (« 1e38 ») rendrait aussi la performance infinie et les graphiques faux.
 */
internal const val MAX_WEIGHT_KG = 9_999f

internal fun parseWeight(input: String): Float? = input.trim().replace(',', '.')
    .toFloatOrNull()?.takeIf { it.isFinite() && it in 0f..MAX_WEIGHT_KG }

/**
 * Lest d'une série au poids du corps : négatif pour une assistance (élastique, machine),
 * comme « PDC − 15 kg » dans l'historique. Accepte « -15 » et « −15 ».
 */
internal fun parseBodyweightLoad(input: String): Float? = input.trim().replace(',', '.').replace('\u2212', '-')
    .toFloatOrNull()?.takeIf { it.isFinite() && it in -MAX_WEIGHT_KG..MAX_WEIGHT_KG }

/** Charge à préremplir dans un champ : « 80 », « 82,5 » (« 82.5 » en anglais), sans « .0 » ni espace des milliers. */
internal fun formatWeightInput(kg: Float): String =
    java.text.NumberFormat.getNumberInstance(uiLocale()).apply { maximumFractionDigits = 2; isGroupingUsed = false }.format(kg)

internal fun parseTimerDuration(minutes: String, seconds: String): Int? {
    fun component(value: String): Int? = if (value.isBlank()) 0 else value.trim().toIntOrNull()
    val min = component(minutes)?.takeIf { it >= 0 } ?: return null
    val sec = component(seconds)?.takeIf { it >= 0 } ?: return null
    return (min.toLong() * 60L + sec).takeIf { it in 1L..Int.MAX_VALUE.toLong() }?.toInt()
}

internal fun estimatedWeightForReps(oneRm: Float, reps: Int): Float = when {
    !oneRm.isFinite() || oneRm < 0f || reps <= 0 -> 0f
    reps == 1 -> oneRm
    else -> oneRm / (1f + reps / 30f)
}

internal fun recordMatchesGoal(goal: Goal, exercise: Exercise, record: Record): Boolean {
    // Lest négatif (assistance) : valable seulement au poids du corps, où il est compté dans le 1RM.
    if (record.reps <= 0 || !record.weight.isFinite() || (record.weight < 0f && !exercise.isBodyweight) ||
        goal.targetReps <= 0 || !goal.targetWeight.isFinite() || goal.targetWeight < 0f) return false
    if (goal.exactMatch) return abs(record.weight - goal.targetWeight) < 0.01f && record.reps == goal.targetReps
    if (exercise.isBodyweight) {
        // Compare both efforts using the bodyweight of this particular set.
        val bodyweight = record.bodyweightKg.takeIf { it.isFinite() && it > 0f }
            ?: exercise.bodyweightKg.takeIf { it.isFinite() && it > 0f }
            ?: return record.weight >= goal.targetWeight && record.reps >= goal.targetReps
        return calculateBodyweight1RM(bodyweight, record.weight, record.countedReps) >=
            calculateBodyweight1RM(bodyweight, goal.targetWeight, goal.targetReps)
    }
    return calculatePerformance(exercise, record) >= calculate1RM(goal.targetWeight, goal.targetReps)
}

internal fun mergeStepHistory(
    cached: List<StepHistoryEntry>, refreshed: List<StepHistoryEntry>,
    refreshedStart: String, refreshedEnd: String, limit: Int = 730
): List<StepHistoryEntry> = (cached.filter { it.dayKey < refreshedStart || it.dayKey > refreshedEnd } + refreshed)
    .associateBy { it.dayKey }.values.sortedBy { it.dayKey }.takeLast(limit)

internal fun remainingTimerSeconds(endTimeMs: Long, nowMs: Long): Int =
    ((endTimeMs - nowMs).coerceAtLeast(0L) / 1000L +
        if ((endTimeMs - nowMs).coerceAtLeast(0L) % 1000L > 0L) 1L else 0L)
        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
