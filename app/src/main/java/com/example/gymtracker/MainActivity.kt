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
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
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


private fun computeAvatarBaseSize(
    viewportWidth: Float,
    viewportHeight: Float,
    bitmapWidth: Int,
    bitmapHeight: Int
): Pair<Float, Float> {
    val bitmapAspect = bitmapWidth.toFloat() / bitmapHeight.toFloat()
    val viewportAspect = viewportWidth / viewportHeight
    return if (bitmapAspect > viewportAspect) {
        (viewportHeight * bitmapAspect) to viewportHeight
    } else {
        viewportWidth to (viewportWidth / bitmapAspect)
    }
}

private fun clampAvatarOffset(
    offset: Offset,
    viewportWidth: Float,
    viewportHeight: Float,
    displayedWidth: Float,
    displayedHeight: Float,
    zoom: Float
): Offset {
    val scaledWidth = displayedWidth * zoom
    val scaledHeight = displayedHeight * zoom
    val maxX = ((scaledWidth - viewportWidth) / 2f).coerceAtLeast(0f)
    val maxY = ((scaledHeight - viewportHeight) / 2f).coerceAtLeast(0f)
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY)
    )
}

private fun cropAvatarBitmap(
    source: Bitmap,
    viewportSize: IntSize,
    zoom: Float,
    offset: Offset
): Bitmap {
    val outputSize = minOf(viewportSize.width, viewportSize.height).coerceAtLeast(1)
    val output = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(output)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    val coverScale = maxOf(
        outputSize.toFloat() / source.width.toFloat(),
        outputSize.toFloat() / source.height.toFloat()
    )
    val finalScale = coverScale * zoom
    canvas.translate(outputSize / 2f + offset.x, outputSize / 2f + offset.y)
    canvas.scale(finalScale, finalScale)
    canvas.drawBitmap(source, -source.width / 2f, -source.height / 2f, paint)
    return output
}

private const val STEP_NOTIFICATION_ENABLED = "step_notification_enabled"
private const val STEP_NOTIFICATION_HOUR = "step_notification_hour"
private const val STEP_NOTIFICATION_MINUTE = "step_notification_minute"
private const val STEP_NOTIFICATION_CHANNEL = "daily_steps"
private const val STEP_NOTIFICATION_ALARM_ID = 2048
private const val STEP_NOTIFICATION_LAST_MESSAGE = "step_notification_last_message"
private const val STEP_NOTIFICATION_THRESHOLD_ENABLED = "step_notification_threshold_enabled"
private const val STEP_NOTIFICATION_THRESHOLD = "step_notification_threshold"

private data class StepNotificationSettings(
    val enabled: Boolean,
    val hour: Int,
    val minute: Int,
    val thresholdEnabled: Boolean,
    val threshold: Int
)

private fun loadStepNotificationSettings(prefs: SharedPreferences) = StepNotificationSettings(
    enabled = prefs.getBoolean(STEP_NOTIFICATION_ENABLED, false),
    hour = prefs.getInt(STEP_NOTIFICATION_HOUR, 20),
    minute = prefs.getInt(STEP_NOTIFICATION_MINUTE, 0),
    thresholdEnabled = prefs.getBoolean(STEP_NOTIFICATION_THRESHOLD_ENABLED, false),
    threshold = prefs.getInt(STEP_NOTIFICATION_THRESHOLD, 8_000)
)

private val dailyStepNotificationMessages = listOf(
    "👟 {nombre_de_pas} pas aujourd’hui ! Bravo, continue sur ta lancée !",
    "🚶 Déjà {nombre_de_pas} pas au compteur ! Belle journée, on garde le rythme !",
    "💪 {nombre_de_pas} pas aujourd’hui, c’est du beau travail ! Continue comme ça !",
    "🌟 Tu en es à {nombre_de_pas} pas ! Chaque pas te rapproche de tes objectifs !",
    "👏 {nombre_de_pas} pas parcourus aujourd’hui, bien joué ! Ne lâche rien !",
    "🏃 Ça avance bien : {nombre_de_pas} pas aujourd’hui ! Tu peux être content de toi !",
    "🔥 {nombre_de_pas} pas et ça continue ! Tu es sur une bonne dynamique !",
    "😊 Belle performance : {nombre_de_pas} pas aujourd’hui ! Merci d’avoir bougé !",
    "🎯 {nombre_de_pas} pas à ton actif ! Un pas de plus et c’est encore mieux !",
    "✨ Tes {nombre_de_pas} pas du jour font la différence ! Continue, tu gères !"
)

private fun selectDailyStepNotificationMessage(prefs: SharedPreferences): Pair<Int, String> {
    val previousIndex = prefs.getInt(STEP_NOTIFICATION_LAST_MESSAGE, -1)
    val availableIndices = dailyStepNotificationMessages.indices.filter { it != previousIndex }
    val selectedIndex = availableIndices.random()
    return selectedIndex to dailyStepNotificationMessages[selectedIndex]
}

private fun postDailyStepNotification(
    context: Context,
    steps: Int,
    messageTemplate: String = dailyStepNotificationMessages.first()
): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
    ) return false
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (!manager.areNotificationsEnabled()) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        manager.createNotificationChannel(NotificationChannel(STEP_NOTIFICATION_CHANNEL, "Pas quotidiens", NotificationManager.IMPORTANCE_DEFAULT))
        if (manager.getNotificationChannel(STEP_NOTIFICATION_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
    }
    val body = messageTemplate.replace(
        "{nombre_de_pas}",
        NumberFormat.getInstance(Locale.FRANCE).format(steps.coerceAtLeast(0))
    )
    val openPedometerIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_OPEN_PEDOMETER_SCREEN, true)
    }
    val contentPendingIntent = PendingIntent.getActivity(
        context,
        STEP_NOTIFICATION_ALARM_ID,
        openPedometerIntent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
    val notification = NotificationCompat.Builder(context, STEP_NOTIFICATION_CHANNEL)
        .setSmallIcon(R.drawable.ic_notification_steps)
        .setContentTitle("Tes pas du jour")
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setContentIntent(contentPendingIntent)
        .setAutoCancel(true)
        .build()
    manager.notify(STEP_NOTIFICATION_ALARM_ID, notification)
    return true
}

private fun scheduleDailyStepNotification(context: Context, enabled: Boolean) {
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val intent = Intent(context, DailyStepNotificationReceiver::class.java).setAction("DAILY_STEP_NOTIFICATION")
    val pendingIntent = PendingIntent.getBroadcast(
        context, STEP_NOTIFICATION_ALARM_ID, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    alarmManager.cancel(pendingIntent)
    if (!enabled) return
    val prefs = context.getSharedPreferences("gym_prefs", Context.MODE_PRIVATE)
    val now = java.util.Calendar.getInstance()
    val next = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, prefs.getInt(STEP_NOTIFICATION_HOUR, 20))
        set(java.util.Calendar.MINUTE, prefs.getInt(STEP_NOTIFICATION_MINUTE, 0))
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
        if (timeInMillis <= now.timeInMillis) add(java.util.Calendar.DAY_OF_YEAR, 1)
    }
    // No permission is requested for this reminder. When the rest timer's exact-alarm
    // permission is granted, reuse it: an inexact alarm can be delayed by up to an hour.
    try {
        if (TimerManager.canRingOnTime(context)) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pendingIntent)
        }
    } catch (_: SecurityException) {
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pendingIntent)
    }
}

internal fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    runCatching {
        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
        })
    }
}

class DailyStepNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences("gym_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(STEP_NOTIFICATION_ENABLED, false)) return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val todayKey = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                var steps = if (prefs.getString("steps_day", "") == todayKey) prefs.getInt("steps_today", 0).coerceAtLeast(0) else 0
                runCatchingCancellable {
                    val provider = "com.google.android.apps.healthdata"
                    if (HealthConnectClient.getSdkStatus(appContext, provider) == HealthConnectClient.SDK_AVAILABLE) {
                        val client = HealthConnectClient.getOrCreate(appContext, provider)
                        val permission = HealthPermission.getReadPermission(StepsRecord::class)
                        if (client.permissionController.getGrantedPermissions().contains(permission)) {
                            val today = LocalDate.now()
                            val result = client.aggregate(
                                androidx.health.connect.client.request.AggregateRequest(
                                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                                    timeRangeFilter = TimeRangeFilter.between(today.atStartOfDay(), today.plusDays(1).atStartOfDay())
                                )
                            )
                            steps = result[StepsRecord.COUNT_TOTAL]?.toInt()?.coerceAtLeast(0) ?: 0
                            prefs.edit { putInt("steps_today", steps); putString("steps_day", todayKey) }
                        }
                    }
                }
                val notificationSettings = loadStepNotificationSettings(prefs)
                val shouldSendNotification = !notificationSettings.thresholdEnabled || steps >= notificationSettings.threshold
                if (shouldSendNotification) {
                    val (messageIndex, message) = selectDailyStepNotificationMessage(prefs)
                    val wasPosted = withContext(Dispatchers.Main) {
                        postDailyStepNotification(appContext, steps, message)
                    }
                    if (wasPosted) prefs.edit { putInt(STEP_NOTIFICATION_LAST_MESSAGE, messageIndex) }
                }
            } finally {
                scheduleDailyStepNotification(appContext, true)
                pendingResult.finish()
            }
        }
    }
}

class DailyStepNotificationBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action !in setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
            )) return
        val prefs = context.getSharedPreferences("gym_prefs", Context.MODE_PRIVATE)
        scheduleDailyStepNotification(context, prefs.getBoolean(STEP_NOTIFICATION_ENABLED, false))
        TimerManager.restore(context)
    }
}

object TimerManager {
    var timerRemaining = mutableIntStateOf(0)
    var timerTotal = mutableIntStateOf(0)
    var isTimerRunning = mutableStateOf(false)
    var isTimerMuted = mutableStateOf(false)

    var targetEndTimeMs = mutableLongStateOf(0L)
    private var timerJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val timerLock = Any()

    private const val NOTIF_ID = 999
    private const val FINISH_ALARM_ID = 1001
    private const val CHANNEL_ID_ALERT = "timer_channel_alert"
    private const val CHANNEL_ID_VIBRATE = "timer_channel_vibrate"
    /** Silent channel for the countdown: only the end of the rest may alert. */
    private const val CHANNEL_ID_PROGRESS = "timer_channel_progress"
    /** HyperOS islands do not animate the Android chronometer: they need one update per second. */
    private val needsPerSecondNotification: Boolean = Build.MANUFACTURER.lowercase(Locale.ROOT) in setOf("xiaomi", "redmi", "poco")
    private var notificationManager: NotificationManager? = null

    private var restored = false

    fun restore(context: Context, resume: Boolean = true) {
        synchronized(timerLock) {
            if (restored) return
            restored = true
            val prefs = context.getSharedPreferences("gym_timer", Context.MODE_PRIVATE)
            timerTotal.intValue = prefs.getInt("total", 0).coerceAtLeast(0)
            timerRemaining.intValue = prefs.getInt("remaining", 0).coerceAtLeast(0)
            targetEndTimeMs.longValue = prefs.getLong("end", 0L)
            isTimerMuted.value = prefs.getBoolean("muted", false)
            isTimerRunning.value = prefs.getBoolean("running", false) && timerTotal.intValue > 0 && targetEndTimeMs.longValue > 0L
            if (isTimerRunning.value && resume) {
                val end = targetEndTimeMs.longValue
                timerRemaining.intValue = remainingTimerSeconds(end, System.currentTimeMillis())
                if (timerRemaining.intValue == 0) finishTimer(context)
                else resumeTimer(context, end)
            }
        }
    }

    private fun persist(context: Context) {
        context.getSharedPreferences("gym_timer", Context.MODE_PRIVATE).edit {
            putInt("total", timerTotal.intValue)
            putInt("remaining", timerRemaining.intValue)
            putLong("end", targetEndTimeMs.longValue)
            putBoolean("running", isTimerRunning.value)
            putBoolean("muted", isTimerMuted.value)
        }
    }

    fun setMuted(context: Context, muted: Boolean) {
        restore(context, resume = false)
        isTimerMuted.value = muted
        persist(context)
        updateNotification(context)
    }

    private fun init(context: Context) {
        if (notificationManager == null) {
            notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val alertChannel = NotificationChannel(CHANNEL_ID_ALERT, "Chronomètre (son)", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alertes de fin de repos avec son"
                    enableVibration(true)
                }
                val vibrateChannel = NotificationChannel(CHANNEL_ID_VIBRATE, "Chronomètre (vibration)", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alertes de fin de repos sans son"
                    setSound(null, null)
                    enableVibration(true)
                }
                val progressChannel = NotificationChannel(CHANNEL_ID_PROGRESS, "Chronomètre (compte à rebours)", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Temps de repos restant, sans son ni vibration"
                    setSound(null, null)
                    enableVibration(false)
                }
                notificationManager?.createNotificationChannel(alertChannel)
                notificationManager?.createNotificationChannel(vibrateChannel)
                notificationManager?.createNotificationChannel(progressChannel)
            }
        }
    }

    private fun getPendingIntent(context: Context, action: String): PendingIntent {
        val intent = Intent(context, TimerActionReceiver::class.java).apply {
            this.action = action
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        return PendingIntent.getBroadcast(
            context, action.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun getFinishPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, TimerActionReceiver::class.java).apply { action = "FINISH_TIMER" }
        return PendingIntent.getBroadcast(
            context,
            FINISH_ALARM_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Android 14+ no longer grants exact alarms by default: the end of rest could ring late. */
    fun canRingOnTime(context: Context): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
    }

    private fun scheduleFinishAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = targetEndTimeMs.longValue
        if (triggerAt <= 0L) return
        val pi = getFinishPendingIntent(context)
        try {
            if (!canRingOnTime(context)) {
                // Without the permission, ask for the closest possible inexact alarm.
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                @Suppress("DEPRECATION")
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (e: SecurityException) {
            // Fallback for Android 12+ without exact alarm permission.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                @Suppress("DEPRECATION")
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
    }

    private fun cancelFinishAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(getFinishPendingIntent(context))
    }

    private fun triggerTimerAlert(context: Context) {
        val appContext = context.applicationContext
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

        if (vibrator.hasVibrator()) {
            val pattern = longArrayOf(0, 200, 100, 200, 100, 200)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, -1)
            }
        }

        if (!isTimerMuted.value) {
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val ringtone = RingtoneManager.getRingtone(appContext, uri)
                ringtone?.play()
            } catch (e: Exception) {
                android.util.Log.w("GymTracker", "Sonnerie de fin de repos impossible", e)
            }
        }
    }

    private fun notificationsCanAlert(context: Context): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = manager.getNotificationChannel(if (isTimerMuted.value) CHANNEL_ID_VIBRATE else CHANNEL_ID_ALERT)
            if (channel != null && channel.importance < NotificationManager.IMPORTANCE_DEFAULT) return false
        }
        return true
    }

    fun finishTimer(context: Context) {
        synchronized(timerLock) {
            restore(context, resume = false)
            if (!isTimerRunning.value || timerTotal.intValue <= 0) return
            if (targetEndTimeMs.longValue > System.currentTimeMillis()) {
                scheduleFinishAlarm(context)
                return
            }
            isTimerRunning.value = false
            timerRemaining.intValue = 0
            targetEndTimeMs.longValue = 0L
            cancelFinishAlarm(context)
            persist(context)
            init(context)
            // One alert only: the notification channel rings and vibrates; the manual
            // alert is a fallback when notifications cannot alert.
            if (!notificationsCanAlert(context)) triggerTimerAlert(context)
            updateNotification(context, alertNow = true)
        }
    }

    fun updateNotification(context: Context, alertNow: Boolean = false) {
        init(context)
        if (isTimerRunning.value && targetEndTimeMs.longValue > 0L) {
            val now = System.currentTimeMillis()
            val diff = remainingTimerSeconds(targetEndTimeMs.longValue, now)
            if (diff <= 0) {
                finishTimer(context)
                return
            } else if (timerRemaining.intValue != diff) {
                timerRemaining.intValue = diff
            }
        }
        if (timerRemaining.intValue == 0 && timerTotal.intValue == 0) {
            notificationManager?.cancel(NOTIF_ID)
            return
        }

        val title = when {
            timerRemaining.intValue == 0 -> "Terminé"
            isTimerRunning.value -> "Repos"
            else -> "Pause"
        }
        val remainingText = String.format(
            Locale.getDefault(),
            "%02d:%02d",
            timerRemaining.intValue / 60,
            timerRemaining.intValue % 60
        )

        val finished = timerRemaining.intValue == 0 && timerTotal.intValue > 0
        val channelId = when {
            !finished -> CHANNEL_ID_PROGRESS
            isTimerMuted.value -> CHANNEL_ID_VIBRATE
            else -> CHANNEL_ID_ALERT
        }
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_timer)
            .setContentTitle(title)
            .setPriority(if (finished) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_LOW)
            .setCategory(if (finished) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STOPWATCH)
            .setOngoing(isTimerRunning.value)
            .setOnlyAlertOnce(!alertNow)
            .setSilent(!alertNow)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TIMER_SCREEN, true)
        }
        builder.setContentIntent(
            PendingIntent.getActivity(
                context,
                NOTIF_ID,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        )

        if (finished) {
            builder.setContentText("Repos terminé")
            if (alertNow && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                // Before Android 8 there are no channels: the notification carries the alert.
                if (!isTimerMuted.value) builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                builder.setDefaults(NotificationCompat.DEFAULT_VIBRATE)
            }
            builder.addAction(android.R.drawable.ic_media_play, "Relancer", getPendingIntent(context, "RESTART_TIMER"))
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Fermer", getPendingIntent(context, "STOP_TIMER"))
        } else if (isTimerRunning.value) {
            // Le décompte animé est le chronomètre système (en-tête). Le texte n'est pas reposté chaque
            // seconde : y mettre le temps restant le figerait. L'heure de fin, elle, reste exacte.
            val endTime = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(targetEndTimeMs.longValue))
            builder.setContentText("Fin à $endTime")
            // The system animates the countdown: no need to repost every second.
            builder.setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(targetEndTimeMs.longValue)
                .setShowWhen(true)

            builder.addAction(android.R.drawable.ic_media_pause, "Pause", getPendingIntent(context, "PAUSE_TIMER"))
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Arrêter", getPendingIntent(context, "STOP_TIMER"))
        } else {
            builder.setContentText(remainingText)
            builder.addAction(android.R.drawable.ic_media_play, "Reprendre", getPendingIntent(context, "RESUME_TIMER"))
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Arrêter", getPendingIntent(context, "STOP_TIMER"))
        }
        val notification = builder.build()
        addXiaomiHyperIslandData(context, notification, title)
        notificationManager?.notify(NOTIF_ID, notification)
    }

    /** Adds Xiaomi's documented Focus Notification payload. Android ignores these extras on other devices. */
    private fun addXiaomiHyperIslandData(context: Context, notification: Notification, title: String) {
        val remaining = timerRemaining.intValue
        val timeText = if (remaining > 0) {
            String.format(Locale.getDefault(), "%02d:%02d", remaining / 60, remaining % 60)
        } else {
            "Repos terminé"
        }
        val running = isTimerRunning.value
        val finished = remaining == 0 && timerTotal.intValue > 0
        val toggleKey = if (running) "miui.focus.timer_pause" else "miui.focus.timer_resume"
        val restartKey = "miui.focus.timer_restart"
        val stopKey = "miui.focus.timer_stop"
        val focusActions = Bundle().apply {
            fun action(key: String, label: String, iconRes: Int, intentAction: String) {
                putParcelable(
                    key,
                    Notification.Action.Builder(
                        Icon.createWithResource(context, iconRes),
                        label,
                        getPendingIntent(context, intentAction)
                    ).build()
                )
            }
            if (!finished) {
                action(
                    toggleKey,
                    if (running) "Pause" else "Reprendre",
                    if (running) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (running) "PAUSE_TIMER" else "RESUME_TIMER"
                )
            }
            action(restartKey, "Relancer", android.R.drawable.ic_menu_rotate, "RESTART_TIMER")
            action(stopKey, "Arrêter", android.R.drawable.ic_menu_close_clear_cancel, "STOP_TIMER")
        }
        notification.extras.putBundle("miui.focus.actions", focusActions)
        notification.extras.putBundle("miui.focus.pics", Bundle().apply {
            putParcelable("miui.focus.pic_timer", Icon.createWithResource(context, context.applicationInfo.icon))
        })
        val textInfo = JSONObject()
            .put("title", if (finished) "Terminé" else if (running) "Repos" else "Pause")
            .put("showHighlightColor", false)
        val islandActions = JSONArray().apply {
            if (!finished) put(JSONObject().put("action", toggleKey))
            put(JSONObject().put("action", restartKey))
            put(JSONObject().put("action", stopKey))
        }
        val now = System.currentTimeMillis()
        val timerInfo = if (running) {
            JSONObject()
                .put("timerType", -1)
                .put("timerWhen", targetEndTimeMs.longValue)
                .put("timerSystemCurrent", now)
        } else null
        val smallIslandTimer = JSONObject()
            .put("type", 6)
            .put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_timer"))
            .put("textInfo", JSONObject()
                .put("title", timeText)
                .put("showHighlightColor", true))
            .apply { if (timerInfo != null) put("timerInfo", timerInfo) }
        val expandedTimer = JSONObject()
            .put("digit", timeText)
            .apply { if (timerInfo != null) put("timerInfo", timerInfo) }
        notification.extras.putString(
            "miui.focus.param",
            JSONObject().put(
                "param_v2",
                JSONObject()
                    .put("protocol", 1)
                    .put("updatable", true)
                    // Updates carry the new second, but must not force the island open again.
                    .put("enableFloat", false)
                    .put("ticker", title)
                    .put("actions", islandActions)
                    .put("baseInfo", JSONObject()
                        .put("title", title)
                        // baseInfo is used by the expanded Focus Notification view.
                        // Its content must carry the ticking value, not a static label.
                        .put("content", if (finished) "Série suivante" else timeText)
                        .put("type", 2))
                    .put("hintInfo", JSONObject()
                        .put("type", 1)
                        .put("title", if (finished) "Terminé" else if (running) "Actif" else "En pause"))
                    .put("param_island", JSONObject()
                        .put("islandProperty", 2)
                        .put("islandOrder", false)
                        .put("bigIslandArea", JSONObject().put("imageTextInfoLeft", JSONObject()
                            .put("type", 1)
                            .put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_timer"))
                            .put("textInfo", textInfo))
                            .put("sameWidthDigitInfo", expandedTimer))
                        .put("smallIslandArea", JSONObject().put("imageTextInfoRight", smallIslandTimer)))
            ).toString()
        )
    }

    fun setTimer(context: Context, seconds: Int) {
        synchronized(timerLock) {
            restore(context, resume = false)
            if (seconds <= 0) return
            pauseTimer(context)
            timerTotal.intValue = seconds
            timerRemaining.intValue = seconds
            targetEndTimeMs.longValue = 0L
            persist(context)
            updateNotification(context)
        }
    }

    fun resumeTimer(context: Context, preservedEndTimeMs: Long? = null) {
        synchronized(timerLock) {
            restore(context, resume = false)
            val appContext = context.applicationContext
            // A repeated notification action must keep the deadline of a running timer.
            val existingDeadline = targetEndTimeMs.longValue.takeIf { isTimerRunning.value && it > 0L }
            if (timerRemaining.intValue <= 0 && timerTotal.intValue > 0) timerRemaining.intValue = timerTotal.intValue
            if (timerRemaining.intValue <= 0) return

            isTimerRunning.value = true
            targetEndTimeMs.longValue = preservedEndTimeMs ?: existingDeadline ?: (System.currentTimeMillis() + (timerRemaining.intValue * 1000L))
            persist(context)
            scheduleFinishAlarm(appContext)
            updateNotification(appContext)

            timerJob?.cancel()
            timerJob = scope.launch {
                while (isTimerRunning.value && timerRemaining.intValue > 0) {
                    val now = System.currentTimeMillis()
                    val diff = remainingTimerSeconds(targetEndTimeMs.longValue, now)

                    if (diff <= 0) {
                        withContext(Dispatchers.Main) {
                            finishTimer(appContext)
                        }
                        break
                    } else if (timerRemaining.intValue != diff) {
                        withContext(Dispatchers.Main) {
                            timerRemaining.intValue = diff
                            // HyperOS does not update the custom island text from Compose state:
                            // only there, re-post once per displayed second. Elsewhere the
                            // notification chronometer counts down by itself.
                            if (needsPerSecondNotification) updateNotification(appContext)
                        }
                    }
                    // Wake up at the next displayed second instead of polling every 200 ms.
                    val untilNextSecond = (targetEndTimeMs.longValue - System.currentTimeMillis()) % 1_000L
                    delay(if (untilNextSecond in 1L..999L) untilNextSecond + 5L else 1_000L)
                }
            }
        }
    }

    fun pauseTimer(context: Context) {
        synchronized(timerLock) {
            restore(context, resume = false)
            isTimerRunning.value = false
            timerJob?.cancel()
            cancelFinishAlarm(context)
            if (targetEndTimeMs.longValue > 0) {
                val now = System.currentTimeMillis()
                val diff = remainingTimerSeconds(targetEndTimeMs.longValue, now)
                timerRemaining.intValue = maxOf(0, diff)
            }
            targetEndTimeMs.longValue = 0L
            persist(context)
            updateNotification(context)
        }
    }

    fun resetTimer(context: Context) {
        synchronized(timerLock) {
            restore(context, resume = false)
            isTimerRunning.value = false
            timerJob?.cancel()
            timerRemaining.intValue = 0
            timerTotal.intValue = 0
            targetEndTimeMs.longValue = 0L
            cancelFinishAlarm(context)
            persist(context)
            updateNotification(context)
        }
    }

    fun addTimeToTimer(context: Context, seconds: Int) {
        synchronized(timerLock) {
            restore(context, resume = false)
            val newTime = (timerRemaining.intValue.toLong() + seconds).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            if (newTime <= 0) {
                resetTimer(context)
            } else {
                timerRemaining.intValue = newTime
                if (timerRemaining.intValue > timerTotal.intValue) timerTotal.intValue = timerRemaining.intValue
                if (isTimerRunning.value) {
                    targetEndTimeMs.longValue += (seconds * 1000L)
                    scheduleFinishAlarm(context)
                }
            }
            persist(context)
            updateNotification(context)
        }
    }
}
private const val EXTRA_OPEN_TIMER_SCREEN = "com.example.gymtracker.OPEN_TIMER_SCREEN"
private const val EXTRA_OPEN_PEDOMETER_SCREEN = "com.example.gymtracker.OPEN_PEDOMETER_SCREEN"

// --- MAIN ACTIVITY ---
class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("gym_prefs", Context.MODE_PRIVATE) }
    private val openTimerScreenRequests = MutableStateFlow(0)
    private val openPedometerScreenRequests = MutableStateFlow(0)
    private lateinit var healthConnectPermissionLauncher: ActivityResultLauncher<Set<String>>
    private var pendingHealthConnectPermissions: Set<String> = emptySet()
    private var healthConnectRequestInFlight = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Migration vers app.track.android déjà déclenchée : l'écran s'affiche dès le lancement, même hors ligne, et
        // l'icône du lanceur passe en gris (relancement unique par la bonne entrée, jamais deux fois de suite).
        GymtrackerMigration.load(prefs)
        if (!intent.getBooleanExtra(EXTRA_LAUNCHER_SWITCHED, false) && switchLauncherIcon(GymtrackerMigration.required.value)) {
            finish() // fermée tout de suite : ni onStart ni onResume (lanceurs pas encore enregistrés)
            return
        }
        if (BuildConfig.DEBUG) {
            // Debug builds log disk access on the main thread (reads during composition, commits…).
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().penaltyLog().build()
            )
        }
        // Match the launch theme: present content without a preview/reveal animation.
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        TimerManager.restore(this)
        if (intent?.getBooleanExtra(EXTRA_OPEN_TIMER_SCREEN, false) == true) {
            openTimerScreenRequests.value += 1
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_PEDOMETER_SCREEN, false) == true) {
            openPedometerScreenRequests.value += 1
        }
        healthConnectPermissionLauncher = registerForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) {
            healthConnectRequestInFlight = false
            pendingHealthConnectPermissions = emptySet()
            PedometerManager.stop()
            PedometerManager.start(this, prefs, ::requestHealthConnectPermissions)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.BLACK)
        )
        // Ask for notifications from the notification controls, once the UI is
        // visible. A system permission window must not precede our first frame.
        scheduleDailyStepNotification(this, prefs.getBoolean(STEP_NOTIFICATION_ENABLED, false))
        val db = openWorkoutDatabase(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = DarkBg, surface = CardBg, primary = NeonBlue, onBackground = TextWhite)) {
                val viewModel: GymViewModel = viewModel(factory = object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = GymViewModel(db.workoutDao(), prefs, applicationContext.installedAppVersionCompat(), mediaContext = applicationContext) as T
                })
                // Consume system/IME insets once; nested Scaffolds inherit the safe area.
                Box(Modifier.fillMaxSize().background(DarkBg).safeDrawingPadding()) {
                    GymApp(viewModel, openTimerScreenRequests, openPedometerScreenRequests)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_TIMER_SCREEN, false)) {
            openTimerScreenRequests.value += 1
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_PEDOMETER_SCREEN, false)) {
            openPedometerScreenRequests.value += 1
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        PedometerManager.stop()
    }

    override fun onStart() {
        super.onStart()
        scheduleDailyStepNotification(this, prefs.getBoolean(STEP_NOTIFICATION_ENABLED, false))
        PedometerManager.start(this, prefs, ::requestHealthConnectPermissions)
    }

    override fun onStop() {
        super.onStop()
        PedometerManager.stop()
    }

    private fun requestHealthConnectPermissions(permissions: Set<String>) {
        if (permissions.isEmpty()) return
        pendingHealthConnectPermissions = permissions
    }

    fun triggerHealthConnectPermissionRequest() {
        val permissions = pendingHealthConnectPermissions.ifEmpty { PedometerManager.missingPermissions.value }
        if (permissions.isEmpty()) return
        pendingHealthConnectPermissions = permissions
        launchPendingHealthConnectPermissionsIfNeeded(force = true)
    }

    fun requestBackgroundStepReadPermission() {
        pendingHealthConnectPermissions = setOf(
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
        )
        launchPendingHealthConnectPermissionsIfNeeded(force = true)
    }

    private fun launchPendingHealthConnectPermissionsIfNeeded(force: Boolean = false) {
        if (pendingHealthConnectPermissions.isEmpty() || healthConnectRequestInFlight) return
        if (!force && !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        healthConnectRequestInFlight = true
        val permissionsToRequest = pendingHealthConnectPermissions
        try {
            healthConnectPermissionLauncher.launch(permissionsToRequest)
        } catch (e: Exception) {
            healthConnectRequestInFlight = false
            openHealthConnectSettingsFallback()
        }
    }

    private fun openHealthConnectSettingsFallback() {
        runCatching {
            startActivity(HealthConnectClient.getHealthConnectManageDataIntent(this, "com.google.android.apps.healthdata"))
        }
    }
}

@Composable
private fun ProfileImageCropDialog(
    sourceBitmap: Bitmap,
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (Bitmap) -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = CardBg),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
            ) {
                val cropSide = 360.dp
                var viewportSize by remember { mutableStateOf(IntSize.Zero) }
                var zoom by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                val baseSize = if (viewportSize.width > 0 && viewportSize.height > 0) {
                    computeAvatarBaseSize(
                        viewportWidth = viewportSize.width.toFloat(),
                        viewportHeight = viewportSize.height.toFloat(),
                        bitmapWidth = sourceBitmap.width,
                        bitmapHeight = sourceBitmap.height
                    )
                } else {
                    0f to 0f
                }
                val displayedWidth = baseSize.first
                val displayedHeight = baseSize.second
                val previewBitmap = remember(sourceBitmap) { sourceBitmap.asImageBitmap() }

                LaunchedEffect(sourceBitmap) {
                    zoom = 1f
                    offset = Offset.Zero
                }

                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Recadrer la photo", color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(title, color = TextGray, fontSize = 12.sp)
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Annuler", color = TextGray)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Pince pour zoomer, glisse pour déplacer",
                        color = TextGray,
                        fontSize = 12.sp,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Box(
                        modifier = Modifier
                            .size(cropSide)
                            .clip(CircleShape)
                            .background(CardBgElevated)
                            .onSizeChanged { viewportSize = it }
                            .pointerInput(sourceBitmap, viewportSize, displayedWidth, displayedHeight) {
                                detectTransformGestures { _, pan, zoomChange, _ ->
                                    val newZoom = (zoom * zoomChange).coerceIn(1f, 5f)
                                    val proposedOffset = offset + pan
                                    offset = clampAvatarOffset(
                                        proposedOffset,
                                        viewportSize.width.toFloat(),
                                        viewportSize.height.toFloat(),
                                        displayedWidth,
                                        displayedHeight,
                                        newZoom
                                    )
                                    zoom = newZoom
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = "Aperçu de la photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoom
                                    scaleY = zoom
                                    translationX = offset.x
                                    translationY = offset.y
                                }
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .border(2.dp, NeonBlue.copy(alpha = 0.95f), CircleShape)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                zoom = 1f
                                offset = Offset.Zero
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                        ) {
                            Text("Réinitialiser", color = TextGray)
                        }
                        Button(
                            onClick = {
                                if (viewportSize.width > 0 && viewportSize.height > 0) {
                                    onConfirm(
                                        cropAvatarBitmap(
                                            source = sourceBitmap,
                                            viewportSize = viewportSize,
                                            zoom = zoom,
                                            offset = clampAvatarOffset(
                                                offset,
                                                viewportSize.width.toFloat(),
                                                viewportSize.height.toFloat(),
                                                displayedWidth,
                                                displayedHeight,
                                                zoom
                                            )
                                        )
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonBlue),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text("Valider", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileDialog(
    userEmail: String?,
    isRealAccount: Boolean,
    isAutoSync: Boolean,
    lastBackup: String,
    syncStatus: String,
    currentBodyweightKg: Float,
    onDismiss: () -> Unit,
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit,
    onToggleSync: (Boolean) -> Unit,
    onManualSync: () -> Unit,
    onRestore: () -> Unit,
    onUpdateBodyweight: (Float) -> Unit,
    onMediaClick: () -> Unit = {},
    onRewindClick: () -> Unit = {},
    onAnalysisClick: () -> Unit = {},
    onExportClick: () -> Unit,
    exportBusy: Boolean = false,
    /** Supprime le compte ; le rappel reçoit null en cas de succès, sinon le message d'erreur. */
    onDeleteAccount: (onDone: (String?) -> Unit) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("gym_prefs", Context.MODE_PRIVATE) }
    val reminderSnackbarHostState = remember { SnackbarHostState() }
    val reminderSnackbarScope = rememberCoroutineScope()
    var localPseudo by remember { mutableStateOf(prefs.getString("local_pseudo", "") ?: "") }
    var localPfpPath by remember { mutableStateOf(prefs.getString("local_pfp_path", null)) }
    var localPfpUri by remember { mutableStateOf(prefs.getString("local_pfp_uri", null)?.let { android.net.Uri.parse(it) }) }
    var cropSourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cropSourceLabel by remember { mutableStateOf("Photo") }
    val profileImageScope = rememberCoroutineScope()
    var profileImageJob by remember { mutableStateOf<Job?>(null) }
    var profileImageRequest by remember { mutableIntStateOf(0) }
    var profileImageLoading by remember { mutableStateOf(false) }
    var profileImageError by remember { mutableStateOf<String?>(null) }

    val pfpLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            profileImageRequest += 1
            val request = profileImageRequest
            profileImageJob?.cancel()
            profileImageLoading = true
            profileImageError = null
            profileImageJob = profileImageScope.launch {
                try {
                    // No persistable permission: the photo is cropped and copied right away.
                    val pickedBitmap = decodeBitmapFromUri(context, uri)
                    if (pickedBitmap != null) {
                        cropSourceBitmap = pickedBitmap
                        cropSourceLabel = "Photo de profil"
                    } else profileImageError = "Impossible de lire cette photo. Essaie une autre image."
                } finally {
                    if (request == profileImageRequest) profileImageLoading = false
                }
            }
        }
    }

    var currentState by remember { mutableStateOf("MAIN") } // MAIN / SETTINGS / NOTIFICATIONS / ADMIN_UPDATE
    var canManageUpdateConfig by remember { mutableStateOf(false) }

    LaunchedEffect(currentState, isRealAccount, userEmail) {
        if (currentState == "ADMIN_UPDATE") {
            return@LaunchedEffect
        }
        if (currentState != "SETTINGS" || !isRealAccount || userEmail.isNullOrBlank()) {
            canManageUpdateConfig = false
            return@LaunchedEffect
        }
        canManageUpdateConfig = runCatchingCancellable { AdminUpdateManager.isAdminEmail(userEmail) }.getOrDefault(false)
    }
    val avatarBitmap by produceState<Bitmap?>(initialValue = null, localPfpPath, localPfpUri) {
        value = loadProfileBitmap(context, localPfpPath, localPfpUri)
    }
    
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val displayPseudo = if (localPseudo.isNotBlank()) localPseudo else (userEmail ?: "Athlète")
        var showBodyweightDialog by remember { mutableStateOf(false) }
        var showPseudoDialog by remember { mutableStateOf(false) }
        var showLogoutConfirmDialog by remember { mutableStateOf(false) }
        var showDeleteAccountDialog by remember { mutableStateOf(false) }
        var deleteAccountBusy by remember { mutableStateOf(false) }
        var deleteAccountError by remember { mutableStateOf<String?>(null) }
        var showRestoreConfirmDialog by remember { mutableStateOf(false) }
        var bodyweightInput by remember { mutableStateOf(if (currentBodyweightKg > 0f) currentBodyweightKg.toString() else "") }
        var pseudoInput by remember { mutableStateOf(localPseudo) }

        val refreshedScreen = currentState == "MAIN" || currentState == "SETTINGS"
        val dialogShape = RoundedCornerShape(if (refreshedScreen) 32.dp else 28.dp)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            shape = dialogShape,
            modifier = if (refreshedScreen) {
                Modifier.widthIn(max = 440.dp).fillMaxWidth(0.94f).padding(vertical = 16.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), dialogShape)
            } else {
                Modifier.fillMaxWidth(0.9f).padding(16.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.05f), dialogShape)
            }
        ) {
            Box(modifier = Modifier.fillMaxWidth().background(Brush.verticalGradient(colors = listOf(CardBg, DarkBg)))) {
                if (currentState == "MAIN") {
                    ProfileOverview(
                        displayName = if (isRealAccount) displayPseudo else "Mode Invité",
                        isRealAccount = isRealAccount,
                        avatar = avatarBitmap,
                        imageLoading = profileImageLoading,
                        isAutoSync = isAutoSync,
                        syncStatus = syncStatus,
                        bodyweightKg = currentBodyweightKg,
                        version = context.installedAppVersionCompat(),
                        onPhoto = { pfpLauncher.launch(arrayOf("image/*")) },
                        onEditName = { pseudoInput = localPseudo; showPseudoDialog = true },
                        onBodyweight = { showBodyweightDialog = true },
                        onAnalysis = onAnalysisClick,
                        onMedia = onMediaClick,
                        onRewind = onRewindClick,
                        onSettings = { currentState = "SETTINGS" },
                        onLogout = { showLogoutConfirmDialog = true },
                        onLogin = onLoginClick,
                        onDismiss = onDismiss,
                        onDeleteAccount = { deleteAccountError = null; showDeleteAccountDialog = true }
                    )
                } else if (currentState == "SETTINGS") {
                    ProfileSettings(
                        isRealAccount = isRealAccount,
                        driveOwner = FirebaseAuth.getInstance().currentUser?.uid?.takeIf { isRealAccount },
                        isAutoSync = isAutoSync,
                        lastBackup = lastBackup,
                        canExport = userEmail != null,
                        canManageUpdate = canManageUpdateConfig,
                        onBack = { currentState = "MAIN" },
                        onNotifications = { currentState = "NOTIFICATIONS" },
                        onToggleSync = onToggleSync,
                        onBackup = onManualSync,
                        onRestore = { showRestoreConfirmDialog = true },
                        onExport = onExportClick,
                        onAdminUpdate = { currentState = "ADMIN_UPDATE" },
                        exportBusy = exportBusy
                    )
                } else if (currentState == "NOTIFICATIONS") {
                    var savedSettings by remember { mutableStateOf(loadStepNotificationSettings(prefs)) }
                    var enabled by remember { mutableStateOf(savedSettings.enabled) }
                    var selectedHour by remember { mutableIntStateOf(savedSettings.hour) }
                    var selectedMinute by remember { mutableIntStateOf(savedSettings.minute) }
                    var thresholdEnabled by remember { mutableStateOf(savedSettings.thresholdEnabled) }
                    var thresholdInput by remember { mutableStateOf(savedSettings.threshold.toString()) }
                    var previewMessageIndex by remember { mutableIntStateOf(-1) }
                    var testFeedback by remember { mutableStateOf("") }
                    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                        if (!granted) testFeedback = "Notifications refusées : autorise-les dans les paramètres Android pour recevoir le rappel."
                    }
                    val notificationsAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    val parsedThreshold = thresholdInput.toIntOrNull()?.takeIf { it > 0 }
                    val currentSettings = StepNotificationSettings(
                        enabled = enabled,
                        hour = selectedHour,
                        minute = selectedMinute,
                        thresholdEnabled = thresholdEnabled,
                        threshold = parsedThreshold ?: savedSettings.threshold
                    )
                    val canSave = currentSettings != savedSettings && (!thresholdEnabled || parsedThreshold != null)
                    val previewBody = if (previewMessageIndex < 0) {
                        "Bravo ! 8\u202f432 pas aujourd’hui, continue comme ça 💪"
                    } else {
                        dailyStepNotificationMessages[previewMessageIndex].replace("{nombre_de_pas}", "8\u202f432")
                    }
                    Column(modifier = Modifier.fillMaxWidth().padding(24.dp).verticalScroll(rememberScrollState())) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            IconButton(onClick = { currentState = "SETTINGS" }, modifier = Modifier.size(40.dp).clip(CircleShape).background(CardBgElevated)) {
                                Icon(Icons.Default.ArrowBack, contentDescription = "Retour", tint = TextWhite, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("Pas quotidiens", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                                Text("Ton récapitulatif à l’heure choisie", color = TextGray, fontSize = 12.sp)
                            }
                        }
                        Spacer(modifier = Modifier.height(28.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBgElevated).padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(NeonBlue.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.DirectionsWalk, null, tint = NeonBlue)
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Rappel quotidien", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(if (enabled) "Activé" else "Désactivé", color = TextGray, fontSize = 12.sp)
                                }
                            }
                            Switch(checked = enabled, onCheckedChange = { enabled = it }, colors = SwitchDefaults.colors(checkedThumbColor = NeonBlue, checkedTrackColor = NeonBlue.copy(alpha = 0.3f)))
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                        Column(modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f)) {
                            Text("HEURE D’ENVOI", color = TextDarkGray, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                enabled = enabled,
                                onClick = {
                                    TimePickerDialog(context, { _, hour, minute -> selectedHour = hour; selectedMinute = minute }, selectedHour, selectedMinute, true).show()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = CardBgElevated, disabledContainerColor = CardBgElevated),
                                modifier = Modifier.fillMaxWidth().height(78.dp),
                                shape = RoundedCornerShape(20.dp)
                            ) {
                                Icon(Icons.Rounded.Schedule, null, tint = NeonBlue, modifier = Modifier.size(24.dp))
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                                    Text("Tous les jours", color = TextGray, fontSize = 12.sp)
                                    Text("%02d:%02d".format(selectedHour, selectedMinute), color = TextWhite, fontWeight = FontWeight.ExtraBold, fontSize = 25.sp)
                                }
                                Icon(Icons.Rounded.ChevronRight, null, tint = TextGray)
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                        Column(modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f)) {
                            Text("FILTRE OPTIONNEL", color = TextDarkGray, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardBgElevated).padding(horizontal = 16.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Limiter les rappels", color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text("Envoyer uniquement à partir du seuil", color = TextGray, fontSize = 12.sp)
                                }
                                Switch(
                                    checked = thresholdEnabled,
                                    enabled = enabled,
                                    onCheckedChange = { thresholdEnabled = it },
                                    colors = SwitchDefaults.colors(checkedThumbColor = NeonBlue, checkedTrackColor = NeonBlue.copy(alpha = 0.3f))
                                )
                            }
                            if (thresholdEnabled) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Envoyer à partir de", color = TextGray, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    OutlinedTextField(
                                        value = thresholdInput,
                                        onValueChange = { thresholdInput = it.filter(Char::isDigit).take(6) },
                                        enabled = enabled,
                                        label = { Text("Pas") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.width(112.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = TextWhite,
                                            unfocusedTextColor = TextWhite,
                                            focusedBorderColor = NeonBlue,
                                            unfocusedBorderColor = TextDarkGray,
                                            disabledTextColor = TextGray,
                                            disabledBorderColor = TextDarkGray
                                        )
                                    )
                                }
                                if (thresholdEnabled && parsedThreshold == null) {
                                    Text("Entre un nombre de pas supérieur à zéro.", color = NeonRed, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                } else {
                                    Text("En dessous de ce seuil, le rappel sera ignoré.", color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                        Column(modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f)) {
                            Text("APERÇU DE LA NOTIFICATION", color = TextDarkGray, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF242329)).border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(20.dp)).padding(16.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_notification_steps),
                                        contentDescription = "Icône de notification",
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(9.dp))
                                    Text("Track", color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text("  ·  maintenant", color = TextGray, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = TextGray, modifier = Modifier.size(19.dp))
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Text("Tes pas du jour", color = TextWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(previewBody, color = Color(0xFFE1E0E6), fontSize = 13.sp, lineHeight = 19.sp)
                            }
                            TextButton(
                                enabled = enabled,
                                onClick = {
                                    val choices = dailyStepNotificationMessages.indices.filter { it != previewMessageIndex }
                                    previewMessageIndex = choices.random()
                                },
                                modifier = Modifier.align(Alignment.End).heightIn(min = 38.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Shuffle, null, tint = NeonBlue, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Autre exemple", color = NeonBlue, fontSize = 12.sp)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        if (enabled) {
                            Text("Le rappel arrive à l’heure choisie si les alarmes exactes sont autorisées pour le minuteur ; sinon Android peut le retarder jusqu’à une heure pour économiser la batterie.", color = TextGray, fontSize = 12.sp)
                            Spacer(modifier = Modifier.height(14.dp))
                        }
                        OutlinedButton(
                            onClick = {
                                testFeedback = if (postDailyStepNotification(context, PedometerManager.stepsToday.intValue)) "Notification de test envoyée." else "Autorise les notifications de Track dans les paramètres Android, puis réessaie."
                                if (!notificationsAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, NeonBlue.copy(alpha = 0.5f))
                        ) { Icon(Icons.Rounded.Send, null, tint = NeonBlue); Spacer(modifier = Modifier.width(8.dp)); Text("Tester la notification", color = NeonBlue, fontWeight = FontWeight.Bold) }
                        if (testFeedback.isNotBlank()) Text(testFeedback, color = TextGray, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = {
                                val newSettings = currentSettings
                                prefs.edit {
                                    putBoolean(STEP_NOTIFICATION_ENABLED, newSettings.enabled)
                                    putInt(STEP_NOTIFICATION_HOUR, newSettings.hour)
                                    putInt(STEP_NOTIFICATION_MINUTE, newSettings.minute)
                                    putBoolean(STEP_NOTIFICATION_THRESHOLD_ENABLED, newSettings.thresholdEnabled)
                                    putInt(STEP_NOTIFICATION_THRESHOLD, newSettings.threshold)
                                }
                                savedSettings = newSettings
                                scheduleDailyStepNotification(context, newSettings.enabled)
                                if (newSettings.enabled) (context as? MainActivity)?.requestBackgroundStepReadPermission()
                                if (newSettings.enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                }
                                reminderSnackbarScope.launch {
                                    val confirmation = if (newSettings.enabled) {
                                        "Rappel enregistré à %02d:%02d".format(newSettings.hour, newSettings.minute)
                                    } else {
                                        "Le rappel a bien été désactivé"
                                    }
                                    reminderSnackbarHostState.showSnackbar(confirmation)
                                }
                            },
                            enabled = canSave,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonBlue,
                                disabledContainerColor = CardBgElevated,
                                disabledContentColor = TextDarkGray
                            ),
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.Check, null, tint = if (canSave) Color.Black else TextDarkGray)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Enregistrer le rappel", color = if (canSave) Color.Black else TextDarkGray, fontWeight = FontWeight.Bold)
                        }
                    }
                } else if (currentState == "ADMIN_UPDATE" && !userEmail.isNullOrBlank() && canManageUpdateConfig) {
                    AdminUpdateConfigScreen(
                        adminEmail = userEmail,
                        onBack = { currentState = "SETTINGS" }
                    )
                }
                SnackbarHost(
                    hostState = reminderSnackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 8.dp),
                    snackbar = { data -> Snackbar(snackbarData = data, containerColor = CardBgElevated, contentColor = TextWhite) }
                )
            }
        }

        if (showRestoreConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showRestoreConfirmDialog = false },
                icon = { Icon(Icons.Rounded.CloudDownload, null, tint = NeonOrange) },
                title = { Text("Récupérer du cloud ?", color = TextWhite) },
                text = { Text(
                    "Les exercices, séries et objectifs de ce téléphone seront remplacés par la sauvegarde cloud. Les changements qui n’ont pas été sauvegardés dans le cloud ne seront plus affichés. Les favoris sont repris de la sauvegarde cloud.\n\nUne copie locale des données remplacées sera conservée par l’application.",
                    color = TextGray
                ) },
                containerColor = CardBg,
                confirmButton = {
                    Button(onClick = { showRestoreConfirmDialog = false; onRestore() },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonOrange, contentColor = DarkBg)) {
                        Text("Récupérer")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRestoreConfirmDialog = false }) { Text("Annuler", color = TextGray) }
                }
            )
        }

        if (showBodyweightDialog) {
            Dialog(onDismissRequest = { showBodyweightDialog = false }) {
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp)) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Text("Poids du corps", color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = bodyweightInput,
                            onValueChange = { bodyweightInput = it },
                            label = { Text("Poids du corps (kg)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = TextDarkGray)
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { showBodyweightDialog = false }) { Text("Annuler", color = TextGray) }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val bw = parseWeight(bodyweightInput)
                                    if (bw != null) { onUpdateBodyweight(bw); showBodyweightDialog = false }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonBlue),
                                shape = RoundedCornerShape(18.dp)
                            ) { Text("Enregistrer", color = Color.Black, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }

        if (showPseudoDialog) {
            Dialog(onDismissRequest = { showPseudoDialog = false }) {
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp)) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Text("Modifier le pseudo", color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = pseudoInput,
                            onValueChange = { if (it.length <= 18) pseudoInput = it },
                            label = { Text("Pseudo (18 caractères max)") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextWhite, unfocusedTextColor = TextWhite, focusedBorderColor = NeonBlue, unfocusedBorderColor = TextDarkGray)
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { showPseudoDialog = false }) { Text("Annuler", color = TextGray) }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    localPseudo = pseudoInput.trim()
                                    prefs.edit().putString("local_pseudo", localPseudo).apply()
                                    showPseudoDialog = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonBlue),
                                shape = RoundedCornerShape(18.dp)
                            ) { Text("Enregistrer", color = Color.Black, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }

        if (showLogoutConfirmDialog) {
            Dialog(onDismissRequest = { showLogoutConfirmDialog = false }) {
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(24.dp), border = BorderStroke(1.dp, NeonRed.copy(alpha=0.3f))) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Text("Se déconnecter", color = TextWhite, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Êtes-vous sûr de vouloir vous déconnecter ? Vous ne pourrez plus synchroniser vos données avec le cloud.", color = TextGray, fontSize = 14.sp)
                        Spacer(modifier = Modifier.height(24.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { showLogoutConfirmDialog = false }) { Text("Annuler", color = TextGray) }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    onLogoutClick()
                                    showLogoutConfirmDialog = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.2f)),
                                shape = RoundedCornerShape(18.dp)
                            ) { Text("Déconnexion", color = NeonRed, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }

        if (showDeleteAccountDialog) {
            AlertDialog(
                onDismissRequest = { if (!deleteAccountBusy) showDeleteAccountDialog = false },
                containerColor = CardBg,
                title = { Text("Supprimer mon compte", color = TextWhite, fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text(
                            "Cette action est définitive. Seront supprimés : tes sauvegardes cloud (exercices, séries, objectifs), " +
                                "les données de ce compte sur cet appareil, ses médias locaux et ton compte de connexion Track.\n\n" +
                                "Le dossier « Track - Médias » de ton Google Drive n'est pas modifié : supprime-le depuis Drive si tu le souhaites. " +
                                "Pense à exporter tes données avant si tu veux les garder.\n\n" +
                                "Pour confirmer ton identité, Track te demandera le code de verrouillage de ton téléphone.",
                            color = TextGray, fontSize = 14.sp
                        )
                        deleteAccountError?.let {
                            Spacer(Modifier.height(12.dp))
                            Text(it, color = NeonRed, fontSize = 13.sp)
                        }
                        if (deleteAccountBusy) {
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = NeonRed)
                        }
                    }
                },
                confirmButton = {
                    TextButton(enabled = !deleteAccountBusy, onClick = {
                        deleteAccountBusy = true
                        deleteAccountError = null
                        onDeleteAccount { error ->
                            deleteAccountBusy = false
                            if (error == null) showDeleteAccountDialog = false else deleteAccountError = error
                        }
                    }) { Text("Supprimer définitivement", color = NeonRed, fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(enabled = !deleteAccountBusy, onClick = { showDeleteAccountDialog = false }) { Text("Annuler", color = TextGray) }
                }
            )
        }

        profileImageError?.let { message ->
            AlertDialog(
                onDismissRequest = { profileImageError = null },
                title = { Text("Photo de profil") },
                text = { Text(message) },
                confirmButton = { TextButton(onClick = { profileImageError = null }) { Text("Fermer") } }
            )
        }

        if (cropSourceBitmap != null) {
            ProfileImageCropDialog(
                sourceBitmap = cropSourceBitmap!!,
                title = cropSourceLabel,
                onDismiss = { cropSourceBitmap = null },
                onConfirm = { croppedBitmap ->
                    cropSourceBitmap = null
                    profileImageLoading = true
                    profileImageJob = profileImageScope.launch {
                        try {
                            val savedPath = saveProfileBitmap(context, croppedBitmap)
                            localPfpPath = savedPath
                            localPfpUri = null
                            prefs.edit().remove("local_pfp_uri").putString("local_pfp_path", savedPath).apply()
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            profileImageError = "Impossible d'enregistrer la photo. Vérifie l'espace disponible et réessaie."
                        } finally { profileImageLoading = false }
                    }
                }
            )
        }
    }
}
