package com.example.gymtracker

/** Optional snapshot metadata. Absence means an older backup, never a request to clear the profile. */
internal fun WorkoutSnapshot.profileBackupFields(): Map<String, Any> {
    validate()
    val profile = currentBodyweightKg?.let {
        mapOf("currentBodyweightKg" to it.toDouble(), "fingerprint_v3" to withoutEffort().withoutFavorites().fingerprint())
    } ?: emptyMap()
    // Always published (even empty) so that removing the last favorite is synchronized too.
    val favorites = favoriteRecordIds.orEmpty().sorted()
    return profile + mapOf(FAVORITES_FIELD to favorites) +
        (if (favorites.isEmpty()) emptyMap() else mapOf("fingerprint_v4" to withoutEffort().fingerprint())) +
        // RIR / RPE : empreinte séparée, les anciennes versions vérifient les précédentes sans les connaître.
        (if (hasEffort) mapOf("fingerprint_v5" to fingerprint()) else emptyMap())
}

/** Champ des métadonnées de sauvegarde listant les séries favorites. */
internal const val FAVORITES_FIELD = "favorite_record_ids"
internal const val MAX_CLOUD_FAVORITES = 20_000

internal fun WorkoutSnapshot.withCloudProfile(fields: Map<String, Any?>): WorkoutSnapshot {
    val value = fields["currentBodyweightKg"]
    require(value == null || value is Number) { tr("Sauvegarde : poids du profil invalide.") }
    val weight = (value as? Number)?.toFloat()
    require(weight == null || (weight.isFinite() && weight >= 0f)) { tr("Sauvegarde : poids du profil invalide.") }
    val rawFavorites = fields[FAVORITES_FIELD]
    require(rawFavorites == null || rawFavorites is List<*>) { tr("Sauvegarde : favoris invalides.") }
    val favorites = (rawFavorites as? List<*>)?.map { id ->
        require(id is Number) { tr("Sauvegarde : favori invalide.") }
        try { id.toString().toBigDecimal().intValueExact() } catch (e: ArithmeticException) {
            throw IllegalArgumentException(tr("Sauvegarde : favori invalide."), e)
        }
    }
    return copy(currentBodyweightKg = weight, favoriteRecordIds = favorites?.let(::existingFavorites))
}

/** Favoris limités aux séries présentes : un favori orphelin n'est jamais publié ni restauré. */
internal fun WorkoutSnapshot.existingFavorites(ids: Collection<Int>): Set<Int> {
    val recordIds = records.mapTo(HashSet()) { it.id }
    return ids.filterTo(sortedSetOf()) { it in recordIds }
}

/** Marqueur du document racine : posé dès qu'un RIR / RPE est publié, jamais retiré par l'app. */
internal const val PRO_MODE_SYNC_FIELD = "pro_mode_sync"

/**
 * Version minimale du mode pro : une fois le marqueur posé, les règles Firestore refusent les
 * sauvegardes des versions qui ne conservent pas le RIR / RPE. Sans effort, rien n'est écrit,
 * pour ne pas bloquer les anciennes versions d'un compte qui n'utilise pas le mode pro.
 */
internal fun proModeRootFields(data: WorkoutSnapshot): Map<String, Any> =
    if (data.hasEffort) mapOf(PRO_MODE_SYNC_FIELD to true) else emptyMap()
