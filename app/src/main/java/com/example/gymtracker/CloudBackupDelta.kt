package com.example.gymtracker

/** A null payload deletes a row. The cloud keeps its existing, reader-compatible layout. */
internal data class CloudRowChange(val collection: String, val id: String, val fields: Map<String, Any?>?)

internal fun cloudRowChanges(before: WorkoutSnapshot, after: WorkoutSnapshot): List<CloudRowChange> = buildList {
    fun diff(collection: String, old: Map<String, Map<String, Any?>>, new: Map<String, Map<String, Any?>>) {
        new.forEach { (id, fields) -> if (old[id] != fields) add(CloudRowChange(collection, id, fields)) }
        old.keys.filterNot(new::containsKey).forEach { add(CloudRowChange(collection, it, null)) }
    }
    diff("exercises", before.exercises.associate { it.id.toString() to it.cloudFields() }, after.exercises.associate { it.id.toString() to it.cloudFields() })
    diff("records", before.records.associate { it.id.toString() to it.cloudFields() }, after.records.associate { it.id.toString() to it.cloudFields() })
    diff("goals", before.goals.associate { it.id to it.cloudFields() }, after.goals.associate { it.id to it.cloudFields() })
}

// Leave room for the root and metadata writes and for Firestore's request/index overhead.
internal fun canUpdateBackupInPlace(remote: CloudBackup, changes: List<CloudRowChange>): Boolean =
    remote.activeBackupId != null && !remote.requiresLegacyReview && changes.size <= 400 &&
        changes.sumOf { change ->
            256L + change.id.toByteArray(Charsets.UTF_8).size +
                (change.fields?.entries?.sumOf { (key, value) ->
                    key.toByteArray(Charsets.UTF_8).size.toLong() + (value?.toString()?.toByteArray(Charsets.UTF_8)?.size ?: 1)
                } ?: 0L)
        } <= 4L * 1024 * 1024
