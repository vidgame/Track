package com.example.gymtracker

import java.time.LocalDate
import java.time.format.DateTimeFormatter

// Lecture de l'historique des pas, par tranches : les 30 derniers jours d'abord, puis le passé en remontant.
// Chaque tranche lue est gardée. Une coupure (app fermée, quota de Santé Connect) ne fait donc rien recommencer.

internal const val HISTORY_DAYS = 730
/** Ce que Santé Connect laisse lire sans l'autorisation d'accès à l'historique. */
internal const val RECENT_HISTORY_DAYS = 30
private const val HISTORY_CHUNK_DAYS = 90L
// Relire tout le passé est coûteux (quotas de Santé Connect) : au plus toutes les six heures.
private const val FULL_READ_INTERVAL_MS = 6L * 60 * 60 * 1000

/** Les totaux de Santé Connect, par jour (« 20261224 »). Un jour sans mesure est absent ; null = lecture non autorisée. */
internal interface StepSource {
    suspend fun steps(from: LocalDate, to: LocalDate): Map<String, Int>
    suspend fun activeCalories(from: LocalDate, to: LocalDate): Map<String, Int>?
    suspend fun totalCalories(from: LocalDate, to: LocalDate): Map<String, Int>?
    /** Les enregistrements eux-mêmes, avec l'application qui les a écrits. */
    suspend fun recordedSteps(from: LocalDate, to: LocalDate): List<RecordedSteps>
}
internal data class RecordedSteps(val dayKey: String, val app: String, val count: Long)

/**
 * Santé Connect ne totalise que les applications de sa liste de priorité : les pas d'une application désinstallée ou
 * retirée de cette liste y restent, mais son total les ignore. On les retrouve jour par jour, en gardant l'application
 * qui en a compté le plus : les additionner compterait deux fois les mêmes pas.
 */
internal fun uncountedSteps(records: List<RecordedSteps>): Map<String, Int> = records.groupBy { it.dayKey }.mapValues { (_, day) ->
    day.groupBy { it.app }.maxOf { (_, own) -> own.sumOf { it.count } }.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
}

/** Les suites de jours sans aucun pas. */
internal fun stepGaps(period: ClosedRange<LocalDate>, steps: Map<String, Int>): List<ClosedRange<LocalDate>> {
    val gaps = mutableListOf<ClosedRange<LocalDate>>()
    var day = period.start
    while (day <= period.endInclusive) {
        val start = day
        while (day <= period.endInclusive && (steps[day.stepKey()] ?: 0) == 0) day = day.plusDays(1)
        if (day > start) gaps += start..day.minusDays(1) else day = day.plusDays(1)
    }
    return gaps
}

internal fun LocalDate.stepKey(): String = format(DateTimeFormatter.BASIC_ISO_DATE)

/** Une remontée du passé en cours : tout ce qui suit [next] est déjà lu. */
internal data class HistoryBackfill(val startedOn: LocalDate, val next: LocalDate)

/** Où reprendre la remontée du passé, ou null si elle est finie depuis peu. */
internal fun nextBackfill(today: LocalDate, nowMs: Long, completedAtMs: Long, saved: HistoryBackfill?): HistoryBackfill? = when {
    nowMs - completedAtMs in 0 until FULL_READ_INTERVAL_MS -> null
    // Les 30 derniers jours sont relus à chaque ouverture : ils couvrent les jours passés depuis l'interruption.
    saved != null && saved.startedOn in today.minusDays(RECENT_HISTORY_DAYS - 2L)..today -> saved
    else -> HistoryBackfill(today, today.minusDays(RECENT_HISTORY_DAYS.toLong()))
}

/** La tranche qui finit à [until], ou null une fois tout l'historique remonté. */
internal fun historyChunk(until: LocalDate, today: LocalDate): ClosedRange<LocalDate>? {
    val oldest = today.minusDays(HISTORY_DAYS - 1L)
    return if (until < oldest) null else maxOf(oldest, until.minusDays(HISTORY_CHUNK_DAYS - 1))..until
}

/**
 * Les jours mesurés d'une période. Seuls les pas sont indispensables : si les calories ne se lisent pas,
 * celles de [cached] sont gardées. L'énergie totale, bien plus lente à obtenir, ne sert que sans calories actives.
 * Avec [complete], un jour sans total dont les enregistrements ne se lisent pas fait échouer la période, à relire plus tard.
 */
internal suspend fun readStepDays(source: StepSource, period: ClosedRange<LocalDate>, today: LocalDate, cached: Map<String, StepHistoryEntry>, complete: Boolean = false): List<StepHistoryEntry> {
    val from = period.start
    val to = period.endInclusive
    val todayKey = today.stepKey()
    val counted = source.steps(from, to)
    val steps = counted + stepGaps(period, counted).flatMap { gap ->
        runCatchingCancellable { source.recordedSteps(gap.start, gap.endInclusive) }.onFailure { if (complete) throw it }.getOrNull().orEmpty()
    }.let(::uncountedSteps)
    val days = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.map { it.stepKey() }.toList()
    var failed = false
    suspend fun calories(read: suspend () -> Map<String, Int>?): Map<String, Int> =
        runCatchingCancellable { read() }.onFailure { failed = true }.getOrNull().orEmpty()
    val active = calories { source.activeCalories(from, to) }
    val needed = days.filter { (steps[it] ?: 0) > 0 || it == todayKey }
    val total = if (needed.all { it in active }) emptyMap() else calories { source.totalCalories(from, to) }
    return days.mapNotNull { key ->
        val count = steps[key] ?: 0
        if (key !in needed && key !in active) return@mapNotNull null
        val known = cached[key]
        val entry = StepHistoryEntry(key, count, observedInTrack = key == todayKey || known?.observedInTrack == true)
        when {
            key in active -> entry.copy(caloriesKcal = active.getValue(key), calorieKind = CalorieKind.ACTIVE)
            failed && known != null -> entry.copy(caloriesKcal = known.caloriesKcal, calorieKind = known.calorieKind)
            key in total -> entry.copy(caloriesKcal = total.getValue(key), calorieKind = CalorieKind.TOTAL)
            else -> entry
        }.takeIf { key == todayKey || it.steps > 0 || it.caloriesKcal > 0 }
    }
}

/** Remplace les jours de la période par ceux qui viennent d'être lus. Une période revenue sans aucun pas n'efface pas ceux déjà connus. */
internal fun mergeStepDays(cached: List<StepHistoryEntry>, read: List<StepHistoryEntry>, period: ClosedRange<LocalDate>): List<StepHistoryEntry> {
    val start = period.start.stepKey()
    val end = period.endInclusive.stepKey()
    val kept = if (read.any { it.steps > 0 }) emptyList() else cached.filter { it.dayKey in start..end && it.steps > 0 }
    return mergeStepHistory(cached, kept + read, start, end, HISTORY_DAYS)
}
