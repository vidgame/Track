package com.example.gymtracker

import org.junit.Assert.*
import org.junit.Test

class SyncDecisionTest {
    private val exercise = Exercise(1, "Squat", "Jambes")
    private val local = WorkoutSnapshot(listOf(exercise), listOf(Record(1, 1, 1000L, 50f, 5)))
    private val changed = local.copy(records = listOf(local.records.single().copy(weight = 60f)))
    private val remote = CloudBackup(local, "revision-1")

    @Test fun equalContentIsUpToDateWithoutABaseline() {
        assertEquals(SyncDecision.UP_TO_DATE, decideSync(local, remote, null, null))
    }

    @Test fun newInstallationDownloadsExistingCloud() {
        assertEquals(SyncDecision.DOWNLOAD, decideSync(WorkoutSnapshot(), remote, null, null))
    }

    @Test fun localOnlyChangesCanBeUploaded() {
        assertEquals(SyncDecision.UPLOAD, decideSync(changed, remote, "revision-1", local.fingerprint()))
    }

    @Test fun deletingAllLocalDataIsAnUploadAfterAnEstablishedSync() {
        assertEquals(SyncDecision.UPLOAD, decideSync(WorkoutSnapshot(), remote, "revision-1", local.fingerprint()))
    }

    @Test fun remoteOnlyChangesCanBeDownloaded() {
        assertEquals(SyncDecision.DOWNLOAD, decideSync(local, CloudBackup(changed, "revision-2"), "revision-1", local.fingerprint()))
    }

    @Test fun divergentUnrelatedDataNeverOverwritesSilently() {
        assertEquals(SyncDecision.CONFLICT, decideSync(changed, remote, null, null))
        assertEquals(SyncDecision.CONFLICT, decideSync(changed, CloudBackup(local, "revision-2"), "revision-1", "older-content"))
    }

    @Test fun overwriteConsentIsBoundToTheReviewedRevision() {
        assertEquals(SyncDecision.UPLOAD, decideSync(changed, remote, null, null, "revision-1"))
        assertEquals(SyncDecision.CONFLICT, decideSync(changed, remote, null, null, "outdated-revision"))
    }

    @Test fun fingerprintsIgnoreListOrderingButIncludeNotesAndGoalCompletion() {
        val second = Exercise(2, "Développé", "Pecs")
        val snapshot = local.copy(exercises = listOf(exercise, second), goals = listOf(Goal("g", "Objectif", 60f)))
        assertEquals(snapshot.fingerprint(), snapshot.copy(exercises = snapshot.exercises.reversed()).fingerprint())
        assertNotEquals(snapshot.fingerprint(), snapshot.copy(records = listOf(snapshot.records.single().copy(note = "nouvelle note"))).fingerprint())
        assertNotEquals(snapshot.fingerprint(), snapshot.copy(goals = listOf(snapshot.goals.single().copy(isCompleted = true))).fingerprint())
    }

    @Test fun snapshotValidationRejectsNonFiniteValuesAndDuplicateIds() {
        local.validate()
        listOf(local.copy(records = listOf(local.records.single().copy(weight = Float.NaN))),
            local.copy(records = local.records + local.records.single())).forEach { snapshot ->
            try { snapshot.validate(); fail("La sauvegarde invalide doit être refusée") } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun historicalValuesDoNotBlockTheWholeBackup() {
        val legacy = local.copy(
            records = listOf(local.records.single().copy(reps = 0, weight = -5f, exerciseId = 42)),
            goals = listOf(Goal("legacy", "Ancien objectif", 0f, targetReps = 0))
        )
        legacy.validate()
        assertEquals(0, legacy.records.single().reps)
        assertEquals(-5f, legacy.records.single().weight, 0f)
        assertEquals(42, legacy.records.single().exerciseId)
    }

    @Test fun validationErrorsIdentifyTheProblematicRecord() {
        try {
            local.copy(records = listOf(local.records.single().copy(id = 37, weight = Float.NaN))).validate()
            fail("Le poids non fini doit être refusé")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("série 37"))
        }
    }
}
