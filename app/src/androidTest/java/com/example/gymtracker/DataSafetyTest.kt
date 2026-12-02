package com.example.gymtracker

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import android.util.Base64

@RunWith(AndroidJUnit4::class)
class DataSafetyTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val exercise = Exercise(1, "Tractions", "Dos", true, 80f)
    private val record = Record(1, 1, 1000L, 2.5f, 5, 80f, "À conserver")

    @Test fun legacyZeroRepAndOrphanRecordsSurviveRestoreAndNewExerciseCreation() = runBlocking {
        val legacy = WorkoutSnapshot(listOf(exercise), listOf(record.copy(reps = 0), record.copy(id = 2, exerciseId = 99)))
        legacy.validate()
        val decoded = WorkoutSnapshot.fromJson(legacy.toJson())
        decoded.validate()
        assertEquals(legacy, decoded)
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.workoutDao()
            dao.restoreWorkoutData(decoded.exercises, decoded.records, "{}")
            val newId = dao.insertExercise(Exercise(name = "Nouvel exercice", category = "Pecs"))
            assertTrue(newId > 0L)
            assertEquals(legacy.records, dao.recordSnapshot())
            val outgoing = WorkoutSnapshot(dao.exerciseSnapshot(), dao.recordSnapshot())
            outgoing.validate()
            val transferred = WorkoutSnapshot.fromFields(outgoing.exercises.map { it.cloudFields() }, outgoing.records.map { it.cloudFields() }, emptyList())
            transferred.validate()
            assertEquals(outgoing.fingerprint(), transferred.fingerprint())
        } finally { db.close() }
    }

    @Test fun apkPayloadPreservesBinaryContentAndEscapesJson() {
        val bytes = ByteArray(16_387) { (it % 256).toByte() }
        val output = ByteArrayOutputStream()
        writeApkUploadPayload(ByteArrayInputStream(bytes), output, "APK \"v5\"\nété", "feature/test")
        val json = JSONObject(output.toString("UTF-8"))
        assertEquals("APK \"v5\"\nété", json.getString("message"))
        assertEquals("feature/test", json.getString("branch"))
        assertArrayEquals(bytes, Base64.decode(json.getString("content"), Base64.DEFAULT))
    }

    @Test fun switchingAccountsPreservesEachDatasetAndPreferences() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.workoutDao()
            dao.putAccountState(AccountState("owner", "user-A"))
            dao.insertExercise(exercise)
            dao.insertRecord(record)
            assertEquals("{}", dao.switchAccount("user-B", "{\"local_pseudo\":\"Alice\"}"))
            assertTrue(dao.exerciseSnapshot().isEmpty())
            dao.insertExercise(exercise.copy(id = 2, name = "Squat"))
            assertEquals("{\"local_pseudo\":\"Alice\"}", dao.switchAccount("user-A", "{\"local_pseudo\":\"Bob\"}"))
            assertEquals(listOf(exercise), dao.exerciseSnapshot())
            assertEquals(listOf(record), dao.recordSnapshot())
            assertEquals("{\"local_pseudo\":\"Bob\"}", dao.switchAccount("user-B", "{}"))
            assertEquals(listOf("Squat"), dao.exerciseSnapshot().map { it.name })
            assertTrue(dao.recordSnapshot().isEmpty())
        } finally { db.close() }
    }

    @Test fun failedReplacementRollsBackAllDeletes() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.workoutDao()
            dao.insertExercise(exercise)
            dao.insertRecord(record)
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_test_record BEFORE INSERT ON records BEGIN SELECT RAISE(ABORT, 'test failure'); END")
            try {
                dao.replaceWorkoutData(listOf(exercise.copy(name = "Remplacé")), listOf(record.copy(weight = 10f)))
                fail("La transaction doit échouer")
            } catch (_: android.database.sqlite.SQLiteException) { }
            assertEquals(listOf(exercise), dao.exerciseSnapshot())
            assertEquals(listOf(record), dao.recordSnapshot())
        } finally { db.close() }
    }

    @Test fun restoreKeepsRecoverableLocalBackupAndPendingPreferences() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.workoutDao()
            dao.insertExercise(exercise)
            dao.insertRecord(record)
            dao.putAccountState(AccountState("current_preferences", "{\"bodyweight_kg\":80}"))
            dao.restoreWorkoutData(emptyList(), emptyList(), "{\"goals_data\":\"[]\"}")
            assertTrue(dao.recordSnapshot().isEmpty())
            assertEquals("{\"goals_data\":\"[]\"}", dao.accountValue("pending_preferences"))
            db.openHelper.readableDatabase.query("SELECT value FROM account_state WHERE `key` LIKE 'before_restore:%' AND `key` NOT LIKE '%:preferences'").use {
                assertTrue(it.moveToFirst())
                val backup = WorkoutSnapshot.fromJson(it.getString(0))
                assertEquals(listOf(record), backup.records)
                assertEquals(listOf(exercise), backup.exercises)
            }
        } finally { db.close() }
    }

    @Test fun migrationFromVersion4PreservesExistingWorkouts() = runBlocking {
        val name = "regression-migration-${UUID.randomUUID()}"
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            old.execSQL("CREATE TABLE exercises (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, category TEXT NOT NULL, isBodyweight INTEGER NOT NULL, bodyweightKg REAL NOT NULL)")
            old.execSQL("CREATE TABLE records (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, exerciseId INTEGER NOT NULL, date INTEGER NOT NULL, weight REAL NOT NULL, reps INTEGER NOT NULL, bodyweightKg REAL NOT NULL, note TEXT)")
            old.execSQL("INSERT INTO exercises VALUES (1, 'Tractions', 'Dos', 1, 80)")
            old.execSQL("INSERT INTO records VALUES (1, 1, 1000, 2.5, 5, 80, 'À conserver')")
            old.version = 4
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(MIGRATION_4_5).build()
        try {
            assertEquals(listOf(exercise), db.workoutDao().exerciseSnapshot())
            assertEquals(listOf(record), db.workoutDao().recordSnapshot())
            db.workoutDao().putAccountState(AccountState("owner", "existing-user"))
            assertEquals("existing-user", db.workoutDao().accountValue("owner"))
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun accountPreferencesRoundTripIncludesFavoritesWithoutTouchingSession() {
        val name = "regression-prefs-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, 0)
        try {
            prefs.edit().putBoolean("is_logged_in", true).putString("user_uid", "A")
                .putFloat("bodyweight_kg", 80.5f).putBoolean("fav_42", true).putString("local_pseudo", "Alice").commit()
            val backup = captureAccountPreferences(prefs)
            applyAccountPreferences(prefs, "{}")
            assertFalse(prefs.contains("fav_42"))
            assertEquals("A", prefs.getString("user_uid", null))
            applyAccountPreferences(prefs, backup)
            assertTrue(prefs.getBoolean("fav_42", false))
            assertEquals(80.5f, prefs.getFloat("bodyweight_kg", 0f), 0f)
            assertTrue(prefs.getBoolean("is_logged_in", false))
        } finally { prefs.edit().clear().commit() }
    }
}
