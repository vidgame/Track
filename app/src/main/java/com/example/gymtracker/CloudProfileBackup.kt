package com.example.gymtracker

/** Optional snapshot metadata. Absence means an older backup, never a request to clear the profile. */
internal fun WorkoutSnapshot.profileBackupFields(): Map<String, Any> {
    validate()
    return currentBodyweightKg?.let { mapOf("currentBodyweightKg" to it.toDouble(), "fingerprint_v3" to fingerprint()) } ?: emptyMap()
}

internal fun WorkoutSnapshot.withCloudProfile(fields: Map<String, Any?>): WorkoutSnapshot {
    val value = fields["currentBodyweightKg"]
    require(value == null || value is Number) { "Sauvegarde : poids du profil invalide." }
    val weight = (value as? Number)?.toFloat()
    require(weight == null || (weight.isFinite() && weight >= 0f)) { "Sauvegarde : poids du profil invalide." }
    return copy(currentBodyweightKg = weight)
}
