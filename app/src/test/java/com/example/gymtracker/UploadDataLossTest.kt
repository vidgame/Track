package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure decision and publication-path checks; Firestore transaction behavior is covered by CloudBackupStoreTest. */
class UploadDataLossTest {
    private val base = WorkoutSnapshot(
        exercises = listOf(Exercise(1, "Squat", "Jambes")),
        records = (1..8).map { Record(it, 1, 1_700_000_000_000L + it, 60f, 5) },
        goals = listOf(Goal("g", "Force", 100f))
    )
    private val localEdit = base.copy(records = base.records.map {
        if (it.id == 4) it.copy(weight = 65f, note = "local edit") else it
    })

    private fun cloud(snapshot: WorkoutSnapshot, id: String, timestamp: Long) = CloudBackup(
        snapshot = snapshot,
        revision = cloudRevision(id, timestamp, base.legacyFingerprint()),
        legacyFingerprint = base.legacyFingerprint(),
        activeBackupId = id
    )

    @Test fun retryAfterCommittedUploadRecognizesThePublishedData() {
        val old = cloud(base, "old", 100)
        val committed = cloud(localEdit, "old", 101)

        // The first call may have committed remotely before its client timed out.
        // On the next read, identical content is safe to accept without replaying an overwrite.
        assertEquals(SyncDecision.UP_TO_DATE,
            decideSync(localEdit, committed, old.revision, base.fingerprint()))
    }

    @Test fun retryAfterUncommittedUploadCanStillUseItsUnchangedBaseline() {
        val baseline = cloud(base, "old", 100)

        assertEquals(SyncDecision.UPLOAD,
            decideSync(localEdit, baseline, baseline.revision, base.fingerprint()))
    }

    @Test fun timeoutFollowedByAnotherDevicesEditBecomesAConflict() {
        val baseline = cloud(base, "old", 100)
        val otherDevice = cloud(base.copy(goals = emptyList()), "new", 101)

        // A retry based on the stale revision must not replace the other device's change.
        assertEquals(SyncDecision.CONFLICT,
            decideSync(localEdit, otherDevice, baseline.revision, base.fingerprint()))
        assertNotEquals(baseline.revision, otherDevice.revision)
    }

    @Test fun advancingTheRevisionWithTheSameSnapshotDoesNotPermitAStaleWriter() {
        val first = cloud(base, "backup", 100)
        val second = cloud(base, "backup", 101)

        assertNotEquals(first.revision, second.revision)
        assertEquals(SyncDecision.CONFLICT,
            decideSync(localEdit, second, first.revision, base.fingerprint()))
    }

    @Test fun aSmallDeltaStaysOnTheExistingBackupAndTouchesOnlyChangedRows() {
        val remote = cloud(base, "active", 100)
        val changes = cloudRowChanges(base, localEdit)

        assertEquals(1, changes.size)
        assertEquals("records", changes.single().collection)
        assertEquals("4", changes.single().id)
        assertTrue(canUpdateBackupInPlace(remote, changes))
    }

    @Test fun largeOrReviewRequiredWritesUseStagingInsteadOfPartialInPlaceUpdates() {
        val remote = cloud(base, "active", 100)
        val manyChanges = (1..401).map { CloudRowChange("records", it.toString(), mapOf("id" to it)) }

        assertFalse(canUpdateBackupInPlace(remote, manyChanges))
        assertFalse(canUpdateBackupInPlace(remote.copy(requiresLegacyReview = true), emptyList()))
        assertFalse(canUpdateBackupInPlace(remote.copy(activeBackupId = null), emptyList()))
    }
}
