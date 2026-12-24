package com.example.gymtracker

import java.time.Instant
import java.time.ZoneId
import kotlin.math.floor

internal data class ProgressionLevel(val key: String, val minimumPoints: Int) {
    /** Nom du niveau dans la langue de l'interface. */
    val title: String get() = tr(key)
}
internal val PROGRESSION_LEVELS = listOf(
    ProgressionLevel(trKey("Débutant"), 0),
    ProgressionLevel(trKey("Régulier"), 75),
    ProgressionLevel(trKey("Confirmé"), 200),
    ProgressionLevel(trKey("Avancé"), 500),
    ProgressionLevel(trKey("Athlète"), 1000)
)

internal data class ExerciseProgression(val exercise: Exercise, val points: Double)
internal data class ProgressionScore(val points: Int, val exercises: List<ExerciseProgression>) {
    val levelIndex: Int get() = PROGRESSION_LEVELS.indexOfLast { points >= it.minimumPoints }
    val level: ProgressionLevel get() = PROGRESSION_LEVELS[levelIndex]
    val nextLevel: ProgressionLevel? get() = PROGRESSION_LEVELS.getOrNull(levelIndex + 1)
    val progressLabel: String get() = nextLevel?.let {
        val percent = String.format(uiLocale(), "%.1f", progress * 100)
        tr("Palier %s → %s : %s / %s pts · %s %%", level.title, it.title, points - level.minimumPoints, it.minimumPoints - level.minimumPoints, percent)
    } ?: tr("Tous les niveaux atteints")
    val progressScale: String get() = nextLevel?.let {
        "${level.title} · ${level.minimumPoints} pts → ${it.title} · ${it.minimumPoints} pts"
    } ?: "${level.title} · ${level.minimumPoints} pts"
    val progress: Float get() {
        val next = nextLevel ?: return 1f
        return ((points - level.minimumPoints).toFloat() / (next.minimumPoints - level.minimumPoints)).coerceIn(0f, 1f)
    }
}

/** Each exercise contributes its improvement from its first day's best estimated 1RM,
 * capped at 100 points. The first day establishes a reference, never points. */
internal fun calculateProgressionScore(
    exercises: List<Exercise>, records: List<Record>, zone: ZoneId = ZoneId.systemDefault()
): ProgressionScore {
    val byExercise = records.groupBy { it.exerciseId }
    val progressions = exercises.mapNotNull { exercise ->
        val dailyBests = (byExercise[exercise.id] ?: emptyList()).asSequence()
            .filter { record -> record.date > 0 }
            .mapNotNull { record ->
                estimatedOneRepMax(exercise, record)?.let { Instant.ofEpochMilli(record.date).atZone(zone).toLocalDate() to it }
            }
            .filter { (_, value) -> value.isFinite() && value > 0.0 }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, values) -> values.maxOrNull()!! }
        if (dailyBests.size < 2) return@mapNotNull null
        val firstDay = dailyBests.keys.minOrNull()!!
        val baseline = dailyBests.getValue(firstDay)
        val best = dailyBests.values.maxOrNull()!!
        val points = ((best / baseline - 1.0) * 100.0).coerceIn(0.0, 100.0)
        ExerciseProgression(exercise, points)
    }.sortedWith(compareByDescending<ExerciseProgression> { it.points }.thenBy { it.exercise.name })
    return ProgressionScore(floor(progressions.sumOf { it.points } + 0.00001).coerceAtMost(Int.MAX_VALUE.toDouble()).toInt(), progressions)
}

/** Répétitions maximales du 1RM estimé ; la réserve ne fait jamais dépasser ce total. */
internal const val MAX_ESTIMATED_REPS = 12

/**
 * Répétitions en réserve comptées au plus (RIR 4, RPE 6). Loin de l'échec, la marge ressentie
 * est trop imprécise, et la règle RIR = 10 − RPE ne vaut plus sous RPE 6 : une plus grande
 * réserve compte pour 4.
 */
internal const val MAX_COUNTED_RESERVE = 4

/**
 * Répétitions d'une série menée à l'échec : faites + en réserve (RIR, ou 10 − RPE). La réserve compte
 * pour 4 au plus ([MAX_COUNTED_RESERVE]) et ne porte jamais le total au-delà de 12 : plus loin, Epley
 * n'est plus fiable. Une série de plus de 12 répétitions, ou sans RIR ni RPE, garde ses répétitions.
 */
internal val Record.countedReps: Float
    get() {
        val reserve = (repsInReserve?.takeIf { it.isFinite() && it > 0f } ?: 0f).coerceAtMost(MAX_COUNTED_RESERVE.toFloat())
        return maxOf(reps.toFloat(), minOf(reps + reserve, MAX_ESTIMATED_REPS.toFloat()))
    }

/**
 * 1RM estimé commun à Android et au PC (voir docs/estimation-1rm.md) : Epley sur 1 à 12
 * répétitions ; au poids du corps, il faut le poids enregistré dans la série.
 * Avec un RIR ou un RPE (mode pro), les répétitions en réserve s'ajoutent aux répétitions
 * faites : 100 kg × 5 à RIR 2 compte comme 100 kg × 7 menés à l'échec ([countedReps]).
 * Null quand la série ne permet pas d'estimation.
 */
internal fun estimatedOneRepMax(exercise: Exercise, record: Record): Double? {
    if (record.reps !in 1..MAX_ESTIMATED_REPS || !record.weight.isFinite()) return null
    val load = if (exercise.isBodyweight) {
        if (!record.bodyweightKg.isFinite() || record.bodyweightKg <= 0f) return null
        maxOf(0.0, record.bodyweightKg.toDouble() + record.weight)
    } else record.weight.toDouble()
    val reps = record.countedReps.toDouble()
    return if (reps == 1.0) load else load * (1 + reps / 30.0)
}
