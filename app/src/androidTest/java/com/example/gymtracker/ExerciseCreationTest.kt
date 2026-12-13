package com.example.gymtracker

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import android.content.SharedPreferences
import java.util.concurrent.atomic.AtomicBoolean
import java.util.Calendar

class ExerciseCreationTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var db: AppDatabase
    private lateinit var vm: GymViewModel
    private val store = ViewModelStore()
    private val rejectGoalWrites = AtomicBoolean(false)

    @Before fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val delegate = context.getSharedPreferences("regression-create-${UUID.randomUUID()}", 0)
        val prefs = object : SharedPreferences by delegate {
            override fun edit(): SharedPreferences.Editor {
                val editor = delegate.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun putString(key: String, value: String?): SharedPreferences.Editor {
                        if (key == "goals_data" && rejectGoalWrites.get()) error("Simulated storage failure")
                        editor.putString(key, value)
                        return this
                    }
                }
            }
        }
        prefs.edit().putBoolean("is_logged_in", true).putString("user_email", "no_email").commit()
        prefs.edit().putString("goals_data", """[{"id":"storage-goal","name":"Objectif","targetWeight":20.0,"targetReps":1,"linkedExoId":1,"autoValidate":true}]""").commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        compose.runOnUiThread {
            vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    GymViewModel(db.workoutDao(), prefs, "v0", checkUpdatesOnStart = false) as T
            })[GymViewModel::class.java]
        }
        compose.setContent { MaterialTheme { if (vm.sessionReady.value) { DashboardScreen(vm); LocalWriteFailureDialog(vm) } } }
        compose.waitUntil(10_000L) { vm.sessionReady.value }
    }

    @After fun tearDown() {
        compose.runOnUiThread { store.clear() }
        db.close()
    }

    private fun openCreation(name: String) {
        compose.onNodeWithContentDescription("Ajouter").performClick()
        compose.onNodeWithText("Saisie libre").performClick()
        compose.onNodeWithText("Nom").performTextInput(name)
        compose.onNodeWithText("Créer").performScrollTo().performClick()
    }

    @Test fun createsAndShowsExerciseDespiteAnActiveCategoryFilter() {
        compose.onAllNodesWithText("Dos").onLast().performClick()
        openCreation("Nouvel exercice visible")
        compose.waitUntil(10_000L) {
            compose.onAllNodesWithText("Nouvel Exercice").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodes(hasText("Nouvel exercice visible") and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasText("Nouvel exercice visible") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        runBlocking {
            val saved = db.workoutDao().exerciseSnapshot().single()
            assertTrue(saved.id > 0)
            assertEquals("Nouvel exercice visible", saved.name)
            assertEquals("Pecs", saved.category)
        }
        compose.onNodeWithText("Nouvel Exercice").assertDoesNotExist()
    }

    @Test fun failedInsertKeepsTheDialogAndUserInputForRetry() {
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_new_exercise BEFORE INSERT ON exercises BEGIN SELECT RAISE(ABORT, 'test failure'); END")
        openCreation("À conserver")
        compose.waitUntil(10_000L) {
            compose.onAllNodesWithText("Impossible d'enregistrer l'exercice. Réessaie.").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Nouvel Exercice").assertIsDisplayed()
        compose.onNodeWithText("À conserver").assertExists()
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_new_exercise")
        compose.onNodeWithText("Créer").performScrollTo().performClick()
        compose.waitUntil(10_000L) {
            compose.onAllNodesWithText("Nouvel Exercice").fetchSemanticsNodes().isEmpty()
        }
        runBlocking { assertEquals("À conserver", db.workoutDao().exerciseSnapshot().single().name) }
    }

    @Test fun failedRecordInsertOffersRetryWithoutCrashing() {
        runBlocking { db.workoutDao().insertExercise(Exercise(1, "Test", "Pecs")) }
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_record BEFORE INSERT ON records BEGIN SELECT RAISE(ABORT, 'storage full'); END")
        compose.runOnUiThread { vm.addRecord(Record(exerciseId = 1, weight = 20f, reps = 5)) }
        compose.waitUntil(10_000L) { vm.localWriteFailure.value != null }
        compose.onNodeWithText("Enregistrement interrompu").assertIsDisplayed()
        runBlocking { assertTrue(db.workoutDao().recordSnapshot().isEmpty()) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_record")
        compose.onNodeWithText("Réessayer").performClick()
        compose.waitUntil(10_000L) { runBlocking { db.workoutDao().recordSnapshot().size == 1 } }
        assertNull(vm.localWriteFailure.value)
    }

    @Test fun failedRecordUpdateAndDeleteCanBothBeRetried() {
        val record = Record(1, 1, 1000L, 20f, 5)
        runBlocking {
            db.workoutDao().insertExercise(Exercise(1, "Test", "Pecs"))
            db.workoutDao().insertRecord(record)
        }
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_update BEFORE UPDATE ON records BEGIN SELECT RAISE(ABORT, 'storage full'); END")
        compose.runOnUiThread { vm.updateRecord(record.copy(weight = 30f)) }
        compose.waitUntil(10_000L) { vm.localWriteFailure.value != null }
        runBlocking { assertEquals(20f, db.workoutDao().recordSnapshot().single().weight, 0f) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_update")
        compose.onNodeWithText("Réessayer").performClick()
        compose.waitUntil(10_000L) { runBlocking { db.workoutDao().recordSnapshot().single().weight == 30f } }
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_delete BEFORE DELETE ON records BEGIN SELECT RAISE(ABORT, 'storage full'); END")
        compose.runOnUiThread { vm.deleteRecord(record) }
        compose.waitUntil(10_000L) { vm.localWriteFailure.value != null }
        runBlocking { assertEquals(1, db.workoutDao().recordSnapshot().size) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_delete")
        compose.onNodeWithText("Réessayer").performClick()
        compose.waitUntil(10_000L) { runBlocking { db.workoutDao().recordSnapshot().isEmpty() } }
        assertNull(vm.localWriteFailure.value)
    }

    @Test fun retryAfterInsertCommittedDoesNotDuplicateTheRecord() {
        runBlocking { db.workoutDao().insertExercise(Exercise(1, "Test", "Pecs")) }
        rejectGoalWrites.set(true)
        compose.runOnUiThread { vm.addRecord(Record(exerciseId = 1, weight = 20f, reps = 5)) }
        compose.waitUntil(10_000L) { vm.localWriteFailure.value != null }
        runBlocking { assertEquals(1, db.workoutDao().recordSnapshot().size) }
        assertFalse(vm.goals.value.single().isCompleted)
        rejectGoalWrites.set(false)
        compose.onNodeWithText("Réessayer").performClick()
        compose.waitUntil(10_000L) { vm.goals.value.single().isCompleted }
        runBlocking { assertEquals(1, db.workoutDao().recordSnapshot().size) }
        assertNull(vm.localWriteFailure.value)
    }

    @Test fun oldHistoryShowsAChartAndEmptyManualRangeCanShowAllAgain() {
        val sevenMonthsAgo = Calendar.getInstance().apply { add(Calendar.MONTH, -7) }.timeInMillis
        val eightMonthsAgo = Calendar.getInstance().apply { add(Calendar.MONTH, -8) }.timeInMillis
        runBlocking {
            db.workoutDao().insertExercise(Exercise(1, "Historique ancien", "Pecs"))
            db.workoutDao().insertRecord(Record(exerciseId = 1, date = sevenMonthsAgo, weight = 35f, reps = 4))
            db.workoutDao().insertRecord(Record(exerciseId = 1, date = eightMonthsAgo, weight = 28f, reps = 3))
        }
        compose.waitUntil(10_000L) { compose.onAllNodesWithText("Historique ancien").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Historique ancien").performScrollTo().performClick()
        compose.waitUntil(10_000L) { compose.onAllNodesWithTag("workout-progression-chart").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("workout-progression-chart").assertIsDisplayed()
        compose.onNodeWithText("1 an").assertIsSelected()
        compose.onNodeWithText("3 mois").performClick()
        compose.onNodeWithText("Aucune série sur cette période").assertIsDisplayed()
        compose.onNodeWithTag("workout-progression-chart").assertDoesNotExist()
        compose.onNodeWithText("Voir tout l'historique").performClick()
        compose.onNodeWithTag("workout-progression-chart").assertIsDisplayed()
        compose.onNodeWithText("Depuis tjs").assertIsSelected()
    }

    @Test fun exerciseWithoutRecordsExplainsWhyTheChartIsEmpty() {
        openCreation("Exercice sans série")
        compose.waitUntil(10_000L) { compose.onAllNodesWithText("Aucune série enregistrée").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Aucune série enregistrée").assertIsDisplayed()
        compose.onNodeWithText("Voir tout l'historique").assertDoesNotExist()
        compose.onNodeWithTag("workout-progression-chart").assertDoesNotExist()
    }
}
