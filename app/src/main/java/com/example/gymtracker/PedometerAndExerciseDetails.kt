package com.example.gymtracker

import androidx.compose.ui.graphics.asImageBitmap
import android.app.DatePickerDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.AlarmManager
import android.app.TimePickerDialog
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.ActivityNotFoundException
import android.net.Uri
import android.media.RingtoneManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.graphics.drawable.Icon
import org.json.JSONArray
import org.json.JSONObject
import android.view.ViewTreeObserver
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.zIndex
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.core.content.FileProvider
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlin.math.round
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException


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
    var statusMessage = mutableStateOf("Santé Connect non configuré")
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
                    updateUnavailableState("Santé Connect indisponible sur ce téléphone")
                    return
                }
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                    updateUnavailableState("Mets à jour Santé Connect")
                    return
                }
                HealthConnectClient.SDK_AVAILABLE -> Unit
                else -> {
                    updateUnavailableState("Santé Connect indisponible")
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
                    statusMessage.value = "Autorisation Santé Connect requise"
                    missingPermissions.value = allMissingPermissions
                    onPermissionsRequired(allMissingPermissions)
                }
                return
            }

            if (!grantedPermissions.contains(stepReadPermission)) {
                updateUnavailableState("Accès aux pas non autorisé")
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
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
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
                    "Aucune donnée Health Connect trouvée"
                } else if (permittedHistoryDays > recentHistoryDays) {
                    "Historique système synchronisé"
                } else if (missingOptionalPermissions.isNotEmpty()) {
                    "Pas synchronisés, options kcal/historique partielles"
                } else {
                    "30 derniers jours synchronisés"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("GymTracker", "Santé Connect", e)
            updateUnavailableState("Synchronisation podomètre impossible")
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
                        calorieKind = runCatching { CalorieKind.valueOf(obj.optString("calorieKind")) }.getOrDefault(CalorieKind.UNKNOWN),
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

@Composable
fun PedometerCard(compact: Boolean = false, onDetailsClick: () -> Unit = {}) {
    val context = LocalContext.current
    val steps = PedometerManager.stepsToday.intValue
    val caloriesToday = PedometerManager.caloriesToday.intValue
    val available = PedometerManager.isAvailable.value
    val caloriesAvailable = PedometerManager.caloriesAvailable.value
    val sourceLabel = PedometerManager.statusMessage.value
    val showConnectButton = PedometerManager.missingPermissions.value.isNotEmpty()
    Card(colors = CardDefaults.cardColors(containerColor = Color.Transparent), shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(CardBg, Color(0xFF13131A))), RoundedCornerShape(24.dp)).border(1.dp, NeonBlue.copy(alpha = 0.3f), RoundedCornerShape(24.dp))) {
        Row(modifier = Modifier.padding(if (compact) 16.dp else 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(if (compact) 44.dp else 56.dp).clip(RoundedCornerShape(16.dp)).background(NeonBlue.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { Icon(Icons.Default.DirectionsWalk, null, tint = NeonBlue, modifier = Modifier.size(if (compact) 24.dp else 32.dp)) }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Activité Journalière", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = if (compact) 14.sp else 16.sp)
                Text(if (available || PedometerManager.healthConnectSynced.value) "${formatStepCount(steps)} pas aujourd'hui" else "Données podomètre indisponibles", color = TextGray, fontSize = if (compact) 12.sp else 14.sp)
                Text(if (caloriesAvailable) "${formatCaloriesKcal(caloriesToday)} kcal" else "Aucune donnée de calories dans Santé Connect", color = TextGray, fontSize = if (compact) 11.sp else 13.sp)
                Text(sourceLabel, color = if (available || PedometerManager.healthConnectSynced.value) NeonGreen else NeonOrange, fontSize = if (compact) 10.sp else 12.sp)
                if (showConnectButton) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { (context as? MainActivity)?.triggerHealthConnectPermissionRequest() },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.4f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Connecter", color = NeonBlue, fontSize = if (compact) 10.sp else 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Button(onClick = onDetailsClick, colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) { Text("Détails", color = NeonBlue, fontSize = if (compact) 10.sp else 12.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

private data class StepChartPoint(val date: Long, val steps: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PedometerDetailScreen(onDismiss: () -> Unit) {
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            today = LocalDate.now()
            delay(60_000L)
        }
    }
    PedometerDetailContent(today, onDismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PedometerDetailContent(today: LocalDate, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val stepsToday = PedometerManager.stepsToday.intValue
    val caloriesToday = PedometerManager.caloriesToday.intValue
    val available = PedometerManager.isAvailable.value
    val caloriesAvailable = PedometerManager.caloriesAvailable.value
    val sourceLabel = PedometerManager.statusMessage.value
    val showConnectButton = PedometerManager.missingPermissions.value.isNotEmpty()
    var selectedWeekOffset by remember { mutableIntStateOf(0) }
    val historySnapshot by remember {
        derivedStateOf { PedometerManager.history.toList() }
    }

    val weekPoints by remember(selectedWeekOffset, historySnapshot, today) {
        derivedStateOf { buildWeekSeries(historySnapshot, selectedWeekOffset, today) }
    }
    val weekSummary = remember(selectedWeekOffset, historySnapshot, today) {
        summarizePedometerWeek(historySnapshot, selectedWeekOffset, today)
    }
    val selectedWeekStart by remember(selectedWeekOffset, today) {
        derivedStateOf { weekStartForOffset(selectedWeekOffset, today) }
    }
    val selectedWeekEnd by remember(selectedWeekStart) {
        derivedStateOf { addDays(selectedWeekStart, 6) }
    }
    val earliestWeekStart by remember(historySnapshot, selectedWeekStart) {
        derivedStateOf {
            historySnapshot.minOfOrNull { weekStartForDayKey(it.dayKey) } ?: selectedWeekStart
        }
    }
    val canGoBack = selectedWeekStart > earliestWeekStart
    val canGoForward = selectedWeekOffset > 0
    val bestDay by remember(weekPoints) {
        derivedStateOf { weekPoints.filter { it.steps > 0 }.maxByOrNull { it.steps } }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            containerColor = DarkBg,
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text("Podomètre", color = TextWhite, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, null, tint = TextWhite)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = DarkBg)
                )
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBg),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, NeonBlue.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(NeonBlue.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.DirectionsWalk,
                                    null,
                                    tint = NeonBlue,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Aujourd'hui", color = TextGray, fontSize = 13.sp)
                                Text(
                                    "${formatStepCount(stepsToday)} pas",
                                    color = TextWhite,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 28.sp
                                )
                                Text(
                                    sourceLabel,
                                    color = if (available || PedometerManager.healthConnectSynced.value) NeonGreen else NeonOrange,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    if (caloriesAvailable) "${formatCaloriesKcal(caloriesToday)} kcal" else "Aucune donnée de calories dans Santé Connect",
                                    color = TextGray,
                                    fontSize = 12.sp
                                )
                                if (showConnectButton) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    OutlinedButton(
                                        onClick = { (context as? MainActivity)?.triggerHealthConnectPermissionRequest() },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.4f))
                                    ) {
                                        Text("Connecter", color = NeonBlue, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { selectedWeekOffset += 1 },
                            enabled = canGoBack,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(CardBgElevated)
                        ) {
                            Icon(
                                Icons.Rounded.ChevronLeft,
                                "Semaine précédente",
                                tint = if (canGoBack) TextWhite else TextGray
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CardBgElevated),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    "Semaine du ${formatShortDate(selectedWeekStart)} au ${formatShortDate(selectedWeekEnd)}",
                                    color = TextWhite,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    when (selectedWeekOffset) {
                                        0 -> "Semaine en cours"
                                        1 -> "Semaine précédente"
                                        else -> "${selectedWeekOffset} semaines en arrière"
                                    },
                                    color = TextGray,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        IconButton(
                            onClick = { selectedWeekOffset -= 1 },
                            enabled = canGoForward,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(CardBgElevated)
                        ) {
                            Icon(
                                Icons.Rounded.ChevronRight,
                                "Semaine suivante",
                                tint = if (canGoForward) TextWhite else TextGray
                            )
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Aperçu", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text(
                                "Moyenne : ${weekSummary.averageSteps?.let(::formatStepCount) ?: "—"}",
                                color = TextGray,
                                fontSize = 12.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            PedometerStatCard(
                                label = "Moyenne",
                                value = weekSummary.averageSteps?.let(::formatStepCount) ?: "—",
                                subtitle = "${weekSummary.stepDays} jours renseignés",
                                icon = Icons.Default.Timeline,
                                tint = NeonPurple,
                                modifier = Modifier.weight(1f)
                            )
                            PedometerStatCard(
                                label = "Meilleur jour",
                                value = formatStepCount(bestDay?.steps ?: 0),
                                subtitle = bestDay?.let { formatDayLabel(it.date) } ?: "Aucune donnée",
                                icon = Icons.Default.EmojiEvents,
                                tint = NeonGreen,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            PedometerStatCard(
                                label = "Calories actives",
                                value = weekSummary.averageActiveCalories?.let { "${formatCaloriesKcal(it)} kcal/j" } ?: "—",
                                subtitle = if (weekSummary.activeCalorieDays > 0) "${weekSummary.activeCalorieDays} jours renseignés · hors repos" else "Données indisponibles",
                                icon = Icons.Default.LocalFireDepartment,
                                tint = NeonOrange,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                item {
                    Text("Évolution", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    if (weekPoints.isNotEmpty()) {
                        PedometerWeeklyBarChart(
                            points = weekPoints,
                            selectedWeekOffset = selectedWeekOffset
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(CardBgElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Pas encore de données", color = TextGray)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PedometerStatCard(
    label: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBgElevated),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.border(1.dp, tint.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                Text(label, color = TextGray, fontSize = 12.sp)
            }
            Text(value, color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text(subtitle, color = TextGray, fontSize = 11.sp)
        }
    }
}

@Composable
private fun PedometerHistoryChart(points: List<StepChartPoint>) {
    if (points.isEmpty()) return

    val density = LocalDensity.current
    val axisDateFormat = remember { SimpleDateFormat("dd/MM", Locale.FRANCE) }
    val tooltipDateFormat = remember { SimpleDateFormat("EEE d MMM", Locale.FRANCE) }
    val maxVal = (points.maxOf { it.steps }.toFloat() * 1.15f).coerceAtLeast(1f)
    val minVal = 0f
    val range = (maxVal - minVal).coerceAtLeast(1f)
    val gridLines = 4
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    val leftPad = with(density) { 56.dp.toPx() }
    val rightPad = with(density) { 16.dp.toPx() }
    val topPad = with(density) { 20.dp.toPx() }
    val bottomPad = with(density) { 28.dp.toPx() }
    val labelPaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#A8A8A8")
            textSize = with(density) { 11.sp.toPx() }
            isAntiAlias = true
        }
    }

    val positions = remember(points, canvasSize) {
        if (canvasSize.width == 0 || points.isEmpty()) emptyList()
        else {
            val width = canvasSize.width.toFloat()
            val height = canvasSize.height.toFloat()
            val plotWidth = width - leftPad - rightPad
            val plotHeight = height - topPad - bottomPad
            points.mapIndexed { i, p ->
                val x = leftPad + (i.toFloat() / (points.size - 1).coerceAtLeast(1)) * plotWidth
                val y = topPad + (1f - (p.steps - minVal) / range) * plotHeight
                Offset(x, y)
            }
        }
    }

    LaunchedEffect(points) {
        selectedIndex = points.lastIndex
    }

    Box(modifier = Modifier.fillMaxWidth().height(260.dp)) {
        selectedIndex?.let { idx ->
            val point = points.getOrNull(idx)
            if (point != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                        .zIndex(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardBgElevated)
                        .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        "${tooltipDateFormat.format(Date(point.date))} à ${formatStepCount(point.steps)} pas",
                        color = TextWhite,
                        fontSize = 12.sp
                    )
                }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(CardBgElevated, CardBg)), RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
                .padding(8.dp)
                .onSizeChanged { canvasSize = it }
                .pointerInput(points, positions) {
                    detectTapGestures { tap ->
                        if (positions.isEmpty()) return@detectTapGestures
                        val hitRadius = with(density) { 28.dp.toPx() }
                        val nearest = positions.mapIndexed { index, pos -> index to pos }.minByOrNull { (_, pos) -> (pos - tap).getDistance() }
                        if (nearest != null && (nearest.second - tap).getDistance() <= hitRadius) {
                            selectedIndex = nearest.first
                        }
                    }
                }
        ) {
            if (positions.isEmpty()) return@Canvas
            val width = size.width
            val height = size.height
            val plotWidth = width - leftPad - rightPad
            val plotHeight = height - topPad - bottomPad

            repeat(gridLines + 1) { i ->
                val y = topPad + (plotHeight / gridLines) * i
                drawLine(Color.White.copy(alpha = 0.05f), Offset(leftPad, y), Offset(width - rightPad, y), strokeWidth = 1.dp.toPx())
                val value = ((maxVal / gridLines) * (gridLines - i)).roundToInt()
                drawContext.canvas.nativeCanvas.drawText(formatStepCount(value), 0f, y + 4.dp.toPx(), labelPaint)
            }
            drawLine(Color.White.copy(alpha = 0.08f), Offset(leftPad, topPad), Offset(leftPad, height - bottomPad), strokeWidth = 1.2.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.08f), Offset(leftPad, height - bottomPad), Offset(width - rightPad, height - bottomPad), strokeWidth = 1.2.dp.toPx())

            val path = Path()
            positions.forEachIndexed { i, pos ->
                if (i == 0) path.moveTo(pos.x, pos.y) else path.lineTo(pos.x, pos.y)
            }
            drawPath(path, NeonBlue, style = Stroke(2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (positions.size >= 2) {
                val fillPath = Path().apply {
                    addPath(path)
                    lineTo(positions.last().x, height - bottomPad)
                    lineTo(positions.first().x, height - bottomPad)
                    close()
                }
                drawPath(fillPath, Brush.verticalGradient(listOf(NeonBlue.copy(alpha = 0.25f), Color.Transparent)))
            }

            positions.forEachIndexed { i, pos ->
                val isSelected = selectedIndex == i
                drawCircle(if (isSelected) NeonPurple else NeonBlue, if (isSelected) 6.dp.toPx() else 4.dp.toPx(), pos)
            }

            val labelIndices = when {
                points.size <= 8 -> points.indices.toList()
                points.size <= 16 -> points.indices.filter { it % 2 == 0 || it == points.lastIndex }
                else -> listOf(0, points.size / 2, points.lastIndex)
            }.distinct()
            labelIndices.forEach { i ->
                val dateLabel = axisDateFormat.format(Date(points[i].date))
                val x = positions[i].x - labelPaint.measureText(dateLabel) / 2f
                val y = height - 6.dp.toPx()
                drawContext.canvas.nativeCanvas.drawText(dateLabel, x, y, labelPaint)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseDetailScreen(exercise: Exercise, viewModel: GymViewModel, onDismiss: () -> Unit) {
    var mediaRecord by rememberSaveable(stateSaver = MediaRecordSaver) { mutableStateOf<Record?>(null) }
    var recordToShare by remember { mutableStateOf<Record?>(null) }
    val records by remember(viewModel, exercise.id) { viewModel.getRecords(exercise.id) }.collectAsState(initial = emptyList())
    var showLogDialog by remember { mutableStateOf(false) }; var showEditDialog by remember { mutableStateOf(false) }; var showDeleteConfirm by remember { mutableStateOf(false) }
    var recordToEdit by remember { mutableStateOf<Record?>(null) }; var recordToDelete by remember { mutableStateOf<Record?>(null) }; var showRecordOptions by remember { mutableStateOf<Record?>(null) }
    var chartMode by remember { mutableStateOf(ChartMode.PROGRESSION) }
    var selectedChartRange by remember(exercise.id) { mutableStateOf<ChartRange?>(null) }
    val chartRange = remember(records, selectedChartRange) { chartRangeForHistory(records, selectedChartRange) }
    var oneRmBasis by remember { mutableStateOf(OneRmBasis.MAX) }
    val historyDays = remember(records) { groupWorkoutHistoryByDay(records) }
    val performanceById = remember(records, exercise) { records.associate { it.id to calculatePerformance(exercise, it) } }
    val uniqueMaxes by remember(performanceById) { derivedStateOf { performanceById.values.distinct().sortedDescending() } }
    val firstMax = uniqueMaxes.getOrNull(0); val secondMax = uniqueMaxes.getOrNull(1); val thirdMax = uniqueMaxes.getOrNull(2)
    val oldestFirstId by remember(records, performanceById, firstMax) { derivedStateOf { records.filter { performanceById[it.id] == firstMax }.minByOrNull { it.date }?.id } }
    val chartRecords by remember(records, chartRange) {
        derivedStateOf {
            val start = getRangeStart(System.currentTimeMillis(), chartRange)
            if (start == Long.MIN_VALUE) records else records.filter { it.date >= start }
        }
    }
    val chartPoints by remember(chartRecords, performanceById) {
        derivedStateOf {
            chartRecords.groupBy { startOfDay(it.date) }
                .mapNotNull { (day, dayRecords) ->
                    val bestRecord = dayRecords.maxByOrNull { performanceById[it.id] ?: 0f } ?: return@mapNotNull null
                    val bestValue = performanceById[bestRecord.id] ?: 0f
                    ChartPoint(day, bestValue, bestRecord)
                }
                .sortedBy { it.date }
        }
    }
    val baseOneRm by remember(chartRecords, performanceById, oneRmBasis) {
        derivedStateOf {
            if (chartRecords.isEmpty()) null
            else {
                val record = when (oneRmBasis) {
                    OneRmBasis.MAX -> chartRecords.maxByOrNull { performanceById[it.id] ?: 0f }
                    OneRmBasis.RECENT -> chartRecords.maxByOrNull { it.date }
                }
                record?.let { performanceById[it.id] ?: 0f }
            }
        }
    }
    val repEstimates by remember(baseOneRm) {
        derivedStateOf {
            val base = baseOneRm ?: return@derivedStateOf emptyList()
            (1..20).map { reps -> RepPoint(reps, estimatedWeightForReps(base, reps)) }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            containerColor = DarkBg,
            topBar = { CenterAlignedTopAppBar(title = { Text(exercise.name, color = TextWhite, fontWeight = FontWeight.Bold) }, navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, null, tint = TextWhite) } }, actions = { IconButton(onClick = { showEditDialog = true }) { Icon(Icons.Default.Edit, null, tint = NeonBlue) }; IconButton(onClick = { showDeleteConfirm = true }) { Icon(Icons.Rounded.Delete, null, tint = NeonRed) } }, colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = DarkBg)) },
            floatingActionButton = { FloatingActionButton(onClick = { showLogDialog = true }, containerColor = NeonBlue, shape = RoundedCornerShape(16.dp)) { Icon(Icons.Default.Add, null, tint = Color.Black) } }
        ) { padding ->
            LazyColumn(modifier = Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
                item {
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Graphique", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ChartModeChip(label = "Progression", selected = chartMode == ChartMode.PROGRESSION) { chartMode = ChartMode.PROGRESSION }
                                ChartModeChip(label = "Rep Max", selected = chartMode == ChartMode.REP_ESTIMATE) { chartMode = ChartMode.REP_ESTIMATE }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        if (chartMode == ChartMode.PROGRESSION) {
                            ChartRangeSelector(selected = chartRange, onSelect = { selectedChartRange = it })
                            Spacer(modifier = Modifier.height(12.dp))
                            if (chartPoints.isNotEmpty()) {
                                ChartComponentPro(points = chartPoints, onPointClick = { showRecordOptions = it })
                            } else {
                                EmptyWorkoutChart(hasHistory = records.isNotEmpty(), onShowAll = { selectedChartRange = ChartRange.ALL })
                            }
                        } else {
                            OneRmBasisSelector(selected = oneRmBasis, onSelect = { oneRmBasis = it })
                            Spacer(modifier = Modifier.height(8.dp))
                            if (repEstimates.isNotEmpty()) {
                                RepMaxChart(points = repEstimates)
                            } else {
                                EmptyWorkoutChart(hasHistory = records.isNotEmpty(), onShowAll = { selectedChartRange = ChartRange.ALL })
                            }
                        }
                        Spacer(modifier = Modifier.height(32.dp))
                        Text("Historique", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
                items(historyDays, key = { it.day }) { historyDay ->
                    val isMostRecent = historyDay.day == historyDays.first().day
                    fun medalFor(record: Record): Pair<String?, Color?> {
                        val recordPerf = performanceById[record.id] ?: 0f
                        return when {
                            recordPerf == firstMax && record.id == oldestFirstId -> Pair("PR 🏆", Gold)
                            recordPerf == firstMax -> Pair("🏆", Gold)
                            recordPerf == secondMax -> Pair("🥈", Silver)
                            recordPerf == thirdMax -> Pair("🥉", Bronze)
                            else -> Pair(null, null)
                        }
                    }
                    if (historyDay.records.size == 1) {
                        val record = historyDay.records.single()
                        val (medalText, medalColor) = medalFor(record)
                        LogItem(
                            record = record,
                            performance = performanceById[record.id] ?: 0f,
                            weightDisplay = formatWeightDisplay(exercise, record),
                            medalText = medalText,
                            medalColor = medalColor,
                            isFavorite = viewModel.favorites[record.id] ?: false,
                            isMostRecent = isMostRecent,
                            onClick = { showRecordOptions = record }
                        )
                    } else {
                        var expanded by rememberSaveable { mutableStateOf(false) }
                        val best = historyDay.records.maxByOrNull { performanceById[it.id] ?: 0f }!!
                        val (bestMedalText, bestMedalColor) = medalFor(best)
                        val accent = bestMedalColor ?: NeonBlue
                        val latestDate = historyDay.records.first().date
                        val dateLabel = remember(latestDate) {
                            getRelativeTime(latestDate)
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.06f).compositeOver(CardBgElevated)),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.3f)),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .semantics { stateDescription = if (expanded) "Séries affichées" else "Séries masquées" }
                                    .clickable(role = Role.Button, onClickLabel = if (expanded) "Masquer les séries" else "Afficher les séries") { expanded = !expanded }
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(dateLabel, color = if (isMostRecent) TextWhite else TextGray, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                        Text(
                                            "${historyDay.records.size} séries",
                                            color = accent,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                                .background(accent.copy(alpha = 0.12f))
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text("MEILLEURE SÉRIE", color = TextGray, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Row(verticalAlignment = Alignment.Bottom) {
                                        Text(formatWeightDisplay(exercise, best), color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                        Text(" x ${best.reps}", color = TextGray, fontSize = 16.sp)
                                        if (bestMedalText != null && bestMedalColor != null) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(bestMedalText, color = bestMedalColor, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = accent)
                            }
                            if (expanded) {
                                historyDay.records.forEach { record ->
                                    val (medalText, medalColor) = medalFor(record)
                                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = TextWhite.copy(alpha = 0.08f))
                                    HistorySetRow(
                                        record = record,
                                        performance = performanceById[record.id] ?: 0f,
                                        weightDisplay = formatWeightDisplay(exercise, record),
                                        medalText = medalText,
                                        medalColor = medalColor,
                                        isFavorite = viewModel.favorites[record.id] ?: false,
                                        onClick = { showRecordOptions = record }
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
    if (showLogDialog) PremiumLogDialog(exercise = exercise, existingRecord = recordToEdit, defaultBodyweightKg = viewModel.bodyweightKg.value, onDismiss = { showLogDialog = false; recordToEdit = null }, onSave = { r -> if(recordToEdit!=null) viewModel.updateRecord(r) else viewModel.addRecord(r); showLogDialog = false; recordToEdit = null })
    if (showEditDialog) EditExerciseDialog(currentName = exercise.name, currentCategory = exercise.category, currentIsBodyweight = exercise.isBodyweight, currentBodyweightKg = exercise.bodyweightKg, onDismiss = { showEditDialog = false }, onConfirm = { n, c, isBw, bw -> viewModel.editExercise(exercise, n, c, isBw, bw); showEditDialog = false; onDismiss() } )
    if (showDeleteConfirm) DeleteConfirmationDialog("Supprimer l'exercice ?", "Cette action effacera tout l'historique associé.", { viewModel.deleteExercise(exercise); showDeleteConfirm = false; onDismiss() }, { showDeleteConfirm = false })
    recordToDelete?.let { rec -> DeleteConfirmationDialog("Supprimer ce record ?", "Voulez-vous vraiment effacer cette performance ?", { viewModel.deleteRecord(rec); recordToDelete = null }, { recordToDelete = null }) }
    showRecordOptions?.let { rec ->
        RecordActionDialog(
            record = rec,
            weightDisplay = formatWeightDisplay(exercise, rec),
            isFavorite = viewModel.favorites[rec.id] ?: false,
            onToggleFavorite = { viewModel.toggleFavorite(rec.id) },
            onEdit = { recordToEdit = rec; showLogDialog = true; showRecordOptions = null },
            onDelete = { recordToDelete = rec; showRecordOptions = null },
            onAddMedia = { mediaRecord = rec; showRecordOptions = null },
            onShare = { recordToShare = rec; showRecordOptions = null },
            onDismiss = { showRecordOptions = null }
        )
    }
    mediaRecord?.let { selected ->
        val current = records.firstOrNull { it.id == selected.id } ?: selected
        SetMediaLibraryDialog(viewModel.mediaAccountOwner, listOf(exercise), records, viewModel.favorites,
            viewModel::toggleFavorite, { mediaRecord = null }, target = current)
    }
    recordToShare?.let { rec ->
        LiftShareDialog(exercise, rec, isPersonalRecord = performanceById[rec.id] == firstMax,
            onDismiss = { recordToShare = null })
    }
}

@Composable
private fun HistorySetRow(
    record: Record,
    performance: Float,
    weightDisplay: String,
    medalText: String?,
    medalColor: Color?,
    isFavorite: Boolean,
    onClick: () -> Unit
) {
    val time = remember(record.date) { SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(record.date)) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(time, color = TextGray, fontSize = 12.sp)
                if (record.note != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(Icons.Default.StickyNote2, contentDescription = "Note", tint = TextGray, modifier = Modifier.size(12.dp))
                }
                if (isFavorite) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(Icons.Default.Favorite, contentDescription = "Favori", tint = NeonRed, modifier = Modifier.size(12.dp))
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$weightDisplay x ${record.reps}", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f, fill = false))
                if (medalText != null && medalColor != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(medalText, color = medalColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
            Text("1RM Est: ${performance.toInt()}kg", color = NeonBlue, fontSize = 12.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextGray, modifier = Modifier.size(20.dp))
    }
}

private data class ChartPoint(val date: Long, val value: Float, val record: Record)
private data class RepPoint(val reps: Int, val weight: Float)

private enum class ChartMode { PROGRESSION, REP_ESTIMATE }
private enum class OneRmBasis { MAX, RECENT }
private fun currentDayKey(): String = dayKey(System.currentTimeMillis())

private fun dayKey(millis: Long): String = java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    .toLocalDate().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)

private fun dayKeyToMillis(dayKey: String): Long = runCatching {
    SimpleDateFormat("yyyyMMdd", Locale.US).parse(dayKey)?.time ?: System.currentTimeMillis()
}.getOrDefault(System.currentTimeMillis())

private fun formatStepCount(steps: Int): String = NumberFormat.getInstance(Locale.FRANCE).format(steps)

private fun formatCaloriesKcal(calories: Int): String = NumberFormat.getInstance(Locale.FRANCE).format(calories)

private fun formatDayLabel(millis: Long): String = SimpleDateFormat("EEE d MMM", Locale.FRANCE).format(Date(millis))

private fun buildStepSeries(history: List<StepHistoryEntry>, rangeDays: Int): List<StepChartPoint> {
    if (rangeDays <= 0) return emptyList()
    val byDay = history.associate { it.dayKey to it.steps }
    val todayStart = startOfDay(System.currentTimeMillis())
    return (rangeDays - 1 downTo 0).map { offset ->
        val calendar = Calendar.getInstance().apply {
            timeInMillis = todayStart
            add(Calendar.DAY_OF_YEAR, -offset)
        }
        val date = calendar.timeInMillis
        StepChartPoint(date = date, steps = byDay[dayKey(date)] ?: 0)
    }
}

private fun addDays(millis: Long, days: Int): Long {
    val calendar = Calendar.getInstance().apply {
        timeInMillis = millis
        add(Calendar.DAY_OF_YEAR, days)
    }
    return startOfDay(calendar.timeInMillis)
}

private fun startOfWeek(millis: Long): Long {
    val calendar = Calendar.getInstance(Locale.FRANCE).apply {
        firstDayOfWeek = Calendar.MONDAY
        timeInMillis = startOfDay(millis)
        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
    }
    return startOfDay(calendar.timeInMillis)
}

private fun weekStartForOffset(offset: Int, today: LocalDate): Long =
    pedometerWeekStart(today, offset).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun weekStartForDayKey(dayKey: String): Long = startOfWeek(dayKeyToMillis(dayKey))

private fun formatShortDate(millis: Long): String = SimpleDateFormat("dd/MM", Locale.FRANCE).format(Date(millis))

private fun buildWeekSeries(history: List<StepHistoryEntry>, weekOffset: Int, today: LocalDate): List<StepChartPoint> {
    val byDay = history.associate { it.dayKey to it.steps }
    val weekStart = weekStartForOffset(weekOffset, today)
    return (0 until 7).map { dayIndex ->
        val date = addDays(weekStart, dayIndex)
        StepChartPoint(date = date, steps = byDay[dayKey(date)] ?: 0)
    }
}

@Composable
private fun PedometerWeeklyBarChart(points: List<StepChartPoint>, selectedWeekOffset: Int) {
    if (points.isEmpty()) return

    val density = LocalDensity.current
    val axisDateFormat = remember { SimpleDateFormat("EEE", Locale.FRANCE) }
    val tooltipDateFormat = remember { SimpleDateFormat("EEE d MMM", Locale.FRANCE) }
    val todayStart = startOfDay(System.currentTimeMillis())
    val maxVal = (points.maxOf { it.steps }.toFloat() * 1.15f).coerceAtLeast(1f)
    val gridLines = 4
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    val leftPad = with(density) { 46.dp.toPx() }
    val rightPad = with(density) { 16.dp.toPx() }
    val topPad = with(density) { 18.dp.toPx() }
    val bottomPad = with(density) { 30.dp.toPx() }
    val labelPaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#A8A8A8")
            textSize = with(density) { 11.sp.toPx() }
            isAntiAlias = true
        }
    }

    val bars = remember(points, canvasSize) {
        if (canvasSize.width == 0 || points.isEmpty()) emptyList()
        else {
            val width = canvasSize.width.toFloat()
            val height = canvasSize.height.toFloat()
            val plotWidth = width - leftPad - rightPad
            val plotHeight = height - topPad - bottomPad
            val slotWidth = plotWidth / points.size
            val barWidth = (slotWidth * 0.62f).coerceAtMost(with(density) { 28.dp.toPx() })
            points.mapIndexed { index, point ->
                val centerX = leftPad + slotWidth * (index + 0.5f)
                val barHeight = if (maxVal <= 0f) 0f else ((point.steps / maxVal) * plotHeight).coerceAtLeast(with(density) { 3.dp.toPx() })
                val top = topPad + plotHeight - barHeight
                val rect = Rect(centerX - barWidth / 2f, top, centerX + barWidth / 2f, height - bottomPad)
                rect
            }
        }
    }

    LaunchedEffect(points, selectedWeekOffset) {
        selectedIndex = points.indexOfLast { it.date <= todayStart }.takeIf { it >= 0 } ?: points.lastIndex
    }

    Box(modifier = Modifier.fillMaxWidth().height(260.dp)) {
        selectedIndex?.let { idx ->
            val point = points.getOrNull(idx)
            if (point != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                        .zIndex(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardBgElevated)
                        .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        "${tooltipDateFormat.format(Date(point.date))} • ${formatStepCount(point.steps)} pas",
                        color = TextWhite,
                        fontSize = 12.sp
                    )
                }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(CardBgElevated, CardBg)), RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
                .padding(8.dp)
                .onSizeChanged { canvasSize = it }
                .pointerInput(points, bars) {
                    detectTapGestures { tap ->
                        if (bars.isEmpty()) return@detectTapGestures
                        val hitRadius = with(density) { 24.dp.toPx() }
                        val nearest = bars.mapIndexed { index, rect ->
                            index to Offset(rect.left + rect.width / 2f, rect.top + rect.height / 2f)
                        }.minByOrNull { (_, center) -> (center - tap).getDistance() }
                        if (nearest != null && (nearest.second - tap).getDistance() <= hitRadius) {
                            selectedIndex = nearest.first
                        }
                    }
                }
        ) {
            if (bars.isEmpty()) return@Canvas
            val width = size.width
            val height = size.height
            val plotHeight = height - topPad - bottomPad

            repeat(gridLines + 1) { i ->
                val y = topPad + (plotHeight / gridLines) * i
                drawLine(Color.White.copy(alpha = 0.05f), Offset(leftPad, y), Offset(width - rightPad, y), strokeWidth = 1.dp.toPx())
                val value = ((maxVal / gridLines) * (gridLines - i)).roundToInt()
                drawContext.canvas.nativeCanvas.drawText(formatStepCount(value), 0f, y + 4.dp.toPx(), labelPaint)
            }
            drawLine(Color.White.copy(alpha = 0.08f), Offset(leftPad, topPad), Offset(leftPad, height - bottomPad), strokeWidth = 1.2.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.08f), Offset(leftPad, height - bottomPad), Offset(width - rightPad, height - bottomPad), strokeWidth = 1.2.dp.toPx())

            bars.forEachIndexed { index, rect ->
                val point = points[index]
                val isSelected = selectedIndex == index
                val isFuture = point.date > todayStart && selectedWeekOffset == 0
                val color = when {
                    isSelected -> NeonPurple
                    isFuture -> TextGray.copy(alpha = 0.35f)
                    else -> NeonBlue
                }
                val barColor = if (isFuture) color else color.copy(alpha = if (point.steps == 0) 0.65f else 1f)
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(rect.left, rect.top),
                    size = androidx.compose.ui.geometry.Size(rect.width, rect.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )

                val label = axisDateFormat.format(Date(point.date))
                val x = rect.left + rect.width / 2f - labelPaint.measureText(label) / 2f
                drawContext.canvas.nativeCanvas.drawText(label, x, height - 6.dp.toPx(), labelPaint)
            }
        }
    }
}

@Composable
private fun ChartModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = NeonBlue.copy(alpha = 0.14f),
            selectedLabelColor = NeonBlue,
            containerColor = CardBg,
            labelColor = TextGray
        ),
        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected,
            borderColor = TextWhite.copy(alpha = 0.06f), selectedBorderColor = NeonBlue.copy(alpha = 0.35f))
    )
}

@Composable
private fun EmptyWorkoutChart(hasHistory: Boolean, onShowAll: () -> Unit) {
    Box(
        Modifier.height(220.dp).fillMaxWidth().background(CardBg, RoundedCornerShape(22.dp))
            .border(1.dp, TextWhite.copy(alpha = 0.07f), RoundedCornerShape(22.dp)).padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (hasHistory) "Aucune série sur cette période" else "Aucune série enregistrée", color = TextGray)
            if (hasHistory) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onShowAll) { Text("Voir tout l'historique", color = NeonBlue) }
            }
        }
    }
}

@Composable
private fun ChartRangeSelector(selected: ChartRange, onSelect: (ChartRange) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(selected) {
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selected.ordinal }
        if (item == null || item.offset + item.size > state.layoutInfo.viewportEndOffset) {
            state.animateScrollToItem((selected.ordinal - 3).coerceAtLeast(0))
        }
    }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ChartRange.values()) { range ->
            FilterChip(
                selected = range == selected,
                onClick = { onSelect(range) },
                label = { Text(range.label, fontSize = 12.sp, fontWeight = if (range == selected) FontWeight.SemiBold else FontWeight.Normal) },
                shape = RoundedCornerShape(12.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = NeonBlue.copy(alpha = 0.13f),
                    selectedLabelColor = NeonBlue,
                    containerColor = Color.Transparent,
                    labelColor = TextGray
                ),
                border = FilterChipDefaults.filterChipBorder(enabled = true, selected = range == selected,
                    borderColor = TextWhite.copy(alpha = 0.06f), selectedBorderColor = NeonBlue.copy(alpha = 0.3f))
            )
        }
    }
}

@Composable
private fun OneRmBasisSelector(selected: OneRmBasis, onSelect: (OneRmBasis) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = selected == OneRmBasis.MAX,
            onClick = { onSelect(OneRmBasis.MAX) },
            label = { Text("PR", fontSize = 12.sp) },
            shape = RoundedCornerShape(12.dp),
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = NeonGreen.copy(alpha = 0.14f),
                selectedLabelColor = NeonGreen,
                containerColor = CardBg,
                labelColor = TextGray
            ),
            border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected == OneRmBasis.MAX,
                borderColor = Color.Transparent, selectedBorderColor = NeonGreen.copy(alpha = 0.35f))
        )
        FilterChip(
            selected = selected == OneRmBasis.RECENT,
            onClick = { onSelect(OneRmBasis.RECENT) },
            label = { Text("plus récent", fontSize = 12.sp) },
            shape = RoundedCornerShape(12.dp),
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = NeonGreen.copy(alpha = 0.14f),
                selectedLabelColor = NeonGreen,
                containerColor = CardBg,
                labelColor = TextGray
            ),
            border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected == OneRmBasis.RECENT,
                borderColor = Color.Transparent, selectedBorderColor = NeonGreen.copy(alpha = 0.35f))
        )
    }
}

@Composable
private fun ChartComponentPro(points: List<ChartPoint>, onPointClick: (Record) -> Unit) {
    if (points.isEmpty()) return
    val dateFormat = remember { SimpleDateFormat("dd/MM", Locale.FRANCE) }
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.FRANCE).apply { maximumFractionDigits = 1 } }
    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }
    val labelIndices = if (points.size <= 3) points.indices.toList() else listOf(0, points.size / 2, points.lastIndex)
    val shownPoint = points[selectedIndex ?: points.lastIndex]
    val change = points.last().value - points.first().value
    WorkoutPlot(
        values = points.map { it.value },
        labels = labelIndices.associateWith { dateFormat.format(Date(points[it].date)) },
        accent = NeonBlue,
        header = if (selectedIndex == null) "Dernière séance · ${dateFormat.format(Date(shownPoint.date))}"
            else "Séance du ${dateFormat.format(Date(shownPoint.date))}",
        valueLabel = "${numberFormat.format(shownPoint.value)} kg",
        selectedIndex = selectedIndex,
        onPointSelected = { index ->
            selectedIndex = index
            if (index != null) {
                onPointClick(points[index].record)
            }
        },
        modifier = Modifier.testTag("workout-progression-chart"),
        summary = if (points.size > 1) "${if (change > 0f) "+" else ""}${numberFormat.format(change)} kg sur la période" else null
    )
}

@Composable
private fun RepMaxChart(points: List<RepPoint>) {
    if (points.isEmpty()) return
    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }
    val shownPoint = points[selectedIndex ?: 0]
    WorkoutPlot(
        values = points.map { it.weight },
        labels = listOf(0, 4, 9, 14, 19).filter { it <= points.lastIndex }
            .associateWith { "${points[it].reps}" },
        accent = NeonGreen,
        header = if (selectedIndex == null) "1 répétition" else "${shownPoint.reps} reps",
        valueLabel = "${String.format(Locale.FRANCE, "%.1f", shownPoint.weight)} kg",
        selectedIndex = selectedIndex,
        onPointSelected = { selectedIndex = it },
        seriesLabel = "Poids estimé",
        footer = "Répétitions · Touchez la courbe pour explorer",
        defaultHighlightedIndex = 0
    )
}
