package com.example.gymtracker

import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** SharedPreferences en mémoire, suffisant pour le ViewModel (commit et apply synchrones). */
internal class InMemoryPreferences : SharedPreferences {
    private val values = linkedMapOf<String, Any?>()
    private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()
    override fun getString(key: String, defValue: String?) = values[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = values[key] as? MutableSet<String> ?: defValues
    override fun getInt(key: String, defValue: Int) = values[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long) = values[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float) = values[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = values[key] as? Boolean ?: defValue
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { listeners += listener }
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { listeners -= listener }

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val changes = linkedMapOf<String, Any?>()
        private var clear = false
        private val removed = Any()
        override fun putString(key: String, value: String?) = apply { changes[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { changes[key] = values?.toMutableSet() }
        override fun putInt(key: String, value: Int) = apply { changes[key] = value }
        override fun putLong(key: String, value: Long) = apply { changes[key] = value }
        override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
        override fun remove(key: String) = apply { changes[key] = removed }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean {
            synchronized(values) {
                if (clear) values.clear()
                changes.forEach { (key, value) -> if (value === removed || value == null) values.remove(key) else values[key] = value }
            }
            return true
        }
        override fun apply() { commit() }
    }
}

/** Base Room simulée en mémoire, mêmes règles d'identifiants auto-incrémentés. */
internal class InMemoryWorkoutDao : WorkoutDao {
    val exercises = MutableStateFlow<List<Exercise>>(emptyList())
    val records = MutableStateFlow<List<Record>>(emptyList())
    val accountState = linkedMapOf<String, String>()

    override suspend fun exerciseSnapshot() = exercises.value.sortedBy { it.id }
    override suspend fun recordSnapshot() = records.value.sortedBy { it.id }
    override suspend fun getRecordById(id: Int) = records.value.firstOrNull { it.id == id }
    override suspend fun accountValue(key: String) = accountState[key]
    override suspend fun putAccountState(state: AccountState) { accountState[state.key] = state.value }
    override suspend fun removeAccountState(key: String) { accountState.remove(key) }
    override suspend fun deleteRecordsForExercise(exerciseId: Int) { records.value = records.value.filterNot { it.exerciseId == exerciseId } }
    override suspend fun valuesReferencingProfilePictures() = accountState.values.filter { "profile_picture_" in it }
    override suspend fun removeAccountArchives(keys: List<String>) { accountState.keys.removeAll { it in keys || it.startsWith("before_restore:") } }
    override suspend fun restoreBackupKeys() = accountState.keys.filter { it.startsWith("before_restore:") }
    override suspend fun archivedAccountKeys() = accountState.keys.filter { it.startsWith("workouts:") }
    override suspend fun insertExercises(exercises: List<Exercise>) { exercises.forEach { insertExercise(it) } }
    override suspend fun insertRecords(records: List<Record>) { records.forEach { insertRecord(it) } }
    override suspend fun insertExercise(exercise: Exercise): Long {
        val row = if (exercise.id == 0) exercise.copy(id = (exercises.value.maxOfOrNull { it.id } ?: 0) + 1) else exercise
        exercises.value = exercises.value.filterNot { it.id == row.id } + row
        return row.id.toLong()
    }
    override suspend fun insertRecord(record: Record): Long {
        val row = if (record.id == 0) record.copy(id = (records.value.maxOfOrNull { it.id } ?: 0) + 1) else record
        records.value = records.value.filterNot { it.id == row.id } + row
        return row.id.toLong()
    }
    override suspend fun updateRecord(record: Record) { records.value = records.value.map { if (it.id == record.id) record else it } }
    override suspend fun updateExercise(exercise: Exercise) { exercises.value = exercises.value.map { if (it.id == exercise.id) exercise else it } }
    override suspend fun deleteRecord(record: Record) { records.value = records.value.filterNot { it.id == record.id } }
    override suspend fun deleteExercise(exercise: Exercise) { exercises.value = exercises.value.filterNot { it.id == exercise.id } }
    override fun getAllExercises(): Flow<List<Exercise>> = exercises.map { list -> list.sortedByDescending { it.id } }
    override suspend fun getExerciseById(id: Int) = exercises.value.firstOrNull { it.id == id }
    override fun getRecordsForExercise(id: Int): Flow<List<Record>> = records.map { list -> list.filter { it.exerciseId == id }.sortedBy { it.date } }
    override fun getAllRecords(): Flow<List<Record>> = records.map { list -> list.sortedBy { it.date } }
    override suspend fun clearRecords() { records.value = emptyList() }
    override suspend fun clearExercises() { exercises.value = emptyList() }
}

internal class FakeAuthSession(var uid: String? = null, var email: String? = null) : AuthSession {
    /** Échec de la prochaine connexion Google (réseau…), puis retour à la normale. */
    var nextSignInFailure: Exception? = null
    override val currentUid: String? get() = uid
    override val currentEmail: String? get() = email
    override suspend fun signInWithGoogle(idToken: String): Pair<String, String?> {
        nextSignInFailure?.let { nextSignInFailure = null; throw it }
        uid = "uid-$idToken"; email = "$idToken@example.com"
        return uid!! to email
    }
    override fun signOut() { uid = null; email = null }
}

/** Cloud en mémoire : une sauvegarde par uid, révision incrémentée à chaque publication. */
internal class FakeCloudStore : CloudStore {
    private var lastSync = 0L
    val backups = mutableMapOf<String, CloudBackup>()
    var publishCount = 0
    var fullReads = 0

    fun seed(uid: String, snapshot: WorkoutSnapshot) {
        lastSync++
        backups[uid] = CloudBackup(snapshot, cloudRevision("b$lastSync", lastSync, ""), activeBackupId = "b$lastSync")
    }

    private fun root(uid: String) = backups[uid]?.let { CloudRootRevision(it.activeBackupId, it.revision.split(':')[2].toLong()) }
        ?: CloudRootRevision(null, null)

    override suspend fun readRoot(uid: String) = root(uid)
    override suspend fun readWithRoot(uid: String): Pair<CloudRootRevision, CloudBackup> {
        fullReads++
        return root(uid) to (backups[uid] ?: CloudBackup(WorkoutSnapshot(), cloudRevision(null, null, "")))
    }
    override suspend fun publish(uid: String, data: WorkoutSnapshot, expected: CloudBackup): PublishedBackup {
        val current = backups[uid]?.revision ?: cloudRevision(null, null, "")
        if (current != expected.revision) throw CloudChangedException()
        publishCount++
        seed(uid, data)
        val saved = backups.getValue(uid)
        return PublishedBackup(saved.revision, root(uid))
    }
    override suspend fun reclaimRetiredBackups(uid: String) = Unit
    override suspend fun deleteAccountData(uid: String) { backups.remove(uid) }
}
