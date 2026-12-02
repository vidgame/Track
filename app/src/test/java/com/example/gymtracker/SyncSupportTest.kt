package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncSupportTest {
    @get:Rule val folder = TemporaryFolder()

    private fun record(id: Int, exerciseId: Int = 1, date: Long = 1_000L * id) =
        Record(id = id, exerciseId = exerciseId, date = date, weight = 50f, reps = 5)

    @Test fun automaticDownloadKeepsFavoritesOfUnchangedSets() {
        val local = listOf(record(1), record(2), record(3))
        val remote = listOf(record(1), record(2), record(3), record(4))
        assertEquals(setOf(1, 3), preservedFavoriteIds(local, remote, setOf(1, 3)))
    }

    @Test fun favoriteIsNotTransferredToAnotherSetWithTheSameId() {
        val local = listOf(record(1), record(2))
        // Another device reused ID 2 for a different set; set 1 was deleted remotely.
        val remote = listOf(record(2, exerciseId = 7))
        assertEquals(emptySet<Int>(), preservedFavoriteIds(local, remote, setOf(1, 2)))
    }

    private val backup = CloudBackup(
        snapshot = WorkoutSnapshot(
            exercises = listOf(Exercise(1, "Squat", "Jambes")),
            records = listOf(record(1).copy(weight = 0.1f, note = "lourd")),
            goals = listOf(Goal("g", "100 kg", 100f, linkedExerciseId = 1)),
            currentBodyweightKg = 81.3f
        ),
        revision = "snapshot:b1:42:legacy", legacyFingerprint = "legacy", legacyFingerprintV2 = "v2", activeBackupId = "b1"
    )

    @Test fun cacheIsReusedOnlyWhileTheCloudRootIsUnchanged() {
        val cache = CloudReadCache(folder.root)
        val root = CloudRootRevision("b1", 42L)
        cache.write("uid", root, backup)
        val cached = cache.read("uid", root)
        assertNotNull(cached)
        assertEquals(backup.snapshot.fingerprint(), cached!!.snapshot.fingerprint())
        assertEquals(backup.copy(snapshot = cached.snapshot), cached)
        assertNull("autre appareil", cache.read("uid", CloudRootRevision("b1", 43L)))
        assertNull("autre sauvegarde", cache.read("uid", CloudRootRevision("b2", 42L)))
        assertNull("autre compte", cache.read("other", root))
        cache.clear("uid")
        assertNull(cache.read("uid", root))
    }

    @Test fun corruptedCacheIsIgnored() {
        val cache = CloudReadCache(folder.root)
        cache.write("uid", CloudRootRevision("b1", 42L), backup)
        val file = folder.root.listFiles()!!.single()
        file.writeText(file.readText().replace("lourd", "léger"))
        assertNull(cache.read("uid", CloudRootRevision("b1", 42L)))
        file.writeText("{")
        assertNull(cache.read("uid", CloudRootRevision("b1", 42L)))
    }

    @Test fun mandatoryUpdateNeedsAnHttpsDownload() {
        assertTrue(isUsableUpdateUrl("https://github.com/o/r/releases/download/v1/Track.apk"))
        assertEquals(false, isUsableUpdateUrl(""))
        assertEquals(false, isUsableUpdateUrl("http://github.com/track.apk"))
        assertEquals(false, isUsableUpdateUrl("pas une url"))
    }
}
