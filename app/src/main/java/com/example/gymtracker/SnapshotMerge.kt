package com.example.gymtracker

/**
 * Fusion ligne à ligne de deux appareils (#15), à partir du dernier état synchronisé (base).
 *
 * Pour chaque exercice, série et objectif :
 * - modifié d'un seul côté → la modification est gardée (y compris une suppression) ;
 * - supprimé d'un côté et modifié de l'autre → la version modifiée est gardée (rien n'est perdu) ;
 * - ajouté des deux côtés avec le même identifiant local → les deux sont gardés : la ligne du
 *   téléphone reçoit un nouvel identifiant (les identifiants du cloud ne bougent jamais, pour ne
 *   rien casser sur les autres appareils) ;
 * - même exercice créé des deux côtés (même nom, catégorie et type) → un seul exercice ;
 * - même ligne modifiée différemment des deux côtés → vrai conflit : l'utilisateur choisit.
 *
 * Le format cloud et les empreintes ne changent pas : le PC et les anciennes versions lisent
 * le résultat comme n'importe quelle sauvegarde.
 */
internal sealed interface SnapshotMergeResult {
    /** [renumberedRecords] : ancien → nouvel identifiant des séries du téléphone renumérotées. */
    data class Merged(val snapshot: WorkoutSnapshot, val renumberedRecords: Map<Int, Int>) : SnapshotMergeResult
    data class Conflict(val reason: String) : SnapshotMergeResult
}

private class MergeConflict(message: String) : Exception(message)

/** Choix à trois voies pour une ligne : null signifie absente (jamais créée ou supprimée). */
private fun <T> threeWay(base: T?, local: T?, remote: T?, describe: () -> String): T? = when {
    local == remote -> local
    local == base -> remote
    remote == base -> local
    local == null -> remote   // supprimée ici, modifiée ailleurs : on garde la modification
    remote == null -> local
    else -> throw MergeConflict(describe())
}

private fun Exercise.sameExerciseAs(other: Exercise) =
    name.trim().equals(other.name.trim(), ignoreCase = true) && category == other.category && isBodyweight == other.isBodyweight

internal fun mergeSnapshots(base: WorkoutSnapshot, local: WorkoutSnapshot, remote: WorkoutSnapshot): SnapshotMergeResult = try {
    var nextId = (base.exercises.map { it.id } + local.exercises.map { it.id } + remote.exercises.map { it.id } +
        base.records.map { it.id } + local.records.map { it.id } + remote.records.map { it.id }).maxOrNull() ?: 0
    fun freshId() = ++nextId

    // --- Exercices -------------------------------------------------------------------------
    val baseExercises = base.exercises.associateBy { it.id }
    val localExercises = local.exercises.associateBy { it.id }
    val remoteExercises = remote.exercises.associateBy { it.id }
    val remoteNewExercises = remote.exercises.filter { it.id !in baseExercises }
    val exerciseIds = mutableMapOf<Int, Int>() // identifiant du téléphone → identifiant fusionné
    val mergedExercises = linkedMapOf<Int, Exercise>()
    val renumberedExercises = mutableListOf<Exercise>()
    for (id in (baseExercises.keys + localExercises.keys + remoteExercises.keys).sorted()) {
        val b = baseExercises[id]; val l = localExercises[id]; val r = remoteExercises[id]
        if (b == null && l != null) {
            // Créé sur le téléphone : même exercice créé sur l'autre appareil → un seul.
            val twin = remoteNewExercises.firstOrNull { it.sameExerciseAs(l) }
            if (twin != null) {
                exerciseIds[id] = twin.id
                mergedExercises[twin.id] = twin
                // Un autre exercice créé ailleurs avec le même identifiant reste, lui aussi.
                if (r != null) mergedExercises[id] = r
                continue
            }
            if (r != null && r != l) { renumberedExercises += l; r.let { mergedExercises[id] = it }; continue }
        }
        threeWay(b, l, r) { tr("L'exercice « %s » a été modifié sur les deux appareils.", (l ?: r ?: b)!!.name) }
            ?.let { mergedExercises[id] = it }
        if (l != null) exerciseIds.putIfAbsent(id, id)
    }
    renumberedExercises.forEach { exercise ->
        val newId = freshId()
        exerciseIds[exercise.id] = newId
        mergedExercises[newId] = exercise.copy(id = newId)
    }
    fun Record.localToMerged() = copy(exerciseId = exerciseIds[exerciseId] ?: exerciseId)

    // --- Séries ----------------------------------------------------------------------------
    val baseRecords = base.records.associateBy { it.id }
    val localRecords = local.records.associate { it.id to it.localToMerged() }
    val remoteRecords = remote.records.associateBy { it.id }
    val mergedRecords = linkedMapOf<Int, Record>()
    val renumberedRecords = linkedMapOf<Int, Int>()
    val recordsToRenumber = mutableListOf<Record>()
    for (id in (baseRecords.keys + localRecords.keys + remoteRecords.keys).sorted()) {
        val b = baseRecords[id]; val l = localRecords[id]; val r = remoteRecords[id]
        if (b == null && l != null && r != null && l != r) {
            // Deux séries différentes créées hors ligne avec le même identifiant.
            recordsToRenumber += l
            mergedRecords[id] = r
            continue
        }
        threeWay(b, l, r) { tr("Une série du %s a été modifiée sur les deux appareils.", java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, uiLocale()).format(java.util.Date((l ?: r ?: b)!!.date))) }
            ?.let { mergedRecords[id] = it }
    }
    recordsToRenumber.forEach { record ->
        val newId = freshId()
        renumberedRecords[record.id] = newId
        mergedRecords[newId] = record.copy(id = newId)
    }
    val localRecordIds = local.records.associate { it.id to (renumberedRecords[it.id] ?: it.id) }

    // Une série gardée dont l'exercice a été supprimé de l'autre côté : on garde l'exercice.
    mergedRecords.values.map { it.exerciseId }.distinct().filter { it !in mergedExercises }.forEach { exerciseId ->
        val revived = localExercises[exerciseId]?.takeIf { exerciseIds[exerciseId] == exerciseId }
            ?: remoteExercises[exerciseId] ?: baseExercises[exerciseId]
            ?: throw MergeConflict(tr("Des séries font référence à un exercice introuvable."))
        mergedExercises[exerciseId] = revived
    }

    // --- Objectifs -------------------------------------------------------------------------
    fun Goal.localToMerged() = copy(linkedExerciseId = linkedExerciseId?.let { exerciseIds[it] ?: it })
    val baseGoals = base.goals.associateBy { it.id }
    val localGoals = local.goals.associate { it.id to it.localToMerged() }
    val remoteGoals = remote.goals.associateBy { it.id }
    val mergedGoals = (baseGoals.keys + localGoals.keys + remoteGoals.keys).sorted().mapNotNull { id ->
        threeWay(baseGoals[id], localGoals[id], remoteGoals[id]) {
            tr("L'objectif « %s » a été modifié sur les deux appareils.", (localGoals[id] ?: remoteGoals[id] ?: baseGoals[id])!!.name)
        }
    }.map { goal ->
        // Un objectif lié à un exercice supprimé reste, sans lien.
        if (goal.linkedExerciseId != null && goal.linkedExerciseId !in mergedExercises) goal.copy(linkedExerciseId = null) else goal
    }

    // --- Profil et favoris -----------------------------------------------------------------
    val bodyweight = threeWay(base.currentBodyweightKg, local.currentBodyweightKg, remote.currentBodyweightKg) {
        tr("Le poids du corps a été modifié sur les deux appareils (%s kg et %s kg).", formatKgNumber(local.currentBodyweightKg ?: 0f), formatKgNumber(remote.currentBodyweightKg ?: 0f))
    }
    val favorites = if (local.favoriteRecordIds == null && remote.favoriteRecordIds == null) null else {
        val b = base.favoriteRecordIds.orEmpty()
        val l = local.favoriteRecordIds.orEmpty().mapNotNull { localRecordIds[it] }.toSet()
        val r = remote.favoriteRecordIds.orEmpty()
        (b + l + r).filter { id ->
            val inL = id in l; val inR = id in r
            if (inL == inR) inL else if (inL == (id in b)) inR else inL
        }.filter { it in mergedRecords }.toSet()
    }

    val merged = WorkoutSnapshot(
        mergedExercises.values.sortedBy { it.id }, mergedRecords.values.sortedBy { it.id }, mergedGoals, bodyweight, favorites
    )
    merged.validate()
    SnapshotMergeResult.Merged(merged, renumberedRecords)
} catch (e: MergeConflict) {
    SnapshotMergeResult.Conflict(e.message ?: tr("Les deux appareils ont modifié les mêmes données."))
}
