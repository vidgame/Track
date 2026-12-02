package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class CloudCompatibilityTest {
    private val original = WorkoutSnapshot(listOf(Exercise(1, "Squat", "Jambes")), listOf(Record(1, 1, 1000L, 50f, 5)))
    private val changed = original.copy(records = original.records + Record(2, 1, 2000L, 60f, 5))

    @Test fun legacyWritesRemainVisibleEvenWhenAnActiveBackupExists() {
        val remote = selectCloudBackup(original, changed, "active", 2000L, original.fingerprint())
        assertEquals(changed, remote.snapshot)
        assertTrue(remote.requiresLegacyReview)
        assertEquals(SyncDecision.CONFLICT, decideSync(original, remote, "previous-revision", original.fingerprint()))
    }

    @Test fun unmarkedBackupsAskForReviewWhenCopiesDiffer() {
        val remote = selectCloudBackup(original, changed, "old-active", 2000L, null)
        assertTrue(remote.requiresLegacyReview)
        assertEquals(SyncDecision.CONFLICT, decideSync(changed, remote, null, null))
    }

    @Test fun unchangedLegacyDataDoesNotMaskNewVersionedChanges() {
        val remote = selectCloudBackup(changed, original, "active", 2000L, original.fingerprint())
        assertFalse(remote.requiresLegacyReview)
        assertEquals(changed, remote.snapshot)
    }

    @Test fun acknowledgingALegacyRevisionAllowsTheChosenLocalVersion() {
        val remote = selectCloudBackup(original, changed, "active", 2000L, original.fingerprint())
        assertEquals(SyncDecision.UPLOAD, decideSync(original, remote, null, null, remote.revision))
        assertEquals(SyncDecision.CONFLICT, decideSync(original, remote, null, null, "stale-choice"))
    }

    @Test fun restoredLegacyContentDoesNotAskForTheSameChoiceForever() {
        val remote = selectCloudBackup(original, changed, "active", 2000L, original.fingerprint())
        assertEquals(SyncDecision.UP_TO_DATE, decideSync(changed, remote, remote.revision, changed.fingerprint()))
    }

    @Test fun revisionChangesWhenOldClientsUpdateLastSyncOrContent() {
        assertNotEquals(cloudRevision("active", 1000L, "hash"), cloudRevision("active", 2000L, "hash"))
        assertNotEquals(cloudRevision("active", 1000L, "hash"), cloudRevision("active", 1000L, "new-hash"))
        assertNotEquals(cloudRevision("first", 1000L, "hash"), cloudRevision("second", 1000L, "hash"))
    }

    @Test fun initialLegacyOnlyBackupsStillWork() {
        val remote = selectCloudBackup(null, original, null, 1000L, null)
        assertFalse(remote.requiresLegacyReview)
        assertEquals(original, remote.snapshot)
        assertTrue(remote.revision.startsWith("legacy:"))
        assertEquals(SyncDecision.DOWNLOAD, decideSync(WorkoutSnapshot(), remote, null, null))
    }
}
