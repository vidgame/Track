package com.example.gymtracker

import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Data-retention tests against the dedicated local Firestore emulator only. */
class CleanupDataLossTest {
    private fun <T> Task<T>.waitForTest(): T = Tasks.await(this, 30, TimeUnit.SECONDS)

    private suspend fun withStore(block: suspend (FirebaseFirestore, CloudBackupStore, String) -> Unit) {
        assumeTrue("Dedicated local Firestore emulator required",
            InstrumentationRegistry.getArguments().getString("firestoreEmulator") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = FirebaseApp.initializeApp(context, FirebaseOptions.Builder()
            .setProjectId("demo-track-cloud").setApplicationId("1:123456789:android:cleanuptest")
            .setApiKey("test-only-api-key").build(), "cleanup-test-${UUID.randomUUID()}")
        val firestore = FirebaseFirestore.getInstance(app)
        firestore.useEmulator("10.0.2.2", 8088)
        firestore.firestoreSettings = FirebaseFirestoreSettings.Builder().setPersistenceEnabled(false).build()
        try {
            val uid = "test-${UUID.randomUUID()}"
            signInToEmulator(app, uid)
            block(firestore, CloudBackupStore(firestore), uid)
        } finally {
            firestore.terminate().waitForTest()
            app.delete()
        }
    }

    @Test fun cleanupOnlyReclaimsQueuedIdsAndProcessesAtMostThreePerPass(): Unit = runBlocking {
        withStore { firestore, store, uid ->
            val user = firestore.collection("users").document(uid)
            val published = store.publish(uid, WorkoutSnapshot(), store.read(uid)).revision
            assertTrue(published.isNotBlank())
            val active = store.read(uid).activeBackupId!!
            val backups = user.collection("backups")
            val queued = (1..5).map { "retired-$it" }
            queued.forEachIndexed { index, id ->
                val backup = backups.document(id)
                backup.set(archiveMetadata(index)).waitForTest()
                backup.collection("records").document("row").set(archiveRow(index)).waitForTest()
            }
            val historical = backups.document("nonqueued-history")
            historical.set(archiveMetadata("history")).waitForTest()
            historical.collection("records").document("row").set(archiveRow(99)).waitForTest()
            user.update("retired_backups", FieldValue.arrayUnion(*(queued + active).toTypedArray())).waitForTest()

            store.reclaimRetiredBackups(uid)

            queued.take(3).forEach { id ->
                assertFalse("queued backup $id should be fully removed", backups.document(id).get().waitForTest().exists())
            }
            queued.drop(3).forEach { id ->
                assertTrue("only three queue entries are reclaimed per pass", backups.document(id).get().waitForTest().exists())
            }
            assertTrue("active backup must survive even when mistakenly queued", backups.document(active).get().waitForTest().exists())
            assertTrue("unqueued history must survive", historical.get().waitForTest().exists())
            assertTrue(historical.collection("records").document("row").get().waitForTest().exists())
            val remaining = user.get().waitForTest().get("retired_backups") as List<*>
            assertEquals(3, remaining.size)
            assertTrue(remaining.containsAll(listOf(queued[3], queued[4], active)))

            store.reclaimRetiredBackups(uid)
            queued.forEach { id -> assertFalse(backups.document(id).get().waitForTest().exists()) }
            assertTrue(backups.document(active).get().waitForTest().exists())
            assertEquals(listOf(active), user.get().waitForTest().get("retired_backups"))
            // Repeated cleanup is idempotent and retains the protected active ID.
            store.reclaimRetiredBackups(uid)
            assertTrue(backups.document(active).get().waitForTest().exists())
            assertTrue(historical.collection("records").document("row").get().waitForTest().exists())
        }
    }

    @Test fun concurrentAndRepeatedCleanupLeavesNoPartialRetiredBackup(): Unit = runBlocking {
        withStore { firestore, store, uid ->
            val user = firestore.collection("users").document(uid)
            val revision = store.publish(uid, WorkoutSnapshot(), store.read(uid)).revision
            assertTrue(revision.isNotBlank())
            val activeId = store.read(uid).activeBackupId!!
            val retiredId = "large-retired-${UUID.randomUUID()}"
            val retired = user.collection("backups").document(retiredId)
            retired.set(archiveMetadata("retired")).waitForTest()
            val batch = firestore.batch()
            (1..405).forEach { row ->
                batch.set(retired.collection("records").document(row.toString()), archiveRow(row))
            }
            batch.commit().waitForTest()
            user.update("retired_backups", FieldValue.arrayUnion(retiredId)).waitForTest()

            coroutineScope {
                val runs = List(3) { async { store.reclaimRetiredBackups(uid) } }
                runs.forEach { it.await() }
            }

            assertFalse("parent document should be deleted after its rows", retired.get().waitForTest().exists())
            assertTrue("all rows across the 400-row page boundary should be removed",
                retired.collection("records").get().waitForTest().isEmpty)
            assertFalse((user.get().waitForTest().get("retired_backups") as? List<*>)?.contains(retiredId) == true)
            assertEquals(activeId, store.read(uid).activeBackupId)
            store.reclaimRetiredBackups(uid)
            assertFalse(retired.get().waitForTest().exists())
        }
    }

    @Test fun publicationDuringCleanupKeepsNewActiveSnapshotAndPreservesUnqueuedArchive(): Unit = runBlocking {
        withStore { firestore, store, uid ->
            val user = firestore.collection("users").document(uid)
            val baseline = WorkoutSnapshot(listOf(Exercise(1, "Baseline", "Jambes")),
                (1..405).map { Record(it, 1, 1_700_000_000_000L + it, 60f, 5) }, emptyList())
            store.publish(uid, baseline, store.read(uid))
            val before = store.read(uid)

            val queuedId = "gc-target-${UUID.randomUUID()}"
            val queued = user.collection("backups").document(queuedId)
            queued.set(archiveMetadata("queued")).waitForTest()
            val batch = firestore.batch()
            (1..405).forEach { row -> batch.set(queued.collection("records").document(row.toString()), archiveRow(row)) }
            batch.commit().waitForTest()
            user.update("retired_backups", FieldValue.arrayUnion(queuedId)).waitForTest()
            val history = user.collection("backups").document("untouched-history")
            history.set(archiveMetadata("untouched")).waitForTest()
            history.collection("records").document("row").set(archiveRow(1)).waitForTest()

            // Removing more than 400 rows forces a staged replacement publication.
            val replacement = baseline.copy(records = emptyList(), currentBodyweightKg = 74f)
            coroutineScope {
                val cleanup = async { store.reclaimRetiredBackups(uid) }
                val publication = async { store.publish(uid, replacement, before).revision }
                cleanup.await()
                assertTrue(publication.await().isNotBlank())
            }

            val current = store.read(uid)
            assertEquals(replacement.fingerprint(), current.snapshot.fingerprint())
            assertNotEquals(before.activeBackupId, current.activeBackupId)
            // Sous contention, la passe concurrente peut abandonner sans rien casser : l'entrée doit
            // alors rester dans la file (jamais d'orpheline) et la passe suivante la termine.
            if (queued.get().waitForTest().exists()) {
                assertTrue("queued backup must stay queued until it is fully removed",
                    (user.get().waitForTest().get("retired_backups") as? List<*>)?.contains(queuedId) == true)
                store.reclaimRetiredBackups(uid)
            }
            assertFalse(queued.get().waitForTest().exists())
            assertTrue("all rows of the queued backup are removed", queued.collection("records").get().waitForTest().isEmpty)
            assertTrue("new active publication must remain readable", user.collection("backups")
                .document(current.activeBackupId!!).get().waitForTest().exists())
            assertTrue("unqueued archive must survive concurrent cleanup", history.get().waitForTest().exists())
            assertTrue(history.collection("records").document("row").get().waitForTest().exists())
        }
    }
}
