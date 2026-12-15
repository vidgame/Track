package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SetEffortSyncTest {
    private fun record(id: Int, rir: Int? = null, rpe: Float? = null) =
        Record(id = id, exerciseId = 1, date = 1_000L * id, weight = 50f, reps = 5, rir = rir, rpe = rpe)

    private val workouts = WorkoutSnapshot(
        exercises = listOf(Exercise(1, "Squat", "Jambes")),
        records = listOf(record(1), record(2)),
        currentBodyweightKg = 80f,
        favoriteRecordIds = setOf(1)
    )
    private val withRir = workouts.copy(records = listOf(record(1, rir = 2), record(2)))
    private val withRpe = workouts.copy(records = listOf(record(1), record(2, rpe = 8.5f)))

    @Test fun withoutRirTheFingerprintIsUnchanged() {
        // Existing backups, caches and baselines stay valid after the update.
        assertTrue(workouts.fingerprint().startsWith("v4:"))
        assertEquals(workouts.fingerprint(), withRir.withoutEffort().fingerprint())
    }

    @Test fun rirChangesTheFingerprintSoItIsUploaded() {
        assertTrue(withRir.fingerprint().startsWith("v5:"))
        val otherRir = workouts.copy(records = listOf(record(1, rir = 3), record(2)))
        assertNotEquals(withRir.fingerprint(), otherRir.fingerprint())
    }

    @Test fun olderReadersStillVerifyTheirHashes() {
        val fields = withRir.profileBackupFields()
        // An older version ignores the RIR and checks fingerprint_v4 / v3.
        assertTrue(withRir.withoutEffort().matchesStoredFingerprint(fields["fingerprint_v4"] as String))
        assertTrue(withRir.withoutEffort().withoutFavorites().matchesStoredFingerprint(fields["fingerprint_v3"] as String))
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

    @Test(expected = IllegalArgumentException::class)
    fun rirAboveTheMaximumIsRejected() {
        workouts.copy(records = listOf(record(1, rir = MAX_RIR + 1))).validate()
    }

    @Test fun inPlacePublishByAnOlderVersionStillRestores() {
        // The older version adds set 3 and rewrites only that row: set 1 keeps its RIR in the
        // cloud, while the metadata it replaces has no fingerprint_v5.
        val olderLocal = withRir.withoutEffort().copy(records = withRir.withoutEffort().records + record(3))
        val olderFields = olderLocal.profileBackupFields()
        assertNull(olderFields["fingerprint_v5"])
        val cloudRows = withRir.copy(records = withRir.records + record(3))
        assertTrue(cloudRows.hasEffort)
        assertTrue(cloudRows.matchesStoredFingerprint(olderFields["fingerprint_v4"] as String))
    }

    @Test fun rpeIsCoveredByV5AndHiddenFromOlderReaders() {
        assertTrue(withRpe.fingerprint().startsWith("v5:"))
        assertEquals(workouts.fingerprint(), withRpe.withoutEffort().fingerprint())
        assertNotEquals(withRpe.fingerprint(), workouts.copy(records = listOf(record(1), record(2, rpe = 9f))).fingerprint())
        // Même valeur notée en RIR ou en RPE : empreintes différentes.
        assertNotEquals(workouts.copy(records = listOf(record(1), record(2, rir = 2))).fingerprint(),
            workouts.copy(records = listOf(record(1), record(2, rpe = 8f))).fingerprint())
        val fields = withRpe.profileBackupFields()
        assertTrue(withRpe.withoutEffort().matchesStoredFingerprint(fields["fingerprint_v4"] as String))
        assertTrue(withRpe.matchesStoredFingerprint(fields["fingerprint_v5"] as String))
    }

    @Test fun rpeSurvivesJsonAndCloudRows() {
        val restored = WorkoutSnapshot.fromJson(withRpe.toJson())
        assertEquals(8.5f, restored.records.first { it.id == 2 }.rpe)
        assertEquals(withRpe.fingerprint(), restored.fingerprint())
        // Firestore renvoie les nombres décimaux en Double.
        val rows = withRpe.records.map { r -> r.cloudFields().mapValues { (_, v) -> if (v is Float) v.toDouble() else v } }
        val fromCloud = WorkoutSnapshot.fromFields(emptyList(), rows, emptyList())
        assertEquals(withRpe.records, fromCloud.records)
        assertEquals(listOf("2"), cloudRowChanges(workouts, withRpe).map { it.id })
    }

    @Test fun olderRowsWithoutEffortFieldsStillLoad() {
        val legacy = mapOf<String, Any?>("id" to 1, "exerciseId" to 1, "date" to 1000L, "weight" to 50.0, "reps" to 5, "bodyweightKg" to 0.0, "note" to null)
        val restored = WorkoutSnapshot.fromFields(emptyList(), listOf(legacy), emptyList()).records.single()
        assertNull(restored.rir)
        assertNull(restored.rpe)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rirAndRpeTogetherAreRejected() {
        workouts.copy(records = listOf(record(1, rir = 2, rpe = 8f))).validate()
    }

    @Test(expected = IllegalArgumentException::class)
    fun rpeOffTheHalfStepIsRejected() {
        workouts.copy(records = listOf(record(1, rpe = 8.3f))).validate()
    }

    @Test fun proModeInputParsing() {
        assertEquals(SetEffort(), parseSetEffort(EffortScale.RIR, " "))
        assertEquals(SetEffort(rir = 3), parseSetEffort(EffortScale.RIR, "3"))
        assertNull(parseSetEffort(EffortScale.RIR, "11"))
        assertEquals(SetEffort(rpe = 8.5f), parseSetEffort(EffortScale.RPE, "8,5"))
        assertEquals(SetEffort(rpe = 9.5f), parseSetEffort(EffortScale.RPE, "9.5"))
        assertEquals(SetEffort(rpe = 9.5f), parseSetEffort(EffortScale.RPE, "9,5"))
        assertEquals(SetEffort(rpe = 10f), parseSetEffort(EffortScale.RPE, "10"))
        assertNull(parseSetEffort(EffortScale.RPE, "10.5"))
        assertNull(parseSetEffort(EffortScale.RPE, "7.2"))
        assertNull(parseSetEffort(EffortScale.RPE, "0"))
    }

    @Test fun minimumAppVersionOnlyOnceEffortIsPublished() {
        // Sans RIR / RPE, rien n'est exigé : les anciennes versions du compte peuvent encore synchroniser.
        assertTrue(minAppVersionUpdate(workouts, null).isEmpty())
        assertEquals(mapOf(MIN_APP_VERSION_FIELD to 10_300L), minAppVersionUpdate(withRir, null))
        assertEquals(mapOf(MIN_APP_VERSION_FIELD to 10_300L), minAppVersionUpdate(withRpe, 0L))
        // Déjà suffisante, ou relevée par une version plus récente : jamais réécrite, jamais abaissée.
        assertTrue(minAppVersionUpdate(withRir, 10_300L).isEmpty())
        assertTrue(minAppVersionUpdate(withRir, 10_500L).isEmpty())
        assertTrue(minAppVersionUpdate(workouts, 10_500L).isEmpty())
    }

    @Test fun olderAppsAreAskedToUpdate() {
        checkAppVersion(null, 10_300)
        checkAppVersion(10_300L, 10_300)
        assertThrows(AppUpdateRequiredException::class.java) { checkAppVersion(10_400L, 10_300) }
        // Cette version synchronise les comptes en mode pro.
        assertTrue(BuildConfig.VERSION_CODE >= PRO_MODE_MIN_APP_VERSION)
        checkAppVersion(PRO_MODE_MIN_APP_VERSION.toLong())
    }
}
