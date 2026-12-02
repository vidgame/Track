package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

/** Regression coverage for the decisions and integrity checks that gate cloud restores. */
class RestoreDataLossTest {
    private val exercise = Exercise(11, "Squat", "Jambes")
    private val record = Record(31, 11, 1_700_000_000_000L, 80f, 5, note = "série de test")
    private val workouts = WorkoutSnapshot(listOf(exercise), listOf(record))
    private val cloud = CloudBackup(workouts, "snapshot:active:42")

    @Test fun clearedLocalDataWithNoBaselineDownloadsTheExistingBackup() {
        assertEquals(SyncDecision.DOWNLOAD, decideSync(WorkoutSnapshot(), cloud, null, null))
    }

    @Test fun clearedLocalDataAfterSyncIsAnIntentionalDeletionAndUploads() {
        assertEquals(SyncDecision.UPLOAD, decideSync(WorkoutSnapshot(), cloud, cloud.revision, workouts.fingerprint()))
    }

    @Test fun unrelatedAccountDataWithoutItsOwnBaselineCannotOverwriteTheCloud() {
        val otherAccountData = workouts.copy(records = listOf(record.copy(weight = 20f)))
        assertEquals(SyncDecision.CONFLICT, decideSync(otherAccountData, cloud, null, null))
    }

    @Test fun profileOnlyEditIsDetectedAndUploaded() {
        val local = workouts.copy(currentBodyweightKg = 74.5f)
        assertNotEquals(workouts.fingerprint(), local.fingerprint())
        assertEquals(SyncDecision.UPLOAD, decideSync(local, cloud, cloud.revision, workouts.fingerprint()))
    }

    @Test fun profileFromLegacyBackupDoesNotEraseLocalProfileWeight() {
        val local = workouts.copy(currentBodyweightKg = 74.5f)
        val legacyCloud = CloudBackup(workouts, "legacy:42")
        assertEquals(SyncDecision.UPLOAD, decideSync(local, legacyCloud, "legacy:41", workouts.fingerprint()))
    }

    @Test fun divergentLegacyAndVersionedCopiesRequireAChoice() {
        val legacy = workouts.copy(records = listOf(record.copy(weight = 60f)))
        val selected = selectCloudBackup(workouts, legacy, "active", 42L, workouts.fingerprint())
        assertTrue(selected.requiresLegacyReview)
        assertEquals(SyncDecision.CONFLICT, decideSync(workouts, selected, null, null))
    }

    @Test fun structurallyCorruptSnapshotsAreRejectedBeforeRestore() {
        val duplicateIds = workouts.copy(records = listOf(record, record.copy(weight = 90f)))
        assertThrowsAny { duplicateIds.validate() }
        val nonFinite = workouts.copy(records = listOf(record.copy(weight = Float.NaN)))
        assertThrowsAny { nonFinite.validate() }
        assertThrowsAny {
            WorkoutSnapshot.fromFields(
                exercises = listOf(mapOf("id" to 11)),
                records = emptyList(),
                goals = emptyList()
            )
        }
        // Android JSONObject parsing is covered by instrumentation; local JVM stubs are not reliable here.
    }

    @Test fun concurrentLocalEditChangesFingerprintUsedByRestoreGuard() {
        // Restore captures this value before reading the cloud, then checks it again under dataMutex.
        val expectedAtRead = workouts.fingerprint()
        val editedWhileReading = workouts.copy(records = listOf(record.copy(note = "saved during cloud read")))

        assertNotEquals(expectedAtRead, editedWhileReading.fingerprint())
        assertEquals(SyncDecision.CONFLICT, decideSync(editedWhileReading, cloud, null, expectedAtRead))
    }

    private fun assertThrowsAny(block: () -> Unit) {
        try {
            block()
            fail("Expected malformed restore data to be rejected")
        } catch (_: Exception) {
            // JSON parsing and snapshot validation may use different exception types.
        }
    }
}
