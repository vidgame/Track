package com.example.gymtracker

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SyncChoiceUiTest {
    @get:Rule val compose = createComposeRule()
    private val contents = SyncConflictContents(
        DataSummary(24, 812, 3, 1_766_500_000_000), DataSummary(25, 840, 3, 1_766_580_000_000))

    @Test fun oneTapNeverReplacesTheCloud() {
        var phone = 0
        var cloud = 0
        compose.setContent {
            MaterialTheme { SyncConflictDialog("r1", null, contents, { phone++ }, { cloud++ }, {}) }
        }
        compose.onNodeWithTag("keep-phone").performScrollTo().performClick()
        assertEquals(0, phone)
        // Annuler revient à la comparaison, sans rien remplacer.
        compose.onNodeWithText(tr("Annuler")).performClick()
        compose.onNodeWithTag("keep-phone").assertExists()
        assertEquals(0, phone)
        compose.onNodeWithTag("keep-phone").performScrollTo().performClick()
        compose.onNodeWithTag("confirm-replace").assertIsDisplayed().performClick()
        assertEquals(1, phone)
        assertEquals(0, cloud)
    }

    @Test fun oneTapNeverReplacesThePhone() {
        var cloud = 0
        compose.setContent {
            MaterialTheme { SyncConflictDialog("r1", null, contents, {}, { cloud++ }, {}) }
        }
        compose.onNodeWithTag("keep-cloud").performScrollTo().performClick()
        assertEquals(0, cloud)
        compose.onNodeWithTag("confirm-replace").performClick()
        assertEquals(1, cloud)
    }

    @Test fun aCopyIsRestoredOnlyAfterConfirmation() {
        var restored: Long? = null
        compose.setContent {
            MaterialTheme { RestoreCopiesDialog(listOf(RestoreCopy(42, RestoreCopyOrigin.CLOUD, contents.cloud)), { restored = it }, {}) }
        }
        compose.onNodeWithText(tr("Récupérer")).performClick()
        assertNull(restored)
        compose.onNodeWithTag("confirm-replace").performClick()
        assertEquals(42L, restored)
    }

    @Test fun copiesAreStoredAndReadBackWithRoom() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java).build()
        try {
            val dao = db.workoutDao()
            dao.putAccountState(AccountState("owner", "a"))
            val exercise = Exercise(1, "Tractions", "Dos", true, 80f)
            val cloud = WorkoutSnapshot(listOf(exercise), listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = 2.5f, reps = 5, rpe = 8.5f)),
                listOf(Goal("g", "Lesté", 20f)), 80f, setOf(1))
            dao.keepReplacedCloud("a", cloud)
            repeat(5) { dao.restoreWorkoutData(listOf(exercise), emptyList(), "{}") }
            val copies = dao.restoreCopiesOf("a")
            val kept = copies.single { it.origin == RestoreCopyOrigin.CLOUD }
            assertEquals(cloud.fingerprint(), dao.readRestoreCopy(kept.at).fingerprint())
            assertTrue(dao.restoreCopiesOf("b").isEmpty())
        } finally { db.close() }
    }

    @Test fun aCloudReplacedAgainIsRenewedWithRoom() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java).build()
        try {
            val dao = db.workoutDao()
            dao.putAccountState(AccountState("owner", "a"))
            val exercise = Exercise(1, "Tractions", "Dos", true, 80f)
            fun set(weight: Float) = listOf(Record(id = 1, exerciseId = 1, date = 1_000, weight = weight, reps = 5))
            val cloud = WorkoutSnapshot(listOf(exercise), set(2.5f), listOf(Goal("g", "Lesté", 20f)), 80f, setOf(1))
            dao.keepReplacedCloud("a", cloud)
            repeat(2) { dao.restoreWorkoutData(listOf(exercise), set(it + 10f), "{}", automatic = false) }
            dao.keepReplacedCloud("a", cloud)
            // La copie renouvelée est la plus récente, sans doublon ni ligne orpheline.
            assertEquals(RestoreCopyOrigin.CLOUD, dao.restoreCopiesOf("a").first().origin)
            assertEquals(KEPT_RESTORE_BACKUPS * 3, dao.restoreBackupKeys().size)

            dao.restoreWorkoutData(listOf(exercise), set(20f), "{}", automatic = false)
            val kept = dao.restoreCopiesOf("a").single { it.origin == RestoreCopyOrigin.CLOUD }
            assertEquals(cloud.fingerprint(), dao.readRestoreCopy(kept.at).fingerprint())
            assertEquals(KEPT_RESTORE_BACKUPS * 3, dao.restoreBackupKeys().size)
        } finally { db.close() }
    }
}
