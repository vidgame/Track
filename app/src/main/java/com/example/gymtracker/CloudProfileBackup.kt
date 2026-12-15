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

/** Champ du document racine : versionCode minimal de l'app pour synchroniser le compte. */
internal const val MIN_APP_VERSION_FIELD = "min_app_version"

/** Champ des métadonnées de sauvegarde : versionCode de l'app qui l'a écrite. */
internal const val APP_VERSION_FIELD = "app_version"

/** Première version qui conserve le RIR / RPE du mode pro (1.3 : 1 × 10000 + 3 × 100). */
internal const val PRO_MODE_MIN_APP_VERSION = 10_300

/** Version minimale qu'exigent les données publiées : 0 tant qu'une ancienne version ne perd rien. */
internal fun requiredAppVersion(data: WorkoutSnapshot): Long =
    if (data.hasEffort) PRO_MODE_MIN_APP_VERSION.toLong() else 0L

/**
 * Champ à fusionner dans le document racine pour relever la version minimale. Rien n'est écrit si
 * [stored] suffit déjà : la valeur ne baisse jamais (les règles Firestore le refusent), et un
 * compte sans RIR / RPE n'exige rien, pour ne pas bloquer ses appareils en ancienne version.
 */
internal fun minAppVersionUpdate(data: WorkoutSnapshot, stored: Long?): Map<String, Any> {
    val required = requiredAppVersion(data)
    return if (required > (stored ?: 0L)) mapOf(MIN_APP_VERSION_FIELD to required) else emptyMap()
}

/** Le compte demande une version plus récente que [BuildConfig.VERSION_CODE]. */
internal class AppUpdateRequiredException : IllegalStateException(
    tr("Ce compte utilise des fonctions d'une version plus récente de Track. Mets l'app à jour pour synchroniser.")
)

/** Lève [AppUpdateRequiredException] si [required] (min_app_version du compte) dépasse [current]. */
internal fun checkAppVersion(required: Long?, current: Int = BuildConfig.VERSION_CODE) {
    if ((required ?: 0L) > current) throw AppUpdateRequiredException()
}
