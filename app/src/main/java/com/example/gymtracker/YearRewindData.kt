package com.example.gymtracker

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Année du rewind de fêtes proposé [today] : du 25 décembre au 30 janvier, sinon aucune. */
internal fun yearRewindSeason(today: LocalDate): Int? = when {
    today.month == Month.DECEMBER && today.dayOfMonth >= 25 -> today.year
    today.month == Month.JANUARY && today.dayOfMonth <= 30 -> today.year - 1
    else -> null
}

/** Bilan d'une année (« Rewind des fêtes »), figé à la date [through] jusqu'à son prochain recalcul. */
internal data class YearRewindData(
    val year: Int,
    val through: LocalDate,
    val trainingDays: Int,
    /** Jours entre la première et la dernière séance de l'année. */
    val trainingSpanDays: Int,
    /** Jours d'entraînement de janvier à décembre. */
    val monthlyDays: List<Int>,
    /** Jours d'entraînement du lundi au dimanche. */
    val weekdayDays: List<Int>,
    /** Semaines d'affilée (du lundi au dimanche) avec au moins une séance. */
    val longestWeekStreak: Int,
    val setCount: Int,
    val reps: Long,
    val volumeKg: Double,
    /** Volume de l'année précédente, arrêté au même jour du calendrier. */
    val previousVolumeKg: Double,
    val exerciseCount: Int,
    /** Exercices les plus pratiqués, avec leur nombre de séries. */
    val topExercises: List<Pair<String, Int>>,
    val categories: List<Pair<String, Int>>,
    val recordCount: Int,
    val records: List<RewindRecord>,
    /** Jours de fête (ou vendredis 13) passés à s'entraîner. */
    val partyDays: List<LocalDate>,
    val totalSteps: Long,
    val stepDays: Int,
    val bestSteps: Int,
    val bestStepDay: LocalDate?,
    val activeCalories: Long,
    val observedStepDays: List<LocalDate>
) {
    val averageSteps: Int get() = if (stepDays == 0) 0 else (totalSteps / stepDays).toInt()
    /** L'année n'était pas finie quand le bilan a été calculé. */
    val isPartial: Boolean get() = through.isBefore(LocalDate.of(year, 12, 31))
}

/** Même exigence que le rewind mensuel : un usage suivi, pas un essai de quelques jours. */
internal fun YearRewindData.isEligible(firstObserved: LocalDate): Boolean =
    (trainingDays >= 4 && trainingSpanDays >= 13) || observedStepDays.count { !it.isBefore(firstObserved) } >= 30

internal fun buildYearRewind(
    exercises: List<Exercise>,
    records: List<Record>,
    activity: List<StepHistoryEntry>,
    year: Int,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault()
): YearRewindData {
    val start = LocalDate.of(year, 1, 1)
    val through = minOf(LocalDate.of(year, 12, 31), today)
    val byId = exercises.associateBy { it.id }
    val valid = rewindSets(byId, records, through, zone)
    val current = valid.filter { !it.day.isBefore(start) }
    val previousEnd = through.minusYears(1)
    val previous = valid.filter { !it.day.isBefore(start.minusYears(1)) && !it.day.isAfter(previousEnd) }
    val days = current.map { it.day }.distinct().sorted()
    val weeks = days.map { it.with(DayOfWeek.MONDAY) }.distinct()
    var streak = 0
    var longest = 0
    weeks.forEachIndexed { index, week ->
        streak = if (index > 0 && weeks[index - 1].plusWeeks(1) == week) streak + 1 else 1
        longest = maxOf(longest, streak)
    }
    val prs = rewindRecords(byId, valid, start)
    val activityByDate = activity.mapNotNull { entry -> rewindDay(entry)?.let { it to entry } }
        .filter { (day, _) -> day.year == year && !day.isAfter(through) }.toMap()
    val steps = activityByDate.filterValues { it.steps > 0 }
    val best = steps.maxByOrNull { it.value.steps }
    return YearRewindData(
        year = year,
        through = through,
        trainingDays = days.size,
        trainingSpanDays = if (days.isEmpty()) 0 else ChronoUnit.DAYS.between(days.first(), days.last()).toInt(),
        monthlyDays = (1..12).map { month -> days.count { it.monthValue == month } },
        weekdayDays = DayOfWeek.entries.map { weekday -> days.count { it.dayOfWeek == weekday } },
        longestWeekStreak = longest,
        setCount = current.size,
        reps = current.sumOf { it.record.reps.toLong() },
        volumeKg = current.sumOf { it.volumeKg },
        previousVolumeKg = previous.sumOf { it.volumeKg },
        exerciseCount = current.distinctBy { it.record.exerciseId }.size,
        topExercises = current.groupingBy { it.record.exerciseId }.eachCount().entries
            .sortedByDescending { it.value }.take(3).map { byId.getValue(it.key).name to it.value },
        categories = current.groupingBy { byId.getValue(it.record.exerciseId).category }.eachCount().toList().sortedByDescending { it.second },
        recordCount = prs.size,
        records = prs.take(3),
        partyDays = days.filter { partyDayLabel(it) != null },
        totalSteps = steps.values.sumOf { it.steps.toLong() },
        stepDays = steps.size,
        bestSteps = best?.value?.steps ?: 0,
        bestStepDay = best?.key,
        // Même règle que le mois : seules les calories actives de Santé Connect, jamais une estimation.
        activeCalories = activityByDate.values.filter { it.calorieKind == CalorieKind.ACTIVE && it.caloriesKcal > 0 }.sumOf { it.caloriesKcal.toLong() },
        observedStepDays = steps.filterValues { it.observedInTrack }.keys.sorted()
    )
}

/** Nom de la fête tombant [day] (clé française, à traduire avec tr), null un jour ordinaire. */
internal fun partyDayLabel(day: LocalDate): String? = when (day.monthValue * 100 + day.dayOfMonth) {
    101 -> trKey("Jour de l’An")
    214 -> trKey("Saint-Valentin")
    401 -> trKey("Poisson d’avril")
    501 -> trKey("Fête du Travail")
    1031 -> trKey("Halloween")
    1224 -> trKey("Réveillon de Noël")
    1225 -> trKey("Noël")
    1231 -> trKey("Réveillon du Nouvel An")
    else -> if (day.dayOfMonth == 13 && day.dayOfWeek == DayOfWeek.FRIDAY) trKey("Vendredi 13") else null
}

// --- Conversions loufoques : chaque ordre de grandeur est rappelé sous le chiffre à l'écran. ---
internal const val REINDEER_KG = 150
internal const val BAUBLES_PER_TREE = 100
internal const val SECONDS_PER_REP = 3
internal const val MOVIE_MINUTES = 90
internal const val STEP_METERS = 0.75
/** Paris (48,85° N) → pôle Nord à vol d'oiseau. */
internal const val NORTH_POLE_KM = 4_576
internal const val LED_WATTS = 5
private const val WH_PER_KCAL = 1.163

internal val YearRewindData.reindeer: Long get() = (volumeKg / REINDEER_KG).toLong()
internal val YearRewindData.trees: Long get() = reps / BAUBLES_PER_TREE
internal val YearRewindData.movies: Double get() = reps * SECONDS_PER_REP / 60.0 / MOVIE_MINUTES
internal val YearRewindData.walkedKm: Double get() = totalSteps * STEP_METERS / 1000
internal val YearRewindData.garlandDays: Long get() = (activeCalories * WH_PER_KCAL / LED_WATTS / 24).toLong()

/** Une fenêtre du calendrier : [silly] pour les chiffres loufoques, sinon une vraie statistique. */
internal enum class YearWindow(val silly: Boolean) {
    Consistency(false), Reindeer(true), Volume(false), Trees(true), Records(false), NorthPole(true),
    Favorites(false), PartyDays(true), Weeks(false), Movies(true), Steps(false), Garland(true),
    Verdict(false)
}

/** Fenêtres à afficher : aucune ne s'ouvre sur un zéro ou une donnée absente. Le verdict ferme la marche. */
internal fun yearWindows(data: YearRewindData): List<YearWindow> = YearWindow.entries.filter {
    when (it) {
        YearWindow.Consistency, YearWindow.Favorites, YearWindow.Weeks -> data.trainingDays > 0
        YearWindow.Reindeer -> data.reindeer > 0
        YearWindow.Volume -> data.volumeKg > 0
        YearWindow.Trees -> data.trees > 0
        YearWindow.Records -> data.recordCount > 0
        YearWindow.NorthPole, YearWindow.Steps -> data.stepDays > 0
        YearWindow.PartyDays -> data.partyDays.isNotEmpty()
        YearWindow.Movies -> data.movies >= 0.5
        YearWindow.Garland -> data.garlandDays > 0
        YearWindow.Verdict -> true
    }
}

/** Titre honorifique de l'année : le premier mérité, du plus rare au plus courant. */
internal enum class YearTitle(val label: String) {
    ChristmasGuard(trKey("Lutin de garde")),
    Metronome(trKey("Métronome des neiges")),
    Foreman(trKey("Chef d’atelier des lutins")),
    Snowplow(trKey("Déneigeuse à records")),
    SleighEngine(trKey("Moteur du traîneau")),
    Scout(trKey("Éclaireur du pôle Nord")),
    Snowflake(trKey("Flocon prometteur"))
}

internal fun yearTitle(data: YearRewindData): YearTitle = when {
    data.partyDays.any { it.month == Month.DECEMBER && it.dayOfMonth == 25 } -> YearTitle.ChristmasGuard
    data.longestWeekStreak >= 20 -> YearTitle.Metronome
    data.trainingDays >= 120 -> YearTitle.Foreman
    data.recordCount >= 10 -> YearTitle.Snowplow
    data.volumeKg >= 300_000 -> YearTitle.SleighEngine
    data.averageSteps >= 9_000 && data.stepDays >= 30 -> YearTitle.Scout
    else -> YearTitle.Snowflake
}

internal fun yearRewindToJson(d: YearRewindData) = JSONObject().apply {
    fun pairs(list: List<Pair<String, Int>>) = JSONArray().apply { list.forEach { (name, count) -> put(JSONObject().put("name", name).put("count", count)) } }
    put("year", d.year); put("through", d.through.toString())
    put("days", d.trainingDays); put("span", d.trainingSpanDays)
    put("monthlyDays", JSONArray(d.monthlyDays)); put("weekdayDays", JSONArray(d.weekdayDays)); put("weekStreak", d.longestWeekStreak)
    put("sets", d.setCount); put("reps", d.reps); put("volume", d.volumeKg); put("previousVolume", d.previousVolumeKg)
    put("exerciseCount", d.exerciseCount); put("topExercises", pairs(d.topExercises)); put("categories", pairs(d.categories))
    put("recordCount", d.recordCount); put("records", rewindRecordsToJson(d.records))
    put("partyDays", JSONArray(d.partyDays.map { it.toString() }))
    put("totalSteps", d.totalSteps); put("stepDays", d.stepDays); put("bestSteps", d.bestSteps)
    put("bestStepDay", d.bestStepDay?.toString() ?: JSONObject.NULL); put("activeCalories", d.activeCalories)
    put("observedStepDays", JSONArray(d.observedStepDays.map { it.toString() }))
}

internal fun yearRewindFromJson(o: JSONObject): YearRewindData {
    fun <T> list(key: String, read: JSONArray.(Int) -> T) = o.getJSONArray(key).let { a -> (0 until a.length()).map { a.read(it) } }
    fun pairs(key: String) = list(key) { i -> getJSONObject(i).let { it.getString("name") to it.getInt("count") } }
    fun dates(key: String) = list(key) { LocalDate.parse(getString(it)) }
    return YearRewindData(
        year = o.getInt("year"), through = LocalDate.parse(o.getString("through")),
        trainingDays = o.getInt("days"), trainingSpanDays = o.getInt("span"),
        monthlyDays = list("monthlyDays") { getInt(it) }.also { require(it.size == 12) },
        weekdayDays = list("weekdayDays") { getInt(it) }.also { require(it.size == 7) },
        longestWeekStreak = o.getInt("weekStreak"), setCount = o.getInt("sets"), reps = o.getLong("reps"),
        volumeKg = o.getDouble("volume"), previousVolumeKg = o.getDouble("previousVolume"),
        exerciseCount = o.getInt("exerciseCount"), topExercises = pairs("topExercises"), categories = pairs("categories"),
        recordCount = o.getInt("recordCount"), records = rewindRecordsFromJson(o.getJSONArray("records")),
        partyDays = dates("partyDays"), totalSteps = o.getLong("totalSteps"), stepDays = o.getInt("stepDays"),
        bestSteps = o.getInt("bestSteps"), bestStepDay = if (o.isNull("bestStepDay")) null else LocalDate.parse(o.getString("bestStepDay")),
        activeCalories = o.getLong("activeCalories"), observedStepDays = dates("observedStepDays")
    )
}

/** Rewinds à remettre dans la bibliothèque à partir des séries et de l'activité encore présentes. */
internal data class RestoredRewinds(val months: List<MonthlyRewindData>, val years: List<YearRewindData>)

/**
 * Les bilans ne vivent que sur l'appareil : une réinstallation (ou le passage de gymtracker à
 * Track, qui change l'identifiant de l'app) les efface alors que les séries reviennent du cloud.
 * On recalcule donc les mois et les années terminés qui manquent. Un bilan archivé n'est jamais
 * remplacé (des pas retrouvés plus tard peuvent s'ajouter à un mois qui n'en avait pas), sauf celui d'une année calculé avant le 31 décembre, qui reçoit ses derniers jours.
 */
internal fun restorableRewinds(
    exercises: List<Exercise>, records: List<Record>, activity: List<StepHistoryEntry>,
    archivedMonths: Set<YearMonth>, archivedYears: Map<Int, YearRewindData>,
    firstObserved: LocalDate, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()
): RestoredRewinds {
    val byId = exercises.associateBy { it.id }
    val trained = rewindSets(byId, records, today, zone).mapTo(HashSet()) { it.day }
    val walked = activity.filter { it.observedInTrack && it.steps > 0 }.mapNotNullTo(HashSet(), ::rewindDay)
    fun <K> candidates(key: (LocalDate) -> K, minimumSteps: Int): Set<K> =
        trained.groupingBy(key).eachCount().filterValues { it >= 4 }.keys + walked.groupingBy(key).eachCount().filterValues { it >= minimumSteps }.keys
    val months = candidates({ YearMonth.from(it) }, 7)
        .filter { it.isBefore(YearMonth.from(today)) && it !in archivedMonths }.sorted()
        .map { buildMonthlyRewind(exercises, records, activity, it, today, zone) }
        .filter { it.isEligible(firstObserved, today) }
    val years = candidates({ it.year }, 30)
        .filter { it < today.year || it == yearRewindSeason(today) }.sorted()
        .mapNotNull { year ->
            val archived = archivedYears[year]
            if (archived != null && (!archived.isPartial || !today.isAfter(archived.through))) return@mapNotNull null
            buildYearRewind(exercises, records, activity, year, today, zone)
                .takeIf { it.isEligible(firstObserved) && (archived == null || (it.setCount >= archived.setCount && it.totalSteps >= archived.totalSteps)) }
        }
    return RestoredRewinds(months, years)
}

/** Une série retenue pour un rewind, avec son jour local et son volume (poids du corps inclus). */
internal class RewindSet(val record: Record, val day: LocalDate, val volumeKg: Double)

internal fun rewindSets(byId: Map<Int, Exercise>, records: List<Record>, through: LocalDate, zone: ZoneId): List<RewindSet> = records.mapNotNull { record ->
    val exercise = byId[record.exerciseId] ?: return@mapNotNull null
    // Lest négatif (assistance) : une vraie série au poids du corps, comptée comme les autres.
    if (record.reps <= 0 || !record.weight.isFinite() || (record.weight < 0f && !exercise.isBodyweight) || !record.bodyweightKg.isFinite()) return@mapNotNull null
    val day = Instant.ofEpochMilli(record.date).atZone(zone).toLocalDate()
    if (day.isAfter(through)) return@mapNotNull null
    val bodyweight = if (exercise.isBodyweight) record.bodyweightKg.coerceAtLeast(0f) else 0f
    RewindSet(record, day, (record.weight.toDouble() + bodyweight).coerceAtLeast(0.0) * record.reps)
}

/**
 * Records battus depuis [start], un par exercice, la plus forte hausse d'abord. La référence est
 * tout l'historique d'avant ; une première série pose une référence, ce n'est pas un record.
 */
internal fun rewindRecords(byId: Map<Int, Exercise>, sets: List<RewindSet>, start: LocalDate): List<RewindRecord> {
    val (before, current) = sets.partition { it.day.isBefore(start) }
    val references = before.groupBy { it.record.exerciseId }
    return current.map { it.record }.groupBy { it.exerciseId }.mapNotNull { (id, rows) ->
        val exercise = byId.getValue(id)
        val baseline = references[id]?.maxOf { calculatePerformance(exercise, it.record) }
            ?: calculatePerformance(exercise, rows.minWith(compareBy<Record> { it.date }.thenBy { it.id }))
        val best = rows.maxBy { calculatePerformance(exercise, it) }
        val performance = calculatePerformance(exercise, best)
        if (performance <= baseline || !performance.isFinite()) null
        else RewindRecord(exercise, best, if (baseline > 0f) (performance / baseline - 1f) * 100f else null)
    }.sortedByDescending { it.gainPercent ?: 0f }
}

internal fun rewindDay(entry: StepHistoryEntry): LocalDate? =
    runCatchingCancellable { LocalDate.parse(entry.dayKey, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()
