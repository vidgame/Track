package com.example.gymtracker

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreCopiesTest {
    private val dao = InMemoryWorkoutDao()
    private val bench = Exercise(id = 1, name = "Développé couché", category = "Pectoraux")
    private val set = Record(id = 1, exerciseId = 1, date = 1_000, weight = 80f, reps = 5)
    private val cloud = WorkoutSnapshot(listOf(bench), listOf(set), listOf(Goal("g", "100 kg", 100f)), 80f, setOf(1))

    @Test fun aReplacedCloudKeepsEverythingAndIsNotDuplicated() = runBlocking {
        dao.keepReplacedCloud("a", cloud)
        dao.keepReplacedCloud("a", cloud) // Nouvel essai après une coupure.
        val copy = dao.restoreCopiesOf("a").single()
        assertEquals(RestoreCopyOrigin.CLOUD, copy.origin)
        assertEquals(DataSummary(1, 1, 1, 1_000), copy.contents)
        assertEquals(cloud.fingerprint(), dao.readRestoreCopy(copy.at).fingerprint())
    }

    @Test fun aCloudReplacedAgainBecomesTheLatestCopy() = runBlocking {
        dao.accountState["owner"] = "a"
        suspend fun replacePhone(weight: Float) =
            dao.restoreWorkoutData(listOf(bench), listOf(set.copy(weight = weight)), "{}", automatic = false)
        dao.keepReplacedCloud("a", cloud)
        replacePhone(1f)
        replacePhone(2f)
        dao.keepReplacedCloud("a", cloud)
        assertEquals(RestoreCopyOrigin.CLOUD, dao.restoreCopiesOf("a").first().origin)
        // Le remplacement suivant efface la copie la plus ancienne, pas celle du cloud tout juste remplacé.
        replacePhone(3f)
        val copies = dao.restoreCopiesOf("a")
        assertEquals(1, copies.count { it.origin == RestoreCopyOrigin.CLOUD })
        assertEquals(KEPT_RESTORE_BACKUPS * 3, dao.restoreBackupKeys().size)
    }

    @Test fun anEmptyCloudIsNotKept() = runBlocking {
        dao.keepReplacedCloud("a", WorkoutSnapshot())
        assertTrue(dao.accountState.isEmpty())
    }

    @Test fun aCopyIsNeverOfferedToAnotherAccount() = runBlocking {
        dao.keepReplacedCloud("a", cloud)
        assertTrue(dao.restoreCopiesOf("b").isEmpty())
    }

    @Test fun automaticCopiesNeverPushOutARequestedOne() = runBlocking {
        dao.accountState["owner"] = "a"
        dao.keepReplacedCloud("a", cloud)
        repeat(6) { dao.restoreWorkoutData(listOf(bench), listOf(set.copy(weight = 80f + it)), "{}") }
        val copies = dao.restoreCopiesOf("a")
        assertEquals(1, copies.count { it.origin == RestoreCopyOrigin.CLOUD })
        assertEquals(KEPT_RESTORE_BACKUPS, copies.count { it.origin == RestoreCopyOrigin.AUTOMATIC })
        // Trois lignes par copie, aucune orpheline.
        assertEquals((KEPT_RESTORE_BACKUPS + 1) * 3, dao.restoreBackupKeys().size)
    }

    @Test fun anOldCopyWithoutOwnerIsOfferedOnlyWhenOneAccountUsedThePhone() = runBlocking {
        dao.accountState["before_restore:5"] = WorkoutSnapshot(listOf(bench), listOf(set)).toJson()
        dao.accountState["before_restore:5:preferences"] = """{"goals_data":"[{\"id\":\"g\",\"name\":\"100 kg\",\"targetWeight\":100}]","fav_1":true,"fav_9":true,"bodyweight_kg":80}"""
        dao.accountState["workouts:guest"] = "{}"
        assertEquals(DataSummary(1, 1, 1, 1_000), dao.restoreCopiesOf("a").single().contents)
        // Un favori sans série n'empêche pas de récupérer la copie.
        assertEquals(cloud.fingerprint(), dao.readRestoreCopy(5).fingerprint())
        dao.accountState["workouts:b"] = "{}"
        assertTrue(dao.restoreCopiesOf("a").isEmpty())
    }
}
