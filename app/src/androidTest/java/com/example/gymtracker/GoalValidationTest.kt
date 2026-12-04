package com.example.gymtracker

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class GoalValidationTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var db: AppDatabase
    private lateinit var vm: GymViewModel
    private val store = ViewModelStore()
    private val entered = CompletableDeferred<Unit>()
    private val release = CompletableDeferred<Unit>()
    private val drained = CompletableDeferred<Unit>()
    private var holdNextRead = false

    @Before fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("goal-race-${UUID.randomUUID()}", 0)
        prefs.edit().putBoolean("is_logged_in", true).putString("user_email", "no_email").commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val delegate = db.workoutDao()
        val delayedDao = object : WorkoutDao by delegate {
            override fun getRecordsForExercise(id: Int): Flow<List<Record>> {
                if (!holdNextRead) return delegate.getRecordsForExercise(id)
                holdNextRead = false
                return flow {
                    val snapshot = delegate.getRecordsForExercise(id).first()
                    entered.complete(Unit)
                    release.await()
                    try { emit(snapshot) } finally { drained.complete(Unit) }
                }
            }
        }
        compose.runOnUiThread {
            vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    GymViewModel(delayedDao, prefs, "v0", checkUpdatesOnStart = false) as T
            })[GymViewModel::class.java]
        }
        compose.waitUntil(10_000) { vm.sessionReady.value }
        runBlocking {
            delegate.insertExercise(Exercise(1, "Test", "Pecs"))
            delegate.insertRecord(Record(exerciseId = 1, weight = 50f, reps = 1))
        }
    }

    @After fun tearDown() {
        compose.runOnUiThread { store.clear() }
        db.close()
    }

    private fun releaseOldResult() {
        compose.runOnUiThread { release.complete(Unit) }
        compose.waitUntil(10_000) { drained.isCompleted }
        compose.waitForIdle()
    }

    // La création d'un objectif est sérialisée : il n'apparaît qu'une fois sa validation terminée,
    // donc aucune modification ne peut se glisser pendant que la lecture de l'historique est en cours.
    @Test fun pendingCreationIsInvisibleUntilItsValidationEnds() {
        compose.runOnUiThread {
            holdNextRead = true
            vm.addGoal("Objectif", 20f, 1, 1, true, false)
        }
        compose.waitUntil(10_000) { entered.isCompleted }
        compose.runOnUiThread { assertTrue(vm.goals.value.isEmpty()) }
        releaseOldResult()
        compose.waitUntil(10_000) { vm.goals.value.size == 1 }
        assertEquals(20f, vm.goals.value.single().targetWeight)
        assertTrue("50 kg x 1 atteint l'objectif de 20 kg", vm.goals.value.single().isCompleted)
    }

    @Test fun editingAGoalRevalidatesItAgainstTheNewTarget() {
        compose.runOnUiThread {
            holdNextRead = true
            vm.addGoal("Objectif", 20f, 1, 1, true, false)
        }
        compose.waitUntil(10_000) { entered.isCompleted }
        releaseOldResult()
        compose.waitUntil(10_000) { vm.goals.value.singleOrNull()?.isCompleted == true }
        val id = vm.goals.value.single().id
        compose.runOnUiThread { vm.updateGoal(id, "Plus difficile", 200f, 1, 1, true, false) }
        compose.waitUntil(10_000) { vm.goals.value.single().targetWeight == 200f }
        assertFalse("200 kg n'est pas atteint", vm.goals.value.single().isCompleted)
        compose.runOnUiThread { vm.updateGoal(id, "Objectif", 20f, 1, 1, true, false) }
        compose.waitUntil(10_000) { vm.goals.value.single().targetWeight == 20f }
        assertTrue(vm.goals.value.single().isCompleted)
    }

    @Test fun pendingEditCannotUndoManualCompletion() {
        compose.runOnUiThread {
            vm.addGoal("Objectif", 100f, 1, 1, false, false)
            holdNextRead = true
            vm.updateGoal(vm.goals.value.single().id, "Objectif", 100f, 1, 1, true, false)
        }
        compose.waitUntil(10_000) { entered.isCompleted }
        compose.runOnUiThread { vm.toggleGoalCompletion(vm.goals.value.single()) }
        releaseOldResult()
        assertTrue(vm.goals.value.single().isCompleted)
    }
}
