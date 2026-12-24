package com.example.gymtracker

import androidx.room.*
import kotlinx.coroutines.flow.Flow

// --- FORMULE DE PROGRESSION (Epley) ---
fun calculate1RM(weight: Float, reps: Int): Float = calculate1RM(weight, reps.toFloat())

/** Répétitions décimales : un RPE 8,5 laisse 1,5 répétition en réserve ([countedReps]). */
fun calculate1RM(weight: Float, reps: Float): Float {
    if (reps <= 0f || !weight.isFinite() || weight < 0f) return 0f
    if (reps == 1f) return weight
    return weight * (1 + reps / 30f)
}

// --- FORMULE PDC (poids du corps + leste) ---
fun calculateBodyweight1RM(bodyweightKg: Float, addedWeightKg: Float, reps: Int): Float =
    calculateBodyweight1RM(bodyweightKg, addedWeightKg, reps.toFloat())

fun calculateBodyweight1RM(bodyweightKg: Float, addedWeightKg: Float, reps: Float): Float {
    val total = (bodyweightKg + addedWeightKg).coerceAtLeast(0f)
    return calculate1RM(total, reps)
}

/**
 * « Performance » d'une série (records, médailles, objectifs) : Epley sans limite de répétitions.
 * En mode pro, la réserve compte comme dans le 1RM estimé ([countedReps]) : 70 kg × 6 à RPE 8 vaut
 * 70 kg × 8 à RPE 10. Une même série affiche ainsi le même chiffre partout dans l'app.
 */
fun calculatePerformance(exercise: Exercise, record: Record): Float {
    return if (exercise.isBodyweight) {
        val bw = if (record.bodyweightKg > 0f) record.bodyweightKg else 0f
        calculateBodyweight1RM(bw, record.weight, record.countedReps)
    } else {
        calculate1RM(record.weight, record.countedReps)
    }
}

/** Charge au format de la langue de l'interface : « 100 », « 12,5 » (« 12.5 » en anglais), deux décimales au plus. */
fun formatKgNumber(kg: Float): String =
    java.text.NumberFormat.getNumberInstance(uiLocale()).apply { maximumFractionDigits = 2 }.format(kg)

/** Performance (1RM) arrondie au dixième, comme sur le graphique : « 116,7 ». */
fun formatPerformance(kg: Float): String =
    java.text.NumberFormat.getNumberInstance(uiLocale()).apply { maximumFractionDigits = 1 }.format(kg)

fun formatWeightDisplay(exercise: Exercise, record: Record): String {
    if (!exercise.isBodyweight) return "${formatKgNumber(record.weight)} kg"
    val bw = if (record.bodyweightKg > 0f) record.bodyweightKg else 0f
    val leste = record.weight
    return when {
        bw > 0f && leste > 0f -> tr("PDC %s kg + %s kg", formatKgNumber(bw), formatKgNumber(leste))
        bw > 0f && leste < 0f -> tr("PDC %s kg − %s kg", formatKgNumber(bw), formatKgNumber(-leste))
        bw > 0f -> tr("PDC %s kg", formatKgNumber(bw))
        leste > 0f -> tr("PDC + %s kg", formatKgNumber(leste))
        leste < 0f -> tr("PDC − %s kg", formatKgNumber(-leste))
        else -> tr("PDC")
    }
}

@Entity(tableName = "exercises")
data class Exercise(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val category: String,
    val isBodyweight: Boolean = false,
    val bodyweightKg: Float = 0f
)

@Entity(tableName = "records", indices = [Index("exerciseId")])
data class Record(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val exerciseId: Int,
    val date: Long = System.currentTimeMillis(),
    val weight: Float,
    val reps: Int,
    val bodyweightKg: Float = 0f,
    val note: String? = null,
    /** Répétitions en réserve (RIR), facultatives (mode pro). Jamais avec [rpe]. */
    val rir: Int? = null,
    /** Effort perçu (RPE, 1 à 10 par pas de 0,5), facultatif (mode pro). Jamais avec [rir]. */
    val rpe: Float? = null
) {
    val oneRepMax: Float get() = calculate1RM(weight, reps)

    /** Répétitions encore possibles d'après le RIR ou le RPE (10 − RPE) ; null sans saisie. */
    val repsInReserve: Float? get() = rir?.toFloat() ?: rpe?.let { MAX_RPE - it }
}


@Dao
interface WorkoutDao {
    @Transaction
    suspend fun analysisSnapshot(): Pair<List<Exercise>, List<Record>> =
        exerciseSnapshot() to recordSnapshot()

    @Query("SELECT * FROM exercises ORDER BY id")
    suspend fun exerciseSnapshot(): List<Exercise>

    @Query("SELECT * FROM records ORDER BY id")
    suspend fun recordSnapshot(): List<Record>

    @Query("SELECT * FROM records WHERE id = :id LIMIT 1")
    suspend fun getRecordById(id: Int): Record?

    @Query("SELECT value FROM account_state WHERE `key` = :key")
    suspend fun accountValue(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAccountState(state: AccountState)

    @Query("DELETE FROM account_state WHERE `key` = :key")
    suspend fun removeAccountState(key: String)

    @Transaction
    suspend fun replaceWorkoutData(exercises: List<Exercise>, records: List<Record>) {
        clearRecords()
        clearExercises()
        insertExercises(exercises)
        insertRecords(records)
    }

    @Query("DELETE FROM records WHERE exerciseId = :exerciseId")
    suspend fun deleteRecordsForExercise(exerciseId: Int)

    @Transaction
    suspend fun deleteExerciseWithRecords(exercise: Exercise) {
        deleteRecordsForExercise(exercise.id)
        deleteExercise(exercise)
    }

    @Transaction
    suspend fun switchAccount(target: String, preferences: String): String? {
        val owner = accountValue("owner") ?: error(tr("Compte local non initialisé"))
        if (owner == target) return null
        val current = WorkoutSnapshot(exerciseSnapshot(), recordSnapshot()).toJson()
        putAccountState(AccountState("workouts:$owner", current))
        putAccountState(AccountState("preferences:$owner", preferences))
        val targetData = accountValue("workouts:$target")
        // Preserve guest workouts on the first sign-in, while retaining the guest archive.
        val adoptGuest = owner == GUEST_ACCOUNT && target != GUEST_ACCOUNT && targetData == null
        val incoming = targetData?.let(WorkoutSnapshot::fromJson)
            ?: if (adoptGuest) WorkoutSnapshot.fromJson(current) else WorkoutSnapshot()
        val incomingPrefs = accountValue("preferences:$target") ?: if (adoptGuest) preferences else "{}"
        replaceWorkoutData(incoming.exercises, incoming.records)
        putAccountState(AccountState("owner", target))
        putAccountState(AccountState("pending_preferences", incomingPrefs))
        return incomingPrefs
    }

    @Transaction
    suspend fun restoreWorkoutData(exercises: List<Exercise>, records: List<Record>, preferences: String, automatic: Boolean = true) {
        // Keep a recoverable copy of the phone before anything is replaced (RestoreCopies.kt).
        val current = WorkoutSnapshot(exerciseSnapshot(), recordSnapshot())
        val currentPreferences = accountValue("current_preferences") ?: "{}"
        val goals = runCatchingCancellable { parseGoals(org.json.JSONObject(currentPreferences).optString("goals_data", "[]")) }.getOrDefault(emptyList())
        saveRestoreCopy(current.toJson(), currentPreferences, restoreCopyInfo(
            accountValue("owner") ?: GUEST_ACCOUNT,
            if (automatic) RestoreCopyOrigin.AUTOMATIC else RestoreCopyOrigin.PHONE,
            current.copy(goals = goals).summary()
        ))
        replaceWorkoutData(exercises, records)
        putAccountState(AccountState("pending_preferences", preferences))
    }

    /** Adds one copy and removes the oldest ones, together. [renewed]: copies of the same content, replaced by this one. */
    @Transaction
    suspend fun saveRestoreCopy(workouts: String, preferences: String, info: String, renewed: List<Long> = emptyList()) {
        val existing = restoreBackupKeys().toSet()
        var at = System.currentTimeMillis()
        while ("before_restore:$at" in existing) at++
        putAccountState(AccountState("before_restore:$at", workouts))
        putAccountState(AccountState("before_restore:$at:preferences", preferences))
        putAccountState(AccountState("before_restore:$at:info", info))
        renewed.forEach { old -> listOf("", ":preferences", ":info").forEach { removeAccountState("before_restore:$old$it") } }
        // Only the small info rows are read back: the copies themselves can be large.
        val values = restoreBackupKeys().associateWith { key -> if (key.endsWith(":info")) accountValue(key) else null }
        staleRestoreCopies(values).forEach { removeAccountState(it) }
    }

    /** Archived values that may reference a profile picture file (account preferences). */
    @Query("SELECT value FROM account_state WHERE value LIKE '%profile_picture_%'")
    suspend fun valuesReferencingProfilePictures(): List<String>

    /** Local copies of one account (archives) and the restore copies, for account deletion. */
    @Query("DELETE FROM account_state WHERE `key` IN (:keys) OR `key` LIKE 'before_restore:%'")
    suspend fun removeAccountArchives(keys: List<String>)

    @Query("SELECT `key` FROM account_state WHERE `key` LIKE 'before_restore:%'")
    suspend fun restoreBackupKeys(): List<String>

    /** Accounts already used on this phone, other than the loaded one (see switchAccount). */
    @Query("SELECT `key` FROM account_state WHERE `key` LIKE 'workouts:%'")
    suspend fun archivedAccountKeys(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertExercises(exercises: List<Exercise>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertRecords(records: List<Record>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertExercise(exercise: Exercise): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertRecord(record: Record): Long

    // --- NOUVEAUTÉS POUR MODIFIER/SUPPRIMER ---
    @Update suspend fun updateRecord(record: Record)
    @Update suspend fun updateExercise(exercise: Exercise)
    @Delete suspend fun deleteRecord(record: Record)
    @Delete suspend fun deleteExercise(exercise: Exercise)
    // ------------------------------------------

    @Query("SELECT * FROM exercises ORDER BY id DESC")
    fun getAllExercises(): Flow<List<Exercise>>

    @Query("SELECT * FROM exercises WHERE id = :id LIMIT 1")
    suspend fun getExerciseById(id: Int): Exercise?

    @Query("SELECT * FROM records WHERE exerciseId = :id ORDER BY date ASC")
    fun getRecordsForExercise(id: Int): Flow<List<Record>>

    @Query("SELECT * FROM records ORDER BY date ASC")
    fun getAllRecords(): Flow<List<Record>>

    @Query("DELETE FROM records")
    suspend fun clearRecords()

    @Query("DELETE FROM exercises")
    suspend fun clearExercises()
}

@Database(entities = [Exercise::class, Record::class, AccountState::class], version = 8, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun workoutDao(): WorkoutDao
}

/** Number of copies kept per account and per kind, automatic or requested (each one is a complete snapshot). */
internal const val KEPT_RESTORE_BACKUPS = 3

/** Keys of the oldest before_restore copies (data and preferences), beyond the most recent ones. */
internal fun staleRestoreBackupKeys(keys: List<String>, keep: Int = KEPT_RESTORE_BACKUPS): List<String> {
    fun timestamp(key: String) = key.removePrefix("before_restore:").substringBefore(':').toLongOrNull()
    val kept = keys.mapNotNull(::timestamp).distinct().sortedDescending().take(keep).toSet()
    return keys.filter { key -> timestamp(key).let { it == null || it !in kept } }
}
