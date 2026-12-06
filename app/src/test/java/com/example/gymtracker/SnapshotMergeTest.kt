package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotMergeTest {
    private val bench = Exercise(1, "Développé couché", "Pectoraux")
    private val squat = Exercise(2, "Squat", "Jambes")
    private fun set(id: Int, exercise: Int, weight: Float, date: Long = id * 1_000L) = Record(id, exercise, date, weight, 5)
    private val base = WorkoutSnapshot(listOf(bench, squat), listOf(set(1, 1, 80f), set(2, 2, 100f)))

    private fun merged(local: WorkoutSnapshot, remote: WorkoutSnapshot, from: WorkoutSnapshot = base): SnapshotMergeResult.Merged =
        when (val result = mergeSnapshots(from, local, remote)) {
            is SnapshotMergeResult.Merged -> result
            is SnapshotMergeResult.Conflict -> error("Conflit inattendu : ${result.reason}")
        }

    @Test fun setsAddedOfflineOnBothDevicesAreAllKeptAndThePhoneOnesAreRenumbered() {
        val local = base.copy(records = base.records + set(3, 1, 85f, date = 50_000))
        val remote = base.copy(records = base.records + set(3, 2, 110f, date = 60_000))
        val result = merged(local, remote)
        assertEquals(listOf(80f, 100f, 110f, 85f), result.snapshot.records.map { it.weight })
        // L'identifiant du cloud ne bouge pas, celui du téléphone est renuméroté.
        assertEquals(110f, result.snapshot.records.single { it.id == 3 }.weight)
        assertEquals(mapOf(3 to 4), result.renumberedRecords)
    }

    @Test fun aChangeOnOneSideOnlyIsKept() {
        val local = base.copy(records = listOf(set(1, 1, 82.5f), set(2, 2, 100f)))
        val remote = base.copy(records = base.records + set(3, 2, 105f))
        val result = merged(local, remote).snapshot
        assertEquals(listOf(82.5f, 100f, 105f), result.records.map { it.weight })
    }

    @Test fun aDeletionOnOneSideIsKeptButNeverLosesAnEditFromTheOtherSide() {
        val deletedHere = base.copy(records = listOf(set(2, 2, 100f)))
        assertEquals(listOf(2), merged(deletedHere, base).snapshot.records.map { it.id })
        val editedThere = base.copy(records = listOf(set(1, 1, 90f), set(2, 2, 100f)))
        assertEquals(listOf(90f, 100f), merged(deletedHere, editedThere).snapshot.records.map { it.weight })
    }

    @Test fun theSameSetEditedDifferentlyOnBothSidesIsARealConflict() {
        val local = base.copy(records = listOf(set(1, 1, 81f), set(2, 2, 100f)))
        val remote = base.copy(records = listOf(set(1, 1, 79f), set(2, 2, 100f)))
        assertTrue(mergeSnapshots(base, local, remote) is SnapshotMergeResult.Conflict)
    }

    @Test fun theSameExerciseCreatedOnBothDevicesIsKeptOnceWithAllItsSets() {
        val localDeadlift = Exercise(3, "Soulevé de terre", "Dos")
        val remoteDeadlift = Exercise(4, "soulevé de terre ", "Dos")
        val local = base.copy(exercises = base.exercises + localDeadlift, records = base.records + set(5, 3, 140f))
        val remote = base.copy(exercises = base.exercises + remoteDeadlift, records = base.records + set(6, 4, 150f))
        val result = merged(local, remote).snapshot
        assertEquals(listOf(1, 2, 4), result.exercises.map { it.id })
        assertEquals(listOf(4, 4), result.records.filter { it.weight >= 140f }.map { it.exerciseId })
    }

    @Test fun differentExercisesCreatedWithTheSameIdAreBothKept() {
        val local = base.copy(exercises = base.exercises + Exercise(3, "Tractions", "Dos"), records = base.records + set(3, 3, 0f))
        val remote = base.copy(exercises = base.exercises + Exercise(3, "Curl", "Bras"))
        val result = merged(local, remote).snapshot
        val pullUps = result.exercises.single { it.name == "Tractions" }
        assertEquals(Exercise(3, "Curl", "Bras"), result.exercises.single { it.id == 3 })
        assertEquals(pullUps.id, result.records.single { it.weight == 0f }.exerciseId)
    }

    @Test fun anExerciseDeletedElsewhereComesBackIfThePhoneAddedASetToIt() {
        val local = base.copy(records = base.records + set(3, 2, 120f))
        val remote = base.copy(exercises = listOf(bench), records = listOf(set(1, 1, 80f)))
        val result = merged(local, remote).snapshot
        assertTrue(result.exercises.any { it.id == 2 })
        assertEquals(listOf(1, 3), result.records.map { it.id })
    }

    @Test fun goalsProfileAndFavoritesAreMergedTheSameWay() {
        val goal = Goal("g1", "100 kg", 100f, linkedExerciseId = 1)
        val from = base.copy(goals = listOf(goal), currentBodyweightKg = 80f, favoriteRecordIds = setOf(1))
        val local = from.copy(goals = listOf(goal.copy(isCompleted = true)), records = from.records + set(3, 1, 85f), favoriteRecordIds = setOf(1, 3))
        val remote = from.copy(currentBodyweightKg = 79f, records = from.records + set(3, 2, 101f), favoriteRecordIds = emptySet())
        val result = merged(local, remote, from).snapshot
        assertTrue(result.goals.single().isCompleted)
        assertEquals(79f, result.currentBodyweightKg)
        // Favori 1 retiré ailleurs ; favori 3 du téléphone suit sa série renumérotée (4).
        assertEquals(setOf(4), result.favoriteRecordIds)
    }

    @Test fun bodyweightChangedDifferentlyOnBothSidesIsAConflict() {
        val from = base.copy(currentBodyweightKg = 80f)
        val result = mergeSnapshots(from, from.copy(currentBodyweightKg = 81f), from.copy(currentBodyweightKg = 79f))
        assertTrue(result is SnapshotMergeResult.Conflict)
    }

    @Test fun favoritesStayUnknownWhenNeitherSideHasThem() {
        assertNull(merged(base, base.copy(records = base.records + set(3, 1, 1f))).snapshot.favoriteRecordIds)
    }
}
