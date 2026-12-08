package com.example.gymtracker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.*

internal const val STEP_NOTIFICATION_ENABLED = "step_notification_enabled"
internal const val STEP_NOTIFICATION_HOUR = "step_notification_hour"
internal const val STEP_NOTIFICATION_MINUTE = "step_notification_minute"
private const val STEP_NOTIFICATION_CHANNEL = "daily_steps"
private const val STEP_NOTIFICATION_ALARM_ID = 2048
private const val STEP_NOTIFICATION_LAST_MESSAGE = "step_notification_last_message"
internal const val STEP_NOTIFICATION_THRESHOLD_ENABLED = "step_notification_threshold_enabled"
internal const val STEP_NOTIFICATION_THRESHOLD = "step_notification_threshold"

internal data class StepNotificationSettings(
    val enabled: Boolean,
    val hour: Int,
    val minute: Int,
    val thresholdEnabled: Boolean,
    val threshold: Int
)

internal fun loadStepNotificationSettings(prefs: SharedPreferences) = StepNotificationSettings(
    enabled = prefs.getBoolean(STEP_NOTIFICATION_ENABLED, false),
    hour = prefs.getInt(STEP_NOTIFICATION_HOUR, 20),
    minute = prefs.getInt(STEP_NOTIFICATION_MINUTE, 0),
    thresholdEnabled = prefs.getBoolean(STEP_NOTIFICATION_THRESHOLD_ENABLED, false),
    threshold = prefs.getInt(STEP_NOTIFICATION_THRESHOLD, 8_000)
)

/** Modèles en français ; traduits au moment de l'envoi (postDailyStepNotification). */
internal val dailyStepNotificationMessages = listOf(
    trKey("👟 {nombre_de_pas} pas aujourd’hui ! Bravo, continue sur ta lancée !"),
    trKey("🚶 Déjà {nombre_de_pas} pas au compteur ! Belle journée, on garde le rythme !"),
    trKey("💪 {nombre_de_pas} pas aujourd’hui, c’est du beau travail ! Continue comme ça !"),
    trKey("🌟 Tu en es à {nombre_de_pas} pas ! Chaque pas te rapproche de tes objectifs !"),
    trKey("👏 {nombre_de_pas} pas parcourus aujourd’hui, bien joué ! Ne lâche rien !"),
    trKey("🏃 Ça avance bien : {nombre_de_pas} pas aujourd’hui ! Tu peux être content de toi !"),
    trKey("🔥 {nombre_de_pas} pas et ça continue ! Tu es sur une bonne dynamique !"),
    trKey("😊 Belle performance : {nombre_de_pas} pas aujourd’hui ! Merci d’avoir bougé !"),
    trKey("🎯 {nombre_de_pas} pas à ton actif ! Un pas de plus et c’est encore mieux !"),
    trKey("✨ Tes {nombre_de_pas} pas du jour font la différence ! Continue, tu gères !")
)

private fun selectDailyStepNotificationMessage(prefs: SharedPreferences): Pair<Int, String> {
    val previousIndex = prefs.getInt(STEP_NOTIFICATION_LAST_MESSAGE, -1)
    val availableIndices = dailyStepNotificationMessages.indices.filter { it != previousIndex }
    val selectedIndex = availableIndices.random()
    return selectedIndex to dailyStepNotificationMessages[selectedIndex]
}

internal fun postDailyStepNotification(
    context: Context,
    steps: Int,
    messageTemplate: String = dailyStepNotificationMessages.first()
): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
    ) return false
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (!manager.areNotificationsEnabled()) return false
    AppLanguageState.ensureLoaded(context)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        manager.createNotificationChannel(NotificationChannel(STEP_NOTIFICATION_CHANNEL, tr("Pas quotidiens"), NotificationManager.IMPORTANCE_DEFAULT))
        if (manager.getNotificationChannel(STEP_NOTIFICATION_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
    }
    val body = tr(messageTemplate).replace(
        "{nombre_de_pas}",
        NumberFormat.getInstance(uiLocale()).format(steps.coerceAtLeast(0))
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
        .setContentTitle(tr("Tes pas du jour"))
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setContentIntent(contentPendingIntent)
        .setAutoCancel(true)
        .build()
    manager.notify(STEP_NOTIFICATION_ALARM_ID, notification)
    return true
}

internal fun scheduleDailyStepNotification(context: Context, enabled: Boolean) {
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val intent = Intent(context, DailyStepNotificationReceiver::class.java).setAction("DAILY_STEP_NOTIFICATION")
    val pendingIntent = PendingIntent.getBroadcast(
        context, STEP_NOTIFICATION_ALARM_ID, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    alarmManager.cancel(pendingIntent)
    if (!enabled) return
    val prefs = context.appPrefs()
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
    runCatchingCancellable {
        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
        })
    }
}

class DailyStepNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appContext = context.applicationContext
        val prefs = appContext.appPrefs()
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
        val prefs = context.appPrefs()
        scheduleDailyStepNotification(context, prefs.getBoolean(STEP_NOTIFICATION_ENABLED, false))
        TimerManager.restore(context)
    }
}
