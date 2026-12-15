package com.example.gymtracker

import kotlinx.coroutines.tasks.await

import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Une ancienne sauvegarde ne s'efface que si elle est retirée et n'est pas la sauvegarde active. */
internal fun canReclaimBackup(id: String, activeBackup: String?, retiredBackups: List<*>?): Boolean =
    id.isNotBlank() && id != activeBackup && retiredBackups?.contains(id) == true

/**
 * Identifiant d'une nouvelle préparation : l'heure de création en préfixe permet de savoir,
 * sans lecture supplémentaire, qu'une préparation est abandonnée (application tuée pendant
 * l'envoi, coupure réseau…). Moins de 64 caractères, comme l'exigent les règles.
 */
internal fun newPreparationId(now: Long = System.currentTimeMillis()): String = "$now-${UUID.randomUUID()}"

/** Heure de création d'une préparation, ou null pour un identifiant d'ancienne version (UUID seul). */
internal fun preparationStartedAt(id: String): Long? {
    val prefix = id.substringBefore('-', missingDelimiterValue = "")
    return if (prefix.length == 13) prefix.toLongOrNull() else null
}

/** Une publication dure au plus une minute : au-delà d'une heure, la préparation est abandonnée. */
internal const val ABANDONED_PREPARATION_MS = 60 * 60 * 1000L

/**
 * Préparations à retirer : abandonnées depuis plus d'une heure et jamais activées.
 * Les identifiants d'anciennes versions, sans date, ne sont jamais touchés : une
 * publication en cours sur un autre appareil ne doit pas perdre ses lignes.
 */
internal fun abandonedPreparations(pending: List<*>?, activeBackup: String?, now: Long): List<String> =
    pending.orEmpty().filterIsInstance<String>().filter { id ->
        id != activeBackup && preparationStartedAt(id)?.let { now - it > ABANDONED_PREPARATION_MS } == true
    }

internal class CloudChangedException : IllegalStateException(tr("La sauvegarde cloud a changé. Relance la synchronisation."))

internal data class PublishedBackup(val revision: String, val root: CloudRootRevision)

internal class CloudBackupStore(private val firestore: FirebaseFirestore) : CloudStore {
    /** Documents lus hors transactions depuis la création du store, pour mesurer le coût d'une synchronisation (#3). */
    private val documentReads = java.util.concurrent.atomic.AtomicLong()
    override fun documentReads(): Long = documentReads.get()

    private suspend fun DocumentReference.readServer(): DocumentSnapshot =
        get(Source.SERVER).await().also { documentReads.incrementAndGet() }

    // Firestore facture au moins une lecture par requête, même vide.
    private suspend fun Query.readServer(): QuerySnapshot =
        get(Source.SERVER).await().also { documentReads.addAndGet(maxOf(1, it.size()).toLong()) }

    /** Une seule lecture : suffit pour savoir si le cloud a changé depuis la dernière synchronisation. */
    override suspend fun readRoot(uid: String): CloudRootRevision {
        val root = firestore.collection("users").document(uid).readServer()
        checkAppVersion(root.getLong(MIN_APP_VERSION_FIELD))
        return CloudRootRevision(root.getString("active_backup"), root.getLong("last_sync"))
    }

    suspend fun read(uid: String): CloudBackup = readWithRoot(uid).second

    override suspend fun readWithRoot(uid: String): Pair<CloudRootRevision, CloudBackup> {
        val user = firestore.collection("users").document(uid)
        val root = user.readServer()
        checkAppVersion(root.getLong(MIN_APP_VERSION_FIELD))
        val active = root.getString("active_backup")
        suspend fun rows(parent: com.google.firebase.firestore.DocumentReference, collection: String) = parent.collection(collection).readServer()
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
            val metadata = parent.readServer()
            val snapshot = workouts.withCloudProfile(metadata.data.orEmpty())
            check(snapshot.currentBodyweightKg == null || metadata.getString("fingerprint_v3") != null) { tr("Sauvegarde cloud du profil incomplète.") }
            check(snapshot.favoriteRecordIds.isNullOrEmpty() || metadata.getString("fingerprint_v4") != null) { tr("Sauvegarde cloud des favoris incomplète.") }
            // Pas de contrôle « RIR / RPE sans fingerprint_v5 » : une ancienne version qui publie en place
            // garde les séries qu'elle n'a pas modifiées (avec leur RIR / RPE) mais remplace les métadonnées
            // sans fingerprint_v5. Les empreintes v4/v3/v2 ignorent le RIR / RPE et vérifient le reste.
            check(snapshot.matchesStoredFingerprint(metadata.getString("fingerprint_v5") ?: metadata.getString("fingerprint_v4") ?: metadata.getString("fingerprint_v3") ?: metadata.getString("fingerprint_v2") ?: metadata.getString("fingerprint"))) { tr("Sauvegarde cloud incomplète.") }
            savedLegacyFingerprint = metadata.getString("legacy_fingerprint_v2") ?: metadata.getString("legacy_fingerprint")
            snapshot
        } else null
        // Check stability for versioned reads as well: old clients still update
        // last_sync when writing the historical collections.
        val latest = user.readServer()
        if (latest.getString("active_backup") != active || latest.getLong("last_sync") != root.getLong("last_sync")) {
            throw CloudChangedException()
        }
        return CloudRootRevision(active, root.getLong("last_sync")) to
            selectCloudBackup(versioned, legacy, active, root.getLong("last_sync"), savedLegacyFingerprint)
    }

    override suspend fun publish(uid: String, data: WorkoutSnapshot, expected: CloudBackup): PublishedBackup {
        data.validate()
        val user = firestore.collection("users").document(uid)
        val changes = cloudRowChanges(expected.snapshot, data)
        if (canUpdateBackupInPlace(expected, changes)) {
            val backup = user.collection("backups").document(checkNotNull(expected.activeBackupId))
            val revision = firestore.runTransaction { transaction ->
                val current = transaction.get(user)
                checkRevision(current, expected)
                checkAppVersion(current.getLong(MIN_APP_VERSION_FIELD))
                val publishedAt = maxOf(System.currentTimeMillis(), (current.getLong("last_sync") ?: 0L) + 1L)
                changes.forEach { change ->
                    val row = backup.collection(change.collection).document(change.id)
                    if (change.fields == null) transaction.delete(row) else transaction.set(row, change.fields)
                }
                // Rows, deletions, profile, hashes and revision become visible together.
                // Replace metadata so removing a profile also removes its old v3 hash.
                transaction.set(backup, metadata(data, expected, publishedAt))
                transaction.set(user, rootFields(data, backup.id, publishedAt, current), SetOptions.merge())
                PublishedBackup(cloudRevision(backup.id, publishedAt, expected.legacyFingerprint), CloudRootRevision(backup.id, publishedAt))
            }.await()
            return revision
        }
        val backupId = newPreparationId()
        val backup = user.collection("backups").document(backupId)
        val writes = buildList {
            data.exercises.forEach { add(backup.collection("exercises").document(it.id.toString()) to it.cloudFields()) }
            data.records.forEach { add(backup.collection("records").document(it.id.toString()) to it.cloudFields()) }
            data.goals.forEach { add(backup.collection("goals").document(it.id) to it.cloudFields()) }
        }
        // The preparation is registered first: if it is abandoned, it can be reclaimed
        // instead of staying orphaned forever.
        user.set(mapOf("pending_backups" to FieldValue.arrayUnion(backupId)), SetOptions.merge()).await()
        val revision = try {
            // The active pointer is only published after every chunk has succeeded.
            writes.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { (ref, fields) -> batch.set(ref, fields) }
                batch.commit().await()
            }
            backup.set(metadata(data, expected, System.currentTimeMillis())).await()
            activate(user, data, expected, backupId)
        } catch (e: Exception) {
            // This device created the preparation: nobody else can activate it.
            withContext(NonCancellable) { retirePreparation(user, backupId) }
            throw e
        }
        return revision
    }

    private suspend fun activate(
        user: com.google.firebase.firestore.DocumentReference, data: WorkoutSnapshot, expected: CloudBackup, backupId: String
    ): PublishedBackup = firestore.runTransaction { transaction ->
            val current = transaction.get(user)
            checkRevision(current, expected)
            checkAppVersion(current.getLong(MIN_APP_VERSION_FIELD))
            val publishedAt = maxOf(System.currentTimeMillis(), (current.getLong("last_sync") ?: 0L) + 1L)
            transaction.set(user, rootFields(data, backupId, publishedAt, current), SetOptions.merge())
            transaction.update(user, "pending_backups", FieldValue.arrayRemove(backupId))
            // Only retire the known superseded snapshot. Historical archives and
            // divergent legacy backups are preserved; never sweep arbitrary IDs.
            if (!expected.requiresLegacyReview && expected.activeBackupId != null) {
                transaction.update(user, "retired_backups", FieldValue.arrayUnion(expected.activeBackupId))
            }
            PublishedBackup(cloudRevision(backupId, publishedAt, expected.legacyFingerprint), CloudRootRevision(backupId, publishedAt))
        }.await()

    private suspend fun retirePreparation(user: com.google.firebase.firestore.DocumentReference, backupId: String) {
        try {
            withTimeoutOrNull(10_000L) {
                firestore.runTransaction { transaction ->
                    val current = transaction.get(user)
                    if (current.getString("active_backup") != backupId) {
                        transaction.update(user, mapOf(
                            "pending_backups" to FieldValue.arrayRemove(backupId),
                            "retired_backups" to FieldValue.arrayUnion(backupId)
                        ))
                    }
                }.await()
            }
        } catch (_: Exception) {
            // Still listed in pending_backups; it never becomes active.
        }
    }

    private fun checkRevision(current: com.google.firebase.firestore.DocumentSnapshot, expected: CloudBackup) {
        if (cloudRevision(current.getString("active_backup"), current.getLong("last_sync"), expected.legacyFingerprint) != expected.revision) {
            throw CloudChangedException()
        }
    }

    private fun metadata(data: WorkoutSnapshot, expected: CloudBackup, updatedAt: Long): Map<String, Any?> = mapOf(
        "fingerprint" to data.legacyFingerprint(),
        "fingerprint_v2" to data.withoutEffort().withoutFavorites().copy(currentBodyweightKg = null).fingerprint(),
        "created_at" to updatedAt,
        "legacy_fingerprint" to expected.legacyFingerprint,
        "legacy_fingerprint_v2" to expected.legacyFingerprintV2,
        // Comparée par les règles à min_app_version : une version trop ancienne ne publie pas.
        APP_VERSION_FIELD to BuildConfig.VERSION_CODE.toLong()
    ) + data.profileBackupFields()

    // The e-mail is not needed in Firestore (it stays in Firebase Auth): remove old copies.
    // The time zone lets the PC companion assign sets to the right day.
    private fun rootFields(data: WorkoutSnapshot, backupId: String, publishedAt: Long, current: DocumentSnapshot) = mapOf(
        "active_backup" to backupId, "email" to FieldValue.delete(),
        "timezone" to java.time.ZoneId.systemDefault().id,
        "last_sync" to publishedAt, "has_data" to !data.isEmpty,
        "counts" to mapOf("exercises" to data.exercises.size, "records" to data.records.size, "goals" to data.goals.size)
    ) + minAppVersionUpdate(data, current.getLong(MIN_APP_VERSION_FIELD))

    /**
     * Deletes every document of the account: Firestore never deletes subcollections with
     * their parent, so each known subcollection is emptied first, in batches.
     */
    override suspend fun deleteAccountData(uid: String) {
        val user = firestore.collection("users").document(uid)
        suspend fun empty(collection: com.google.firebase.firestore.CollectionReference) {
            while (true) {
                val rows = collection.limit(400).readServer().documents
                if (rows.isEmpty()) return
                val batch = firestore.batch()
                rows.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }
        val backups = user.collection("backups").readServer().documents
        for (backup in backups) {
            for (collection in listOf("exercises", "records", "goals")) empty(backup.reference.collection(collection))
            backup.reference.delete().await()
        }
        for (collection in listOf("exercises", "records", "goals")) empty(user.collection(collection))
        user.collection("integrations").document("chatgpt").collection("context").document("current").delete().await()
        user.collection("integrations").document("chatgpt").delete().await()
        user.delete().await()
    }

    override suspend fun reclaimRetiredBackups(uid: String) {
        val user = firestore.collection("users").document(uid)
        try {
            var root = user.readServer()
            if (abandonedPreparations(root.get("pending_backups") as? List<*>, root.getString("active_backup"), System.currentTimeMillis()).isNotEmpty()) {
                // Une préparation abandonnée n'est jamais référencée : on la déplace vers les
                // sauvegardes retirées pour qu'elle soit effacée comme les autres.
                firestore.runTransaction { transaction ->
                    val current = transaction.get(user)
                    val abandoned = abandonedPreparations(current.get("pending_backups") as? List<*>, current.getString("active_backup"), System.currentTimeMillis())
                    if (abandoned.isNotEmpty()) transaction.update(user, mapOf(
                        "pending_backups" to FieldValue.arrayRemove(*abandoned.toTypedArray()),
                        "retired_backups" to FieldValue.arrayUnion(*abandoned.toTypedArray())
                    ))
                }.await()
                root = user.readServer()
            }
            val retired = (root.get("retired_backups") as? List<*>)?.filterIsInstance<String>().orEmpty()
            // Le passage est borné par le délai de l'appelant ; ce qui reste attend le suivant.
            retired.take(10).forEach { id ->
                if (!canReclaimBackup(id, root.getString("active_backup"), root.get("retired_backups") as? List<*>)) return@forEach
                val backup = user.collection("backups").document(id)
                for (collection in listOf("exercises", "records", "goals")) {
                    while (true) {
                        val rows = backup.collection(collection).limit(400).readServer().documents
                        if (rows.isEmpty()) break
                        firestore.runTransaction { transaction ->
                            val current = transaction.get(user)
                            check(canReclaimBackup(id, current.getString("active_backup"), current.get("retired_backups") as? List<*>))
                            rows.forEach { transaction.delete(it.reference) }
                        }.await()
                    }
                }
                // Deleting a parent never deletes its subcollections in Firestore.
                firestore.runTransaction { transaction ->
                    val current = transaction.get(user)
                    check(canReclaimBackup(id, current.getString("active_backup"), current.get("retired_backups") as? List<*>))
                    transaction.delete(backup)
                    transaction.update(user, "retired_backups", FieldValue.arrayRemove(id))
                }.await()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // A confirmed upload remains successful if optional reclamation fails.
            // Its queue is durable and will be retried on the next upload.
        }
    }
}

