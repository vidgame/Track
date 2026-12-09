package com.example.gymtracker

import java.util.Calendar

internal enum class ChartRange(private val key: String) {
    WEEK(trKey("1 sem.")), MONTH(trKey("1 mois")), THREE_MONTHS(trKey("3 mois")),
    SIX_MONTHS(trKey("6 mois")), YEAR(trKey("1 an")), ALL(trKey("Depuis tjs"));

    /** Libellé affiché, dans la langue de l'interface. */
    val label: String get() = tr(key)
}

internal fun getRangeStart(now: Long, range: ChartRange): Long {
    if (range == ChartRange.ALL) return Long.MIN_VALUE
    return Calendar.getInstance().apply {
        timeInMillis = now
        when (range) {
            ChartRange.WEEK -> add(Calendar.DAY_OF_YEAR, -7)
            ChartRange.MONTH -> add(Calendar.MONTH, -1)
            ChartRange.THREE_MONTHS -> add(Calendar.MONTH, -3)
            ChartRange.SIX_MONTHS -> add(Calendar.MONTH, -6)
            ChartRange.YEAR -> add(Calendar.YEAR, -1)
            ChartRange.ALL -> Unit
        }
    }.timeInMillis
}

internal fun chartRangeForHistory(
    records: List<Record>, selected: ChartRange? = null, now: Long = System.currentTimeMillis()
): ChartRange {
    if (selected != null) return selected
    val mostRecent = records.maxOfOrNull { it.date } ?: return ChartRange.THREE_MONTHS
    return listOf(ChartRange.THREE_MONTHS, ChartRange.SIX_MONTHS, ChartRange.YEAR)
        .firstOrNull { mostRecent >= getRangeStart(now, it) } ?: ChartRange.ALL
}
