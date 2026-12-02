package com.example.gymtracker

import java.text.NumberFormat
import java.util.Locale

/** Public share data deliberately excludes body mass, estimated 1RM and private notes. */
data class LiftShareData(
    val exerciseName: String,
    val category: String,
    val load: String,
    val repetitions: String,
    val date: Long,
    val isPersonalRecord: Boolean
)

fun liftShareData(exercise: Exercise, record: Record, isPersonalRecord: Boolean): LiftShareData {
    val number = NumberFormat.getNumberInstance(Locale.FRANCE).apply { maximumFractionDigits = 2 }
    val weight = number.format(if (exercise.isBodyweight) kotlin.math.abs(record.weight) else record.weight)
    val load = when {
        !exercise.isBodyweight -> "$weight kg"
        record.weight > 0f -> "PDC + $weight kg"
        record.weight < 0f -> "PDC − $weight kg"
        else -> "PDC"
    }
    return LiftShareData(exercise.name, exercise.category, load,
        "${record.reps} ${if (record.reps == 1) "répétition" else "répétitions"}",
        record.date, isPersonalRecord)
}
