package com.example.gymtracker

import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * App Firebase jetable du projet fictif, avec sa propre clé d'API. `FirebaseAuth.useEmulator`
 * prévient toutes les instances du processus qui partagent la même clé, y compris celles des apps
 * déjà supprimées : une clé commune ferait échouer le test suivant (« FirebaseApp was deleted »).
 */
internal fun newEmulatorApp(label: String): FirebaseApp {
    val id = UUID.randomUUID()
    return FirebaseApp.initializeApp(InstrumentationRegistry.getInstrumentation().targetContext,
        FirebaseOptions.Builder().setProjectId("demo-track-cloud").setApplicationId("1:123456789:android:$label")
            .setApiKey("test-only-api-key-$id").build(), "$label-$id")
}

/**
 * Connexion à l'émulateur Auth local avec un jeton personnalisé non signé (accepté par
 * l'émulateur uniquement) : les tests passent ainsi par les vraies règles Firestore.
 */
internal fun signInToEmulator(app: FirebaseApp, uid: String) {
    val auth = com.google.firebase.auth.FirebaseAuth.getInstance(app)
    auth.useEmulator("10.0.2.2", 9098)
    fun part(json: String) = android.util.Base64.encodeToString(json.toByteArray(),
        android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)
    val now = System.currentTimeMillis() / 1000
    val token = part("""{"alg":"none","typ":"JWT"}""") + "." + part(
        """{"aud":"https://identitytoolkit.googleapis.com/google.identity.identitytoolkit.v1.IdentityToolkit",""" +
        """"iat":$now,"exp":${now + 3600},"iss":"emulator@demo-track-cloud.iam.gserviceaccount.com",""" +
        """"sub":"emulator@demo-track-cloud.iam.gserviceaccount.com","uid":"$uid"}""") + "."
    Tasks.await(auth.signInWithCustomToken(token), 30, TimeUnit.SECONDS)
}

/** Ancienne sauvegarde et ligne conformes aux règles Firestore. */
internal fun archiveMetadata(tag: Any) = mapOf("fingerprint" to "archive-$tag", "created_at" to 1L)
internal fun archiveRow(id: Int) = mapOf("id" to id, "exerciseId" to 1, "date" to 1_700_000_000_000L)

/** Requires a local Firestore emulator on port 8088 (firebase.json); never uses the production project. */
class CloudBackupStoreTest {
    private fun <T> com.google.android.gms.tasks.Task<T>.waitForTest(): T = Tasks.await(this, 30, TimeUnit.SECONDS)

    @Test fun incrementalPublicationIsAtomicAndKeepsOneActiveSnapshot(): Unit = runBlocking {
        org.junit.Assume.assumeTrue("Dedicated local Firestore emulator required",
            InstrumentationRegistry.getArguments().getString("firestoreEmulator") == "true")
        val app = newEmulatorApp("cloudtest")
        val firestore = FirebaseFirestore.getInstance(app)
        firestore.useEmulator("10.0.2.2", 8088)
        firestore.firestoreSettings = FirebaseFirestoreSettings.Builder().setPersistenceEnabled(false).build()
        val uid = "test-${UUID.randomUUID()}"
        signInToEmulator(app, uid)
        val user = firestore.collection("users").document(uid)
        val store = CloudBackupStore(firestore)
        try {
            val original = WorkoutSnapshot(listOf(Exercise(1, "Test", "Jambes")),
                (1..405).map { Record(it, 1, 1700000000000L, 60f, 5) },
                listOf(Goal("g", "Test", 80f)), 72f)
            val initial = store.read(uid)
            val firstRevision = store.publish(uid, original, initial).revision
            val first = store.read(uid)
            assertEquals(firstRevision, first.revision)
            assertEquals(original.fingerprint(), first.snapshot.fingerprint())
            val active = first.activeBackupId!!
            // A single set changes while hundreds of other sets remain untouched.
            val changed = original.copy(records = original.records.map { if (it.id == 20) it.copy(note = "UTF-8 é", reps = 7) else it })
            val nextRevision = store.publish(uid, changed, first).revision
            val second = store.read(uid)
            assertEquals(active, second.activeBackupId)
            assertNotEquals(firstRevision, nextRevision)
            assertEquals(nextRevision, second.revision)
            assertEquals(changed.fingerprint(), second.snapshot.fingerprint())
            assertEquals(1, user.collection("backups").get().waitForTest().size())
            // A stale second device cannot overwrite the new revision.
            try { store.publish(uid, original.copy(currentBodyweightKg = 80f), first); fail("Stale upload must fail") }
            catch (_: CloudChangedException) { }
            assertEquals(changed.fingerprint(), store.read(uid).snapshot.fingerprint())
            // Profile-only update, including removal, replaces metadata atomically.
            val noProfile = changed.copy(currentBodyweightKg = null)
            store.publish(uid, noProfile, second)
            val third = store.read(uid)
            assertNull(third.snapshot.currentBodyweightKg)
            val metadata = user.collection("backups").document(active).get().waitForTest()
            assertFalse(metadata.contains("fingerprint_v3"))
            assertFalse(metadata.contains("currentBodyweightKg"))
            // A damaged snapshot must never be offered for restoration.
            user.collection("backups").document(active).update("fingerprint_v2", "v2:damaged").waitForTest()
            try { store.read(uid); fail("Corrupt fingerprint must fail") }
            catch (_: IllegalStateException) { }
            user.collection("backups").document(active).update("fingerprint_v2", noProfile.fingerprint()).waitForTest()
            // Deleting >400 rows takes the staging path and retires only its predecessor.
            val reduced = noProfile.copy(records = emptyList(), goals = emptyList())
            store.publish(uid, reduced, third)
            val fourth = store.read(uid)
            assertNotEquals(active, fourth.activeBackupId)
            assertEquals(reduced.fingerprint(), fourth.snapshot.fingerprint())
            assertEquals(2, user.collection("backups").get().waitForTest().size())
            store.reclaimRetiredBackups(uid)
            assertEquals(1, user.collection("backups").get().waitForTest().size())
            assertTrue(user.collection("backups").document(active).collection("records").get().waitForTest().isEmpty)
            assertTrue(user.collection("backups").document(active).collection("exercises").get().waitForTest().isEmpty)
            assertTrue(user.collection("backups").document(active).collection("goals").get().waitForTest().isEmpty)
            assertEquals(reduced.fingerprint(), store.read(uid).snapshot.fingerprint())
            // A zero-row versioned snapshot is an intentional deletion, not an absent backup.
            store.publish(uid, WorkoutSnapshot(), fourth)
            val empty = store.read(uid)
            assertEquals(fourth.activeBackupId, empty.activeBackupId)
            assertTrue(empty.snapshot.isEmpty)
            // Even an erroneous queue entry cannot authorize deleting the active backup.
            user.update("retired_backups", FieldValue.arrayUnion(empty.activeBackupId)).waitForTest()
            val historical = user.collection("backups").document("historical-archive")
            historical.set(archiveMetadata("historical")).waitForTest()
            historical.collection("records").document("1").set(archiveRow(1)).waitForTest()
            store.reclaimRetiredBackups(uid)
            assertTrue(user.collection("backups").document(empty.activeBackupId!!).get().waitForTest().exists())
            assertTrue(historical.collection("records").document("1").get().waitForTest().exists())
            user.update("retired_backups", FieldValue.arrayRemove(empty.activeBackupId)).waitForTest()
            // Two devices race from one baseline: exactly one publication may succeed.
            val outcomes = coroutineScope {
                listOf(80f, 90f).map { weight -> async {
                    runCatching { store.publish(uid, WorkoutSnapshot(currentBodyweightKg = weight), empty) }
                } }.map { it.await() }
            }
            assertEquals(1, outcomes.count { it.isSuccess })
            assertEquals(1, outcomes.count { it.isFailure })
            assertTrue(store.read(uid).snapshot.currentBodyweightKg in listOf(80f, 90f))
        } finally {
            firestore.terminate().waitForTest()
            app.delete()
        }
    }
}
