package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class SnapshotNumericIntegrityTest {
    private val exercise = Exercise(1, "Tractions", "Dos", true)
    private val record = Record(1, 1, 1000L, -10f, 5)
    private val goal = Goal("goal", "Objectif", 20f, linkedExerciseId = 1)
    private fun decode(ex: Map<String, Any?> = exercise.cloudFields(),
                       row: Map<String, Any?> = record.cloudFields(),
                       target: Map<String, Any?> = goal.cloudFields()) =
        WorkoutSnapshot.fromFields(listOf(ex), listOf(row), listOf(target))

    @Test fun oversizedIdentifiersCannotWrapAroundToAnExistingExercise() {
        assertThrows(IllegalArgumentException::class.java) { decode(ex = exercise.cloudFields() + ("id" to 4_294_967_297L)) }
        assertThrows(IllegalArgumentException::class.java) { decode(row = record.cloudFields() + ("exerciseId" to 4_294_967_297L)) }
    }

    @Test fun fractionalAndNonFiniteIntegerFieldsAreRejected() {
        listOf(1.5, Double.NaN, Double.POSITIVE_INFINITY).forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) { decode(row = record.cloudFields() + ("reps" to bad)) }
            assertThrows(IllegalArgumentException::class.java) { decode(ex = exercise.cloudFields() + ("id" to bad)) }
        }
    }

    @Test fun goalIntegerFieldsReceiveTheSameValidation() {
        assertThrows(IllegalArgumentException::class.java) { decode(target = goal.cloudFields() + ("targetReps" to 1.5)) }
        assertThrows(IllegalArgumentException::class.java) { decode(target = goal.cloudFields() + ("linkedExerciseId" to 4_294_967_297L)) }
        assertThrows(IllegalArgumentException::class.java) { decode(target = goal.cloudFields() + ("targetReps" to "abc")) }
    }

    @Test fun datesMustBeExactLongs() {
        listOf(1000.5, Double.POSITIVE_INFINITY, Long.MAX_VALUE.toDouble()).forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) { decode(row = record.cloudFields() + ("date" to bad)) }
        }
        assertEquals(Long.MAX_VALUE, decode(row = record.cloudFields() + ("date" to Long.MAX_VALUE)).records.single().date)
    }

    @Test fun validNumericRepresentationsAndLegacyValuesRemainSupported() {
        val result = decode(ex = exercise.cloudFields() + ("id" to 1.0),
            row = record.cloudFields() + ("reps" to 0L),
            target = goal.cloudFields() - "targetReps" - "linkedExerciseId")
        result.validate()
        assertEquals(1, result.exercises.single().id)
        assertEquals(0, result.records.single().reps)
        assertEquals(-10f, result.records.single().weight)
        assertEquals(1, result.goals.single().targetReps)
        assertNull(result.goals.single().linkedExerciseId)
    }
}
