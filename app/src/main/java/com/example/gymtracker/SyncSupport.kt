package com.example.gymtracker

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Favoris à conserver lors d'un téléchargement depuis le cloud : seulement ceux dont la
 * série existe encore avec le même identifiant, le même exercice et la même date.
 * Un identifiant réutilisé par une autre série (autre appareil) ne récupère pas le favori.
 */
internal fun preservedFavoriteIds(
    localRecords: List<Record>, remoteRecords: List<Record>, favorites: Set<Int>
): Set<Int> {
    if (favorites.isEmpty()) return emptySet()
    val local = localRecords.associateBy { it.id }
    val remote = remoteRecords.associateBy { it.id }
    return favorites.filterTo(mutableSetOf()) { id ->
        val before = local[id] ?: return@filterTo false
        val after = remote[id] ?: return@filterTo false
        before.exerciseId == after.exerciseId && before.date == after.date
    }
}

/**
 * Vrai si la dernière synchronisation couvrait déjà les favoris. L'empreinte v5 (RIR / RPE) est venue
 * après la v4 et les couvre aussi : sans elle, un favori retiré reviendrait dès qu'une série a un RIR ou un RPE.
 */
internal fun favoritesWereSynced(previousFingerprint: String?): Boolean =
    previousFingerprint != null && (previousFingerprint.startsWith("v4:") || previousFingerprint.startsWith("v5:"))

/**
 * Favoris après un téléchargement. Sans favoris dans le cloud (ancienne version), ceux du
 * téléphone sont conservés. Si la dernière synchronisation ne couvrait pas encore les favoris,
 * ceux du téléphone n'ont jamais été envoyés : ils sont ajoutés à ceux du cloud.
 * Sinon le cloud fait foi, y compris pour un favori retiré sur un autre appareil.
 */
internal fun restoredFavoriteIds(
    localRecords: List<Record>, remote: WorkoutSnapshot, localFavorites: Set<Int>, previousFingerprint: String?
): Set<Int> {
    val preserved = preservedFavoriteIds(localRecords, remote.records, localFavorites)
    val cloud = remote.favoriteRecordIds ?: return preserved
    return if (favoritesWereSynced(previousFingerprint)) cloud else cloud + preserved
}

/**
 * Favoris du cloud à reprendre avant une synchronisation, tant que cet appareil n'a jamais
 * synchronisé ses favoris (dernière empreinte antérieure à v4). Sans cela, un envoi depuis un
 * appareil mis à jour remplacerait les favoris posés sur un autre appareil.
 * Seules les séries identiques des deux côtés (identifiant, exercice, date) sont reprises.
 */
internal fun cloudFavoritesToAdopt(local: WorkoutSnapshot, remote: WorkoutSnapshot, previousFingerprint: String?): Set<Int> {
    if (favoritesWereSynced(previousFingerprint)) return emptySet()
    val cloud = remote.favoriteRecordIds.orEmpty()
    return preservedFavoriteIds(local.records, remote.records, cloud) - local.favoriteRecordIds.orEmpty()
}

/** Révision du document racine `users/{uid}`, lisible en une seule lecture. */
internal data class CloudRootRevision(val activeBackupId: String?, val lastSync: Long?)

/**
 * Dernière sauvegarde cloud connue de l'appareil. Si le document racine n'a pas changé
 * depuis, elle évite de relire toutes les lignes à chaque synchronisation.
 */
internal class CloudReadCache(private val directory: File) {
    private fun file(uid: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$name.json")
    }

    fun read(uid: String, root: CloudRootRevision): CloudBackup? = try { readOrNull(uid, root) } catch (_: Exception) { null }

    private fun readOrNull(uid: String, root: CloudRootRevision): CloudBackup? {
        val json = JSONObject(file(uid).takeIf { it.isFile }?.readText() ?: return null)
        val cachedRoot = CloudRootRevision(
            json.optString("activeBackupId").ifBlank { null },
            if (json.has("lastSync")) json.getLong("lastSync") else null
        )
        if (cachedRoot != root) return null
        val snapshot = WorkoutSnapshot.fromJson(json.getString("snapshot"))
        // Un cache altéré ou incomplet n'est jamais utilisé.
        if (snapshot.fingerprint() != json.getString("fingerprint")) return null
        return CloudBackup(
            snapshot = snapshot,
            revision = json.getString("revision"),
            legacyFingerprint = json.optString("legacyFingerprint"),
            requiresLegacyReview = json.optBoolean("requiresLegacyReview"),
            legacyFingerprintV2 = json.optString("legacyFingerprintV2"),
            activeBackupId = cachedRoot.activeBackupId
        )
    }

    fun write(uid: String, root: CloudRootRevision, backup: CloudBackup) {
        try {
            directory.mkdirs()
            val json = JSONObject()
                .put("activeBackupId", root.activeBackupId ?: "")
                .put("revision", backup.revision)
                .put("legacyFingerprint", backup.legacyFingerprint)
                .put("legacyFingerprintV2", backup.legacyFingerprintV2)
                .put("requiresLegacyReview", backup.requiresLegacyReview)
                .put("snapshot", backup.snapshot.toJson())
                .put("fingerprint", backup.snapshot.fingerprint())
            root.lastSync?.let { json.put("lastSync", it) }
            val target = file(uid)
            val temp = File(directory, target.name + ".tmp")
            temp.writeText(json.toString())
            if (!temp.renameTo(target)) {
                target.delete()
                temp.renameTo(target)
            }
        } catch (_: Exception) {
            // Le cache n'est qu'une optimisation : la prochaine synchronisation relira tout.
        }
    }

    fun clear(uid: String) {
        file(uid).delete()
    }
}
