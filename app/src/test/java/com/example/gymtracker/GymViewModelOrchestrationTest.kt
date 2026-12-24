package com.example.gymtracker

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors

/**
 * Orchestration du ViewModel (#29) : synchronisation (envoi, téléchargement, à jour, conflit),
 * changement de compte et objectifs, avec Firebase remplacé par des doublures en mémoire.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GymViewModelOrchestrationTest {
    private val mainThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val dao = InMemoryWorkoutDao()
    private val prefs = InMemoryPreferences()
    private val auth = FakeAuthSession()
    private val cloud = FakeCloudStore()

    private val bench = Exercise(id = 1, name = "Développé couché", category = "Pectoraux")
    private val squat = Exercise(id = 2, name = "Squat", category = "Jambes")

    @Before fun setUp() = Dispatchers.setMain(mainThread)
    @After fun tearDown() { Dispatchers.resetMain(); mainThread.close() }

    private fun signedInAs(uid: String) {
        auth.uid = uid; auth.email = "$uid@example.com"
        prefs.edit().putBoolean("is_logged_in", true).putString("user_uid", uid)
            .putString("user_email", "$uid@example.com").putBoolean("auto_sync", false).commit()
    }

    private fun viewModel(): GymViewModel {
        val vm = GymViewModel(dao, prefs, "v1.2", checkUpdatesOnStart = false, auth = auth, cloudStore = cloud)
        eventually { vm.sessionReady.value.takeIf { it } }
        return vm
    }

    private fun <T : Any> eventually(check: () -> T?): T = runBlocking {
        withTimeout(5_000) {
            var value = check()
            while (value == null) { delay(10); value = check() }
            value
        }
    }

    private fun sync(vm: GymViewModel) = runBlocking { checkNotNull(vm.triggerSync()) { "Synchronisation refusée" }.join() }

    @Test fun firstSyncUploadsLocalDataWhenTheCloudIsEmpty() {
        signedInAs("uid-a")
        dao.exercises.value = listOf(bench)
        dao.records.value = listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = 80f, reps = 5))
        val vm = viewModel()
        assertTrue(vm.isRealAccount)

        sync(vm)

        assertEquals(1, cloud.publishCount)
        assertEquals(listOf(80f), cloud.backups.getValue("uid-a").snapshot.records.map { it.weight })
        assertEquals(SyncStatus.UpToDate, vm.syncState.value)
        assertEquals(cloud.backups.getValue("uid-a").revision, prefs.getString("sync_baseline", null))
    }

    @Test fun anUnchangedPhoneIsUpToDateWithoutPublishingAgain() {
        signedInAs("uid-a")
        dao.exercises.value = listOf(bench)
        val vm = viewModel()
        sync(vm)
        sync(vm)
        assertEquals(1, cloud.publishCount)
        assertEquals(SyncStatus.UpToDate, vm.syncState.value)
    }

    @Test fun anEmptyPhoneDownloadsTheCloudBackup() {
        signedInAs("uid-a")
        cloud.seed("uid-a", WorkoutSnapshot(listOf(bench, squat), listOf(Record(id = 7, exerciseId = 2, date = 5_000, weight = 120f, reps = 3))))
        val vm = viewModel()

        sync(vm)

        assertEquals(0, cloud.publishCount)
        assertEquals(listOf("Développé couché", "Squat"), dao.exercises.value.sortedBy { it.id }.map { it.name })
        assertEquals(listOf(7), dao.records.value.map { it.id })
        // Une copie locale est gardée avant d'écraser les données du téléphone.
        assertTrue(dao.accountState.keys.any { it.startsWith("before_restore:") })
    }

    @Test fun changesOnBothSidesAreMergedRowByRow() {
        signedInAs("uid-a")
        dao.exercises.value = listOf(bench)
        dao.records.value = listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = 80f, reps = 5))
        val vm = viewModel()
        sync(vm)
        // Un autre appareil ajoute une série (id 2) pendant que le téléphone, hors ligne, en ajoute une aussi (id 2).
        cloud.seed("uid-a", WorkoutSnapshot(listOf(bench, squat), listOf(
            Record(id = 1, exerciseId = 1, date = 1_000, weight = 80f, reps = 5),
            Record(id = 2, exerciseId = 2, date = 8_000, weight = 120f, reps = 3))))
        runBlocking { vm.addRecord(Record(exerciseId = 1, date = 9_000, weight = 90f, reps = 3)).join() }

        sync(vm)

        assertNull(vm.syncConflict.value)
        assertEquals(SyncStatus.Merged, vm.syncState.value)
        val expected = listOf(80f, 90f, 120f)
        assertEquals(expected, dao.records.value.map { it.weight }.sorted())
        assertEquals(expected, cloud.backups.getValue("uid-a").snapshot.records.map { it.weight }.sorted())
        // La série du cloud garde son identifiant ; celle du téléphone est renumérotée.
        assertEquals(120f, dao.records.value.single { it.id == 2 }.weight)
        // Une copie locale est gardée avant la fusion.
        assertTrue(dao.accountState.keys.any { it.startsWith("before_restore:") })
        // La synchronisation suivante est à jour, sans nouvelle publication.
        val published = cloud.publishCount
        sync(vm)
        assertEquals(published, cloud.publishCount)
    }

    @Test fun theSameSetEditedOnBothSidesRaisesAConflictAndKeepsTheLocalData() {
        signedInAs("uid-a")
        dao.exercises.value = listOf(bench)
        dao.records.value = listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = 80f, reps = 5))
        val vm = viewModel()
        sync(vm)
        cloud.seed("uid-a", WorkoutSnapshot(listOf(bench), listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = 85f, reps = 5))))
        runBlocking { vm.updateRecord(Record(id = 1, exerciseId = 1, date = 1_000, weight = 82.5f, reps = 5)).join() }

        sync(vm)

        assertNotNull(vm.syncConflict.value)
        assertTrue(vm.syncConflictMessage.value.orEmpty().contains("modifiée sur les deux appareils"))
        assertEquals(listOf(82.5f), dao.records.value.map { it.weight })
        assertEquals(listOf(85f), cloud.backups.getValue("uid-a").snapshot.records.map { it.weight })
    }

    @Test fun choosingThePhoneOverwritesTheCloudAfterAConflict() {
        signedInAs("uid-a")
        dao.exercises.value = listOf(bench)
        dao.records.value = listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = 80f, reps = 5))
        val vm = viewModel()
        sync(vm)
        cloud.seed("uid-a", WorkoutSnapshot(listOf(bench), listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = 85f, reps = 5))))
        runBlocking { vm.updateRecord(Record(id = 1, exerciseId = 1, date = 1_000, weight = 82.5f, reps = 5)).join() }
        sync(vm)
        val conflict = checkNotNull(vm.syncConflict.value)

        runBlocking { checkNotNull(vm.triggerSync(overwriteRevision = conflict)).join() }

        assertNull(vm.syncConflict.value)
        assertEquals(listOf(82.5f), cloud.backups.getValue("uid-a").snapshot.records.map { it.weight })
    }

    @Test fun theCloudReplacedByThePhoneCanBeRestored() {
        signedInAs("uid-a")
        dao.exercises.value = listOf(bench)
        dao.records.value = listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = 80f, reps = 5))
        val vm = viewModel()
        sync(vm)
        val replaced = WorkoutSnapshot(listOf(bench, squat), listOf(
            Record(id = 1, exerciseId = 1, date = 1_000, weight = 85f, reps = 5),
            Record(id = 2, exerciseId = 2, date = 2_000, weight = 120f, reps = 3)), currentBodyweightKg = 0f, favoriteRecordIds = setOf(2))
        cloud.seed("uid-a", replaced)
        runBlocking { vm.updateRecord(Record(id = 1, exerciseId = 1, date = 1_000, weight = 82.5f, reps = 5)).join() }
        sync(vm)
        // Le choix montre le contenu des deux côtés, et rien n'est encore remplacé.
        assertEquals(SyncConflictContents(DataSummary(1, 1, 0, 1_000), DataSummary(2, 2, 0, 2_000)), vm.syncConflictContents.value)
        assertEquals(replaced, cloud.backups.getValue("uid-a").snapshot)

        runBlocking { checkNotNull(vm.triggerSync(overwriteRevision = vm.syncConflict.value)).join() }
        assertEquals(1, cloud.backups.getValue("uid-a").snapshot.records.size)

        val copy = runBlocking { vm.restoreCopies() }.single { it.origin == RestoreCopyOrigin.CLOUD }
        var result: Result<Unit>? = null
        vm.restoreCopy(copy.at) { result = it }
        assertTrue(eventually { result }.isSuccess)
        assertEquals(listOf(85f, 120f), dao.recordSnapshot(1, 2))
        assertEquals(true, vm.favorites[2])
        // La récupération peut aussi être annulée, et le cloud suit à la synchronisation suivante.
        assertTrue(runBlocking { vm.restoreCopies() }.any { it.origin == RestoreCopyOrigin.PHONE && it.contents.records == 1 })
        sync(vm)
        assertEquals(listOf(85f, 120f), cloud.backups.getValue("uid-a").snapshot.records.sortedBy { it.id }.map { it.weight })
    }

    @Test fun restoringAnOldCloudCopyNeverMovesAFavoriteToAnotherSet() {
        signedInAs("uid-a")
        val kept = Record(id = 2, exerciseId = 1, date = 2_000, weight = 85f, reps = 5)
        dao.exercises.value = listOf(bench)
        dao.records.value = listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = 80f, reps = 5), kept)
        prefs.edit().putBoolean("fav_1", true).putBoolean("fav_2", true).commit()
        val vm = viewModel()
        // Sauvegarde d'avant la synchronisation des favoris : l'identifiant 1 y désigne une autre série.
        cloud.seed("uid-a", WorkoutSnapshot(listOf(bench, squat),
            listOf(Record(id = 1, exerciseId = 2, date = 9_000, weight = 140f, reps = 2), kept), currentBodyweightKg = 0f))
        sync(vm)
        runBlocking { checkNotNull(vm.triggerSync(overwriteRevision = checkNotNull(vm.syncConflict.value))).join() }

        val copy = runBlocking { vm.restoreCopies() }.single { it.origin == RestoreCopyOrigin.CLOUD }
        var result: Result<Unit>? = null
        vm.restoreCopy(copy.at) { result = it }
        assertTrue(eventually { result }.isSuccess)
        assertEquals(listOf(140f, 85f), dao.recordSnapshot(1, 2))
        assertEquals(setOf(2), vm.favorites.filterValues { it }.keys)
    }

    private fun InMemoryWorkoutDao.recordSnapshot(vararg ids: Int) = ids.map { id -> records.value.single { it.id == id }.weight }

    @Test fun logoutArchivesTheAccountAndSigningBackInRestoresIt() {
        signedInAs("uid-a")
        dao.exercises.value = listOf(bench)
        val vm = viewModel()

        vm.logout()
        eventually { vm.sessionReady.value.takeIf { it && !vm.isLoggedIn.value } }
        assertTrue("Le mode invité commence vide", dao.exercises.value.isEmpty())
        assertNull(auth.uid)

        vm.loginUser(LoginRequest.Google("a", "uid-a@example.com")) // FakeAuthSession : jeton « a » → uid « uid-a »
        eventually { vm.sessionReady.value.takeIf { it && vm.isLoggedIn.value } }
        assertEquals(listOf("Développé couché"), dao.exercises.value.map { it.name })
        assertTrue(vm.isRealAccount)
    }

    @Test fun aFailedGoogleSignInKeepsTheGuestInGuestMode() {
        prefs.edit().putBoolean("is_logged_in", true).putString("user_email", "no_email").commit()
        dao.exercises.value = listOf(bench)
        val vm = viewModel()
        eventually { vm.sessionReady.value.takeIf { it && vm.isLoggedIn.value } }
        auth.nextSignInFailure = java.io.IOException("réseau")

        vm.loginUser(LoginRequest.Google("a", "uid-a@example.com"))
        eventually { vm.sessionReady.value.takeIf { it && vm.syncState.value is SyncStatus.Error } }

        assertTrue("L'invité n'est pas renvoyé à l'écran de connexion", vm.isLoggedIn.value)
        assertTrue(!vm.isRealAccount)
        assertEquals(listOf("Développé couché"), dao.exercises.value.map { it.name })
    }

    @Test fun guestModeNeverTouchesTheCloud() {
        prefs.edit().putBoolean("is_logged_in", true).putString("user_email", "no_email").commit()
        dao.exercises.value = listOf(bench)
        val vm = viewModel()
        assertTrue(!vm.isRealAccount)
        assertNull(vm.triggerSync())
        assertEquals(0, cloud.publishCount + cloud.fullReads)
    }

    @Test fun goalsAreSavedLocallyAndPublishedWithTheWorkouts() {
        signedInAs("uid-a")
        dao.exercises.value = listOf(bench)
        val vm = viewModel()
        vm.addGoal("100 kg au développé", 100f, 1, linkedExoId = 1, autoValidate = true, exactMatch = false)
        eventually { vm.goals.value.takeIf { it.isNotEmpty() } }

        sync(vm)

        assertEquals(listOf("100 kg au développé"), cloud.backups.getValue("uid-a").snapshot.goals.map { it.name })
        assertTrue(prefs.getString("goals_data", "")!!.contains("100 kg au développé"))
    }
}
