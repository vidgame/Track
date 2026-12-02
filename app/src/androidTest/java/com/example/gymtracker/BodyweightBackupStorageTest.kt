package com.example.gymtracker

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class BodyweightBackupStorageTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun jsonSnapshotPreservesCurrentWeightAndAcceptsOldFiles() {
        val original = WorkoutSnapshot(currentBodyweightKg = 72.35f)
        val restored = WorkoutSnapshot.fromJson(original.toJson())
        assertEquals(original, restored)
        assertEquals(original.fingerprint(), restored.fingerprint())
        assertNull(WorkoutSnapshot.fromJson("""{"exercises":[],"records":[],"goals":[]}""").currentBodyweightKg)
    }

    @Test fun restoredWeightIsPersistedAndAnOlderBackupKeepsTheCurrentValue() {
        val name = "bodyweight-restore-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            prefs.edit().putFloat("bodyweight_kg", 80.5f).putString("local_pseudo", "Test").commit()
            val oldBackup = WorkoutSnapshot.fromJson("""{"exercises":[],"records":[],"goals":[]}""")
            applyAccountPreferences(prefs, JSONObject(captureAccountPreferences(prefs)).withRestoredBodyweight(oldBackup).toString())
            assertEquals(80.5f, prefs.getFloat("bodyweight_kg", -1f), 0f)
            val cloud = WorkoutSnapshot().withCloudProfile(WorkoutSnapshot(currentBodyweightKg = 72.35f).profileBackupFields())
            applyAccountPreferences(prefs, JSONObject(captureAccountPreferences(prefs)).withRestoredBodyweight(cloud).toString())
            assertEquals(72.35f, context.getSharedPreferences(name, Context.MODE_PRIVATE).getFloat("bodyweight_kg", -1f), 0f)
            assertEquals("Test", prefs.getString("local_pseudo", null))
            applyAccountPreferences(prefs, JSONObject(captureAccountPreferences(prefs)).withRestoredBodyweight(WorkoutSnapshot(currentBodyweightKg = 0f)).toString())
            assertEquals(0f, prefs.getFloat("bodyweight_kg", -1f), 0f)
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun invalidSavedWeightDoesNotMutateExistingPreferences() {
        val prefs = context.getSharedPreferences("bodyweight-invalid-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        try {
            prefs.edit().putFloat("bodyweight_kg", 80f).commit()
            assertThrows(IllegalArgumentException::class.java) {
                val candidate = JSONObject(captureAccountPreferences(prefs)).withRestoredBodyweight(WorkoutSnapshot(currentBodyweightKg = Float.NaN))
                applyAccountPreferences(prefs, candidate.toString())
            }
            assertEquals(80f, prefs.getFloat("bodyweight_kg", -1f), 0f)
        } finally { prefs.edit().clear().commit() }
    }

}
