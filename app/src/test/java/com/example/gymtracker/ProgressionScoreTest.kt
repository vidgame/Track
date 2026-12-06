package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class ProgressionScoreTest {
    @get:org.junit.Rule val locale = LocaleRule()

    private val zone = ZoneId.of("UTC")
    private val exercise = Exercise(1, "Couché", "Pectoraux")
    private val day = 86_400_000L
    private fun record(id: Int, date: Long, weight: Float, reps: Int = 1, exerciseId: Int = 1, bw: Float = 0f) =
        Record(id, exerciseId, date, weight, reps, bw)
    private fun score(vararg records: Record) = calculateProgressionScore(listOf(exercise), records.toList(), zone)

    @Test fun baselineNeedsAnotherDayAndDoesNotRewardMoreSets() {
        val result = score(record(1, day, 50f), record(2, day + 1000, 100f), record(3, day * 2, 100f))
        assertEquals(0, result.points)
        assertEquals("Débutant", result.level.title)
        assertTrue(score(record(1, day, 50f), record(2, day + 1000, 100f)).exercises.isEmpty())
    }

    @Test fun pointsCompareFirstDayBestToLaterBest() {
        val records = listOf(record(1, day, 80f), record(2, day + 1, 100f), record(3, day * 2, 120f), record(4, day * 3, 110f))
        val result = calculateProgressionScore(listOf(exercise), records.reversed(), zone)
        assertEquals(20, result.points)
        assertEquals("Débutant", result.level.title)
        assertEquals(20f / 75f, result.progress, 0.0001f)
    }

    @Test fun levelsChangeAtTheNewThresholdsAndProgressIsWithinTheCurrentLevel() {
        val thresholds = listOf("Débutant" to 0, "Régulier" to 75, "Confirmé" to 200,
            "Avancé" to 500, "Athlète" to 1000)
        thresholds.forEachIndexed { index, (title, minimum) ->
            val score = ProgressionScore(minimum, emptyList())
            assertEquals(title, score.level.title)
            assertEquals(if (index == thresholds.lastIndex) 1f else 0f, score.progress, 0f)
            if (index > 0) assertEquals(thresholds[index - 1].first, ProgressionScore(minimum - 1, emptyList()).level.title)
        }
        val experienced = ProgressionScore(450, emptyList())
        assertEquals("Confirmé", experienced.level.title)
        assertEquals("Avancé", experienced.nextLevel?.title)
        assertEquals(250f / 300f, experienced.progress, 0.0001f)
        assertNull(ProgressionScore(1000, emptyList()).nextLevel)
    }

    @Test fun advancedTierUsesTheSameScaleAsItsLabel() {
        val score = ProgressionScore(532, emptyList())
        assertEquals(.064f, score.progress, .00001f)
        assertTrue(score.progressLabel.contains("32 / 500 pts"))
        assertTrue(score.progressLabel.contains("6,4 %"))
        assertTrue(score.progressScale.contains("500 pts"))
        assertTrue(score.progressScale.contains("1000 pts"))
    }

    @Test fun gainsAddAcrossExercisesAndAreCapped() {
        val second = Exercise(2, "Squat", "Jambes")
        val result = calculateProgressionScore(listOf(exercise, second), listOf(
            record(1, day, 10f), record(2, day * 2, 100f),
            record(3, day, 100f, exerciseId = 2), record(4, day * 2, 150f, exerciseId = 2)
        ), zone)
        assertEquals(150, result.points)
        assertEquals(100.0, result.exercises.first().points, 0.0001)
        assertEquals("Régulier", result.level.title)
    }

    @Test fun invalidOrOrphanRecordsAndMissingBodyweightDoNotCreateFalseGains() {
        val body = Exercise(2, "Tractions", "Dos", isBodyweight = true)
        val result = calculateProgressionScore(listOf(exercise, body), listOf(
            record(1, day, 100f), record(2, day * 2, 300f, reps = 13),
            record(3, day * 2, Float.NaN), record(4, day * 2, 400f, exerciseId = 99),
            record(5, day, 0f, exerciseId = 2, bw = 80f),
            record(6, day * 2, 20f, exerciseId = 2),
            record(7, day * 3, 20f, exerciseId = 2, bw = 80f)
        ), zone)
        assertEquals(25, result.points)
        assertEquals(1, result.exercises.size)
        assertEquals("Tractions", result.exercises.single().exercise.name)
    }

    @Test fun deletingARecordRecalculatesScore() {
        val initial = listOf(record(1, day, 100f), record(2, day * 2, 120f))
        assertEquals(20, calculateProgressionScore(listOf(exercise), initial, zone).points)
        assertEquals(0, calculateProgressionScore(listOf(exercise), initial.take(1), zone).points)
    }
}
