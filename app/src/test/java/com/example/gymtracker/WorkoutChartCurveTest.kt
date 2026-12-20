package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class WorkoutChartCurveTest {
    @Test fun roundedScaleContainsAllSamplesAndHasEvenlySpacedTicks() {
        listOf(listOf(6.6f, 6.6f, 11.7f), listOf(0f), listOf(100f),
            listOf(0.01f, 0.02f), listOf(0f, 500f), listOf(99f, 100f)).forEach { values ->
            val scale = workoutChartScale(values)
            assertTrue(scale.minimum >= 0f)
            assertTrue(scale.minimum <= values.min())
            assertTrue(scale.maximum > values.max())
            assertEquals(scale.minimum, scale.ticks.first(), 0.0001f)
            assertEquals(scale.maximum, scale.ticks.last(), 0.0001f)
            assertTrue(scale.ticks.size in 3..6)
            val step = scale.ticks[1] - scale.ticks[0]
            scale.ticks.zipWithNext().forEach { (a, b) -> assertEquals(step, b - a, 0.0001f) }
        }
    }

    @Test fun screenshotSeriesUsesReadableTwoKilogramSteps() {
        assertEquals(listOf(4f, 6f, 8f, 10f, 12f, 14f), workoutChartScale(listOf(6.6f, 6.6f, 11.7f)).ticks)
    }

    private fun valueAt(values: List<Float>, slopes: List<Float>, index: Int, t: Float): Float {
        val u = 1f - t
        return u * u * u * values[index] +
            3f * u * u * t * (values[index] + slopes[index] / 3f) +
            3f * u * t * t * (values[index + 1] - slopes[index + 1] / 3f) +
            t * t * t * values[index + 1]
    }

    @Test fun sparseAndDenseCurvesPassThroughEveryValueWithoutInventingPeaks() {
        val series = listOf(
            listOf(6f, 6f, 11f), listOf(20f, 80f, 22f), listOf(5f, 5f, 5f),
            listOf(0f, 0.01f, 120f, 120.01f, 0f),
            (1..20).map { 40f / (1f + (it - 1) / 30f) },
            (0..500).map { (it % 17).toFloat() }
        )
        series.forEach { values ->
            val slopes = workoutChartTangents(values)
            values.zipWithNext().forEachIndexed { index, (start, end) ->
                assertEquals(start, valueAt(values, slopes, index, 0f), 0.0001f)
                assertEquals(end, valueAt(values, slopes, index, 1f), 0.0001f)
                (0..100).forEach { step ->
                    val value = valueAt(values, slopes, index, step / 100f)
                    assertTrue("Curve exceeds $start..$end: $value", value >= min(start, end) - 0.0001f && value <= max(start, end) + 0.0001f)
                }
            }
        }
    }

    @Test fun smoothDecreasingCurveDoesNotFlattenAtEverySample() {
        val values = (1..20).map { 40f / (1f + (it - 1) / 30f) }
        assertTrue(workoutChartTangents(values).all { it < 0f })
    }

    @Test fun emptySingleAndTwoPointSeriesAreSupported() {
        assertEquals(emptyList<Float>(), workoutChartTangents(emptyList()))
        assertEquals(listOf(0f), workoutChartTangents(listOf(12f)))
        val values = listOf(5f, 15f)
        assertEquals(10f, valueAt(values, workoutChartTangents(values), 0, 0.5f), 0.0001f)
    }

    @Test fun infiniteValuesDoNotBreakTheScale() {
        val scale = workoutChartScale(listOf(100f, Float.POSITIVE_INFINITY, 120f))
        assertTrue(scale.minimum.isFinite() && scale.maximum.isFinite() && scale.ticks.isNotEmpty())
        assertTrue(scale.maximum >= 120f)
        assertEquals(listOf(0f, 0.25f, 0.5f, 0.75f, 1f), workoutChartScale(listOf(Float.NaN)).ticks)
    }
}
