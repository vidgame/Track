package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RirSyncTest {
    private fun record(id: Int, rir: Int? = null) =
        Record(id = id, exerciseId = 1, date = 1_000L * id, weight = 50f, reps = 5, rir = rir)

    private val workouts = WorkoutSnapshot(
        exercises = listOf(Exercise(1, "Squat", "Jambes")),
        records = listOf(record(1), record(2)),
        currentBodyweightKg = 80f,
        favoriteRecordIds = setOf(1)
    )
    private val withRir = workouts.copy(records = listOf(record(1, rir = 2), record(2)))

    @Test fun withoutRirTheFingerprintIsUnchanged() {
        // Existing backups, caches and baselines stay valid after the update.
        assertTrue(workouts.fingerprint().startsWith("v4:"))
        assertEquals(workouts.fingerprint(), withRir.withoutRir().fingerprint())
    }

    @Test fun rirChangesTheFingerprintSoItIsUploaded() {
        assertTrue(withRir.fingerprint().startsWith("v5:"))
        val otherRir = workouts.copy(records = listOf(record(1, rir = 3), record(2)))
        assertNotEquals(withRir.fingerprint(), otherRir.fingerprint())
    }

    @Test fun olderReadersStillVerifyTheirHashes() {
        val fields = withRir.profileBackupFields()
        // An older version ignores the RIR and checks fingerprint_v4 / v3.
        assertTrue(withRir.withoutRir().matchesStoredFingerprint(fields["fingerprint_v4"] as String))
        assertTrue(withRir.withoutRir().withoutFavorites().matchesStoredFingerprint(fields["fingerprint_v3"] as String))
        assertTrue(withRir.matchesStoredFingerprint(fields["fingerprint_v5"] as String))
        // A v4 hash written by an older version is accepted by this version too.
        assertTrue(withRir.matchesStoredFingerprint(workouts.fingerprint()))
        assertNull(workouts.profileBackupFields()["fingerprint_v5"])
    }

    @Test fun rirSurvivesJsonAndCloudRows() {
        val restored = WorkoutSnapshot.fromJson(withRir.toJson())
        assertEquals(2, restored.records.first { it.id == 1 }.rir)
        assertNull(restored.records.first { it.id == 2 }.rir)
        assertEquals(withRir.fingerprint(), restored.fingerprint())
        val rows = WorkoutSnapshot.fromFields(emptyList(), withRir.records.map { it.cloudFields() }, emptyList())
        assertEquals(withRir.records, rows.records)
    }

    @Test fun rirChangeProducesACloudDelta() {
        val changes = cloudRowChanges(workouts, withRir)
        assertEquals(listOf("1"), changes.map { it.id })
        assertEquals(2, changes.single().fields!!["rir"])
        assertFalse(cloudRowChanges(withRir, withRir).isNotEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeRirIsRejected() {
        workouts.copy(records = listOf(record(1, rir = -1))).validate()
    }
}
