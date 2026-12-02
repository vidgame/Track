package com.example.gymtracker

import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class CloudChangedException : IllegalStateException("La sauvegarde cloud a changé. Relance la synchronisation.")

internal class CloudBackupStore(private val firestore: FirebaseFirestore) {
    suspend fun read(uid: String): CloudBackup {
        val user = firestore.collection("users").document(uid)
        val root = user.get(Source.SERVER).awaitBackup()
        val active = root.getString("active_backup")
        suspend fun rows(parent: com.google.firebase.firestore.DocumentReference, collection: String) = parent.collection(collection).get(Source.SERVER).awaitBackup()
            .documents.map { doc -> doc.data.orEmpty().toMutableMap().apply {
                if (!containsKey("id")) put("id", if (collection == "goals") doc.id else doc.id.toInt())
            } }
        suspend fun readSnapshot(parent: com.google.firebase.firestore.DocumentReference) =
            WorkoutSnapshot.fromFields(rows(parent, "exercises"), rows(parent, "records"), rows(parent, "goals")).also { it.validate() }
        val legacy = readSnapshot(user)
        var savedLegacyFingerprint: String? = null
        val versioned = if (active != null) {
            val parent = user.collection("backups").document(active)
            val workouts = readSnapshot(parent)
            val metadata = parent.get(Source.SERVER).awaitBackup()
            val snapshot = workouts.withCloudProfile(metadata.data.orEmpty())
            check(snapshot.currentBodyweightKg == null || metadata.getString("fingerprint_v3") != null) { "Sauvegarde cloud du profil incomplète." }
            check(snapshot.matchesStoredFingerprint(metadata.getString("fingerprint_v3") ?: metadata.getString("fingerprint_v2") ?: metadata.getString("fingerprint"))) { "Sauvegarde cloud incomplète." }
            savedLegacyFingerprint = metadata.getString("legacy_fingerprint_v2") ?: metadata.getString("legacy_fingerprint")
            snapshot
        } else null
        // Check stability for versioned reads as well: old clients still update
        // last_sync when writing the historical collections.
        val latest = user.get(Source.SERVER).awaitBackup()
        if (latest.getString("active_backup") != active || latest.getLong("last_sync") != root.getLong("last_sync")) {
            throw CloudChangedException()
        }
        return selectCloudBackup(versioned, legacy, active, root.getLong("last_sync"), savedLegacyFingerprint)
    }

    suspend fun publish(uid: String, email: String?, data: WorkoutSnapshot, expected: CloudBackup): String {
        data.validate()
        val user = firestore.collection("users").document(uid)
        val changes = cloudRowChanges(expected.snapshot, data)
        if (canUpdateBackupInPlace(expected, changes)) {
            val backup = user.collection("backups").document(checkNotNull(expected.activeBackupId))
            val revision = firestore.runTransaction { transaction ->
                val current = transaction.get(user)
                checkRevision(current, expected)
                val publishedAt = maxOf(System.currentTimeMillis(), (current.getLong("last_sync") ?: 0L) + 1L)
                changes.forEach { change ->
                    val row = backup.collection(change.collection).document(change.id)
                    if (change.fields == null) transaction.delete(row) else transaction.set(row, change.fields)
                }
                // Rows, deletions, profile, hashes and revision become visible together.
                // Replace metadata so removing a profile also removes its old v3 hash.
                transaction.set(backup, metadata(data, expected, publishedAt))
                transaction.set(user, rootFields(data, email, backup.id, publishedAt), SetOptions.merge())
                cloudRevision(backup.id, publishedAt, expected.legacyFingerprint)
            }.awaitBackup()
            return revision
        }
        val backupId = UUID.randomUUID().toString()
        val backup = user.collection("backups").document(backupId)
        val writes = buildList {
            data.exercises.forEach { add(backup.collection("exercises").document(it.id.toString()) to it.cloudFields()) }
            data.records.forEach { add(backup.collection("records").document(it.id.toString()) to it.cloudFields()) }
            data.goals.forEach { add(backup.collection("goals").document(it.id) to it.cloudFields()) }
        }
        // The active pointer is only published after every chunk has succeeded.
        writes.chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { (ref, fields) -> batch.set(ref, fields) }
            batch.commit().awaitBackup()
        }
        backup.set(metadata(data, expected, System.currentTimeMillis())).awaitBackup()
        val revision = firestore.runTransaction { transaction ->
            val current = transaction.get(user)
            checkRevision(current, expected)
            val publishedAt = maxOf(System.currentTimeMillis(), (current.getLong("last_sync") ?: 0L) + 1L)
            transaction.set(user, rootFields(data, email, backupId, publishedAt), SetOptions.merge())
            // Only retire the known superseded snapshot. Historical archives and
            // divergent legacy backups are preserved; never sweep arbitrary IDs.
            if (!expected.requiresLegacyReview && expected.activeBackupId != null) {
                transaction.update(user, "retired_backups", FieldValue.arrayUnion(expected.activeBackupId))
            }
            cloudRevision(backupId, publishedAt, expected.legacyFingerprint)
        }.awaitBackup()
        return revision
    }

    private fun checkRevision(current: com.google.firebase.firestore.DocumentSnapshot, expected: CloudBackup) {
        if (cloudRevision(current.getString("active_backup"), current.getLong("last_sync"), expected.legacyFingerprint) != expected.revision) {
            throw CloudChangedException()
        }
    }

    private fun metadata(data: WorkoutSnapshot, expected: CloudBackup, updatedAt: Long): Map<String, Any?> = mapOf(
        "fingerprint" to data.legacyFingerprint(),
        "fingerprint_v2" to data.copy(currentBodyweightKg = null).fingerprint(),
        "created_at" to updatedAt,
        "legacy_fingerprint" to expected.legacyFingerprint,
        "legacy_fingerprint_v2" to expected.legacyFingerprintV2
    ) + data.profileBackupFields()

    private fun rootFields(data: WorkoutSnapshot, email: String?, backupId: String, publishedAt: Long) = mapOf(
        "active_backup" to backupId, "email" to (email ?: "Utilisateur"),
        "last_sync" to publishedAt, "has_data" to !data.isEmpty,
        "counts" to mapOf("exercises" to data.exercises.size, "records" to data.records.size, "goals" to data.goals.size)
    )

    suspend fun reclaimRetiredBackups(uid: String) {
        val user = firestore.collection("users").document(uid)
        try {
            val root = user.get(Source.SERVER).awaitBackup()
            val retired = (root.get("retired_backups") as? List<*>)?.filterIsInstance<String>().orEmpty()
            retired.take(3).forEach { id ->
                if (id == root.getString("active_backup")) return@forEach
                val backup = user.collection("backups").document(id)
                for (collection in listOf("exercises", "records", "goals")) {
                    while (true) {
                        val rows = backup.collection(collection).limit(400).get(Source.SERVER).awaitBackup().documents
                        if (rows.isEmpty()) break
                        firestore.runTransaction { transaction ->
                            val current = transaction.get(user)
                            check(current.getString("active_backup") != id && (current.get("retired_backups") as? List<*>)?.contains(id) == true)
                            rows.forEach { transaction.delete(it.reference) }
                        }.awaitBackup()
                    }
                }
                // Deleting a parent never deletes its subcollections in Firestore.
                firestore.runTransaction { transaction ->
                    val current = transaction.get(user)
                    check(current.getString("active_backup") != id && (current.get("retired_backups") as? List<*>)?.contains(id) == true)
                    transaction.delete(backup)
                    transaction.update(user, "retired_backups", FieldValue.arrayRemove(id))
                }.awaitBackup()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // A confirmed upload remains successful if optional reclamation fails.
            // Its queue is durable and will be retried on the next upload.
        }
    }
}

private suspend fun <T> Task<T>.awaitBackup(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { if (continuation.isActive) continuation.resume(it) }
    addOnFailureListener { if (continuation.isActive) continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}
