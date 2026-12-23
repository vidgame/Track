package com.example.gymtracker

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.content.edit
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.*
import kotlin.math.roundToInt

// --- PODOMETRE (Données système via Health Connect) ---
object PedometerManager {
    var stepsToday = mutableIntStateOf(0)
    var caloriesToday = mutableIntStateOf(0)
    var isAvailable = mutableStateOf(false)
    var caloriesAvailable = mutableStateOf(false)
    var healthConnectSynced = mutableStateOf(false)
    var initialHistoryLoadFinished = mutableStateOf(false)
    private var historyReadStart = mutableStateOf<LocalDate?>(null)
    private var historyReadEnd = mutableStateOf<LocalDate?>(null)
    fun activityCovers(month: java.time.YearMonth): Boolean = healthConnectSynced.value &&
        historyReadStart.value?.let { !it.isAfter(month.atDay(1)) } == true &&
        historyReadEnd.value?.let { !it.isBefore(month.atEndOfMonth()) } == true
    /** Clé du message (texte français) : traduite à l'affichage avec tr(). */
    var statusMessage = mutableStateOf(trKey("Santé Connect non configuré"))
    var missingPermissions = mutableStateOf<Set<String>>(emptySet())
    /** Santé Connect ne laisse lire que les 30 derniers jours : l'accès à l'historique n'est pas accordé. */
    var historyLocked = mutableStateOf(false)
    val history = mutableStateListOf<StepHistoryEntry>()

    private var prefs: SharedPreferences? = null
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val historyKey = "steps_history"
    private val historyReadAtKey = "steps_history_read_at"
    private val backfillStartedKey = "steps_backfill_started"
    private val backfillNextKey = "steps_backfill_next"
    private val historyReadPermission = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
    private val stepReadPermission = HealthPermission.getReadPermission(StepsRecord::class)
    private val activeCaloriesReadPermission = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class)
    private val totalCaloriesReadPermission = HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
    private var syncJob: Job? = null

    fun start(
        context: Context,
        sharedPrefs: SharedPreferences,
        onPermissionsRequired: (Set<String>) -> Unit = {}
    ) {
        if (syncJob?.isActive == true) return
        initialHistoryLoadFinished.value = false
        healthConnectSynced.value = false
        historyReadStart.value = null
        historyReadEnd.value = null
        prefs = sharedPrefs
        loadHistory(sharedPrefs.getString(historyKey, null))
        restoreCachedToday(sharedPrefs)
        syncJob = syncScope.launch {
            val session = SyncSession()
            while (true) {
                syncHealthConnectHistory(context.applicationContext, onPermissionsRequired, session)
                withContext(Dispatchers.Main) { initialHistoryLoadFinished.value = true }
                delay(60_000L)
            }
        }
    }

    /** Ce qui reste à lire depuis l'ouverture de l'app. Un échec laisse la suite à faire au prochain passage. */
    private class SyncSession {
        var recentRead = false
        var historyRead = false
        var failures = 0
        var retryAtMs = 0L
    }

    fun stop() {
        syncJob?.cancel()
        syncJob = null
    }

    @SuppressLint("NewApi")
    private suspend fun syncHealthConnectHistory(
        context: Context,
        onPermissionsRequired: (Set<String>) -> Unit,
        session: SyncSession
    ) {
        try {
            val providerPackageName = "com.google.android.apps.healthdata"
            when (HealthConnectClient.getSdkStatus(context, providerPackageName)) {
                HealthConnectClient.SDK_UNAVAILABLE -> {
                    updateUnavailableState(trKey("Santé Connect indisponible sur ce téléphone"))
                    return
                }
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                    updateUnavailableState(trKey("Mets à jour Santé Connect"))
                    return
                }
                HealthConnectClient.SDK_AVAILABLE -> Unit
                else -> {
                    updateUnavailableState(trKey("Santé Connect indisponible"))
                    return
                }
            }

            val client = HealthConnectClient.getOrCreate(context, providerPackageName)
            val historyFeatureAvailable = client.features.getFeatureStatus(
                HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY
            ) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
            val grantedPermissions = client.permissionController.getGrantedPermissions()
            val missingRequiredPermissions = buildRequiredPermissions() - grantedPermissions
            val missingOptionalPermissions = buildOptionalPermissions(historyFeatureAvailable) - grantedPermissions
            val allMissingPermissions = (buildRequiredPermissions() + buildOptionalPermissions(historyFeatureAvailable)) - grantedPermissions

            if (missingRequiredPermissions.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    statusMessage.value = trKey("Autorisation Santé Connect requise")
                    missingPermissions.value = allMissingPermissions
                    historyLocked.value = false
                    onPermissionsRequired(allMissingPermissions)
                }
                return
            }

            if (!grantedPermissions.contains(stepReadPermission)) {
                updateUnavailableState(trKey("Accès aux pas non autorisé"))
                return
            }

            val source = HealthConnectSteps(client,
                readsActiveCalories = activeCaloriesReadPermission in grantedPermissions,
                readsTotalCalories = totalCaloriesReadPermission in grantedPermissions)
            val historyAllowed = historyFeatureAvailable && historyReadPermission in grantedPermissions
            val today = LocalDate.now()
            val recentDays = if (session.recentRead) 2 else RECENT_HISTORY_DAYS
            val recent = today.minusDays(recentDays - 1L)..today
            val recentEntries = readStepDays(source, recent, today, cachedDays())
            withContext(Dispatchers.Main) {
                publish(recentEntries, recent)
                publishToday(recentEntries, today)
                healthConnectSynced.value = true
                isAvailable.value = true
                missingPermissions.value = missingOptionalPermissions
                historyLocked.value = historyFeatureAvailable && !historyAllowed
                if (historyReadStart.value == null) historyReadStart.value = recent.start
                historyReadEnd.value = today
                statusMessage.value = when {
                    historyLocked.value -> trKey("Historique limité aux 30 derniers jours")
                    history.none { it.steps > 0 } -> trKey("Aucune donnée Health Connect trouvée")
                    historyAllowed && !session.historyRead -> trKey("Récupération de l’historique…")
                    historyAllowed -> trKey("Historique système synchronisé")
                    missingOptionalPermissions.isNotEmpty() -> trKey("Pas synchronisés, options kcal/historique partielles")
                    else -> trKey("30 derniers jours synchronisés")
                }
            }
            session.recentRead = true
            if (historyAllowed && !session.historyRead && System.currentTimeMillis() >= session.retryAtMs) readPastHistory(source, today, session)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("GymTracker", "Santé Connect", e)
            // Un raté passager ne masque pas les données déjà synchronisées : nouvel essai dans une minute.
            if (!healthConnectSynced.value) updateUnavailableState(trKey("Synchronisation podomètre impossible"))
        }
    }

    /** Remonte le passé tranche par tranche, en reprenant là où la dernière fois s'est arrêtée. */
    private suspend fun readPastHistory(source: StepSource, today: LocalDate, session: SyncSession) {
        val saved = prefs ?: return
        fun savedDate(key: String) = saved.getString(key, null)?.let { runCatchingCancellable { LocalDate.parse(it) }.getOrNull() }
        val interrupted = savedDate(backfillStartedKey)?.let { started -> savedDate(backfillNextKey)?.let { HistoryBackfill(started, it) } }
        val oldest = today.minusDays(HISTORY_DAYS - 1L)
        val backfill = nextBackfill(today, System.currentTimeMillis(), saved.getLong(historyReadAtKey, 0L), interrupted)
        try {
            if (backfill != null) {
                var chunk = historyChunk(backfill.next, today)
                while (chunk != null) {
                    val read = chunk
                    val entries = readStepDays(source, read, today, cachedDays(), complete = true)
                    val next = read.start.minusDays(1)
                    withContext(Dispatchers.Main) {
                        publish(entries, read)
                        historyReadStart.value = read.start
                        saved.edit { putString(backfillStartedKey, backfill.startedOn.toString()); putString(backfillNextKey, next.toString()) }
                    }
                    chunk = historyChunk(next, today)
                }
            }
            withContext(Dispatchers.Main) {
                historyReadStart.value = oldest
                val recentKey = today.minusDays(RECENT_HISTORY_DAYS.toLong()).stepKey()
                if (backfill != null) saved.edit {
                    // Rien trouvé avant les 30 derniers jours : l'app source écrit peut-être encore, on relira à la prochaine ouverture.
                    if (history.any { it.steps > 0 && it.dayKey <= recentKey }) putLong(historyReadAtKey, System.currentTimeMillis())
                    remove(backfillStartedKey); remove(backfillNextKey)
                }
                if (history.any { it.steps > 0 }) statusMessage.value = trKey("Historique système synchronisé")
            }
            session.historyRead = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Souvent le quota de Santé Connect : attendre 1, 2, 4… puis 15 minutes au plus.
            android.util.Log.w("GymTracker", "Historique Santé Connect", e)
            session.failures++
            session.retryAtMs = System.currentTimeMillis() + (60_000L shl (session.failures - 1).coerceAtMost(4)).coerceAtMost(15 * 60_000L)
        }
    }

    private suspend fun cachedDays(): Map<String, StepHistoryEntry> = withContext(Dispatchers.Main) { history.associateBy { it.dayKey } }

    private fun publish(entries: List<StepHistoryEntry>, period: ClosedRange<LocalDate>) {
        val merged = mergeStepDays(history.toList(), entries, period)
        if (merged != history.toList()) replaceHistory(merged)
    }

    private fun publishToday(entries: List<StepHistoryEntry>, today: LocalDate) {
        val entry = entries.last { it.dayKey == today.stepKey() }
        stepsToday.intValue = entry.steps
        caloriesToday.intValue = entry.caloriesKcal
        caloriesAvailable.value = entry.calorieKind != CalorieKind.UNKNOWN
        persistState(entry.dayKey, entry.steps, entry.caloriesKcal, caloriesAvailable.value)
    }

    private fun restoreCachedToday(sharedPrefs: SharedPreferences) {
        val todayKey = currentDayKey()
        val todayEntry = history.lastOrNull { it.dayKey == todayKey }
        val savedDay = sharedPrefs.getString("steps_day", "") ?: ""

        stepsToday.intValue = when {
            savedDay == todayKey -> sharedPrefs.getInt("steps_today", todayEntry?.steps ?: 0)
            todayEntry != null -> todayEntry.steps
            else -> 0
        }.coerceAtLeast(0)

        caloriesToday.intValue = when {
            savedDay == todayKey -> sharedPrefs.getInt("steps_calories_today", todayEntry?.caloriesKcal ?: 0)
            todayEntry != null -> todayEntry.caloriesKcal
            else -> 0
        }.coerceAtLeast(0)

        caloriesAvailable.value = if (savedDay == todayKey) {
            sharedPrefs.getBoolean("steps_calories_available", false)
        } else {
            false
        }

        if (todayEntry == null) {
            upsertHistory(StepHistoryEntry(todayKey, stepsToday.intValue, caloriesToday.intValue))
        }
    }

    private fun buildRequiredPermissions(): Set<String> = buildSet {
        add(stepReadPermission)
    }

    private fun buildOptionalPermissions(historyFeatureAvailable: Boolean): Set<String> = buildSet {
        add(activeCaloriesReadPermission)
        add(totalCaloriesReadPermission)
        if (historyFeatureAvailable) add(historyReadPermission)
    }

    private suspend fun updateUnavailableState(message: String) {
        withContext(Dispatchers.Main) {
            isAvailable.value = false
            caloriesAvailable.value = false
            healthConnectSynced.value = false
            missingPermissions.value = emptySet()
            historyLocked.value = false
            statusMessage.value = message
        }
    }

    private fun loadHistory(jsonStr: String?) {
        history.clear()
        if (jsonStr.isNullOrBlank()) return
        try {
            val jsonArray = JSONArray(jsonStr)
            val list = mutableListOf<StepHistoryEntry>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    StepHistoryEntry(
                        dayKey = obj.getString("day"),
                        steps = obj.optInt("steps", 0).coerceAtLeast(0),
                        caloriesKcal = obj.optInt("caloriesKcal", 0).coerceAtLeast(0),
                        calorieKind = runCatchingCancellable { CalorieKind.valueOf(obj.optString("calorieKind")) }.getOrDefault(CalorieKind.UNKNOWN),
                        observedInTrack = obj.optBoolean("observedInTrack", false)
                    )
                )
            }
            history.addAll(list.sortedBy { dayKeyToMillis(it.dayKey) }.takeLast(HISTORY_DAYS))
        } catch (e: Exception) {
            android.util.Log.w("GymTracker", "Santé Connect", e)
        }
    }

    private fun persistState(dayKey: String, steps: Int, caloriesKcal: Int, areCaloriesAvailable: Boolean) {
        prefs?.edit {
            putInt("steps_today", steps.coerceAtLeast(0))
            putInt("steps_calories_today", caloriesKcal.coerceAtLeast(0))
            putBoolean("steps_calories_available", areCaloriesAvailable)
            putString("steps_day", dayKey)
        }
    }

    private fun upsertHistory(entry: StepHistoryEntry) {
        if (entry.dayKey.isBlank()) return
        val index = history.indexOfFirst { it.dayKey == entry.dayKey }
        if (index >= 0) history[index] = entry else history.add(entry)
        history.sortBy { dayKeyToMillis(it.dayKey) }
        while (history.size > HISTORY_DAYS) {
            history.removeAt(0)
        }
        persistHistory()
    }

    private fun replaceHistory(entries: List<StepHistoryEntry>) {
        history.clear()
        history.addAll(entries.sortedBy { dayKeyToMillis(it.dayKey) }.takeLast(HISTORY_DAYS))
        persistHistory()
    }

    private fun persistHistory() {
        val jsonArray = JSONArray()
        history.forEach { item ->
            val obj = JSONObject()
            obj.put("day", item.dayKey)
            obj.put("steps", item.steps)
            obj.put("caloriesKcal", item.caloriesKcal)
            obj.put("calorieKind", item.calorieKind.name)
            obj.put("observedInTrack", item.observedInTrack)
            jsonArray.put(obj)
        }
        prefs?.edit { putString(historyKey, jsonArray.toString()) }
    }
}

/** Les totaux quotidiens de Santé Connect, sans double compte entre ses applications. */
private class HealthConnectSteps(private val client: HealthConnectClient, private val readsActiveCalories: Boolean, private val readsTotalCalories: Boolean) : StepSource {
    override suspend fun steps(from: LocalDate, to: LocalDate) = daily(StepsRecord.COUNT_TOTAL, from, to) { it.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() }
    override suspend fun activeCalories(from: LocalDate, to: LocalDate) =
        if (readsActiveCalories) daily(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL, from, to) { it.inKilocalories.roundToInt().coerceAtLeast(0) } else null
    override suspend fun totalCalories(from: LocalDate, to: LocalDate) =
        if (readsTotalCalories) daily(TotalCaloriesBurnedRecord.ENERGY_TOTAL, from, to) { it.inKilocalories.roundToInt().coerceAtLeast(0) } else null

    @SuppressLint("NewApi")
    override suspend fun recordedSteps(from: LocalDate, to: LocalDate): List<RecordedSteps> {
        val found = mutableListOf<RecordedSteps>()
        var page: String? = null
        do {
            val response = client.readRecords(ReadRecordsRequest(StepsRecord::class, TimeRangeFilter.between(from.atStartOfDay(), to.plusDays(1).atStartOfDay()), pageSize = 5_000, pageToken = page))
            response.records.mapTo(found) { RecordedSteps(it.startTime.atZone(it.startZoneOffset ?: ZoneId.systemDefault()).toLocalDate().stepKey(), it.metadata.dataOrigin.packageName, it.count) }
            page = response.pageToken
        } while (!page.isNullOrEmpty())
        return found
    }

    @SuppressLint("NewApi")
    private suspend fun <T : Any> daily(metric: AggregateMetric<T>, from: LocalDate, to: LocalDate, value: (T) -> Int): Map<String, Int> =
        client.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(
            metrics = setOf(metric),
            timeRangeFilter = TimeRangeFilter.between(from.atStartOfDay(), to.plusDays(1).atStartOfDay()),
            timeRangeSlicer = java.time.Period.ofDays(1)
        )).mapNotNull { day -> day.result[metric]?.let { day.startTime.toLocalDate().stepKey() to value(it) } }.toMap()
}

private fun currentDayKey(): String = dayKey(System.currentTimeMillis())

internal fun dayKey(millis: Long): String = java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    .toLocalDate().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)

internal fun dayKeyToMillis(dayKey: String): Long = runCatchingCancellable {
    SimpleDateFormat("yyyyMMdd", Locale.US).parse(dayKey)?.time ?: System.currentTimeMillis()
}.getOrDefault(System.currentTimeMillis())
