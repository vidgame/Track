package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class WorkoutRegressionTest {
    @get:org.junit.Rule val locale = LocaleRule()
    private val pullUp = Exercise(id = 1, name = "Tractions", category = "Dos", isBodyweight = true)
    private val goal = Goal("goal", "10 tractions", 0f, targetReps = 10, linkedExerciseId = 1)
    private fun set(reps: Int, weight: Float = 0f, bodyweight: Float = 80f) =
        Record(id = 1, exerciseId = 1, date = 1000L, weight = weight, reps = reps, bodyweightKg = bodyweight)

    @Test fun frenchDecimalsAreAccepted() {
        assertEquals(2.5f, parseWeight(" 2,5 ")!!, 0f)
        assertEquals(80.5f, parseWeight("80.5")!!, 0f)
    }

    @Test fun invalidAndNonFiniteWeightsAreRejected() {
        listOf("", "abc", "-1", "NaN", "Infinity", "1e100").forEach { assertNull(parseWeight(it)) }
        assertEquals(0f, parseWeight("0")!!, 0f)
        // Faute de frappe ou valeur démesurée : la performance deviendrait infinie.
        assertEquals(MAX_WEIGHT_KG, parseWeight("9999")!!, 0f)
        listOf("10000", "1e38", "340282346638528859811704183484516925440").forEach { assertNull(parseWeight(it)) }
    }

    @Test fun bodyweightLoadAcceptsAssistance() {
        assertEquals(-15f, parseBodyweightLoad("-15")!!, 0f)
        assertEquals(-12.5f, parseBodyweightLoad("\u221212,5")!!, 0f)
        assertEquals(10f, parseBodyweightLoad(" 10 ")!!, 0f)
        listOf("", "abc", "NaN", "Infinity", "1e100", "1e38", "-10000").forEach { assertNull(parseBodyweightLoad(it)) }
    }

    @Test fun prefilledWeightsHaveNoTrailingZero() {
        assertEquals("80", formatWeightInput(80f))
        assertEquals("82,5", formatWeightInput(82.5f))
        assertEquals("1250", formatWeightInput(1250f))
        assertEquals("-15", formatWeightInput(-15f))
        // Ce qui est prérempli doit se relire tel quel.
        listOf(0f, 2.5f, 82.5f, 102.25f, 1250f).forEach { assertEquals(it, parseWeight(formatWeightInput(it))!!, 0f) }
        AppLanguageState.setForTest(AppLanguage.English)
        try { assertEquals("82.5", formatWeightInput(82.5f)) } finally { AppLanguageState.setForTest(AppLanguage.French) }
    }

    @Test fun assistedSetCanValidateABodyweightGoal() {
        // 80 kg − 10 kg × 20 ≈ 116,7 > 80 kg × 10 ≈ 106,7.
        assertTrue(recordMatchesGoal(goal, pullUp, set(20, weight = -10f)))
        assertFalse(recordMatchesGoal(goal, pullUp, set(15, weight = -10f)))
        // Une charge négative n'a pas de sens hors poids du corps.
        val bench = Exercise(id = 2, name = "Développé couché", category = "Pecs")
        assertFalse(recordMatchesGoal(goal.copy(linkedExerciseId = 2), bench, set(20, weight = -10f).copy(exerciseId = 2)))
    }

    @Test fun onePullUpDoesNotValidateTenPullUps() {
        assertFalse(recordMatchesGoal(goal, pullUp, set(1)))
        assertTrue(recordMatchesGoal(goal, pullUp, set(10)))
    }

    @Test fun bodyweightGoalUsesTheBodyweightOfTheSet() {
        assertFalse(recordMatchesGoal(goal, pullUp.copy(bodyweightKg = 40f), set(1, bodyweight = 90f)))
        assertTrue(recordMatchesGoal(goal, pullUp.copy(bodyweightKg = 90f), set(10, bodyweight = 40f)))
    }

    @Test fun weightedEquivalentEffortStillValidates() {
        assertTrue(recordMatchesGoal(goal, pullUp, set(5, weight = 20f)))
    }

    @Test fun missingBodyweightDoesNotProduceAZeroTarget() {
        assertFalse(recordMatchesGoal(goal, pullUp, set(1, bodyweight = 0f)))
        assertTrue(recordMatchesGoal(goal, pullUp, set(10, bodyweight = 0f)))
    }

    @Test fun preciseModeRequiresBothExactWeightAndReps() {
        val exact = goal.copy(targetWeight = 10f, targetReps = 5, exactMatch = true)
        assertTrue(recordMatchesGoal(exact, pullUp, set(5, 10f)))
        assertFalse(recordMatchesGoal(exact, pullUp, set(6, 10f)))
        assertFalse(recordMatchesGoal(exact, pullUp, set(5, 12f)))
    }

    @Test fun invalidSetsDoNotValidateGoals() {
        assertFalse(recordMatchesGoal(goal, pullUp, set(0)))
        assertFalse(recordMatchesGoal(goal, pullUp, set(-1)))
        assertFalse(recordMatchesGoal(goal, pullUp, set(10, Float.NaN)))
    }

    @Test fun repEstimateAndOneRmAreConsistent() {
        (1..20).forEach { reps ->
            assertEquals(100f, calculate1RM(estimatedWeightForReps(100f, reps), reps), 0.001f)
        }
        assertEquals(100f, estimatedWeightForReps(100f, 1), 0f)
    }

    @Test fun invalidOneRmInputDoesNotPropagateNaN() {
        assertEquals(0f, calculate1RM(Float.NaN, 5), 0f)
        assertEquals(0f, calculate1RM(100f, -5), 0f)
        assertEquals(0f, calculate1RM(-1f, 5), 0f)
    }

    @Test fun partialRefreshKeepsOlderHistoryAndRemovesStaleDaysInItsWindow() {
        val old = listOf(StepHistoryEntry("20250101", 123), StepHistoryEntry("20261022", 500), StepHistoryEntry("20261024", 100))
        val refreshed = listOf(StepHistoryEntry("20261024", 250))
        assertEquals(listOf(StepHistoryEntry("20250101", 123), StepHistoryEntry("20261024", 250)),
            mergeStepHistory(old, refreshed, "20261001", "20261024"))
    }

    @Test fun historyRemainsUniqueSortedAndBounded() {
        val entries = (1..10).map { StepHistoryEntry("202610%02d".format(it), it) }
        val result = mergeStepHistory(entries.reversed(), listOf(StepHistoryEntry("20261010", 99)), "20261010", "20261010", 3)
        assertEquals(listOf("20261008", "20261009", "20261010"), result.map { it.dayKey })
        assertEquals(99, result.last().steps)
    }

    @Test fun countdownDoesNotFinishASecondEarly() {
        assertEquals(1, remainingTimerSeconds(1000L, 1L))
        assertEquals(1, remainingTimerSeconds(1000L, 999L))
        assertEquals(0, remainingTimerSeconds(1000L, 1000L))
        assertEquals(0, remainingTimerSeconds(1000L, 2000L))
        assertEquals(60, remainingTimerSeconds(61000L, 1000L))
    }
}
