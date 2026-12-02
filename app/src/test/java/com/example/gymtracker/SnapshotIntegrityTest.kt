package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class SnapshotIntegrityTest {
    private val data = WorkoutSnapshot(
        listOf(Exercise(1, "Squat été", "Jambes", bodyweightKg = 72.35f)),
        listOf(Record(2, 1, 1700000000000L, 0.1f, 5, 72.35f))
    )

    @Test fun typedFingerprintMatchesDesktopGoldenWithUtf8AndBinaryFloats() {
        assertEquals("v2:2e6ae7247cc357b78b5b992727f11be30d1541e88d2f228137c6f41e40612c7b", data.fingerprint())
        assertEquals("1238c84ee19af44aba46b45669b8808df7c8db2ada771cb951ae6dca4093e35b", data.legacyFingerprint())
    }

    @Test fun nullAndLiteralNullAreDifferentWithoutChangingLegacyReader() {
        val literal = data.copy(records = listOf(data.records.single().copy(note = "<null>")))
        assertNotEquals(data.fingerprint(), literal.fingerprint())
        assertEquals(data.legacyFingerprint(), literal.legacyFingerprint())
        assertTrue(data.matchesStoredFingerprint(data.legacyFingerprint()))
        assertTrue(data.matchesStoredFingerprint(data.fingerprint()))
        assertFalse(data.matchesStoredFingerprint(literal.fingerprint()))
    }

    @Test fun oldRevisionStaysStableWhileNewLegacyMarkerDetectsTheNoteChange() {
        val changed = data.copy(records = listOf(data.records.single().copy(note = "<null>")))
        val old = selectCloudBackup(data, data, "active", 1000L, data.legacyFingerprint())
        assertEquals(cloudRevision("active", 1000L, data.legacyFingerprint()), old.revision)
        val current = selectCloudBackup(data, changed, "active", 1000L, data.fingerprint())
        assertTrue(current.requiresLegacyReview)
        assertEquals(SyncDecision.CONFLICT, decideSync(data, current, null, null))
    }

    @Test fun ambiguousLegacyBaselineNeverAuthorizesAnAutomaticDownload() {
        val changed = data.copy(records = listOf(data.records.single().copy(note = "<null>")))
        assertEquals(SyncDecision.CONFLICT, decideSync(changed, CloudBackup(data, "new"), "old", data.legacyFingerprint()))
    }
}
