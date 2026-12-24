package com.example.gymtracker

import org.json.JSONArray
import org.json.JSONObject

// Copies gardées sur le téléphone avant que des données soient remplacées. Chacune occupe trois lignes de
// account_state : les séances (before_restore:<date>), les préférences (…:preferences) et une petite fiche
// (…:info) qui dit à quel compte elle appartient et ce qu'elle contient, sans relire toute la copie.

private const val COPY_PREFIX = "before_restore:"
private const val COPY_INFO = ":info"

internal enum class RestoreCopyOrigin {
    /** Données du téléphone avant une synchronisation automatique. */
    AUTOMATIC,
    /** Données du téléphone, remplacées à la demande de l'utilisateur. */
    PHONE,
    /** Sauvegarde cloud remplacée par le téléphone à la demande de l'utilisateur. */
    CLOUD
}

/** Ce que contient une version des données, pour la reconnaître avant de choisir. */
internal data class DataSummary(val exercises: Int, val records: Int, val goals: Int, val lastRecordAt: Long?)

internal fun WorkoutSnapshot.summary() = DataSummary(exercises.size, records.size, goals.size, records.maxOfOrNull { it.date })

/** Les deux versions entre lesquelles choisir quand la fusion est impossible. */
internal data class SyncConflictContents(val phone: DataSummary, val cloud: DataSummary)

internal data class RestoreCopy(val at: Long, val origin: RestoreCopyOrigin, val contents: DataSummary)

private data class CopyInfo(val owner: String, val origin: RestoreCopyOrigin, val contents: DataSummary, val fingerprint: String?)

internal fun restoreCopyInfo(owner: String, origin: RestoreCopyOrigin, contents: DataSummary, fingerprint: String? = null): String = JSONObject()
    .put("owner", owner).put("origin", origin.name)
    .put("exercises", contents.exercises).put("records", contents.records).put("goals", contents.goals)
    .apply { contents.lastRecordAt?.let { put("lastRecordAt", it) } }
    .apply { fingerprint?.let { put("fingerprint", it) } }
    .toString()

private fun parseCopyInfo(raw: String?): CopyInfo? = raw?.let {
    runCatchingCancellable {
        val json = JSONObject(it)
        CopyInfo(json.getString("owner"), RestoreCopyOrigin.valueOf(json.getString("origin")),
            DataSummary(json.getInt("exercises"), json.getInt("records"), json.getInt("goals"),
                if (json.has("lastRecordAt")) json.getLong("lastRecordAt") else null),
            if (json.has("fingerprint")) json.getString("fingerprint") else null)
    }.getOrNull()
}

private fun copyTimestamp(key: String): Long? = key.removePrefix(COPY_PREFIX).substringBefore(':').toLongOrNull()

/**
 * Copies à effacer. Les copies demandées par l'utilisateur sont comptées à part, pour chaque compte :
 * quelques synchronisations automatiques ne font pas disparaître la version qu'il vient de remplacer.
 */
internal fun staleRestoreCopies(values: Map<String, String?>): List<String> = values.keys.groupBy { key ->
    val at = copyTimestamp(key)
    parseCopyInfo(values["$COPY_PREFIX$at$COPY_INFO"])?.let { it.owner to (it.origin == RestoreCopyOrigin.AUTOMATIC) }
}.values.flatMap { staleRestoreBackupKeys(it) }

/** Copies que le compte [owner] peut récupérer, de la plus récente à la plus ancienne. */
internal suspend fun WorkoutDao.restoreCopiesOf(owner: String): List<RestoreCopy> {
    val otherAccounts = archivedAccountKeys().any { it != "workouts:$owner" && it != "workouts:$GUEST_ACCOUNT" }
    return restoreBackupKeys().mapNotNull(::copyTimestamp).distinct().sortedDescending().mapNotNull { at ->
        val info = parseCopyInfo(accountValue("$COPY_PREFIX$at$COPY_INFO"))
        when {
            info != null -> info.takeIf { it.owner == owner }?.let { RestoreCopy(at, it.origin, it.contents) }
            // Copie d'une ancienne version, sans nom de compte : proposée seulement si un seul compte a servi ici.
            otherAccounts -> null
            else -> runCatchingCancellable { readRestoreCopy(at) }.getOrNull()?.let { RestoreCopy(at, RestoreCopyOrigin.AUTOMATIC, it.summary()) }
        }
    }.filter { it.contents.exercises + it.contents.records + it.contents.goals > 0 }
}

/**
 * Garde la sauvegarde cloud que l'utilisateur a choisi de remplacer, sauf si elle est vide. Déjà gardée (nouvel essai,
 * ou même contenu remplacé une deuxième fois), sa copie est renouvelée : elle redevient la plus récente.
 */
internal suspend fun WorkoutDao.keepReplacedCloud(owner: String, cloud: WorkoutSnapshot) {
    if (cloud.isEmpty) return
    val fingerprint = cloud.fingerprint()
    val same = restoreBackupKeys().filter { it.endsWith(COPY_INFO) }.filter { key ->
        parseCopyInfo(accountValue(key))?.let { it.owner == owner && it.origin == RestoreCopyOrigin.CLOUD && it.fingerprint == fingerprint } == true
    }.mapNotNull(::copyTimestamp)
    saveRestoreCopy(cloud.toJson(), "{}", restoreCopyInfo(owner, RestoreCopyOrigin.CLOUD, cloud.summary(), fingerprint), renewed = same)
}

/** Contenu complet d'une copie. Celles du téléphone gardent objectifs, favoris et poids dans leurs préférences. */
internal suspend fun WorkoutDao.readRestoreCopy(at: Long): WorkoutSnapshot {
    val workouts = WorkoutSnapshot.fromJson(accountValue("$COPY_PREFIX$at") ?: error(tr("Cette copie n'existe plus.")))
    if (parseCopyInfo(accountValue("$COPY_PREFIX$at$COPY_INFO"))?.origin == RestoreCopyOrigin.CLOUD) return workouts
    val preferences = JSONObject(accountValue("$COPY_PREFIX$at:preferences") ?: "{}")
    val favorites = preferences.keys().asSequence().filter { it.startsWith("fav_") && preferences.optBoolean(it) }
        .mapNotNull { it.removePrefix("fav_").toIntOrNull() }.toSet()
    return workouts.copy(
        goals = preferences.optString("goals_data").takeIf { it.isNotBlank() }?.let(::parseGoals).orEmpty(),
        currentBodyweightKg = if (preferences.has("bodyweight_kg")) preferences.getDouble("bodyweight_kg").toFloat() else null
    ).let { it.copy(favoriteRecordIds = it.existingFavorites(favorites)) }
}

internal fun parseGoals(raw: String): List<Goal> {
    val array = JSONArray(raw)
    return (0 until array.length()).map { index ->
        val goal = array.getJSONObject(index)
        Goal(
            id = goal.getString("id"),
            name = goal.getString("name"),
            targetWeight = goal.optDouble("targetWeight", goal.optDouble("target", 0.0)).toFloat(),
            targetReps = goal.optInt("targetReps", 1),
            isCompleted = goal.optBoolean("completed", false),
            linkedExerciseId = if (goal.has("linkedExoId")) goal.optInt("linkedExoId") else null,
            autoValidate = goal.optBoolean("autoValidate", true),
            exactMatch = goal.optBoolean("exactMatch", false)
        )
    }
}
