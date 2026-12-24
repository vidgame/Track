package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesSyncTest {
    private fun record(id: Int, exerciseId: Int = 1, date: Long = 1_000L * id) =
        Record(id = id, exerciseId = exerciseId, date = date, weight = 50f, reps = 5)

    private val workouts = WorkoutSnapshot(
        exercises = listOf(Exercise(1, "Squat", "Jambes")),
        records = listOf(record(1), record(2), record(3)),
        currentBodyweightKg = 80f
    )

    private fun cloud(snapshot: WorkoutSnapshot, revision: String = "snapshot:b:2:l") =
        CloudBackup(snapshot, revision, activeBackupId = "b")

    @Test fun withoutFavoritesTheFingerprintIsUnchanged() {
        // Existing backups, caches and baselines stay valid after the update.
        assertEquals(workouts.fingerprint(), workouts.copy(favoriteRecordIds = emptySet()).fingerprint())
        assertTrue(workouts.fingerprint().startsWith("v3:"))
    }

    @Test fun favoritesChangeTheFingerprintSoTheyAreUploaded() {
        val withFavorites = workouts.copy(favoriteRecordIds = setOf(2))
        assertTrue(withFavorites.fingerprint().startsWith("v4:"))
        assertNotEquals(withFavorites.fingerprint(), workouts.copy(favoriteRecordIds = setOf(3)).fingerprint())
    }

    @Test fun olderReadersStillVerifyTheirHashes() {
        val withFavorites = workouts.copy(favoriteRecordIds = setOf(2))
        val fields = withFavorites.profileBackupFields()
        assertEquals(listOf(2), fields[FAVORITES_FIELD])
        // An older version ignores the favorites and checks fingerprint_v3.
        assertEquals(workouts.fingerprint(), fields["fingerprint_v3"])
        assertTrue(withFavorites.withoutFavorites().matchesStoredFingerprint(fields["fingerprint_v3"] as String))
        assertTrue(withFavorites.matchesStoredFingerprint(fields["fingerprint_v4"] as String))
    }

    @Test fun emptyFavoritesArePublishedWithoutV4Hash() {
        val fields = workouts.copy(favoriteRecordIds = emptySet()).profileBackupFields()
        assertEquals(emptyList<Int>(), fields[FAVORITES_FIELD])
        assertNull(fields["fingerprint_v4"])
    }

    @Test fun cloudFavoritesAreReadAndOrphansDropped() {
        val read = workouts.withCloudProfile(mapOf("currentBodyweightKg" to 80.0, FAVORITES_FIELD to listOf(2L, 99L)))
        assertEquals(setOf(2), read.favoriteRecordIds)
        assertNull(workouts.withCloudProfile(mapOf("currentBodyweightKg" to 80.0)).favoriteRecordIds)
    }

    @Test fun jsonRoundTripKeepsFavoritesForTheLocalCache() {
        val withFavorites = workouts.copy(favoriteRecordIds = setOf(1, 3))
        val restored = WorkoutSnapshot.fromJson(withFavorites.toJson())
        assertEquals(setOf(1, 3), restored.favoriteRecordIds)
        assertEquals(withFavorites.fingerprint(), restored.fingerprint())
        assertNull(WorkoutSnapshot.fromJson(workouts.toJson()).favoriteRecordIds)
    }

    @Test fun freshInstallGetsTheCloudFavorites() {
        val remote = workouts.copy(favoriteRecordIds = setOf(2, 3))
        assertEquals(setOf(2, 3), restoredFavoriteIds(emptyList(), remote, emptySet(), null))
    }

    @Test fun oldBackupKeepsLocalFavorites() {
        assertEquals(setOf(1), restoredFavoriteIds(workouts.records, workouts, setOf(1), "v3:x"))
    }

    @Test fun firstSyncAfterUpdateMergesNeverUploadedFavorites() {
        val remote = workouts.copy(favoriteRecordIds = setOf(2))
        assertEquals(setOf(1, 2), restoredFavoriteIds(workouts.records, remote, setOf(1), "v3:old"))
    }

    @Test fun afterFavoritesAreSyncedTheCloudWins() {
        // Favorite 1 was removed on another device.
        val remote = workouts.copy(favoriteRecordIds = setOf(2))
        assertEquals(setOf(2), restoredFavoriteIds(workouts.records, remote, setOf(1, 2), "v4:synced"))
    }

    @Test fun localFavoritesOnAnOldBackupAreUploaded() {
        val local = workouts.copy(favoriteRecordIds = setOf(1))
        assertEquals(SyncDecision.UPLOAD, decideSync(local, cloud(workouts), "other", "v3:previous"))
    }

    @Test fun toggledFavoriteIsUploaded() {
        val synced = workouts.copy(favoriteRecordIds = setOf(1))
        val remote = cloud(synced)
        val local = synced.copy(favoriteRecordIds = setOf(1, 2))
        assertEquals(SyncDecision.UPLOAD, decideSync(local, remote, remote.revision, synced.fingerprint()))
    }

    @Test fun favoriteRemovedElsewhereIsDownloaded() {
        val synced = workouts.copy(favoriteRecordIds = setOf(1, 2))
        val remote = cloud(synced.copy(favoriteRecordIds = setOf(2)), revision = "snapshot:b:3:l")
        assertEquals(SyncDecision.DOWNLOAD, decideSync(synced, remote, "snapshot:b:2:l", synced.fingerprint()))
    }

    @Test fun localFavoritesBeforeTheFirstFavoriteSyncAreNotAConflict() {
        // Another device published new sets; this phone only has favorites never uploaded.
        val remote = cloud(workouts.copy(records = workouts.records + record(4), favoriteRecordIds = emptySet()), "snapshot:b:3:l")
        val local = workouts.copy(favoriteRecordIds = setOf(1))
        assertEquals(SyncDecision.DOWNLOAD, decideSync(local, remote, "snapshot:b:2:l", workouts.fingerprint()))
    }

    @Test fun deviceUpdatedFromAnOldVersionAdoptsCloudFavoritesBeforeUploading() {
        val remote = workouts.copy(favoriteRecordIds = setOf(1, 2))
        val local = workouts.copy(favoriteRecordIds = setOf(3))
        assertEquals(setOf(1, 2), cloudFavoritesToAdopt(local, remote, "v3:old"))
        // Once favorites are synchronized, a removal on this device must not be undone.
        assertEquals(emptySet<Int>(), cloudFavoritesToAdopt(local, remote, "v4:synced"))
        // A set that differs between the two sides never inherits a favorite.
        val changed = local.copy(records = listOf(record(1, exerciseId = 9), record(2), record(3)))
        assertEquals(setOf(2), cloudFavoritesToAdopt(changed, remote, null))
    }

    @Test fun aRemovedFavoriteStaysRemovedWithRirOrRpe() {
        // Une série avec un RPE donne une empreinte v5 : elle couvre aussi les favoris.
        val pro = workouts.copy(records = listOf(record(1).copy(rpe = 8f), record(2), record(3)), favoriteRecordIds = setOf(1, 2))
        val previous = pro.fingerprint()
        assertTrue(previous.startsWith("v5:"))
        assertEquals(emptySet<Int>(), cloudFavoritesToAdopt(pro.copy(favoriteRecordIds = setOf(2)), pro, previous))
        // Retiré sur un autre appareil : il ne revient pas depuis ce téléphone.
        assertEquals(setOf(2), restoredFavoriteIds(pro.records, pro.copy(favoriteRecordIds = setOf(2)), setOf(1, 2), previous))
    }

    @Test(expected = IllegalArgumentException::class)
    fun favoriteWithoutSetIsRejected() {
        workouts.copy(favoriteRecordIds = setOf(42)).validate()
    }
}
