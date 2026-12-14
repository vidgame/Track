package com.example.gymtracker

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

internal data class WorkoutSnapshot(
    val exercises: List<Exercise> = emptyList(),
    val records: List<Record> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val currentBodyweightKg: Float? = null,
    /**
     * Séries favorites. null : information absente (sauvegarde d'une version antérieure),
     * à ne pas confondre avec un ensemble vide publié par une version qui synchronise les favoris.
     */
    val favoriteRecordIds: Set<Int>? = null
) {
    /** Copie sans les champs ajoutés après les empreintes v2/v3, pour les lecteurs plus anciens. */
    fun withoutFavorites(): WorkoutSnapshot = copy(favoriteRecordIds = null)
    /** Copie sans RIR ni RPE (ajoutés après l'empreinte v4), pour les lecteurs plus anciens. */
    fun withoutEffort(): WorkoutSnapshot =
        if (!hasEffort) this else copy(records = records.map { it.copy(rir = null, rpe = null) })
    val hasEffort: Boolean get() = records.any { it.rir != null || it.rpe != null }
    val isEmpty: Boolean get() = exercises.isEmpty() && records.isEmpty() && goals.isEmpty() && (currentBodyweightKg ?: 0f) == 0f

    fun validate() {
        require(currentBodyweightKg == null || (currentBodyweightKg.isFinite() && currentBodyweightKg >= 0f)) {
            tr("Sauvegarde : poids du profil invalide.")
        }
        require(exercises.map { it.id }.distinct().size == exercises.size) { tr("Sauvegarde : identifiants d'exercices en double.") }
        require(records.map { it.id }.distinct().size == records.size) { tr("Sauvegarde : identifiants de séries en double.") }
        require(goals.map { it.id }.distinct().size == goals.size) { tr("Sauvegarde : identifiants d'objectifs en double.") }
        // Validate storage integrity here, not the rules for NEW user input. Older
        // versions accepted zero repetitions, signed weights and orphaned records.
        // Keep those historical values intact instead of blocking the entire backup.
        exercises.forEach { exercise ->
            require(exercise.id > 0) { tr("Sauvegarde : identifiant invalide pour l'exercice « %s ».", exercise.name) }
            require(exercise.bodyweightKg.isFinite()) { tr("Sauvegarde : poids du corps invalide pour l'exercice « %s ».", exercise.name) }
        }
        records.forEach { record ->
            require(record.id > 0) { tr("Sauvegarde : identifiant invalide pour une série de l'exercice %s.", record.exerciseId) }
            require(record.weight.isFinite() && record.bodyweightKg.isFinite()) { tr("Sauvegarde : poids invalide dans la série %s (exercice %s).", record.id, record.exerciseId) }
            require(record.rir == null || record.rir in 0..MAX_RIR) { tr("Sauvegarde : RIR invalide dans la série %s (exercice %s).", record.id, record.exerciseId) }
            require(record.rpe == null || isValidRpe(record.rpe)) { tr("Sauvegarde : RPE invalide dans la série %s (exercice %s).", record.id, record.exerciseId) }
            require(record.rir == null || record.rpe == null) { tr("Sauvegarde : RIR et RPE à la fois dans la série %s (exercice %s).", record.id, record.exerciseId) }
        }
        favoriteRecordIds?.let { favorites ->
            require(favorites.size <= MAX_CLOUD_FAVORITES) { tr("Sauvegarde : trop de favoris.") }
            val recordIds = records.mapTo(HashSet()) { it.id }
            require(favorites.all { it in recordIds }) { tr("Sauvegarde : favori sans série correspondante.") }
        }
        goals.forEach { goal ->
            require(goal.id.isNotBlank()) { tr("Sauvegarde : identifiant manquant pour l'objectif « %s ».", goal.name) }
            require(goal.targetWeight.isFinite()) { tr("Sauvegarde : poids invalide pour l'objectif « %s ».", goal.name) }
        }
    }

    fun toJson(): String = JSONObject()
        .put("exercises", JSONArray(exercises.sortedBy { it.id }.map { JSONObject(it.cloudFields()) }))
        .put("records", JSONArray(records.sortedBy { it.id }.map { JSONObject(it.cloudFields()) }))
        .put("goals", JSONArray(goals.sortedBy { it.id }.map { JSONObject(it.cloudFields()) }))
        .apply { currentBodyweightKg?.let { put("currentBodyweightKg", it.toDouble()) } }
        .apply { favoriteRecordIds?.let { put("favoriteRecordIds", JSONArray(it.sorted())) } }
        .toString()

    // Explicit field order makes this stable across JSON implementations and list ordering.
    fun fingerprint(): String = fingerprint(version = 2)

    fun legacyFingerprint(): String = fingerprint(version = 1)

    fun matchesStoredFingerprint(stored: String?): Boolean = when {
        stored == null -> false
        stored.startsWith("v5:") -> stored == fingerprint()
        stored.startsWith("v4:") -> stored == withoutEffort().fingerprint()
        stored.startsWith("v3:") -> stored == withoutEffort().withoutFavorites().fingerprint()
        stored.startsWith("v2:") -> stored == withoutEffort().withoutFavorites().copy(currentBodyweightKg = null).fingerprint()
        else -> stored == legacyFingerprint()
    }

    private fun fingerprint(version: Int): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun field(value: Any?) {
            val encoded = if (version == 2 && value is Float) {
                java.lang.Float.floatToIntBits(value).toUInt().toString(16).padStart(8, '0')
            } else value?.toString() ?: if (version == 1) "<null>" else ""
            val bytes = encoded.toByteArray(Charsets.UTF_8)
            val type = if (version == 1) "" else when (value) {
                null -> "n"
                is String -> "s"
                is Float -> "f"
                is Boolean -> "b"
                else -> "i"
            }
            digest.update("$type${bytes.size}:".toByteArray(Charsets.UTF_8))
            digest.update(bytes)
        }
        field("exercises")
        exercises.sortedBy { it.id }.forEach { e ->
            listOf(e.id, e.name, e.category, e.isBodyweight, e.bodyweightKg).forEach(::field)
        }
        field("records")
        records.sortedBy { it.id }.forEach { r ->
            listOf(r.id, r.exerciseId, r.date, r.weight, r.reps, r.bodyweightKg, r.note).forEach(::field)
        }
        field("goals")
        goals.sortedBy { it.id }.forEach { g ->
            listOf(g.id, g.name, g.targetWeight, g.targetReps, g.isCompleted,
                g.linkedExerciseId, g.autoValidate, g.exactMatch).forEach(::field)
        }
        // v3 covers the optional profile. Keep v1/v2 workout hashes for older readers.
        if (version == 2 && currentBodyweightKg != null) {
            field("currentBodyweightKg")
            field(currentBodyweightKg)
        }
        // v4 covers the favorites. Without favorites the hash stays identical to v2/v3.
        val favorites = favoriteRecordIds.orEmpty().sorted()
        if (version == 2 && favorites.isNotEmpty()) {
            field("favoriteRecordIds")
            favorites.forEach(::field)
        }
        // v5 covers the RIR and the RPE. Without either the hash stays identical to v2/v3/v4.
        val rirRecords = records.filter { it.rir != null }.sortedBy { it.id }
        if (version == 2 && rirRecords.isNotEmpty()) {
            field("rir")
            rirRecords.forEach { field(it.id); field(it.rir) }
        }
        val rpeRecords = records.filter { it.rpe != null }.sortedBy { it.id }
        if (version == 2 && rpeRecords.isNotEmpty()) {
            field("rpe")
            rpeRecords.forEach { field(it.id); field(it.rpe) }
        }
        val prefix = when {
            version == 1 -> ""
            rirRecords.isNotEmpty() || rpeRecords.isNotEmpty() -> "v5:"
            favorites.isNotEmpty() -> "v4:"
            currentBodyweightKg == null -> "v2:"
            else -> "v3:"
        }
        return prefix + digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun fromJson(raw: String): WorkoutSnapshot {
            val json = JSONObject(raw)
            fun rows(name: String): List<Map<String, Any?>> {
                val array = json.getJSONArray(name)
                return (0 until array.length()).map { index ->
                    val row = array.getJSONObject(index)
                    row.keys().asSequence().associateWith { key -> row.opt(key).takeUnless { it == JSONObject.NULL } }
                }
            }
            return fromFields(rows("exercises"), rows("records"), rows("goals"))
                .withCloudProfile(mapOf(
                    "currentBodyweightKg" to json.opt("currentBodyweightKg").takeUnless { it == JSONObject.NULL },
                    FAVORITES_FIELD to json.optJSONArray("favoriteRecordIds")?.let { array -> (0 until array.length()).map { array.get(it) } }
                ))
        }

        fun fromFields(
            exercises: List<Map<String, Any?>>, records: List<Map<String, Any?>>, goals: List<Map<String, Any?>>
        ): WorkoutSnapshot {
            // Never truncate fractional values or wrap oversized IDs into another row's ID.
            // Decimal conversion preserves Long precision, including values above 2^53.
            fun <T> Map<String, Any?>.integer(key: String, convert: (java.math.BigDecimal) -> T): T {
                val value = get(key)
                require(value is Number) { tr("Sauvegarde : entier manquant ou invalide pour « %s ».", key) }
                return try {
                    convert(value.toString().toBigDecimal())
                } catch (e: ArithmeticException) {
                    throw IllegalArgumentException(tr("Sauvegarde : entier hors limites ou fractionnaire pour « %s ».", key), e)
                } catch (e: NumberFormatException) {
                    throw IllegalArgumentException(tr("Sauvegarde : nombre invalide pour « %s ».", key), e)
                }
            }
            fun Map<String, Any?>.int(key: String) = integer(key) { it.intValueExact() }
            fun Map<String, Any?>.float(key: String, default: Float? = null) =
                (get(key) as? Number)?.toFloat() ?: default ?: error(tr("Champ absent : %s", key))
            return WorkoutSnapshot(
                exercises.map { e -> Exercise(e.int("id"), e["name"] as String, e["category"] as String,
                    e["isBodyweight"] as? Boolean ?: false, e.float("bodyweightKg", 0f)) },
                records.map { r -> Record(r.int("id"), r.int("exerciseId"), r.integer("date") { it.longValueExact() },
                    r.float("weight"), r.int("reps"), r.float("bodyweightKg", 0f), r["note"] as? String,
                    if (r["rir"] == null) null else r.int("rir"),
                    if (r["rpe"] == null) null else r.float("rpe")) },
                goals.map { g -> Goal(g["id"] as String, g["name"] as String,
                    (g["targetWeight"] as? Number ?: g["target"] as Number).toFloat(),
                    if (g["targetReps"] == null) 1 else g.int("targetReps"), g["isCompleted"] as? Boolean ?: false,
                    if (g["linkedExerciseId"] == null) null else g.int("linkedExerciseId"), g["autoValidate"] as? Boolean ?: true,
                    g["exactMatch"] as? Boolean ?: false) }
            )
        }
    }
}

internal fun Exercise.cloudFields(): Map<String, Any?> = linkedMapOf(
    "id" to id, "name" to name, "category" to category, "isBodyweight" to isBodyweight, "bodyweightKg" to bodyweightKg
)
internal fun Record.cloudFields(): Map<String, Any?> = linkedMapOf(
    "id" to id, "exerciseId" to exerciseId, "date" to date, "weight" to weight,
    "reps" to reps, "bodyweightKg" to bodyweightKg, "note" to note, "rir" to rir, "rpe" to rpe
)
internal fun Goal.cloudFields(): Map<String, Any?> = linkedMapOf(
    "id" to id, "name" to name, "targetWeight" to targetWeight, "targetReps" to targetReps,
    "isCompleted" to isCompleted, "linkedExerciseId" to linkedExerciseId,
    "autoValidate" to autoValidate, "exactMatch" to exactMatch
)
