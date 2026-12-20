package com.example.gymtracker

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

internal data class WorkoutChartScale(val minimum: Float, val maximum: Float, val ticks: List<Float>)

/** Rounded ticks with breathing room above and below every sample, including flat series. */
internal fun workoutChartScale(values: List<Float>): WorkoutChartScale {
    // Une valeur infinie (charge démesurée venue d'une ancienne sauvegarde) rendrait le pas NaN
    // et ferait planter l'écran : seules les valeurs finies fixent l'échelle.
    val finite = values.filter { it.isFinite() }
    if (finite.isEmpty()) return WorkoutChartScale(0f, 1f, listOf(0f, 0.25f, 0.5f, 0.75f, 1f))
    val low = finite.min().toDouble()
    val high = finite.max().toDouble()
    val padding = maxOf((high - low) * 0.12, kotlin.math.abs(high) * 0.025, 0.25)
    val lower = maxOf(0.0, low - padding)
    val upper = high + padding
    val roughStep = (upper - lower) / 4.0
    val magnitude = 10.0.pow(floor(log10(roughStep)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * magnitude >= roughStep } * magnitude
    val minimum = floor(lower / step) * step
    val maximum = ceil(upper / step) * step
    val count = ((maximum - minimum) / step).toInt()
    return WorkoutChartScale(minimum.toFloat(), maximum.toFloat(),
        (0..count).map { (minimum + it * step).toFloat() })
}

/** Shape-preserving slopes for equally spaced samples; no averaging or removal of data points. */
internal fun workoutChartTangents(values: List<Float>): List<Float> {
    if (values.size < 2) return List(values.size) { 0f }
    val slopes = values.zipWithNext { first, second -> second - first }
    return values.indices.map { index ->
        when (index) {
            0 -> slopes.first()
            values.lastIndex -> slopes.last()
            else -> {
                val before = slopes[index - 1]
                val after = slopes[index]
                if (before == 0f || after == 0f || (before > 0f) != (after > 0f)) 0f
                else (2.0 * before * after / (before.toDouble() + after)).toFloat()
            }
        }
    }
}
