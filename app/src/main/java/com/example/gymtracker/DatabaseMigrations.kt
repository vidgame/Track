package com.example.gymtracker

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import android.content.Context
import androidx.room.Room

internal val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS account_state (`key` TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(`key`))")
    }
}

/** Index on records.exerciseId: per-exercise reads and deletions no longer scan the table. */
internal val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_records_exerciseId` ON `records` (`exerciseId`)")
    }
}

/** RIR (répétitions en réserve) facultatif sur chaque série. */
internal val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE records ADD COLUMN rir INTEGER")
    }
}

/** RPE (effort perçu) facultatif, alternative au RIR en mode pro. */
internal val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE records ADD COLUMN rpe REAL")
    }
}

@Volatile
private var workoutDatabase: AppDatabase? = null
private val workoutDatabaseLock = Any()

internal fun openWorkoutDatabase(context: Context): AppDatabase =
    workoutDatabase ?: synchronized(workoutDatabaseLock) {
        workoutDatabase ?: buildWorkoutDatabase(context).also { workoutDatabase = it }
    }

private fun buildWorkoutDatabase(context: Context): AppDatabase =
    Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "gym-db-pro").addMigrations(
        object : Migration(1, 2) { override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("ALTER TABLE records ADD COLUMN note TEXT") } },
        object : Migration(2, 3) { override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE exercises ADD COLUMN isBodyweight INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE exercises ADD COLUMN bodyweightKg REAL NOT NULL DEFAULT 0")
        } },
        object : Migration(3, 4) { override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE records ADD COLUMN bodyweightKg REAL NOT NULL DEFAULT 0")
            db.execSQL("UPDATE records SET bodyweightKg = COALESCE((SELECT bodyweightKg FROM exercises WHERE exercises.id = records.exerciseId), 0.0) WHERE bodyweightKg = 0 AND exerciseId IN (SELECT id FROM exercises WHERE isBodyweight = 1)")
        } }, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8
    ).build()
