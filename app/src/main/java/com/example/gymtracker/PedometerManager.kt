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
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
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
    val history = mutableStateListOf<StepHistoryEntry>()

    private var prefs: SharedPreferences? = null
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val historyKey = "steps_history"
    private val historyLimit = 730
    private val recentHistoryDays = 30
    private val extendedHistoryDays = 730
    // A complete history read is costly (Health Connect quotas): at most every few hours.
    private val fullReadIntervalMs = 6L * 60 * 60 * 1000
    private val fullReadAtKey = "steps_full_read_at"
    private val fullReadDaysKey = "steps_full_read_days"
    private val fullReadStartKey = "steps_full_read_start"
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
            var refreshAll = true
            while (true) {
                syncHealthConnectHistory(context.applicationContext, onPermissionsRequired, refreshAll)
                if (refreshAll) withContext(Dispatchers.Main) { initialHistoryLoadFinished.value = true }
                refreshAll = false
                delay(60_000L)
            }
        }
    }

    fun stop() {
        syncJob?.cancel()
        syncJob = null
    }

    @SuppressLint("NewApi")
    private suspend fun syncHealthConnectHistory(
        context: Context,
        onPermissionsRequired: (Set<String>) -> Unit,
        refreshAll: Boolean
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
                    onPermissionsRequired(allMissingPermissions)
                }
                return
            }

            if (!grantedPermissions.contains(stepReadPermission)) {
                updateUnavailableState(trKey("Accès aux pas non autorisé"))
                return
            }

            val permittedHistoryDays = if (historyFeatureAvailable && grantedPermissions.contains(historyReadPermission)) {
                extendedHistoryDays
            } else {
                recentHistoryDays
            }

            val now = System.currentTimeMillis()
            val savedPrefs = prefs
            val previousFullReadStart = savedPrefs?.getString(fullReadStartKey, null)
                ?.let { runCatchingCancellable { LocalDate.parse(it) }.getOrNull() }
            val recentFullRead = refreshAll && savedPrefs != null && previousFullReadStart != null &&
                savedPrefs.getInt(fullReadDaysKey, 0) == permittedHistoryDays &&
                now - savedPrefs.getLong(fullReadAtKey, 0L) in 0 until fullReadIntervalMs
            val fullRead = refreshAll && !recentFullRead
            val historyDays = if (fullRead) permittedHistoryDays else 2
            val today = LocalDate.now()
            val startDate = today.minusDays((historyDays - 1).toLong())
            val startTime = startDate.atStartOfDay()
            val endTime = today.plusDays(1).atStartOfDay()

            val stepsByDay = readStepHistory(client, startTime, endTime)
            val activeCaloriesByDay = if (grantedPermissions.contains(activeCaloriesReadPermission)) {
                readActiveCaloriesHistory(client, startTime, endTime)
            } else {
                emptyMap()
            }
            val totalCaloriesByDay = if (grantedPermissions.contains(totalCaloriesReadPermission)) {
                readTotalCaloriesHistory(client, startTime, endTime)
            } else {
                emptyMap()
            }
            val todayCaloriesKey = dayKey(today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
            val hasTodayCalories = activeCaloriesByDay.containsKey(todayCaloriesKey) ||
                totalCaloriesByDay.containsKey(todayCaloriesKey)

            withContext(Dispatchers.Main) {
                val todayKey = currentDayKey()
                val previousTodaySteps = stepsToday.intValue
                val previousTodayCalories = caloriesToday.intValue
                val observedDays = history.filter { it.observedInTrack }.mapTo(HashSet()) { it.dayKey }
                val entries = (0 until historyDays).mapNotNull { offset ->
                    val date = startDate.plusDays(offset.toLong())
                    val key = dayKey(date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
                    val entry = StepHistoryEntry(
                        dayKey = key,
                        steps = stepsByDay[key] ?: 0,
                        caloriesKcal = activeCaloriesByDay[key] ?: totalCaloriesByDay[key] ?: 0,
                        calorieKind = when {
                            key in activeCaloriesByDay -> CalorieKind.ACTIVE
                            key in totalCaloriesByDay -> CalorieKind.TOTAL
                            else -> CalorieKind.UNKNOWN
                        },
                        observedInTrack = key == todayKey || key in observedDays
                    )
                    if (entry.dayKey == todayKey || entry.steps > 0 || entry.caloriesKcal > 0) entry else null
                }

                if (entries.isNotEmpty()) {
                    val startKey = startDate.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
                    val endKey = today.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
                    replaceHistory(mergeStepHistory(history.toList(), entries, startKey, endKey, historyLimit))
                }

                val todayEntry = entries.lastOrNull { it.dayKey == todayKey }
                    ?: history.lastOrNull { it.dayKey == todayKey }
                    ?: StepHistoryEntry(todayKey, previousTodaySteps, previousTodayCalories)
                stepsToday.intValue = todayEntry.steps
                caloriesToday.intValue = todayEntry.caloriesKcal
                caloriesAvailable.value = hasTodayCalories
                persistState(todayKey, todayEntry.steps, todayEntry.caloriesKcal, hasTodayCalories)

                healthConnectSynced.value = true
                when {
                    fullRead -> {
                        historyReadStart.value = startDate
                        savedPrefs?.edit {
                            putLong(fullReadAtKey, now)
                            putInt(fullReadDaysKey, permittedHistoryDays)
                            putString(fullReadStartKey, startDate.toString())
                        }
                    }
                    // The stored history still covers the range of the last complete read.
                    recentFullRead -> historyReadStart.value = previousFullReadStart
                    historyReadStart.value == null -> historyReadStart.value = startDate
                }
                historyReadEnd.value = today
                isAvailable.value = true
                missingPermissions.value = if (missingOptionalPermissions.isNotEmpty()) missingOptionalPermissions else emptySet()
                statusMessage.value = if (entries.isEmpty()) {
                    trKey("Aucune donnée Health Connect trouvée")
                } else if (permittedHistoryDays > recentHistoryDays) {
                    trKey("Historique système synchronisé")
                } else if (missingOptionalPermissions.isNotEmpty()) {
                    trKey("Pas synchronisés, options kcal/historique partielles")
                } else {
                    trKey("30 derniers jours synchronisés")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("GymTracker", "Santé Connect", e)
            updateUnavailableState(trKey("Synchronisation podomètre impossible"))
        }
    }

    private suspend fun readStepHistory(
        client: HealthConnectClient,
        startTime: java.time.LocalDateTime,
        endTime: java.time.LocalDateTime
    ): Map<String, Int> {
        val request = AggregateGroupByPeriodRequest(
            metrics = setOf(StepsRecord.COUNT_TOTAL),
            timeRangeFilter = TimeRangeFilter.between(startTime, endTime),
            timeRangeSlicer = java.time.Period.ofDays(1)
        )
        val countsByDay = mutableMapOf<String, Int>()
        client.aggregateGroupByPeriod(request).forEach { group ->
            val millis = group.startTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            countsByDay[dayKey(millis)] = group.result[StepsRecord.COUNT_TOTAL]?.toInt()?.coerceAtLeast(0) ?: 0
        }
        return countsByDay
    }

    private suspend fun readActiveCaloriesHistory(
        client: HealthConnectClient,
        startTime: java.time.LocalDateTime,
        endTime: java.time.LocalDateTime
    ): Map<String, Int> {
        val request = AggregateGroupByPeriodRequest(
            metrics = setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL),
            timeRangeFilter = TimeRangeFilter.between(startTime, endTime),
            timeRangeSlicer = java.time.Period.ofDays(1)
        )
        val caloriesByDay = mutableMapOf<String, Int>()
        client.aggregateGroupByPeriod(request).forEach { group ->
            val millis = group.startTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val calories = group.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]
                ?.inKilocalories
                ?.roundToInt()
            // Keep missing data absent so the other calorie source can be used.
            if (calories != null) caloriesByDay[dayKey(millis)] = calories.coerceAtLeast(0)
        }
        return caloriesByDay
    }

    private suspend fun readTotalCaloriesHistory(
        client: HealthConnectClient,
        startTime: java.time.LocalDateTime,
        endTime: java.time.LocalDateTime
    ): Map<String, Int> {
        val request = AggregateGroupByPeriodRequest(
            metrics = setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL),
            timeRangeFilter = TimeRangeFilter.between(startTime, endTime),
            timeRangeSlicer = java.time.Period.ofDays(1)
        )
        val caloriesByDay = mutableMapOf<String, Int>()
        client.aggregateGroupByPeriod(request).forEach { group ->
            val millis = group.startTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val calories = group.result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]
                ?.inKilocalories
                ?.roundToInt()
            // Keep missing data absent so the other calorie source can be used.
            if (calories != null) caloriesByDay[dayKey(millis)] = calories.coerceAtLeast(0)
        }
        return caloriesByDay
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
            history.addAll(list.sortedBy { dayKeyToMillis(it.dayKey) }.takeLast(historyLimit))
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
        while (history.size > historyLimit) {
            history.removeAt(0)
        }
        persistHistory()
    }

    private fun replaceHistory(entries: List<StepHistoryEntry>) {
        history.clear()
        history.addAll(entries.sortedBy { dayKeyToMillis(it.dayKey) }.takeLast(historyLimit))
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

private fun currentDayKey(): String = dayKey(System.currentTimeMillis())

internal fun dayKey(millis: Long): String = java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    .toLocalDate().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)

internal fun dayKeyToMillis(dayKey: String): Long = runCatchingCancellable {
    SimpleDateFormat("yyyyMMdd", Locale.US).parse(dayKey)?.time ?: System.currentTimeMillis()
}.getOrDefault(System.currentTimeMillis())
