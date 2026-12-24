package com.example.gymtracker

internal enum class SyncDecision { UP_TO_DATE, UPLOAD, DOWNLOAD, CONFLICT }

internal fun decideSync(
    local: WorkoutSnapshot, remote: CloudBackup, baseline: String?, previousFingerprint: String?,
    overwriteRevision: String? = null
): SyncDecision {
    val fingerprint = local.fingerprint()
    return when {
        remote.requiresLegacyReview && baseline != remote.revision && overwriteRevision != remote.revision -> SyncDecision.CONFLICT
        fingerprint == remote.snapshot.fingerprint() -> SyncDecision.UP_TO_DATE
        // Upgrade an old backup without losing a locally entered profile weight.
        remote.snapshot.currentBodyweightKg == null && local.currentBodyweightKg != null &&
            local.copy(currentBodyweightKg = null).fingerprint() == remote.snapshot.fingerprint() -> SyncDecision.UPLOAD
        // Upgrade an old backup (no favorites field) without losing local favorites.
        remote.snapshot.favoriteRecordIds == null && !local.favoriteRecordIds.isNullOrEmpty() &&
            local.withoutFavorites().let {
                if (remote.snapshot.currentBodyweightKg == null) it.copy(currentBodyweightKg = null) else it
            }.fingerprint() == remote.snapshot.fingerprint() -> SyncDecision.UPLOAD
        local.isEmpty && baseline == null -> SyncDecision.DOWNLOAD
        overwriteRevision == remote.revision -> SyncDecision.UPLOAD
        remote.snapshot.isEmpty && baseline == null -> SyncDecision.UPLOAD
        baseline == remote.revision -> SyncDecision.UPLOAD
        previousFingerprint == fingerprint -> SyncDecision.DOWNLOAD
        // Before profile backups existed, the baseline covered only workouts.
        // Such a download keeps the local profile; it cannot overwrite its weight.
        remote.snapshot.currentBodyweightKg == null && previousFingerprint == local.copy(currentBodyweightKg = null).fingerprint() -> SyncDecision.DOWNLOAD
        // A baseline made before favorites were synchronized only covered the workouts:
        // local favorites alone are not a conflict, the download merges them.
        previousFingerprint != null && !favoritesWereSynced(previousFingerprint) &&
            (previousFingerprint == local.withoutFavorites().fingerprint() ||
                (remote.snapshot.currentBodyweightKg == null &&
                    previousFingerprint == local.withoutFavorites().copy(currentBodyweightKg = null).fingerprint())) -> SyncDecision.DOWNLOAD
        else -> SyncDecision.CONFLICT
    }
}
