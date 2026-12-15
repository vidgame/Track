package com.example.gymtracker

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalFileCleanupTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun onlyUnreferencedPicturesAndOldCacheFilesAreRemoved() {
        val files = folder.newFolder("files")
        val cache = folder.newFolder("cache")
        val now = 10L * CACHE_EXPORT_MAX_AGE_MS
        listOf("profile_picture_1.jpg", "profile_picture_2.jpg", "profile_picture_3.jpg", "other.jpg")
            .forEach { File(files, it).apply { writeText("x"); setLastModified(now - 2 * CACHE_EXPORT_MAX_AGE_MS) } }
        File(files, "profile_picture_9.jpg").apply { writeText("x"); setLastModified(now - 1_000) }
        val exports = File(cache, "analysis-exports").apply { mkdirs() }
        val updates = File(cache, "updates").apply { mkdirs() }
        File(exports, "old.txt").apply { writeText("x"); setLastModified(now - 2 * CACHE_EXPORT_MAX_AGE_MS) }
        File(exports, "new.txt").apply { writeText("x"); setLastModified(now - 1_000) }
        File(exports, "old-dir").apply { mkdirs(); File(this, "Track.txt").writeText("x"); setLastModified(now - 2 * CACHE_EXPORT_MAX_AGE_MS) }
        File(exports, "new-dir").apply { mkdirs(); File(this, "Track.txt").writeText("x"); setLastModified(now - 1_000) }
        File(updates, "track.apk").apply { writeText("x"); setLastModified(now - 2 * CACHE_EXPORT_MAX_AGE_MS) }

        cleanupLocalCaches(files, cache, setOf("profile_picture_1.jpg", "profile_picture_3.jpg"), now)

        assertEquals(listOf("other.jpg", "profile_picture_1.jpg", "profile_picture_3.jpg", "profile_picture_9.jpg"), files.list()!!.sorted())
        assertEquals(listOf("new-dir", "new.txt"), exports.list()!!.sorted())
        assertEquals(emptyList<String>(), updates.list()!!.toList())
    }

    @Test fun pictureNamesAreFoundInArchivedPreferences() {
        val json = """{"local_pfp_path":"\/data\/user\/0\/app\/files\/profile_picture_123-45.jpg","x":1}"""
        assertEquals(listOf("profile_picture_123-45.jpg"), PROFILE_PICTURE_NAME.findAll(json).map { it.value }.toList())
    }
}
