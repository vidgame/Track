package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class CloudBackupDeltaTest {
    private val snapshot = WorkoutSnapshot(
        exercises = listOf(Exercise(1, "Squat", "Jambes")),
        records = (1..1000).map { Record(it, 1, 1700000000000L, 60f, 5) },
        goals = listOf(Goal("goal", "Force", 100f)),
        currentBodyweightKg = 72f
    )
    private fun remote(data: WorkoutSnapshot = snapshot) = CloudBackup(data, "revision", activeBackupId = "active")

    @Test fun oneEditedSetAmongAThousandWritesOneRow() {
        val after = snapshot.copy(records = snapshot.records.map { if (it.id == 500) it.copy(note = "Progression") else it })
        val changes = cloudRowChanges(snapshot, after)
        assertEquals(listOf(CloudRowChange("records", "500", after.records[499].cloudFields())), changes)
        assertTrue(canUpdateBackupInPlace(remote(), changes))
    }

    @Test fun insertionsAndDeletionsAreLimitedToTheirOwnCollections() {
        val after = snapshot.copy(exercises = emptyList(), records = snapshot.records.drop(1),
            goals = listOf(snapshot.goals.single().copy(id = "new")))
        val changes = cloudRowChanges(snapshot, after)
        assertEquals(setOf("exercises/1", "records/1", "goals/goal"), changes.filter { it.fields == null }.map { "${it.collection}/${it.id}" }.toSet())
        assertEquals(listOf("new"), changes.filter { it.fields != null }.map { it.id })
    }

    @Test fun listOrderDoesNotCauseAnyWrites() {
        assertTrue(cloudRowChanges(snapshot, snapshot.copy(records = snapshot.records.reversed())).isEmpty())
    }

    @Test fun aProfileOnlyChangeNeedsNoWorkoutWrites() {
        val after = snapshot.copy(currentBodyweightKg = 75f)
        val changes = cloudRowChanges(snapshot, after)
        assertTrue(changes.isEmpty())
        assertNotEquals(snapshot.fingerprint(), after.fingerprint())
        assertTrue(canUpdateBackupInPlace(remote(), changes))
    }

    @Test fun legacyOrDivergentCopiesMustBePublishedSeparately() {
        assertFalse(canUpdateBackupInPlace(remote().copy(activeBackupId = null), emptyList()))
        assertFalse(canUpdateBackupInPlace(remote().copy(requiresLegacyReview = true), emptyList()))
    }

    @Test fun largeChangesUseTheStagedPublicationPath() {
        assertTrue(canUpdateBackupInPlace(remote(), cloudRowChanges(snapshot, snapshot.copy(records = snapshot.records.drop(400)))))
        assertFalse(canUpdateBackupInPlace(remote(), cloudRowChanges(snapshot, snapshot.copy(records = snapshot.records.drop(401)))))
        val large = listOf(CloudRowChange("records", "1", mapOf("note" to "é".repeat(3 * 1024 * 1024))))
        assertFalse(canUpdateBackupInPlace(remote(), large))
    }

    @Test fun applyingTheDeltaRestoresExactlyTheIntendedSnapshot() {
        val after = snapshot.copy(records = snapshot.records.drop(3).map { if (it.id == 10) it.copy(note = null, reps = 7) else it },
            goals = emptyList(), currentBodyweightKg = 0f)
        val rows = mutableMapOf("exercises" to snapshot.exercises.associate { it.id.toString() to it.cloudFields() }.toMutableMap(),
            "records" to snapshot.records.associate { it.id.toString() to it.cloudFields() }.toMutableMap(),
            "goals" to snapshot.goals.associate { it.id to it.cloudFields() }.toMutableMap())
        cloudRowChanges(snapshot, after).forEach { change ->
            if (change.fields == null) rows.getValue(change.collection).remove(change.id)
            else rows.getValue(change.collection)[change.id] = change.fields
        }
        val restored = WorkoutSnapshot.fromFields(rows.getValue("exercises").values.toList(), rows.getValue("records").values.toList(), rows.getValue("goals").values.toList())
            .withCloudProfile(after.profileBackupFields())
        assertEquals(after.fingerprint(), restored.fingerprint())
        assertTrue(restored.matchesStoredFingerprint(after.fingerprint()))
    }
}
