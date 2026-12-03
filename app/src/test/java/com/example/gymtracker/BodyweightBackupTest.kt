package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class BodyweightBackupTest {
    private val workouts = WorkoutSnapshot(
        listOf(Exercise(1, "Tractions", "Dos", true, 80f)),
        listOf(Record(1, 1, 1700000000000L, 10f, 5, 80f))
    )

    @Test fun cloudMetadataRoundTripKeepsProfileSeparateFromHistoricalSets() {
        val data = workouts.copy(currentBodyweightKg = 72.35f)
        val restored = workouts.withCloudProfile(data.profileBackupFields())
        assertEquals("v3:674b97b514c7ab906a2936330dfec604201f4ff776f88ed41f36e825abbea98d", data.fingerprint())
        // Favorites are always published (empty here): the hash is unchanged.
        assertEquals(data.copy(favoriteRecordIds = emptySet()), restored)
        assertEquals(80f, restored.records.single().bodyweightKg, 0f)
        assertEquals(80f, restored.exercises.single().bodyweightKg, 0f)
        assertEquals(data.fingerprint(), restored.fingerprint())
    }

    @Test fun bodyweightIsCoveredByIntegrityWithoutBreakingLegacyHashes() {
        val data = workouts.copy(currentBodyweightKg = 72.35f)
        assertNotEquals(workouts.fingerprint(), data.fingerprint())
        assertNotEquals(data.fingerprint(), data.copy(currentBodyweightKg = 73f).fingerprint())
        assertEquals(workouts.legacyFingerprint(), data.legacyFingerprint())
        assertTrue(data.matchesStoredFingerprint(workouts.fingerprint())) // v2 still verifies workouts for old readers.
        assertEquals(data.fingerprint(), data.profileBackupFields()["fingerprint_v3"])
        assertFalse(data.matchesStoredFingerprint(data.copy(currentBodyweightKg = 73f).fingerprint()))
    }

    @Test fun oldBackupIsExplicitlyMissingWeightAndZeroCanStillBeSaved() {
        assertNull(workouts.withCloudProfile(emptyMap()).currentBodyweightKg)
        assertFalse(workouts.profileBackupFields().containsKey("currentBodyweightKg"))
        assertEquals(0f, workouts.withCloudProfile(mapOf("currentBodyweightKg" to 0.0)).currentBodyweightKg!!, 0f)
        assertTrue(WorkoutSnapshot(currentBodyweightKg = 0f).isEmpty)
        assertFalse(WorkoutSnapshot(currentBodyweightKg = 72f).isEmpty)
    }

    @Test fun invalidProfileValuesAreRefused() {
        for (value in listOf<Any>(-1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.MAX_VALUE, "72")) {
            assertThrows(IllegalArgumentException::class.java) { workouts.withCloudProfile(mapOf("currentBodyweightKg" to value)) }
        }
        assertThrows(IllegalArgumentException::class.java) { workouts.copy(currentBodyweightKg = -1f).validate() }
    }

    @Test fun existingCloudBackupIsUpgradedEvenIfOnlyProfileWasMissing() {
        val local = workouts.copy(currentBodyweightKg = 72f)
        assertEquals(SyncDecision.UPLOAD, decideSync(local, CloudBackup(workouts, "old"), "old", workouts.fingerprint()))
        assertEquals(SyncDecision.UPLOAD, decideSync(local, CloudBackup(workouts, "old"), null, null))
    }

    @Test fun changingOnlyProfileWeightIsAnUploadAfterSync() {
        val original = workouts.copy(currentBodyweightKg = 72f)
        val changed = original.copy(currentBodyweightKg = 73f)
        assertEquals(SyncDecision.UPLOAD, decideSync(changed, CloudBackup(original, "synced"), "synced", original.fingerprint()))
        assertEquals(SyncDecision.UP_TO_DATE, decideSync(original, CloudBackup(original, "synced"), "synced", original.fingerprint()))
    }

    @Test fun newInstallationRestoresEvenABackupContainingOnlyProfileWeight() {
        val remote = CloudBackup(WorkoutSnapshot(currentBodyweightKg = 72f), "profile-only")
        assertEquals(SyncDecision.DOWNLOAD, decideSync(WorkoutSnapshot(currentBodyweightKg = 0f), remote, null, null))
    }

    @Test fun simultaneousProfileEditsAreNotOverwrittenSilently() {
        val local = workouts.copy(currentBodyweightKg = 73f)
        val remote = workouts.copy(currentBodyweightKg = 74f)
        assertEquals(SyncDecision.CONFLICT, decideSync(local, CloudBackup(remote, "remote-new"), "previous", workouts.copy(currentBodyweightKg = 72f).fingerprint()))
    }

    @Test fun oldBaselineAllowsChangedWorkoutsToDownloadWithoutPretendingItKnowsTheProfile() {
        val remote = workouts.copy(records = listOf(workouts.records.single().copy(weight = 15f)))
        assertEquals(SyncDecision.DOWNLOAD, decideSync(workouts.copy(currentBodyweightKg = 72f), CloudBackup(remote, "new"), "old", workouts.fingerprint()))
    }
}
