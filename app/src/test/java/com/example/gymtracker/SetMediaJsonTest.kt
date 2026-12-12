package com.example.gymtracker

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SetMediaJsonTest {
    private val exercise = Exercise(3, "Squat", "Jambes")
    private val record = Record(7, 3, 1_700_000_000_000L, 100f, 5, note = "propre")
    private val id = "0b8f2c7e-5d7e-4c1e-9d2b-3f1a2b3c4d5e"

    @Test fun jsonRoundTripKeepsEveryField() {
        val media = SetMedia(id, "video/mp4", exercise, record, addedAt = 42L, favoriteAtBackup = true, sha256 = "a".repeat(64))
        val restored = SetMedia.fromJson(media.json())
        assertEquals(media, restored)
        assertTrue(restored.isVideo)
        assertEquals(driveMediaFingerprint(media), driveMediaFingerprint(restored))
    }

    @Test fun missingOptionalFieldsUseSafeDefaults() {
        val json = SetMedia(id, "image/jpeg", exercise, record, addedAt = 1L).json()
        json.remove("favorite")
        val restored = SetMedia.fromJson(json)
        assertFalse(restored.favoriteAtBackup)
        assertNull(restored.sha256)
        assertFalse(restored.isVideo)
    }

    @Test fun invalidIdentifiersTypesAndChecksumsAreRejected() {
        val valid = SetMedia(id, "image/png", exercise, record).json()
        // Type d'erreur précis : une validation refusée (IllegalArgumentException) ne doit pas être
        // confondue avec un champ absent (JSONException), ni l'inverse.
        fun <T : Throwable> rejects(expected: Class<T>, change: JSONObject.() -> Unit) {
            val json = JSONObject(valid.toString()).apply(change)
            assertThrows(expected) { SetMedia.fromJson(json) }
        }
        val invalid = IllegalArgumentException::class.java
        rejects(invalid) { put("id", "../../etc/passwd") }
        rejects(invalid) { put("id", id.uppercase()) }
        rejects(invalid) { put("mime", "application/x-sh") }
        rejects(invalid) { put("mime", "text/html") }
        rejects(invalid) { put("sha256", "A".repeat(64)) }
        rejects(invalid) { put("sha256", "abc") }
        rejects(JSONException::class.java) { remove("set") }
        rejects(JSONException::class.java) { remove("addedAt") }
    }

    @Test fun mediaCannotPointToAnotherExercise() {
        val other = WorkoutSnapshot(listOf(exercise), listOf(record.copy(exerciseId = 4))).toJson()
        val json = SetMedia(id, "image/png", exercise, record).json().put("set", other)
        assertThrows(IllegalArgumentException::class.java) { SetMedia.fromJson(json) }
    }

    @Test fun fingerprintChangesWithTheFavoriteStateAndChecksum() {
        val base = SetMedia(id, "image/png", exercise, record, addedAt = 1L)
        val fingerprints = setOf(
            driveMediaFingerprint(base),
            driveMediaFingerprint(base.copy(favoriteAtBackup = true)),
            driveMediaFingerprint(base.copy(sha256 = "0".repeat(64))),
            driveMediaFingerprint(base.copy(record = record.copy(weight = 101f))),
        )
        assertEquals(4, fingerprints.size)
        fingerprints.forEach { assertTrue(it.matches(Regex("[0-9a-f]{64}"))) }
    }

    @Test fun sha256OfAKnownFile() {
        val file = File.createTempFile("media", ".bin").apply { deleteOnExit(); writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", mediaSha256(file))
        assertEquals(mediaSha256(file), cachedMediaSha256(file, "k", null))
    }
}
