package com.example.gymtracker

import android.content.Context
import androidx.core.content.edit
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

/** Récupération d'une ancienne copie du cloud, avec la vraie base et les vraies préférences du téléphone. */
class FavoritesRestoreTest {
    private object SignedIn : AuthSession {
        override val currentUid = "uid-a"
        override val currentEmail = "uid-a@example.com"
        override suspend fun signInWithGoogle(idToken: String) = currentUid to currentEmail
        override fun signOut() = Unit
    }

    /** Cloud en mémoire, une révision par publication. */
    private class MemoryCloud(first: WorkoutSnapshot) : CloudStore {
        private var version = 1L
        private var backup = backupOf(first)
        private fun backupOf(data: WorkoutSnapshot) = CloudBackup(data, cloudRevision("b$version", version, ""), activeBackupId = "b$version")
        private fun root() = CloudRootRevision("b$version", version)
        override suspend fun readRoot(uid: String) = root()
        override suspend fun readWithRoot(uid: String) = root() to backup
        override suspend fun publish(uid: String, data: WorkoutSnapshot, expected: CloudBackup): PublishedBackup {
            check(expected.revision == backup.revision)
            version++
            backup = backupOf(data)
            return PublishedBackup(backup.revision, root())
        }
        override suspend fun reclaimRetiredBackups(uid: String) = Unit
        override suspend fun deleteAccountData(uid: String) = Unit
    }

    @Test fun restoringAnOldCloudCopyNeverMovesAFavoriteToAnotherSet() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("favorites_restore_test", Context.MODE_PRIVATE)
        prefs.edit(commit = true) {
            clear()
            putBoolean("is_logged_in", true); putString("user_uid", "uid-a"); putString("user_email", "uid-a@example.com")
            putBoolean("auto_sync", false); putBoolean("fav_1", true); putBoolean("fav_2", true)
        }
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val bench = Exercise(id = 1, name = "Développé couché", category = "Pectoraux")
            val squat = Exercise(id = 2, name = "Squat", category = "Jambes")
            val kept = Record(id = 2, exerciseId = 1, date = 2_000, weight = 85f, reps = 5)
            val dao = db.workoutDao()
            dao.replaceWorkoutData(listOf(bench), listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = 80f, reps = 5), kept))
            // Sauvegarde d'avant la synchronisation des favoris : l'identifiant 1 y désigne une autre série.
            val cloud = MemoryCloud(WorkoutSnapshot(listOf(bench, squat),
                listOf(Record(id = 1, exerciseId = 2, date = 9_000, weight = 140f, reps = 2), kept), currentBodyweightKg = 0f))
            val vm = GymViewModel(dao, prefs, "v1.2", checkUpdatesOnStart = false, auth = SignedIn, cloudStore = cloud)
            withTimeout(10_000) { while (!vm.sessionReady.value) delay(20) }
            checkNotNull(vm.triggerSync()).join()
            checkNotNull(vm.triggerSync(overwriteRevision = checkNotNull(vm.syncConflict.value))).join()

            val copy = vm.restoreCopies().single { it.origin == RestoreCopyOrigin.CLOUD }
            val restored = CompletableDeferred<Result<Unit>>()
            vm.restoreCopy(copy.at) { restored.complete(it) }
            withTimeout(10_000) { restored.await() }.getOrThrow()
            assertEquals(listOf(140f, 85f), dao.recordSnapshot().map { it.weight })
            assertEquals(setOf(2), vm.favorites.filterValues { it }.keys)
            assertEquals(setOf("fav_2"), prefs.all.filter { it.key.startsWith("fav_") && it.value == true }.keys)
        } finally {
            db.close()
            context.deleteSharedPreferences("favorites_restore_test")
        }
    }
}
