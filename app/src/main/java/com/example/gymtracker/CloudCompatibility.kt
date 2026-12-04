package com.example.gymtracker

internal data class CloudBackup(
    val snapshot: WorkoutSnapshot,
    val revision: String,
    val legacyFingerprint: String = "",
    val requiresLegacyReview: Boolean = false,
    val legacyFingerprintV2: String = "",
    val activeBackupId: String? = null
)

internal fun cloudRevision(active: String?, lastSync: Long?, legacyFingerprint: String): String =
    "${if (active == null) "legacy" else "snapshot:$active"}:${lastSync ?: 0L}:$legacyFingerprint"

internal fun selectCloudBackup(
    versioned: WorkoutSnapshot?, legacy: WorkoutSnapshot, active: String?,
    lastSync: Long?, savedLegacyFingerprint: String?
): CloudBackup {
    val fingerprint = legacy.fingerprint()
    val legacyChanged = versioned != null && if (savedLegacyFingerprint != null) {
        !legacy.matchesStoredFingerprint(savedLegacyFingerprint)
    } else {
        // Backups made before this marker existed cannot prove the legacy data
        // is unchanged. Ask for a choice when the two copies differ.
        versioned.withoutFavorites().fingerprint() != fingerprint
    }
    return CloudBackup(
        snapshot = if (legacyChanged || versioned == null) legacy else versioned,
        // Keep the historical revision format stable for already installed clients.
        revision = cloudRevision(active, lastSync, legacy.legacyFingerprint()),
        legacyFingerprint = legacy.legacyFingerprint(),
        requiresLegacyReview = legacyChanged,
        legacyFingerprintV2 = fingerprint,
        activeBackupId = active
    )
}
