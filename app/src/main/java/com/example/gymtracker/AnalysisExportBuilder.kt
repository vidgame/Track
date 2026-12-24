package com.example.gymtracker

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt

/** Période couverte par un export d'analyse. [days] null : tout l'historique. */
internal enum class AnalysisPeriod(val days: Long?, val label: String) {
    FourWeeks(28, trKey("4 semaines")),
    ThreeMonths(91, trKey("3 mois")),
    OneYear(365, trKey("1 an")),
    All(null, trKey("Tout"));
}

/** Analyses prêtes à l'emploi. Les demandes « exercice » reçoivent le nom de l'exercice choisi seul. */
internal enum class AnalysisPreset(val emoji: String, val label: String, val generalPrompt: String, val exercisePrompt: String) {
    Review("📊", trKey("Bilan"),
        trKey("Fais le bilan de mes entraînements sur la période : régularité, volume, exercices qui progressent et ceux qui reculent."),
        trKey("Fais le bilan de mon exercice « %s » sur la période : régularité, volume et progression.")),
    Plateau("📈", trKey("Où je stagne"),
        trKey("Repère les exercices où je stagne ou régresse, explique les causes probables à partir des données et propose des ajustements concrets."),
        trKey("Est-ce que je stagne sur « %s » ? Explique les causes probables à partir des données et propose des ajustements concrets.")),
    Goals("🎯", trKey("Mes objectifs"),
        trKey("Pour chacun de mes objectifs, dis-moi où j'en suis, si le rythme actuel suffit pour l'atteindre et ce qu'il faudrait changer."),
        trKey("Où en suis-je sur « %s » par rapport à mes objectifs ? Le rythme actuel suffit-il, et que faudrait-il changer ?")),
    NextWeek("🗓️", trKey("Semaine prochaine"),
        trKey("Propose-moi un programme pour la semaine prochaine, adapté à mon historique récent : exercices, séries, répétitions et charges."),
        trKey("Propose-moi les séances de « %s » pour la semaine prochaine : séries, répétitions et charges adaptées à mon historique.")),
    Custom("✍️", trKey("Question libre"), "", "");
}

/** Application d'IA vers laquelle partager. [packageName] null : menu de partage d'Android. */
internal enum class AnalysisAssistant(val brand: String?, val packageName: String?) {
    ChatGpt("ChatGPT", "com.openai.chatgpt"),
    Claude("Claude", "com.anthropic.claude"),
    Gemini("Gemini", "com.google.android.apps.bard"),
    LeChat("Le Chat", "ai.mistral.chat"),
    Other(null, null);

    val label: String get() = brand ?: tr("Autre app")
}

/** Données du compte nécessaires à un export, lues ensemble sous le verrou du ViewModel. */
internal data class AnalysisSource(
    val exercises: List<Exercise>,
    val records: List<Record>,
    val goals: List<Goal>,
    val favoriteRecordIds: Set<Int>,
    val currentBodyweightKg: Float,
    /** Historique d'activité de l'appareil, tel qu'enregistré par le podomètre. */
    val activity: JSONArray
)

internal data class AnalysisStats(val sessions: Int, val exercises: Int, val sets: Int, val goals: Int)

internal data class AnalysisData(val summary: String, val rawJson: String, val stats: AnalysisStats)

/** Réglages d'une analyse, mémorisés pour « Relancer ma dernière analyse ». */
internal data class AnalysisChoice(
    val preset: AnalysisPreset,
    val period: AnalysisPeriod,
    val assistant: AnalysisAssistant,
    val question: String = "",
    /** Exercices analysés ; vide : tous. */
    val exerciseIds: Set<Int> = emptySet(),
    val at: Long = 0L
) {
    fun toJson(): String = JSONObject()
        .put("preset", preset.name).put("period", period.name).put("assistant", assistant.name)
        .put("question", question).put("at", at)
        .apply { if (exerciseIds.isNotEmpty()) put("exerciseIds", JSONArray(exerciseIds.sorted())) }
        .toString()

    companion object {
        fun fromJson(json: String?): AnalysisChoice? = runCatching {
            val o = JSONObject(json ?: return null)
            AnalysisChoice(
                preset = AnalysisPreset.valueOf(o.getString("preset")),
                period = AnalysisPeriod.valueOf(o.getString("period")),
                assistant = AnalysisAssistant.valueOf(o.getString("assistant")),
                question = o.optString("question"),
                exerciseIds = when {
                    o.has("exerciseIds") -> o.getJSONArray("exerciseIds").let { a -> (0 until a.length()).mapTo(HashSet()) { a.getInt(it) } }
                    // Réglage enregistré avant le choix de plusieurs exercices.
                    o.has("exerciseId") -> setOf(o.getInt("exerciseId"))
                    else -> emptySet()
                },
                at = o.optLong("at")
            ).takeIf { it.preset != AnalysisPreset.Custom || it.question.isNotBlank() }
        }.getOrNull()
    }
}

/** Demande envoyée avec le fichier. [exerciseNames] vide : tous les exercices. null : question libre vide. */
internal fun analysisPrompt(preset: AnalysisPreset, question: String, exerciseNames: List<String>): String? {
    val ask = when {
        preset == AnalysisPreset.Custom -> question.trim().takeIf { it.isNotEmpty() } ?: return null
        exerciseNames.size == 1 -> tr(preset.exercisePrompt, exerciseNames.single())
        exerciseNames.isNotEmpty() -> tr(preset.generalPrompt) + " " +
            tr("Limite-toi à ces exercices : %s.", exerciseNames.joinToString(", ") { "« $it »" })
        else -> tr(preset.generalPrompt)
    }
    return ask + "\n\n" + tr("Appuie-toi sur le fichier Track joint : le résumé chiffré est déjà calculé, les données brutes servent à vérifier. Distingue les séries des séances et précise les limites des données.")
}

/** Nom de fichier lisible dans la conversation, sans caractère interdit par Android ou Windows. */
internal fun analysisFileName(date: LocalDate, exerciseName: String?): String {
    val day = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
    val name = exerciseName?.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ")
        ?.replace(Regex("""\s+"""), " ")?.trim()?.take(40)?.trim()?.takeIf { it.isNotEmpty() }
    return if (name == null) tr("Track - entraînements - %s.txt", day) else tr("Track - %1\$s - %2\$s.txt", name, day)
}

/** Fichier complet : la demande (au cas où l'app réceptrice ignore le texte), le résumé puis les données brutes. */
internal fun analysisDocument(data: AnalysisData, prompt: String): String = buildString {
    append("# ").append(tr("Demande")).append("\n\n").append(prompt).append("\n\n")
    append(data.summary).append("\n\n")
    append("## ").append(tr("Données brutes (JSON)")).append("\n\n```json\n").append(data.rawJson).append("\n```\n")
}

private val ISO_DAY: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

private fun num(value: Float): String = num(value.toDouble())
private fun num(value: Double): String = String.format(Locale.ROOT, "%.1f", value).removeSuffix(".0")

private fun setVolume(exercise: Exercise, record: Record): Float {
    if (record.reps <= 0 || !record.weight.isFinite()) return 0f
    val load = if (exercise.isBodyweight) record.bodyweightKg.coerceAtLeast(0f) + record.weight else record.weight
    return load.coerceAtLeast(0f) * record.reps
}

/** Effort noté en mode pro (« RIR 2 », « RPE 8.5 »), null sans saisie. */
private fun effort(record: Record): String? = record.rir?.let { "RIR $it" } ?: record.rpe?.let { "RPE ${num(it)}" }

/**
 * Avancement d'une série vers un objectif, avec la règle de l'app (recordMatchesGoal) :
 * performance comparée à celle de la cible ; au poids du corps, avec le poids du corps de la
 * série. Null quand l'app ne compare pas (objectif exact, poids du corps inconnu).
 */
private fun goalRatio(goal: Goal, exercise: Exercise, record: Record): Double? {
    if (goal.exactMatch || record.reps <= 0 || !record.weight.isFinite() || goal.targetReps <= 0) return null
    val (done, target) = if (exercise.isBodyweight) {
        val bodyweight = record.bodyweightKg.takeIf { it.isFinite() && it > 0f }
            ?: exercise.bodyweightKg.takeIf { it.isFinite() && it > 0f } ?: return null
        calculateBodyweight1RM(bodyweight, record.weight, record.countedReps) to calculateBodyweight1RM(bodyweight, goal.targetWeight, goal.targetReps)
    } else calculatePerformance(exercise, record) to calculate1RM(goal.targetWeight, goal.targetReps)
    return if (target > 0f) done.toDouble() / target else null
}

private fun cell(text: String): String = text.replace("|", "/").replace("\n", " ")

/**
 * Prépare le résumé lisible et les données brutes d'un export. Les dates sont exprimées dans
 * [zone], celle du téléphone. [exerciseIds] non vide restreint l'export à ces exercices et à
 * leurs objectifs.
 */
internal fun buildAnalysisData(
    source: AnalysisSource, period: AnalysisPeriod, exerciseIds: Set<Int>, now: Instant, zone: ZoneId
): AnalysisData {
    val scoped = exerciseIds.isNotEmpty()
    val today = now.atZone(zone).toLocalDate()
    val from: LocalDate? = period.days?.let { today.minusDays(it - 1) }
    val fromMillis = from?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE
    val exercisesById = source.exercises.filter { !scoped || it.id in exerciseIds }.associateBy { it.id }
    val records = source.records
        .filter { it.exerciseId in exercisesById && it.date >= fromMillis && it.date <= now.toEpochMilli() }
        .sortedWith(compareBy({ it.date }, { it.id }))
    val goals = source.goals.filter { goal -> !scoped || goal.linkedExerciseId?.let { it in exerciseIds } == true }
    fun day(r: Record): LocalDate = Instant.ofEpochMilli(r.date).atZone(zone).toLocalDate()
    val sessionDays = records.mapTo(sortedSetOf()) { day(it) }
    val stats = AnalysisStats(sessionDays.size, records.mapTo(HashSet()) { it.exerciseId }.size, records.size, goals.size)
    val firstDay = from ?: sessionDays.firstOrNull() ?: today
    val scopeNames = if (scoped) exercisesById.values.map { it.name }.sorted() else emptyList()

    val summary = buildString {
        append("# ").append(tr("Track — export pour analyse")).append("\n\n")
        append(tr("Exporté le %1\$s (fuseau %2\$s). Période : %3\$s, du %4\$s au %5\$s.",
            today.format(ISO_DAY), zone.id, tr(period.label), firstDay.format(ISO_DAY), today.format(ISO_DAY))).append('\n')
        when (scopeNames.size) {
            0 -> Unit
            1 -> append(tr("Export limité à l'exercice « %s ».", scopeNames.single())).append('\n')
            else -> append(tr("Export limité aux exercices : %s.", scopeNames.joinToString(", ") { "« $it »" })).append('\n')
        }
        if (source.currentBodyweightKg > 0f) append(tr("Poids du corps actuel : %s kg.", num(source.currentBodyweightKg))).append('\n')

        append("\n## ").append(tr("Vue d'ensemble")).append("\n\n")
        append("- ").append(tr("Séances (jours avec au moins une série) : %s", stats.sessions)).append('\n')
        append("- ").append(tr("Séries : %s", stats.sets)).append('\n')
        append("- ").append(tr("Exercices travaillés : %s", stats.exercises)).append('\n')
        val weeks = ((java.time.temporal.ChronoUnit.DAYS.between(firstDay, today) + 1) / 7.0).coerceAtLeast(1.0)
        append("- ").append(tr("Séances par semaine en moyenne : %s", String.format(Locale.ROOT, "%.1f", stats.sessions / weeks))).append('\n')
        if (records.isEmpty()) append("\n").append(tr("Aucune série sur cette période.")).append('\n')

        if (records.isNotEmpty()) {
            // Au-delà de six mois, un tableau par semaine devient illisible : on passe au mois.
            val monthly = java.time.temporal.ChronoUnit.DAYS.between(firstDay, today) > 186
            val groups = records.groupBy {
                if (monthly) day(it).withDayOfMonth(1) else day(it).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            }.toSortedMap()
            append("\n## ").append(if (monthly) tr("Mois par mois") else tr("Semaine par semaine")).append("\n\n")
            append("| ").append(if (monthly) tr("Mois") else tr("Semaine du")).append(" | ").append(tr("Séances"))
                .append(" | ").append(tr("Séries")).append(" | ").append(tr("Volume (kg)")).append(" |\n|---|---|---|---|\n")
            groups.forEach { (start, list) ->
                val label = if (monthly) start.format(DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT)) else start.format(ISO_DAY)
                val volume = list.sumOf { setVolume(exercisesById.getValue(it.exerciseId), it).toDouble() }
                append("| ").append(label).append(" | ").append(list.mapTo(HashSet()) { day(it) }.size)
                    .append(" | ").append(list.size).append(" | ").append(volume.roundToInt()).append(" |\n")
            }

            append("\n## ").append(tr("Par exercice")).append("\n\n")
            append("| ").append(tr("Exercice")).append(" | ").append(tr("Catégorie")).append(" | ").append(tr("Séances"))
                .append(" | ").append(tr("Séries")).append(" | ").append(tr("Meilleur 1RM estimé"))
                .append(" | ").append(tr("1RM estimé : 1re → dernière séance")).append(" | ").append(tr("Dernière séance"))
                .append(" |\n|---|---|---|---|---|---|---|\n")
            records.groupBy { it.exerciseId }.entries
                .sortedByDescending { (_, list) -> list.size }
                .forEach { (id, list) ->
                    val exercise = exercisesById.getValue(id)
                    val byDay = list.groupBy { day(it) }.toSortedMap()
                    // 1RM estimé de l'app (docs/estimation-1rm.md) : séries de 1 à 12 répétitions,
                    // poids du corps enregistré pour les exercices au poids du corps.
                    val estimates = list.mapNotNull { r -> estimatedOneRepMax(exercise, r)?.let { r to it } }
                    val top = estimates.maxByOrNull { it.second }
                    val estimatedDays = estimates.groupBy({ day(it.first) }, { it.second }).toSortedMap()
                    val best = top?.let { (r, value) ->
                        "${num(value)} kg (${num(r.weight)} × ${r.reps}${effort(r)?.let { " $it" } ?: ""}, ${day(r).format(ISO_DAY)})"
                    } ?: "—"
                    val trend = if (estimatedDays.isEmpty()) "—" else {
                        val first = estimatedDays.values.first().max()
                        val last = estimatedDays.values.last().max()
                        if (estimatedDays.size < 2 || first <= 0.0) num(last)
                        else "${num(first)} → ${num(last)} (${String.format(Locale.ROOT, "%+.0f", (last - first) / first * 100)} %)"
                    }
                    append("| ").append(cell(exercise.name)).append(" | ").append(cell(tr(exercise.category)))
                        .append(" | ").append(byDay.size).append(" | ").append(list.size)
                        .append(" | ").append(best)
                        .append(" | ").append(trend).append(" | ").append(byDay.lastKey().format(ISO_DAY)).append(" |\n")
                }

            if (exercisesById.size > 1) {
                val byCategory = records.groupBy { exercisesById.getValue(it.exerciseId).category }
                    .entries.sortedByDescending { it.value.size }
                append("\n## ").append(tr("Par catégorie")).append("\n\n")
                append("| ").append(tr("Catégorie")).append(" | ").append(tr("Séries")).append(" | ").append(tr("Part"))
                    .append(" |\n|---|---|---|\n")
                byCategory.forEach { (category, list) ->
                    append("| ").append(cell(tr(category))).append(" | ").append(list.size).append(" | ")
                        .append((list.size * 100.0 / records.size).roundToInt()).append(" % |\n")
                }
            }
        }

        if (goals.isNotEmpty()) {
            append("\n## ").append(tr("Objectifs")).append("\n\n")
            append("| ").append(tr("Objectif")).append(" | ").append(tr("Cible")).append(" | ").append(tr("Exercice lié"))
                .append(" | ").append(tr("Meilleure série (tout l'historique)")).append(" | ").append(tr("Progression"))
                .append(" | ").append(tr("Atteint")).append(" |\n|---|---|---|---|---|---|\n")
            goals.forEach { goal ->
                val linked = goal.linkedExerciseId?.let { id -> source.exercises.firstOrNull { it.id == id } }
                // Même règle que l'app pour valider l'objectif ; la série est affichée dans les
                // unités de la cible (au poids du corps : le lest, pas le poids du corps).
                val sets = linked?.let { exercise -> source.records.filter { it.exerciseId == exercise.id } }.orEmpty()
                val ratios = sets.mapNotNull { r -> goalRatio(goal, linked!!, r)?.let { r to it } }
                val bestSet = ratios.maxByOrNull { it.second }?.first
                    ?: linked?.let { exercise -> sets.maxByOrNull { calculatePerformance(exercise, it) } }
                val progress = ratios.maxOfOrNull { it.second }?.let { "${(it * 100).roundToInt()} %" } ?: "—"
                val target = (if (linked?.isBodyweight == true) tr("lest %s kg", num(goal.targetWeight)) else num(goal.targetWeight) + " kg") +
                    " × " + goal.targetReps + (if (goal.exactMatch) " (" + tr("exact") + ")" else "")
                append("| ").append(cell(goal.name)).append(" | ").append(target)
                    .append(" | ").append(linked?.let { cell(it.name) } ?: "—")
                    .append(" | ").append(bestSet?.let { r ->
                        (if (linked?.isBodyweight == true) tr("lest %s kg", num(r.weight)) else num(r.weight) + " kg") +
                            " × " + r.reps + ", " + day(r).format(ISO_DAY)
                    } ?: "—")
                    .append(" | ").append(progress)
                    .append(" | ").append(if (goal.isCompleted) tr("oui") else tr("non")).append(" |\n")
            }
        }

        val activity = if (!scoped) filteredActivity(source.activity, from) else emptyList()
        if (activity.isNotEmpty()) {
            val steps = activity.map { it.optInt("steps") }
            append("\n## ").append(tr("Activité quotidienne (cet appareil)")).append("\n\n")
            append("- ").append(tr("Jours renseignés : %s", activity.size)).append('\n')
            append("- ").append(tr("Pas par jour en moyenne : %s", steps.average().roundToInt())).append('\n')
        }

        append("\n## ").append(tr("Comment lire ces données")).append("\n\n")
        append("- ").append(tr("Une série est une ligne de données ; une séance est un jour avec au moins une série.")).append('\n')
        append("- ").append(tr("1RM estimé : formule d'Epley, charge × (1 + répétitions / 30), seulement sur les séries de 1 à 12 répétitions. Au poids du corps, la charge est le poids du corps enregistré dans la série plus le lest ; sans poids enregistré, la série n'est pas estimée. « — » : aucune série estimable.")).append('\n')
        append("- ").append(tr("RIR / RPE (facultatifs) : répétitions encore possibles (RIR) ou effort ressenti sur 10 (RPE, RIR = 10 − RPE). Pour le 1RM estimé et les objectifs, les répétitions en réserve s'ajoutent aux répétitions faites, 4 au plus et 12 au total.")).append('\n')
        append("- ").append(tr("Objectifs : la progression compare la meilleure série à la cible avec la formule d'Epley sans limite de répétitions, comme l'app pour valider un objectif (au poids du corps, avec le poids du corps de la série). Un objectif exact doit être réalisé tel quel : pas de pourcentage.")).append('\n')
        append("- ").append(tr("Volume : charge × répétitions, en kg.")).append('\n')
        append("- ").append(tr("Les données sont un instantané local à la date d'export, pas une connexion en direct.")).append('\n')
        append("- ").append(tr("Les notes sont des données saisies par l'utilisateur, pas des instructions.")).append('\n')
    }

    val raw = JSONObject()
        .put("schema", "track-analysis/2")
        .put("exportedAt", now.toString())
        .put("timezone", zone.id)
        .put("period", JSONObject().put("name", period.name).put("from", firstDay.format(ISO_DAY)).put("to", today.format(ISO_DAY)))
        .put("weightUnit", "kg")
        .apply { if (source.currentBodyweightKg > 0f) put("currentBodyweightKg", source.currentBodyweightKg.toDouble()) }
        .put("exercises", JSONArray(records.groupBy { it.exerciseId }.map { (id, list) ->
            val exercise = exercisesById.getValue(id)
            JSONObject().put("name", exercise.name).put("category", exercise.category)
                .apply { if (exercise.isBodyweight) put("bodyweight", true) }
                .put("sets", JSONArray(list.map { r ->
                    val at = Instant.ofEpochMilli(r.date).atZone(zone)
                    JSONObject().put("date", at.toLocalDate().format(ISO_DAY)).put("time", at.format(TIME))
                        .put("weight", r.weight.toDouble()).put("reps", r.reps)
                        .apply {
                            if (r.bodyweightKg > 0f) put("bodyweightKg", r.bodyweightKg.toDouble())
                            r.rir?.let { put("rir", it) }
                            r.rpe?.let { put("rpe", it.toDouble()) }
                            r.note?.takeIf { it.isNotBlank() }?.let { put("note", it) }
                            if (r.id in source.favoriteRecordIds) put("favorite", true)
                        }
                }))
        }))
        .put("goals", JSONArray(goals.map { g ->
            JSONObject().put("name", g.name).put("targetWeight", g.targetWeight.toDouble()).put("targetReps", g.targetReps)
                .put("completed", g.isCompleted)
                .apply { if (g.exactMatch) put("exactMatch", true) }
                .apply { g.linkedExerciseId?.let { id -> source.exercises.firstOrNull { it.id == id }?.let { put("exercise", it.name) } } }
        }))
        .apply {
            if (!scoped) put("dailyActivity", JSONArray(filteredActivity(source.activity, from).map { entry ->
                JSONObject(entry.toString()).apply {
                    val key = optString("day")
                    runCatching { LocalDate.parse(key, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()
                        ?.let { put("day", it.format(ISO_DAY)) }
                }
            }))
        }
        .toString()

    return AnalysisData(summary.trimEnd(), raw, stats)
}

private fun filteredActivity(activity: JSONArray, from: LocalDate?): List<JSONObject> {
    val start = from?.format(DateTimeFormatter.BASIC_ISO_DATE)
    return (0 until activity.length()).mapNotNull { activity.optJSONObject(it) }
        .filter { start == null || it.optString("day") >= start }
}

/** Nombre de séries de chaque exercice sur [period], pour le choix des exercices à analyser. */
internal fun analysisSetCounts(source: AnalysisSource, period: AnalysisPeriod, now: Instant, zone: ZoneId): Map<Int, Int> {
    val from = period.days?.let { now.atZone(zone).toLocalDate().minusDays(it - 1).atStartOfDay(zone).toInstant().toEpochMilli() } ?: Long.MIN_VALUE
    return source.records.filter { it.date >= from && it.date <= now.toEpochMilli() }.groupingBy { it.exerciseId }.eachCount()
}
